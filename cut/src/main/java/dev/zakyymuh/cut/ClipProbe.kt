package dev.zakyymuh.cut

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import dev.zakyymuh.timebox.core.cut.Clip

/** Reads what CUT needs to know about a picked video. */
object ClipProbe {

    /** A whole-length clip for [uri], or null when it isn't a readable video. */
    fun probe(context: Context, uri: Uri, id: Long): Clip? = runCatching {
        val retriever = MediaMetadataRetriever()
        val ms = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            retriever.release()
        }
        if (ms == null || ms <= 0) return null
        Clip(id = id, uri = uri.toString(), sourceMs = ms, frameRate = frameRate(context, uri) ?: 30f)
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
}
