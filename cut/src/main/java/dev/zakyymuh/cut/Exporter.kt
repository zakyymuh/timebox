package dev.zakyymuh.cut

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dev.zakyymuh.timebox.core.cut.Caption
import dev.zakyymuh.timebox.core.cut.CaptionStyle
import dev.zakyymuh.timebox.core.cut.Captions
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.ExportSpec
import dev.zakyymuh.timebox.core.cut.Frame
import dev.zakyymuh.timebox.core.cut.TextBox
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where an export is up to. */
sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val percent: Int) : ExportState
    data class Done(val uri: Uri) : ExportState
    data class Failed(val message: String) : ExportState
}

/** Turns the clip list into one 1080×1920 H.264 file, then saves it to Movies/CUT. */
@OptIn(UnstableApi::class)
class Exporter(private val context: Context) {
    private var transformer: Transformer? = null
    private val progress = ProgressHolder()
    private val output = File(context.cacheDir, "cut-export.mp4")

    /** Starts the export. Must be called on the main thread; [onState] is called there too. */
    fun start(
        clips: List<Clip>,
        texts: List<TextBox>,
        captions: List<Caption>,
        style: CaptionStyle,
        onState: (ExportState) -> Unit,
    ) {
        cancel()
        output.delete()
        val fps = ExportSpec.frameRate(clips)
        val items = clips.map { clip ->
            EditedMediaItem.Builder(clip.mediaItem()).setEffects(clipEffects(clip, fps, ExportSpec.WIDTH, ExportSpec.HEIGHT)).build()
        }
        // Forced audio track: a silent clip next to one with sound would otherwise fail.
        val sequence = EditedMediaItemSequence.Builder(items).experimentalSetForceAudioTrack(true).build()
        // Text boxes go on the joined video, so their times are times on the whole timeline.
        val overlays = texts.mapNotNull { box -> TextRender.bitmap(context, box)?.let { TimedText(box, it) } } +
            listOfNotNull(if (captions.isNotEmpty()) CaptionOverlay(context, captions, style) else null)
        val composition = Composition.Builder(sequence)
            .apply { if (overlays.isNotEmpty()) setEffects(Effects(emptyList(), listOf(OverlayEffect(overlays)))) }
            // Phones film HDR by default; uploaded as-is it looks washed out on Instagram.
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        val encoder = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder().setBitrate(ExportSpec.VIDEO_BITRATE).build(),
            )
            .setEnableFallback(true)
            .build()

        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoder)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    onState(
                        runCatching { ExportState.Done(saveToGallery()) }
                            .getOrElse { ExportState.Failed("Couldn't save to the gallery: ${it.message}") },
                    )
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    onState(ExportState.Failed(exportException.message ?: exportException.errorCodeName))
                }
            })
            .build()
        transformer = t
        onState(ExportState.Running(0))
        t.start(composition, output.absolutePath)
    }

    /** 0..100 while running, or null when there is nothing to report. Main thread only. */
    fun percent(): Int? {
        val t = transformer ?: return null
        return if (t.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) progress.progress else null
    }

    val isRunning: Boolean get() = transformer != null

    fun cancel() {
        transformer?.cancel()
        transformer = null
    }

    private fun saveToGallery(): Uri {
        val name = "CUT_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CUT")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "CUT")
                dir.mkdirs()
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, File(dir, name).absolutePath)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("the gallery refused the file")
        resolver.openOutputStream(uri).use { out ->
            requireNotNull(out) { "no output stream" }
            output.inputStream().use { it.copyTo(out) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        }
        output.delete()
        return uri
    }

    companion object {
        fun share(context: Context, uri: Uri) {
            val send = Intent(Intent.ACTION_SEND)
                .setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Share video"))
        }
    }
}

/** A text box's bitmap, shown only between its start and end, centred where it was placed. */
@OptIn(UnstableApi::class)
private class TimedText(private val box: TextBox, private val bitmap: Bitmap) : BitmapOverlay() {
    private val shown = settings(1f)
    private val hidden = settings(0f)

    private fun settings(alpha: Float) = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(box.x * 2f - 1f, 1f - box.y * 2f)
        .setAlphaScale(alpha)
        .build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (box.showsAt(presentationTimeUs / 1000)) shown else hidden
}

/**
 * The caption line at each moment, with its spoken word lit. The bitmap changes word by word;
 * Media3 uploads it again whenever a different bitmap comes back.
 */
@OptIn(UnstableApi::class)
private class CaptionOverlay(
    private val context: Context,
    private val captions: List<Caption>,
    private val style: CaptionStyle,
) : BitmapOverlay() {
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private val shown = settings(1f)
    private val hidden = settings(0f)

    private fun settings(alpha: Float) = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(0f, 1f - style.y * 2f)
        .setAlphaScale(alpha)
        .build()

    private fun lineAt(us: Long): Bitmap? {
        val ms = us / 1000
        val c = Captions.at(captions, ms) ?: return null
        return CaptionRender.bitmap(context, c, c.spokenAt(ms), style)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = lineAt(presentationTimeUs) ?: blank

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (Captions.at(captions, presentationTimeUs / 1000)?.words?.isNotEmpty() == true) shown else hidden
}

/**
 * One clip's effects, shared by the export and the new preview: turned and cut to its 9:16
 * window, scaled to [width]×[height], and its volume. [fps] drops frames for the export; the
 * preview passes null.
 */
@OptIn(UnstableApi::class)
internal fun clipEffects(clip: Clip, fps: Int?, width: Int, height: Int): Effects {
    val window = Frame.window(clip.width, clip.height, clip.framing)
    val video = buildList<Effect> {
        if (fps != null && clip.frameRate > fps + 1) add(FrameDropEffect.createDefaultFrameDropEffect(fps.toFloat()))
        // Rotate first (the frame grows to the rotated video's bounding box), then cut out
        // the 9:16 window, then scale it to the output size.
        if (window.degrees % 360f != 0f) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(window.degrees).build())
        val (left, right, bottom, top) = Frame.cropNdc(window).toList()
        add(Crop(left, right, bottom, top))
        add(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
    }
    val gain = if (clip.muted) 0f else clip.volume
    val audio = if (gain == 1f) emptyList() else listOf(GainProcessor(DefaultGainProvider.Builder(gain).build()))
    return Effects(audio, video)
}

/** The part of the source this clip plays. Shared by the preview and the export. */
fun Clip.mediaItem(): MediaItem =
    MediaItem.Builder()
        .setUri(uri)
        .setMediaId(id.toString())
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build(),
        )
        .build()
