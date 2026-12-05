package dev.zakyymuh.timebox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Plant photos, kept inside the app (filesDir/photos) so they survive the gallery being
 * cleaned. Every photo is turned upright, cut to the square it was framed in, and shrunk to
 * [MAX_SIDE] on the way in, so a 50 MP camera shot costs a few hundred KB, not 15 MB.
 */
class PhotoStore(private val context: Context) : PhotoFiles {

    private val dir: File get() = File(context.filesDir, "photos").apply { mkdirs() }

    /** Decoded thumbnails, so scrolling the grid does not decode each photo again. */
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /**
     * Where the camera writes its shot before it is imported. Shared through FileProvider. A
     * new file each time, so a second shot is not mistaken for the first; shots from earlier
     * days are cleared away.
     */
    fun cameraUri(): Uri {
        val folder = File(context.cacheDir, "camera").apply { mkdirs() }
        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        folder.listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.delete() }
        val shot = File(folder, "shot-${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.photos", shot)
    }

    /**
     * Copies [uri] in as a new upright JPEG, cut to [square] (fractions of the upright photo,
     * as [upright] shows it) and shrunk to [MAX_SIDE]. Without [square], the centre square.
     * Returns its file name, or null if unreadable.
     */
    suspend fun import(uri: Uri, square: RectF? = null): String? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return@runCatching null
            val degrees = resolver.openInputStream(uri)?.use { rotationOf(ExifInterface(it)) } ?: 0
            val sideways = degrees == 90 || degrees == 270
            val uprightWidth = if (sideways) bounds.outHeight else bounds.outWidth
            val uprightHeight = if (sideways) bounds.outWidth else bounds.outHeight
            val frame = square ?: centreSquare(uprightWidth, uprightHeight)
            // Decode just sharp enough for the framed square to come out MAX_SIDE wide, never
            // larger than MAX_DECODE on the long edge.
            val wanted = (frame.width() * uprightWidth).toInt().coerceAtLeast(1)
            val options = BitmapFactory.Options().apply {
                inSampleSize = maxOf(sampleFor(wanted, MAX_SIDE), sampleFor(maxOf(bounds.outWidth, bounds.outHeight), MAX_DECODE))
            }
            val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@runCatching null
            val upright = scaleAndRotate(raw, Int.MAX_VALUE, degrees)
            val cut = cropSquare(upright, frame)
            val name = "${UUID.randomUUID()}.jpg"
            File(dir, name).outputStream().use { cut.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            name
        }.getOrNull()
    }

    /** [uri] upright, about [side] px on its long edge: what the framing square is laid over. */
    suspend fun upright(uri: Uri, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return@runCatching null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleFor(maxOf(bounds.outWidth, bounds.outHeight), side)
            }
            val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@runCatching null
            val degrees = resolver.openInputStream(uri)?.use { rotationOf(ExifInterface(it)) } ?: 0
            scaleAndRotate(raw, side, degrees)
        }.getOrNull()
    }

    private fun centreSquare(width: Int, height: Int): RectF {
        val side = minOf(width, height).toFloat()
        val left = (width - side) / 2f / width
        val top = (height - side) / 2f / height
        return RectF(left, top, left + side / width, top + side / height)
    }

    /** The square [frame] marks on [source], at most [MAX_SIDE] wide. */
    private fun cropSquare(source: Bitmap, frame: RectF): Bitmap {
        val side = (frame.width() * source.width).toInt().coerceIn(1, minOf(source.width, source.height))
        val x = (frame.left * source.width).toInt().coerceIn(0, source.width - side)
        val y = (frame.top * source.height).toInt().coerceIn(0, source.height - side)
        val scale = minOf(1f, MAX_SIDE.toFloat() / side)
        val matrix = Matrix().apply { postScale(scale, scale) }
        return Bitmap.createBitmap(source, x, y, side, side, matrix, true)
    }

    /** A bitmap of [name] about [side] px on its long edge, or null if the file is gone. */
    suspend fun load(name: String, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$name@$side"
        cache.get(key) ?: run {
            val file = File(dir, name)
            if (!file.exists()) return@run null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleFor(maxOf(bounds.outWidth, bounds.outHeight), side)
            }
            BitmapFactory.decodeFile(file.path, options)?.also { cache.put(key, it) }
        }
    }

    override fun delete(name: String) {
        File(dir, name).delete()
        cache.snapshot().keys.filter { it.startsWith("$name@") }.forEach(cache::remove)
    }

    private fun sampleFor(longEdge: Int, target: Int): Int {
        var sample = 1
        while (longEdge / (sample * 2) >= target) sample *= 2
        return sample
    }

    private fun rotationOf(exif: ExifInterface): Int =
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }

    private fun scaleAndRotate(source: Bitmap, maxSide: Int, degrees: Int): Bitmap {
        val scale = minOf(1f, maxSide.toFloat() / maxOf(source.width, source.height))
        if (scale == 1f && degrees == 0) return source
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(degrees.toFloat())
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    companion object {
        const val MAX_SIDE = 1280

        /** The most a photo is decoded at on its long edge while it is being cut. */
        private const val MAX_DECODE = 4096
    }
}
