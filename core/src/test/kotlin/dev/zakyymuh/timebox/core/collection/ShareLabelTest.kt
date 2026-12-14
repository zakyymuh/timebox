package dev.zakyymuh.timebox.core.collection

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class ShareLabelTest {
    @Test fun `a binomial is the italic title`() =
        assertEquals(ShareLabel("Astrophytum asterias", true, null, null), ShareLabel.of("Astrophytum asterias", "Astrophytum asterias", ""))

    @Test fun `a cultivar goes on its own line`() =
        assertEquals(
            ShareLabel("Astrophytum asterias", true, "'Super Kabuto'", "Snowy flecks."),
            ShareLabel.of("x", "Astrophytum asterias 'Super Kabuto'", "Snowy flecks. Grown from seed."),
        )

    @Test fun `no species uses the name, upright`() =
        assertEquals(ShareLabel("Moonrise cross", false, null, null), ShareLabel.of("Moonrise cross", " ", ""))

    @Test fun `the curator line is the first sentence of the first line`() {
        assertEquals("Grown from seed in 2024!", ShareLabel.curatorLine("\nGrown from seed in 2024! Slow.\nRepotted"))
        assertEquals("Version 2.5 of my cross", ShareLabel.curatorLine("Version 2.5 of my cross\nmore"))
        assertNull(ShareLabel.curatorLine("  "))
    }

    @Test fun `a long note is cut at a word`() {
        val line = ShareLabel.curatorLine("word ".repeat(40))!!
        assertTrue(line.endsWith("word…"))
        assertTrue(line.length <= ShareLabel.MAX_CURATOR + 1)
    }
}
