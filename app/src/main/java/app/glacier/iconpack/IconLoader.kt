package app.glacier.iconpack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import app.glacier.GlacierApp
import java.io.File
import java.util.Objects

/**
 * Loads app icons (from the selected icon pack when it has one) and caches them
 * in memory and on disk, so icons appear immediately on a cold start
 * (icon packs in particular are slow: their appfilter.xml has to be parsed first).
 */
object IconLoader {

    private const val SIZE_PX = 192

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    @Volatile
    private var diskDir: File? = null

    /**
     * Names of the files in the icon directory, listed once per process, so storing an icon
     * does not list the whole directory again (after an icon pack change every icon is stored).
     */
    private var diskNames: MutableSet<String>? = null

    fun cached(pkg: String, iconPack: String?): Bitmap? = cache.get(key(pkg, iconPack))

    /** Must be called off the main thread. */
    fun load(context: Context, pkg: String, iconPack: String?): Bitmap? {
        val key = key(pkg, iconPack)
        cache.get(key)?.let { return it }

        val app = GlacierApp.get(context)
        val pkgInfo = app.apps.packageInfo(pkg)
        val info = pkgInfo?.applicationInfo
        // An update of the app or of the icon pack invalidates the stored icon.
        val version = Objects.hash(
            app.apps.versionOf(pkgInfo),
            iconPack?.let { app.apps.versionOf(app.apps.packageInfo(it)) },
        )
        val diskFile = File(dir(context), "${fileStem(pkg, iconPack)}$version.png")

        runCatching { BitmapFactory.decodeFile(diskFile.path) }.getOrNull()?.let {
            cache.put(key, it)
            return it
        }

        val drawable = iconPack?.let { pack ->
            val activity = app.apps.launcherComponent(pkg)?.className
            IconPackManager.loadIcon(context, pack, pkg, activity)
        } ?: runCatching {
            if (info != null) context.packageManager.getApplicationIcon(info)
            else context.packageManager.getApplicationIcon(pkg)
        }.getOrNull()
        ?: return null
        val bmp = runCatching { drawable.toBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888) }.getOrNull()
            ?: return null
        cache.put(key, bmp)
        if (info != null) writeToDisk(context, pkg, iconPack, diskFile, bmp)
        return bmp
    }

    /**
     * Loads the icons of [packages] into memory, in order, so the home grid finds them there
     * while scrolling instead of reading each one as its tile appears. Stops before the memory
     * cache is full, so that later icons do not push out the first ones. Must be called off the main thread.
     */
    fun preload(context: Context, packages: List<String>, iconPack: String?) {
        for (pkg in packages) {
            if (cache.get(key(pkg, iconPack)) != null) continue
            if (cache.size() >= cache.maxSize() * 3 / 4) return
            load(context, pkg, iconPack)
        }
    }

    /** Drops every cached icon (memory and disk), e.g. when the icon pack changes. */
    fun clear(context: Context) {
        cache.evictAll()
        synchronized(this) {
            dir(context).listFiles()?.forEach { it.delete() }
            diskNames = HashSet()
        }
    }

    private fun writeToDisk(context: Context, pkg: String, iconPack: String?, file: File, bmp: Bitmap) {
        runCatching {
            val dir = dir(context)
            // Remove icons stored for older versions of the app.
            val stem = fileStem(pkg, iconPack)
            synchronized(this) {
                val names = diskNames ?: (dir.list()?.toHashSet() ?: HashSet()).also { diskNames = it }
                names.filter { it.startsWith(stem) }.forEach { name ->
                    File(dir, name).delete()
                    names.remove(name)
                }
            }
            // Unique per write: the preload and a tile may store the same icon at the same time.
            val tmp = File("${file.path}.${System.nanoTime()}.tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (tmp.renameTo(file)) synchronized(this) { diskNames?.add(file.name) } else tmp.delete()
        }
    }

    private fun dir(context: Context): File =
        diskDir ?: File(context.cacheDir, "icons").also { it.mkdirs(); diskDir = it }

    private fun fileStem(pkg: String, iconPack: String?) = "${iconPack ?: "_"}__${pkg}__"

    private fun key(pkg: String, iconPack: String?) = "${iconPack.orEmpty()}|$pkg"
}
