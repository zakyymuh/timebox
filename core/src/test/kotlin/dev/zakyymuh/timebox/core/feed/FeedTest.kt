package dev.zakyymuh.timebox.core.feed

import dev.zakyymuh.timebox.core.collection.Dex
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.collection.Sale
import dev.zakyymuh.timebox.core.collection.SaleKind
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Move
import dev.zakyymuh.timebox.core.plants.Plant
import dev.zakyymuh.timebox.core.plants.PlantColour
import dev.zakyymuh.timebox.core.plants.Recurrence
import dev.zakyymuh.timebox.core.plants.Watering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FeedTest {
    private val today = LocalDate.of(2026, 12, 5)

    private fun plant(
        id: Long,
        acquired: LocalDate? = today.minusDays(60),
        owned: Boolean = true,
        diedOn: LocalDate? = null,
        forSaleSince: LocalDate? = null,
    ) = DexEntry(
        id = id, number = id.toInt(), name = "P$id", species = "Astrophytum asterias", owned = owned, photo = null,
        acquired = acquired, note = "", forSale = forSaleSince != null, askingPrice = forSaleSince?.let { 150_000L },
        forSaleSince = forSaleSince, location = if (owned) Location.INDOOR else null, diedOn = diedOn,
        diedNote = if (diedOn != null) "root rot" else "",
    )

    private fun move(dexId: Long, id: Long, to: Location, on: LocalDate, registered: Boolean = false, note: String = "") =
        PlantMove(dexId, Move(id, to, on, note, registered))

    @Test fun `a died plant leaves the collection but stays, greyed at the bottom`() {
        val gone = plant(1, diedOn = today.minusDays(2))
        val alive = plant(2)
        assertFalse(gone.inCollection)
        assertTrue(gone.died)
        assertTrue(gone.readOnly)
        assertEquals(listOf(alive), Dex.grid(listOf(gone, alive)))
        val older = plant(3, diedOn = today.minusDays(9))
        assertEquals(listOf(gone, older), Dex.gone(listOf(older, alive, gone)))
    }

    @Test fun `plants got on the same day share one post, older ones are left out`() {
        val posts = Feed.activity(
            listOf(plant(1, acquired = today), plant(2, acquired = today), plant(3, acquired = today.minusDays(20)), plant(4, owned = false, acquired = null)),
            emptyList(), emptyList(), today,
        )
        assertEquals(1, posts.size)
        assertEquals(PostKind.NEW, posts.single().kind)
        assertEquals(listOf("P1", "P2"), posts.single().items.map { it.name })
    }

    @Test fun `listings, sales, moves and deaths are posts too, newest first`() {
        val listed = plant(1, forSaleSince = today.minusDays(1))
        val moved = plant(2)
        val died = plant(3, diedOn = today)
        val sale = Sale(1, dexId = null, plantName = "Gone one", kind = SaleKind.WHOLE, quantity = 1, price = 200_000, soldOn = today.minusDays(3), note = "")
        val moves = listOf(
            move(2, 1, Location.INDOOR, today.minusDays(60), registered = true),
            move(2, 2, Location.FARM, today.minusDays(2), note = "more sun"),
        )
        val posts = Feed.activity(listOf(listed, moved, died), listOf(sale), moves, today)
        assertEquals(listOf(PostKind.DIED, PostKind.FOR_SALE, PostKind.MOVED, PostKind.SOLD), posts.map { it.kind })
        assertEquals("root rot", posts[0].items.single().line)
        assertEquals("🏠 Indoor → 🪴 Farm · more sun", posts[2].items.single().line)
        assertNull(posts[3].items.single().entry)
        assertEquals("Gone one", posts[3].items.single().name)
    }

    @Test fun `the registration itself is not a move`() {
        val moves = listOf(move(1, 1, Location.INDOOR, today, registered = true))
        assertTrue(Feed.activity(listOf(plant(1)), emptyList(), moves, today).isEmpty())
    }

    @Test fun `ages read short`() {
        assertEquals("Today", Feed.age(today, today))
        assertEquals("Yesterday", Feed.age(today.minusDays(1), today))
        assertEquals("3d", Feed.age(today.minusDays(3), today))
        assertEquals("1w", Feed.age(today.minusDays(9), today))
    }

    private fun schedule(id: Long, name: String, every: Int, lastWatered: LocalDate) =
        Plant(id = id, name = name, colour = PlantColour.entries.first(), recurrence = Recurrence.EveryDays(every), anchor = lastWatered)

    @Test fun `what is due today and what comes next`() {
        val due = schedule(1, "Indoor pots", 3, today.minusDays(3))
        val soon = schedule(2, "Farm cacti", 7, today.minusDays(5))
        val alsoSoon = schedule(3, "Seedlings", 2, today)
        val watered = listOf(Watering(1, 3, today))

        val now = WateringPosts.today(listOf(due, soon, alsoSoon), watered, today)
        assertEquals(listOf("Indoor pots"), now.due.map { it.name })
        assertEquals(listOf("Seedlings"), now.watered.map { it.name })
        assertFalse(now.allDone)

        val next = WateringPosts.next(listOf(due, soon, alsoSoon), watered, today)!!
        assertEquals(2, next.inDays)
        assertEquals(listOf("Farm cacti", "Seedlings").sorted(), next.plants.map { it.name }.sorted())
        assertEquals("In 2 days, Mon 7 Dec", WateringPosts.whenLine(next))
    }
}
