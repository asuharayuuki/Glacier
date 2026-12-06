package app.glacier.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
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

    fun load(pkg: String): AppEntry? = runCatching {
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS.toLong()
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, flags.toInt())
        }
    }.getOrNull()?.takeIf { it.applicationInfo != null }?.let(::toEntry)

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

    private fun toEntry(pkgInfo: PackageInfo): AppEntry {
        val info = pkgInfo.applicationInfo!!
        // The APK path changes when an app is updated, so it is a cheap cache key for the label.
        val updated = (info.sourceDir ?: "").hashCode().toLong()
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
