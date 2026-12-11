package app.glacier.shortcut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Icons picked from image files ([app.glacier.data.IconSpec.File]). The picked image is copied
 * into Glacier's own storage, so the shortcut keeps its icon even if the original file goes away.
 */
object CustomIcons {

    /** Longest side of a stored icon, in pixels. */
    private const val SIZE_PX = 256
    private val NAME = Regex("^[A-Za-z0-9_-]{1,64}\\.png$")

    fun isValidName(name: String) = NAME.matches(name)

    private fun dir(context: Context) = File(context.filesDir, "shortcut_icons")

    private fun file(context: Context, name: String): File? =
        if (isValidName(name)) File(dir(context), name) else null

    /**
     * Copies the image at [uri] as a square PNG (transparent margins for other shapes), scaled down
     * to [SIZE_PX]. Returns the stored name, or null if it is not a readable image. Off the main thread.
     */
    fun import(context: Context, uri: Uri): String? = runCatching {
        val image = decode(context, uri) ?: return null
        val side = max(image.width, image.height)
        val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(square).drawBitmap(image, (side - image.width) / 2f, (side - image.height) / 2f, null)
        val name = UUID.randomUUID().toString() + ".png"
        dir(context).mkdirs()
        File(dir(context), name).outputStream().use { square.compress(Bitmap.CompressFormat.PNG, 100, it) }
        name
    }.getOrNull()

    /** Decodes [uri] with its longest side at most [SIZE_PX]. */
    private fun decode(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (w, h) = fit(info.size.width, info.size.height)
                if (w < info.size.width) decoder.setTargetSize(w, h)
            }
        }
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIZE_PX) sample *= 2
        val raw = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val (w, h) = fit(raw.width, raw.height)
        return if (w < raw.width) Bitmap.createScaledBitmap(raw, w, h, true) else raw
    }

    /** [w] x [h] shrunk to fit in [SIZE_PX], never enlarged. */
    private fun fit(w: Int, h: Int): Pair<Int, Int> {
        val scale = SIZE_PX.toFloat() / max(w, h)
        if (scale >= 1f) return w to h
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    /** The stored icon, or null if it is missing. Off the main thread. */
    fun load(context: Context, name: String): Bitmap? =
        file(context, name)?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }

    /** The stored PNG, for backups. */
    fun bytes(context: Context, name: String): ByteArray? =
        runCatching { file(context, name)?.takeIf { it.isFile }?.readBytes() }.getOrNull()

    /** Stores an icon from a backup; ignored unless [bytes] is an image. */
    fun write(context: Context, name: String, bytes: ByteArray): Boolean {
        val f = file(context, name) ?: return false
        if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return false
        return runCatching {
            dir(context).mkdirs()
            f.writeBytes(bytes)
        }.isSuccess
    }

    /** Deletes stored icons that nothing uses any more. Off the main thread. */
    fun cleanup(context: Context, keep: Set<String>) {
        dir(context).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }
}
