package dev.zakyymuh.timebox.core.collection

import org.junit.Assert.assertEquals
import org.junit.Test

class LineageTest {
    @Test fun `the count is kept between one and the most`() {
        assertEquals(1, Lineage.count(0))
        assertEquals(7, Lineage.count(7))
        assertEquals(Lineage.MAX_COUNT, Lineage.count(500))
    }

    @Test fun `a repotted plant reads from its one parent`() =
        assertEquals("Kikko", DexOrigin(1, null, "Kikko", null, null).label)

    @Test fun `a seedling reads from both parents`() =
        assertEquals("Kikko × Hakuun", DexOrigin(1, 2, "Kikko", "Hakuun", 5).label)
}
