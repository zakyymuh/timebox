package dev.zakyymuh.timebox.ui.dashboard

import androidx.room.Room
import dev.zakyymuh.timebox.TestClock
import dev.zakyymuh.timebox.core.collection.DexForm
import dev.zakyymuh.timebox.core.collection.SaleForm
import dev.zakyymuh.timebox.core.collection.SaleKind
import dev.zakyymuh.timebox.core.plants.DayMark
import dev.zakyymuh.timebox.core.plants.PlantColour
import dev.zakyymuh.timebox.core.plants.PlantForm
import dev.zakyymuh.timebox.core.plants.FunFacts
import dev.zakyymuh.timebox.data.DexRepository
import dev.zakyymuh.timebox.data.PlantRepository
import dev.zakyymuh.timebox.data.SaleRepository
import dev.zakyymuh.timebox.data.TimeboxDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DashboardViewModelTest {

    // 18:00 Saturday 7 Nov in Jakarta; +7h is 01:00 Sunday 8 Nov.
    private val clock = TestClock(Instant.parse("2026-11-07T11:00:00Z"), ZoneId.of("Asia/Jakarta"))
    private val afterMidnight = Instant.parse("2026-11-07T18:00:00Z")

    private lateinit var db: TimeboxDatabase
    private lateinit var plants: PlantRepository
    private lateinit var dex: DexRepository
    private lateinit var sales: SaleRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), TimeboxDatabase::class.java)
            .allowMainThreadQueries().build()
        plants = PlantRepository(db.plantDao(), clock)
        dex = DexRepository(db.dexDao(), clock) {}
        sales = SaleRepository(db, clock)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun vm() = DashboardViewModel(plants, dex, sales, clock)

    private suspend fun DashboardViewModel.await(check: (DashboardState) -> Boolean) =
        withTimeout(5_000) { state.first(check) }

    private fun d(day: Int) = java.time.LocalDate.of(2026, 11, day)

    private suspend fun plant(name: String, everyDays: Int, lastWatered: java.time.LocalDate) =
        plants.save(0, PlantForm(
            name = name, colour = PlantColour.MOSS, repeats = true,
            everyDays = everyDays, onceDate = d(7), lastWatered = lastWatered,
        ))

    @Test
    fun `after midnight refresh shows the new day`() = runBlocking {
        val model = vm()
        model.await { it.date == d(7) }

        clock.now = afterMidnight
        model.refresh()

        model.await { it.date == d(8) }
        Unit
    }

    @Test
    fun `water today lists what is due and what was watered, next watering the soonest after`() = runBlocking {
        val aloe = plant("Aloe", everyDays = 3, lastWatered = d(4)) // due today, the 7th
        plant("Cactus", everyDays = 5, lastWatered = d(3)) // due the 8th
        plant("Basil", everyDays = 2, lastWatered = d(6)) // due the 8th
        val state = vm().await { it.waterToday?.due?.isNotEmpty() == true }
        assertEquals(listOf("Aloe"), state.waterToday!!.due.map { it.name })
        assertEquals(1, state.next!!.inDays)
        assertEquals(listOf("Basil", "Cactus"), state.next!!.plants.map { it.name }.sorted())

        plants.water(aloe)
        val after = vm().await { it.waterToday?.due?.isEmpty() == true }
        assertEquals(listOf("Aloe"), after.waterToday!!.watered.map { it.name })
        assertTrue(after.waterToday!!.allDone)
    }

    @Test
    fun `the fun fact is the same all day`() = runBlocking {
        val first = vm().await { it.fact != null }.fact
        val again = vm().await { it.fact != null }.fact
        assertEquals(first, again)
    }

    @Test
    fun `a plant got today and a sale are posts, a wish is not`() = runBlocking {
        val astro = dex.add(DexForm("Astro"), owned = true, photo = "a.jpg")
        dex.add(DexForm("Variegata"), owned = false, photo = "v.jpg")
        sales.record(astro, SaleForm(SaleKind.PUP, quantity = 3, price = 420_000, soldOn = d(7)))
        val state = vm().await { it.posts.size >= 2 }
        val kinds = state.posts.map { it.kind }.toSet()
        assertEquals(setOf(dev.zakyymuh.timebox.core.feed.PostKind.NEW, dev.zakyymuh.timebox.core.feed.PostKind.SOLD), kinds)
        assertEquals(listOf("Astro"), state.posts.first { it.kind == dev.zakyymuh.timebox.core.feed.PostKind.NEW }.items.map { it.name })
    }

    @Test
    fun `nothing at all gives no posts`() = runBlocking {
        val state = vm().await { it.date != null }
        assertTrue(state.posts.isEmpty())
        assertNull(state.next)
    }
}
