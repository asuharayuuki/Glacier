package app.glacier.iconpack

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import app.glacier.GlacierApp

/** Loads app icons (from the selected icon pack when it has one) and caches them as bitmaps. */
object IconLoader {

    private const val SIZE_PX = 192

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(pkg: String, iconPack: String?): Bitmap? = cache.get(key(pkg, iconPack))

    /** Must be called off the main thread. */
    fun load(context: Context, pkg: String, iconPack: String?): Bitmap? {
        val key = key(pkg, iconPack)
        cache.get(key)?.let { return it }
        val drawable = iconPack?.let { pack ->
            val activity = GlacierApp.get(context).apps.launcherComponent(pkg)?.className
            IconPackManager.loadIcon(context, pack, pkg, activity)
        } ?: runCatching {
            val info = GlacierApp.get(context).apps.applicationInfo(pkg)
            if (info != null) context.packageManager.getApplicationIcon(info)
            else context.packageManager.getApplicationIcon(pkg)
        }.getOrNull()
        ?: return null
        val bmp = runCatching { drawable.toBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888) }.getOrNull()
            ?: return null
        cache.put(key, bmp)
        return bmp
    }

    fun clear() = cache.evictAll()

    private fun key(pkg: String, iconPack: String?) = "${iconPack.orEmpty()}|$pkg"
}
