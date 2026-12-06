package app.glacier.iconpack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import app.glacier.GlacierApp
import java.io.File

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

    fun cached(pkg: String, iconPack: String?): Bitmap? = cache.get(key(pkg, iconPack))

    /** Must be called off the main thread. */
    fun load(context: Context, pkg: String, iconPack: String?): Bitmap? {
        val key = key(pkg, iconPack)
        cache.get(key)?.let { return it }

        val app = GlacierApp.get(context)
        val info = app.apps.applicationInfo(pkg)
        // The APK path changes when the app is updated, which invalidates the stored icon.
        val version = (info?.sourceDir ?: "").hashCode()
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

    /** Drops every cached icon (memory and disk), e.g. when the icon pack changes. */
    fun clear(context: Context) {
        cache.evictAll()
        dir(context).listFiles()?.forEach { it.delete() }
    }

    private fun writeToDisk(context: Context, pkg: String, iconPack: String?, file: File, bmp: Bitmap) {
        runCatching {
            // Remove icons stored for older versions of the app.
            val stem = fileStem(pkg, iconPack)
            dir(context).listFiles { f -> f.name.startsWith(stem) }?.forEach { it.delete() }
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(file)
        }
    }

    private fun dir(context: Context): File =
        diskDir ?: File(context.cacheDir, "icons").also { it.mkdirs(); diskDir = it }

    private fun fileStem(pkg: String, iconPack: String?) = "${iconPack ?: "_"}__${pkg}__"

    private fun key(pkg: String, iconPack: String?) = "${iconPack.orEmpty()}|$pkg"
}
