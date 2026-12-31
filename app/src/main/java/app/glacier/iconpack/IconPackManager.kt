package app.glacier.iconpack

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import app.glacier.GlacierApp
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

data class IconPackInfo(val packageName: String, val label: String)

/**
 * Supports the de-facto standard third-party icon pack format (ADW / Nova / Apex / GO themes):
 * an `appfilter.xml` (in res/xml or assets) mapping `ComponentInfo{pkg/cls}` to drawable names.
 */
object IconPackManager {

    private val THEME_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "org.adw.launcher.icons.ACTION_PICK_ICON",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
        "com.anddoes.launcher.THEME",
        "com.gau.go.launcherex.theme",
        "com.fede.launcher.THEME_ICONPACK",
        "com.lge.launcher2.THEME",
    )

    class LoadedPack(
        val packageName: String,
        /** [app.glacier.data.AppRepository.versionOf] the pack when it was parsed. */
        val version: Int,
        val resources: Resources,
        private val byComponent: Map<String, String>,
        private val byPackage: Map<String, String>,
    ) {
        fun drawableNameFor(pkg: String, activity: String?): String? =
            activity?.let { byComponent["$pkg/$it"] } ?: byPackage[pkg]

        fun allDrawableNames(): List<String> = byComponent.values.distinct().sorted()
    }

    @Volatile
    private var loaded: LoadedPack? = null

    fun installedPacks(context: Context): List<IconPackInfo> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, IconPackInfo>()
        for (action in THEME_ACTIONS) {
            @Suppress("DEPRECATION")
            val list = runCatching { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }
                .getOrDefault(emptyList())
            for (ri in list) {
                val pkg = ri.activityInfo.packageName
                if (pkg !in found) {
                    found[pkg] = IconPackInfo(pkg, ri.activityInfo.applicationInfo.loadLabel(pm).toString())
                }
            }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    /** Returns the parsed pack, caching the last one. Must be called off the main thread. */
    @Synchronized
    fun get(context: Context, packName: String): LoadedPack? {
        val version = GlacierApp.get(context).apps.run { versionOf(packageInfo(packName)) }
        loaded?.let { if (it.packageName == packName && it.version == version) return it }
        val pack = runCatching { load(context, packName, version) }.getOrNull()
        loaded = pack
        return pack
    }

    fun loadIcon(context: Context, packName: String, pkg: String, activity: String?): Drawable? {
        val pack = get(context, packName) ?: return null
        val name = pack.drawableNameFor(pkg, activity) ?: return null
        return drawable(pack, name)
    }

    /** A drawable of the pack by resource name. Must be called off the main thread. */
    fun loadDrawable(context: Context, packName: String, name: String): Drawable? {
        val pack = get(context, packName) ?: return null
        return drawable(pack, name)
    }

    /**
     * Every icon the pack offers, for picking one by hand: the names in its `drawable.xml`
     * (res/xml or assets), or else every drawable its `appfilter.xml` maps to.
     * Must be called off the main thread.
     */
    @SuppressLint("DiscouragedApi")
    fun drawableNames(context: Context, packName: String): List<String> {
        val pack = get(context, packName) ?: return emptyList()
        val res = pack.resources
        val parser: XmlPullParser? = runCatching {
            val xmlId = res.getIdentifier("drawable", "xml", packName)
            if (xmlId != 0) {
                res.getXml(xmlId)
            } else {
                XmlPullParserFactory.newInstance().newPullParser()
                    .apply { setInput(res.assets.open("drawable.xml"), "UTF-8") }
            }
        }.getOrNull()
        val names = LinkedHashSet<String>()
        if (parser != null) {
            runCatching {
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name == "item") {
                        parser.getAttributeValue(null, "drawable")?.takeIf { it.isNotEmpty() }?.let(names::add)
                    }
                    event = parser.next()
                }
            }
        }
        if (names.isEmpty()) names += pack.allDrawableNames()
        return names.toList()
    }

    @SuppressLint("DiscouragedApi")
    private fun drawable(pack: LoadedPack, name: String): Drawable? {
        val res = pack.resources
        var id = res.getIdentifier(name, "drawable", pack.packageName)
        if (id == 0) id = res.getIdentifier(name, "mipmap", pack.packageName)
        if (id == 0) return null
        return runCatching { res.getDrawable(id, null) }.getOrNull()
    }

    @SuppressLint("DiscouragedApi")
    private fun load(context: Context, packName: String, version: Int): LoadedPack? {
        val res = context.packageManager.getResourcesForApplication(packName)
        val parser: XmlPullParser = run {
            val xmlId = res.getIdentifier("appfilter", "xml", packName)
            if (xmlId != 0) {
                res.getXml(xmlId)
            } else {
                val stream = runCatching { res.assets.open("appfilter.xml") }.getOrNull() ?: return null
                XmlPullParserFactory.newInstance().newPullParser().apply { setInput(stream, "UTF-8") }
            }
        }
        val byComponent = HashMap<String, String>()
        val byPackage = HashMap<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val component = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                if (component != null && !drawable.isNullOrEmpty()) {
                    val inner = component.substringAfter("ComponentInfo{", "").substringBefore("}")
                    val pkg = inner.substringBefore('/')
                    var cls = inner.substringAfter('/', "")
                    if (pkg.isNotEmpty() && cls.isNotEmpty()) {
                        if (cls.startsWith(".")) cls = pkg + cls
                        byComponent.putIfAbsent("$pkg/$cls", drawable)
                        byPackage.putIfAbsent(pkg, drawable)
                    }
                }
            }
            event = parser.next()
        }
        return LoadedPack(packName, version, res, byComponent, byPackage)
    }
}
