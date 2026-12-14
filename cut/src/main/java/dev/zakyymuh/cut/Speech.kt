package dev.zakyymuh.cut

import ai.moonshine.voice.AssetDownloader
import ai.moonshine.voice.JNI
import ai.moonshine.voice.ModelCache
import ai.moonshine.voice.ModelSpec
import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriberOption
import ai.moonshine.voice.Transcript
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import dev.zakyymuh.timebox.core.cut.Pcm
import dev.zakyymuh.timebox.core.cut.RawWord
import java.io.File
import java.nio.ByteOrder

/** Decodes a clip's sound into what the speech model wants. Blocking: call off the main thread. */
object AudioPcm {

    /** [startMs]..[endMs] of [uri]'s audio as 16 kHz mono floats. */
    fun speech(context: Context, uri: Uri, startMs: Long, endMs: Long): FloatArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: run {
            extractor.release()
            error("This clip has no sound")
        }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0)
        codec.start()

        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var isFloat = false
        val chunks = ArrayList<ShortArray>()
        val startUs = startMs * 1000
        val endUs = endMs * 1000
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buffer = codec.getInputBuffer(i)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0 || extractor.sampleTime > endUs) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val out = codec.outputFormat
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    isFloat = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0 && info.presentationTimeUs in startUs..endUs) {
                        val buffer = codec.getOutputBuffer(o)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        chunks += if (isFloat) {
                            val floats = buffer.asFloatBuffer()
                            ShortArray(floats.remaining()) { (floats.get().coerceIn(-1f, 1f) * 32767).toInt().toShort() }
                        } else {
                            val shorts = buffer.asShortBuffer()
                            ShortArray(shorts.remaining()).also { shorts.get(it) }
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec.stop()
            codec.release()
            extractor.release()
        }

        val all = ShortArray(chunks.sumOf { it.size })
        var at = 0
        for (c in chunks) {
            c.copyInto(all, at)
            at += c.size
        }
        return Pcm.resample(Pcm.toMono(all, channels), rate)
    }
}

/** English speech to text on the phone, with Moonshine Small. */
object SpeechEngine {
    private const val ARCH = JNI.MOONSHINE_MODEL_ARCH_SMALL_STREAMING

    // The last `true` also fetches the files word timing needs.
    private val spec: ModelSpec = ModelSpec.stt("en", ARCH, false, true)

    private fun dir(context: Context): File = ModelCache.directoryFor(context, spec, null)

    fun isDownloaded(context: Context): Boolean = AssetDownloader().isModelPresent(dir(context), spec)

    /** Downloads whatever is missing (about 164 MB the first time). Blocking. */
    fun download(context: Context, onProgress: (String) -> Unit): File {
        val dir = dir(context)
        AssetDownloader().ensureModelPresent(dir, spec) { path, index, total, done, size ->
            val mb = done / 1_000_000
            val of = if (size > 0) " of ${size / 1_000_000} MB" else " MB"
            onProgress("Downloading the speech model once · file $index of $total · $mb$of")
        }
        return dir
    }

    /** Loads the model for a run of clips. Blocking; close it when done. */
    fun open(dir: File): Transcriber =
        Transcriber(listOf(TranscriberOption("word_timestamps", "true"))).also {
            try {
                it.loadFromFiles(dir.absolutePath + "/", ARCH)
            } catch (e: Throwable) {
                it.close()
                throw e
            }
        }

    /** The timed words of 16 kHz mono [pcm], in seconds from its start. Blocking, and slow. */
    fun words(transcriber: Transcriber, pcm: FloatArray): List<RawWord> {
        val transcript: Transcript = transcriber.transcribeWithoutStreaming(pcm, Pcm.SPEECH_RATE)
        return transcript.lines.orEmpty().flatMap { line ->
            val words = line.words.orEmpty()
            // Word times should count from the start of the sound; if they look like they
            // count from the start of their line instead, move them there.
            val shift = if (line.startTime > 0.5f && (words.firstOrNull()?.start ?: 0f) < line.startTime - 0.25f) line.startTime else 0f
            words.map { RawWord(it.word ?: "", it.start + shift, it.end + shift) }
        }
    }
}
