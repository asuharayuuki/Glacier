package app.glacier.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.AtomicFile
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Objects
import java.util.concurrent.ConcurrentHashMap

data class AppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val frozen: Boolean,
    /** First install time (epoch millis). */
    val installTime: Long,
    /** Why freezing this app is dangerous, or null if it is not. */
    val risk: String? = null,
)

data class ActivityItem(
    val className: String,
    val label: String,
    val exported: Boolean,
    val launcher: Boolean,
)

/** Reads installed applications and their frozen (disabled / suspended) state. */
class AppRepository(private val context: Context) {

    private val pm: PackageManager get() = context.packageManager
    private val labelCache = ConcurrentHashMap<String, Pair<Long, String>>()

    @Volatile
    private var risks: Map<String, String>? = null

    /** Must be called off the main thread. */
    fun loadAll(): Map<String, AppEntry> {
        risks = SafetyChecker.dynamicRisks(context)
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS.toLong()
        val infos: List<PackageInfo> = if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags.toInt())
        }
        return infos.asSequence()
            .filter { it.packageName != context.packageName && it.applicationInfo != null }
            .associate { it.packageName to toEntry(it) }
    }

    fun load(pkg: String): AppEntry? =
        packageInfo(pkg)?.takeIf { it.applicationInfo != null }?.let(::toEntry)

    fun packageInfo(pkg: String): PackageInfo? = runCatching {
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS.toLong()
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, flags.toInt())
        }
    }.getOrNull()

    /**
     * A number that changes when the package is updated, for cache keys; 0 if it is not installed.
     * The APK path alone is not enough: it stays the same for apps on the system partition.
     */
    fun versionOf(info: PackageInfo?): Int = if (info == null) 0 else Objects.hash(
        info.applicationInfo?.sourceDir, info.lastUpdateTime, PackageInfoCompat.getLongVersionCode(info),
    )

    fun isFrozen(pkg: String): Boolean = applicationInfo(pkg)?.let(::isFrozen) ?: false

    fun applicationInfo(pkg: String): ApplicationInfo? = runCatching {
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS.toLong()
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(pkg, flags.toInt())
        }
    }.getOrNull()

    /**
     * The launcher activity of a package, also when it is disabled
     * (getLaunchIntentForPackage returns null for disabled packages).
     */
    fun launcherComponent(pkg: String): ComponentName? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        val flags = (PackageManager.MATCH_DISABLED_COMPONENTS or
            PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS).toLong()
        val list = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, flags.toInt())
            }
        }.getOrDefault(emptyList())
        val ai = list.firstOrNull()?.activityInfo ?: return null
        return ComponentName(ai.packageName, ai.name)
    }

    /**
     * Every activity of a package (also of a frozen one), launcher activities first,
     * then exported ones. Must be called off the main thread.
     */
    fun activities(pkg: String): List<ActivityItem> {
        val flags = (PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS or
            PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS).toLong()
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, flags.toInt())
            }
        }.getOrNull() ?: return emptyList()
        val launcher = launcherComponent(pkg)?.className
        return info.activities.orEmpty().map { ai ->
            ActivityItem(
                className = ai.name,
                label = runCatching { ai.loadLabel(pm).toString() }.getOrDefault(ai.name.substringAfterLast('.')),
                exported = ai.exported,
                launcher = ai.name == launcher,
            )
        }.sortedWith(
            compareByDescending<ActivityItem> { it.launcher }
                .thenByDescending { it.exported }
                .thenBy { it.className },
        )
    }

    // ---- on-disk snapshot, so the list can be shown instantly on a cold start ----

    private val cacheFile = AtomicFile(File(context.filesDir, "apps_cache.json"))

    /** The app list saved by the last full load (labels are slow to load, so they are cached too). */
    fun loadCached(): Map<String, AppEntry> = runCatching {
        val arr = JSONArray(String(cacheFile.readFully(), Charsets.UTF_8))
        val map = LinkedHashMap<String, AppEntry>(arr.length())
        val keys = HashMap<String, Long>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val e = AppEntry(
                packageName = o.getString("p"),
                label = o.getString("l"),
                isSystem = o.getBoolean("s"),
                frozen = o.getBoolean("f"),
                installTime = o.getLong("t"),
                risk = o.optString("r").ifEmpty { null },
            )
            map[e.packageName] = e
            labelCache.putIfAbsent(e.packageName, o.getLong("k") to e.label)
            keys[e.packageName] = o.getLong("k")
        }
        savedSnapshot = map to keys
        map
    }.getOrDefault(emptyMap())

    /** What the cache file holds now (entries and label keys), to skip writing the same again. */
    @Volatile
    private var savedSnapshot: Pair<Map<String, AppEntry>, Map<String, Long>>? = null

    /** Writes the snapshot unless it is the one already on disk. */
    fun saveCacheIfChanged(apps: Map<String, AppEntry>) {
        val keys = apps.keys.associateWith { labelCache[it]?.first ?: 0L }
        if (savedSnapshot?.let { it.first == apps && it.second == keys } == true) return
        if (saveCache(apps)) savedSnapshot = apps to keys
    }

    private fun saveCache(apps: Map<String, AppEntry>): Boolean {
        val arr = JSONArray()
        apps.values.forEach { e ->
            arr.put(
                JSONObject()
                    .put("p", e.packageName)
                    .put("l", e.label)
                    .put("s", e.isSystem)
                    .put("f", e.frozen)
                    .put("t", e.installTime)
                    .put("r", e.risk ?: "")
                    .put("k", labelCache[e.packageName]?.first ?: 0L),
            )
        }
        var out: java.io.FileOutputStream? = null
        try {
            out = cacheFile.startWrite()
            out.write(arr.toString().toByteArray(Charsets.UTF_8))
            cacheFile.finishWrite(out)
            return true
        } catch (e: Exception) {
            out?.let { cacheFile.failWrite(it) }
            return false
        }
    }

    private fun toEntry(pkgInfo: PackageInfo): AppEntry {
        val info = pkgInfo.applicationInfo!!
        // The label changes with an update of the app or with the system language.
        val languages = context.resources.configuration.locales.toLanguageTags()
        val updated = Objects.hash(versionOf(pkgInfo), languages).toLong()
        val cached = labelCache[info.packageName]
        val label = if (cached != null && cached.first == updated) {
            cached.second
        } else {
            (runCatching { info.loadLabel(pm).toString() }.getOrNull() ?: info.packageName)
                .also { labelCache[info.packageName] = updated to it }
        }
        return AppEntry(
            packageName = info.packageName,
            label = label,
            isSystem = (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
            frozen = isFrozen(info),
            installTime = pkgInfo.firstInstallTime,
            risk = (risks ?: SafetyChecker.dynamicRisks(context).also { risks = it })[info.packageName]
                ?: SafetyChecker.persistentRisk(info),
        )
    }

    private fun isFrozen(info: ApplicationInfo): Boolean =
        !info.enabled || (info.flags and ApplicationInfo.FLAG_SUSPENDED) != 0
}
