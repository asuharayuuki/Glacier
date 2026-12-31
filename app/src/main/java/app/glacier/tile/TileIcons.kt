package app.glacier.tile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import app.glacier.GlacierApp
import app.glacier.data.IconSpec
import app.glacier.data.QuickTile
import app.glacier.data.TileAction
import app.glacier.shortcut.ShortcutIcons
import kotlin.math.abs

/**
 * Icons of tiles. The system keeps only an icon's shape and paints it in one color, which turns a
 * normal app icon into a blob; so colored icons are first reduced to what stands out in them.
 */
object TileIcons {

    private const val SIZE_PX = 96

    /** App icons are worked on in this size, as [fit] enlarges a part of them. */
    private const val WORK_PX = 192

    /** The icon [tile] shows, white on transparent. Must be called off the main thread. */
    fun load(app: GlacierApp, tile: QuickTile): Bitmap {
        val iconPack = app.store.settings.value.iconPack
        val (spec, pkg) = when (val a = tile.action) {
            TileAction.FreezeAll -> IconSpec.Symbol(TileSymbols.FREEZE) to null
            TileAction.UnfreezeAll -> IconSpec.Symbol(TileSymbols.UNFREEZE) to null
            is TileAction.App -> IconSpec.App(a.packageName) to null
            is TileAction.Shortcut -> {
                val s = app.store.shortcut(a.id)
                if (s == null || s.icon == IconSpec.Auto && s.iconPackage == null) {
                    IconSpec.Symbol(TileSymbols.SHORTCUT) to null
                } else {
                    s.icon to s.iconPackage
                }
            }
        }.let { if (tile.icon == IconSpec.Auto) it else tile.icon to null }

        if (spec is IconSpec.Symbol) {
            val id = TileSymbols.drawable(spec.name) ?: TileSymbols.drawable(TileSymbols.SHORTCUT)!!
            return draw(ContextCompat.getDrawable(app, id)!!, inset = 0)
        }
        val iconApp = (spec as? IconSpec.App)?.packageName ?: pkg.takeIf { spec == IconSpec.Auto }
        if (iconApp != null && iconPack == null) monochrome(app, iconApp)?.let { return fit(it) }
        return fit(simplify(ShortcutIcons.load(app, spec, pkg, iconPack).scale(WORK_PX, WORK_PX)))
    }

    /** The single-color version an app brings for themed icons, if it has one. */
    private fun monochrome(context: Context, pkg: String): Bitmap? {
        if (Build.VERSION.SDK_INT < 33) return null
        val icon = runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull()
        val layer = (icon as? AdaptiveIconDrawable)?.monochrome ?: return null
        // Layers of adaptive icons reach beyond the visible part by a quarter of it on each side.
        return draw(layer, inset = -WORK_PX / 4, size = WORK_PX)
    }

    private fun draw(drawable: Drawable, inset: Int, size: Int = SIZE_PX): Bitmap {
        val bmp = createBitmap(size, size)
        drawable.mutate().apply {
            setTint(Color.WHITE)
            setBounds(inset, inset, size - inset, size - inset)
            draw(Canvas(bmp))
        }
        return bmp
    }

    /** Drops the empty space around the shape in [icon], which would make it smaller than other tiles' icons. */
    private fun fit(icon: Bitmap): Bitmap {
        val w = icon.width
        val px = IntArray(w * icon.height).also { icon.getPixels(it, 0, w, 0, 0, w, icon.height) }
        val visible = px.indices.filter { Color.alpha(px[it]) > 100 }
        if (visible.isEmpty()) return icon.scale(SIZE_PX, SIZE_PX)
        val shape = RectF(
            visible.minOf { it % w }.toFloat(),
            (visible.first() / w).toFloat(),
            visible.maxOf { it % w } + 1f,
            visible.last() / w + 1f,
        )
        // The same margin as in Material symbols.
        val area = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat()).apply { inset(SIZE_PX / 12f, SIZE_PX / 12f) }
        val matrix = Matrix().apply { setRectToRect(shape, area, Matrix.ScaleToFit.CENTER) }
        return createBitmap(SIZE_PX, SIZE_PX).also {
            Canvas(it).drawBitmap(icon, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
    }

    /**
     * Reduces [icon] to one color. A shape on a transparent background stays as it is; in an icon
     * that fills its area, the most common color is taken as the background and removed.
     */
    fun simplify(icon: Bitmap): Bitmap {
        val w = icon.width
        val h = icon.height
        val px = IntArray(w * h).also { icon.getPixels(it, 0, w, 0, 0, w, h) }
        val solid = px.filter { Color.alpha(it) > 200 }
        val result = px.copyOf()
        if (solid.size > px.size / 2) {
            val common = solid.groupBy { (Color.red(it) shr 5 shl 6) or (Color.green(it) shr 5 shl 3) or (Color.blue(it) shr 5) }
                .values.maxBy { it.size }
            val r = common.sumOf { Color.red(it) } / common.size
            val g = common.sumOf { Color.green(it) } / common.size
            val b = common.sumOf { Color.blue(it) } / common.size
            fun distance(c: Int) = maxOf(abs(Color.red(c) - r), abs(Color.green(c) - g), abs(Color.blue(c) - b))
            val strongest = solid.maxOf(::distance)
            // Nearly one color all over: there is nothing to pick out, so the outline has to do.
            if (strongest > 40) {
                for (i in px.indices) {
                    // Anything at least 60% as different as the most different color is fully drawn.
                    val strength = (distance(px[i]) / (strongest * 0.6f)).coerceAtMost(1f)
                    result[i] = Color.argb((Color.alpha(px[i]) * strength).toInt(), 255, 255, 255)
                }
            }
        }
        for (i in result.indices) result[i] = result[i] or 0xFFFFFF
        return createBitmap(w, h).apply { setPixels(result, 0, w, 0, 0, w, h) }
    }
}
