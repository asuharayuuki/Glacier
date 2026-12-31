package app.glacier.shortcut

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import app.glacier.R
import app.glacier.data.IconSpec
import app.glacier.iconpack.IconLoader
import app.glacier.iconpack.IconPackManager
import app.glacier.tile.TileSymbols

/** Renders shortcut icons ([IconSpec]) to bitmaps, for the home grid and for pinned shortcuts. */
object ShortcutIcons {

    private const val SIZE_PX = 192

    private val packCache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    @Volatile
    private var fallback: Bitmap? = null

    /** An icon already in memory, so it can be shown without waiting. */
    fun cached(spec: IconSpec, fallbackPackage: String?, iconPack: String?): Bitmap? = when (spec) {
        IconSpec.Auto -> fallbackPackage?.let { IconLoader.cached(it, iconPack) } ?: fallback
        is IconSpec.App -> IconLoader.cached(spec.packageName, iconPack)
        is IconSpec.Pack -> packCache.get(packKey(spec.pack, spec.drawable))
        is IconSpec.File -> packCache.get(fileKey(spec.name))
        is IconSpec.Symbol -> null
    }

    /**
     * The icon for [spec]; [fallbackPackage] is the app [IconSpec.Auto] stands for.
     * Falls back to Glacier's own icon. Must be called off the main thread.
     */
    fun load(context: Context, spec: IconSpec, fallbackPackage: String?, iconPack: String?): Bitmap {
        val bmp = when (spec) {
            IconSpec.Auto -> fallbackPackage?.let { IconLoader.load(context, it, iconPack) }
            is IconSpec.App -> IconLoader.load(context, spec.packageName, iconPack)
            is IconSpec.Pack -> loadPackIcon(context, spec.pack, spec.drawable)
            is IconSpec.File -> loadFileIcon(context, spec.name)
            is IconSpec.Symbol -> TileSymbols.drawable(spec.name)
                ?.let { ContextCompat.getDrawable(context, it)?.toBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888) }
        }
        return bmp ?: default(context)
    }

    /** One icon of an icon pack, by drawable name. Must be called off the main thread. */
    fun loadPackIcon(context: Context, pack: String, name: String): Bitmap? {
        val key = packKey(pack, name)
        packCache.get(key)?.let { return it }
        val drawable = IconPackManager.loadDrawable(context, pack, name) ?: return null
        val bmp = runCatching { drawable.toBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888) }.getOrNull()
            ?: return null
        packCache.put(key, bmp)
        return bmp
    }

    /** An icon picked from a file. Stored names are never reused, so caching by name is safe. */
    private fun loadFileIcon(context: Context, name: String): Bitmap? {
        val key = fileKey(name)
        packCache.get(key)?.let { return it }
        return CustomIcons.load(context, name)?.also { packCache.put(key, it) }
    }

    fun cachedPackIcon(pack: String, name: String): Bitmap? = packCache.get(packKey(pack, name))

    /** Glacier's own icon, for shortcuts with no app to take an icon from. */
    fun default(context: Context): Bitmap = fallback ?: run {
        val d = ContextCompat.getDrawable(context, R.mipmap.ic_launcher)!!
        d.toBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888).also { fallback = it }
    }

    private fun packKey(pack: String, name: String) = "$pack|$name"

    private fun fileKey(name: String) = "file:$name"
}
