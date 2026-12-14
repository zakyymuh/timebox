package dev.zakyymuh.cut

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import dev.zakyymuh.timebox.core.cut.Clip

/** Reads what CUT needs to know about a picked video. */
object ClipProbe {

    /** A whole-length clip for [uri], or null when it isn't a readable video. */
    fun probe(context: Context, uri: Uri, id: Long): Clip? = runCatching {
        val retriever = MediaMetadataRetriever()
        var w = 0
        var h = 0
        val ms = try {
            retriever.setDataSource(context, uri)
            fun int(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0
            val rotation = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            w = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            h = int(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            // Sizes are as stored; a phone held upright stores landscape plus a 90° turn.
            if (rotation == 90 || rotation == 270) w = h.also { h = w }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            retriever.release()
        }
        if (ms == null || ms <= 0 || w <= 0 || h <= 0) return null
        Clip(id = id, uri = uri.toString(), sourceMs = ms, frameRate = frameRate(context, uri) ?: 30f, width = w, height = h)
    }.getOrNull()

    private fun frameRate(context: Context, uri: Uri): Float? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.takeIf { it.containsKey(MediaFormat.KEY_FRAME_RATE) }
                ?.let { format ->
                    // Some phones store it as an int, some as a float.
                    runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                        .getOrElse { format.getFloat(MediaFormat.KEY_FRAME_RATE) }
                }
        } catch (e: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    /** Filmstrip frames are this tall: just enough to tell shots apart. */
    const val STRIP_HEIGHT = 64

    /**
     * A small frame at [atMs] of an open [retriever]. Filmstrip frames ([height] at or under
     * [STRIP_HEIGHT]) are 16-bit colour, half the memory of a normal bitmap.
     */
    fun frame(retriever: MediaMetadataRetriever, atMs: Long, height: Int = STRIP_HEIGHT): Bitmap? = try {
        val us = atMs * 1000
        if (height <= STRIP_HEIGHT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.RGB_565 }
            retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, height * 2, height, params)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, height * 2, height)
        } else {
            retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {
                Bitmap.createScaledBitmap(it, (it.width * height / it.height.coerceAtLeast(1)).coerceAtLeast(1), height, false)
            }
        }
    } catch (e: Exception) {
        null
    }
}
