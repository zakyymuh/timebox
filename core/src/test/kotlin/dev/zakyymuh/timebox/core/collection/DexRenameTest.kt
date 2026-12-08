package dev.zakyymuh.timebox.core.collection

import org.junit.Assert.assertEquals
import org.junit.Test

class DexRenameTest {
    @Test fun `a plant with a species takes it as its title and drops the old name`() =
        assertEquals(
            DexRename.Renamed("Astrophytum asterias", "Astrophytum asterias", "from Bandung"),
            DexRename.of("Asteria Var purple", "Astrophytum asterias", "from Bandung"),
        )

    @Test fun `an old name that was just the species adds nothing to the notes`() =
        assertEquals(
            DexRename.Renamed("Frailea castanea", "Frailea castanea", ""),
            DexRename.of("frailea  castanea", "Frailea castanea", ""),
        )

    @Test fun `with no species a name the dictionary knows becomes its spelling`() =
        assertEquals(
            DexRename.Renamed("Astrophytum asterias", "Astrophytum asterias", ""),
            DexRename.of("Kabuto", "", ""),
        )

    @Test fun `with no species anything else is split as typed, first word the genus`() =
        assertEquals(
            DexRename.Renamed("Haworthia big one", "Haworthia big one", ""),
            DexRename.of("haworthia Big one", "", ""),
        )

    @Test fun `a one-word nickname becomes the genus`() =
        assertEquals(DexRename.Renamed("Kikko", "Kikko", ""), DexRename.of("Kikko", " ", ""))

    @Test fun `the was-called lines come out of the notes, the rest stays`() {
        assertEquals("from Bandung", DexRename.withoutWasCalled("Was called: Asteria Var purple\nfrom Bandung"))
        assertEquals("", DexRename.withoutWasCalled("Was called: Kabuto"))
        assertEquals("it was called Bob", DexRename.withoutWasCalled("it was called Bob"))
    }
}
