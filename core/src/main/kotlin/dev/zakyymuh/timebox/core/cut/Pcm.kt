package dev.zakyymuh.timebox.core.cut

/** Turns decoded audio into what the speech model wants: 16 kHz mono floats in -1..1. */
object Pcm {
    const val SPEECH_RATE = 16_000

    /** Averages interleaved 16-bit samples with [channels] channels into one mono channel. */
    fun toMono(samples: ShortArray, channels: Int): FloatArray {
        require(channels >= 1)
        val frames = samples.size / channels
        return FloatArray(frames) { f ->
            var sum = 0f
            for (c in 0 until channels) sum += samples[f * channels + c]
            sum / channels / 32768f
        }
    }

    /** Linear resampling from [fromRate] to [toRate]. Good enough for speech. */
    fun resample(mono: FloatArray, fromRate: Int, toRate: Int = SPEECH_RATE): FloatArray {
        if (fromRate == toRate || mono.isEmpty()) return mono
        val outSize = (mono.size.toLong() * toRate / fromRate).toInt()
        val step = fromRate.toDouble() / toRate
        return FloatArray(outSize) { i ->
            val pos = i * step
            val a = pos.toInt().coerceAtMost(mono.lastIndex)
            val b = (a + 1).coerceAtMost(mono.lastIndex)
            val t = (pos - a).toFloat()
            mono[a] + (mono[b] - mono[a]) * t
        }
    }
}
