package dev.zakyymuh.timebox.core.cut

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmTest {
    @Test fun `stereo is averaged into mono floats`() {
        val stereo = shortArrayOf(16384, 0, -32768, -32768)
        assertArrayEquals(floatArrayOf(0.25f, -1f), Pcm.toMono(stereo, 2), 1e-6f)
    }

    @Test fun `48k becomes 16k with a third of the samples`() {
        val mono = FloatArray(48_000) { it / 48_000f }
        val out = Pcm.resample(mono, 48_000)
        assertEquals(16_000, out.size)
        assertEquals(0.5f, out[8_000], 1e-3f)
    }

    @Test fun `same rate is left alone`() {
        val mono = floatArrayOf(0.1f, 0.2f)
        assertArrayEquals(mono, Pcm.resample(mono, 16_000), 0f)
    }
}
