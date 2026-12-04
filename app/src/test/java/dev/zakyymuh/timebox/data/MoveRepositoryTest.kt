package dev.zakyymuh.timebox.data

import androidx.room.Room
import dev.zakyymuh.timebox.core.collection.DexForm
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.plants.PlantColour
import dev.zakyymuh.timebox.core.plants.PlantForm
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where plants live and how they move: both kinds of plant, through their repositories. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MoveRepositoryTest {
    private val today = LocalDate.of(2026, 12, 5)
    private val clock = Clock.fixed(Instant.parse("2026-12-05T03:00:00Z"), ZoneId.of("Asia/Jakarta"))
    private lateinit var db: TimeboxDatabase
    private lateinit var dex: DexRepository
    private lateinit var plants: PlantRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), TimeboxDatabase::class.java)
            .allowMainThreadQueries().build()
        dex = DexRepository(db.dexDao(), clock) {}
        plants = PlantRepository(db.plantDao(), clock)
    }

    @After
    fun tearDown() = db.close()

    private fun waterForm(name: String) =
        PlantForm(name = name, colour = PlantColour.MOSS, repeats = true, everyDays = 7, onceDate = today, lastWatered = today)

    @Test
    fun `a new collection plant starts indoors, registered on the day it was got`() = runTest {
        val got = today.minusDays(30)
        val id = dex.add(DexForm("Kikko"), owned = true, photo = null, acquired = got)
        assertEquals(Location.INDOOR, dex.entry(id)!!.location)
        val log = dex.movesFlow(id).first().single()
        assertTrue(log.registered)
        assertEquals(got, log.movedOn)
    }

    @Test
    fun `a new plant can start at the farm`() = runTest {
        val id = dex.add(DexForm("Kikko"), owned = true, photo = null, location = Location.FARM)
        assertEquals(Location.FARM, dex.entry(id)!!.location)
    }

    @Test
    fun `a wish has no place and no log until it comes home indoors`() = runTest {
        val id = dex.add(DexForm("Godzilla"), owned = false, photo = null)
        assertNull(dex.entry(id)!!.location)
        assertEquals(emptyList<Any>(), dex.movesFlow(id).first())

        dex.gotIt(id)
        assertEquals(Location.INDOOR, dex.entry(id)!!.location)
        assertEquals(today, dex.movesFlow(id).first().single { it.registered }.movedOn)
    }

    @Test
    fun `a move is logged with its day and note and changes where the plant is`() = runTest {
        val id = dex.add(DexForm("Kikko"), owned = true, photo = null)
        assertEquals(1, dex.move(listOf(id), Location.FARM, today, "  rainy season "))
        assertEquals(Location.FARM, dex.entry(id)!!.location)
        val newest = dex.movesFlow(id).first().first()
        assertEquals(Location.FARM, newest.location)
        assertEquals("rainy season", newest.note)
    }

    @Test
    fun `a bulk move moves only the plants that are elsewhere, and never a wish`() = runTest {
        val a = dex.add(DexForm("A"), owned = true, photo = null)
        val b = dex.add(DexForm("B"), owned = true, photo = null, location = Location.FARM)
        val wish = dex.add(DexForm("W"), owned = false, photo = null)
        assertEquals(1, dex.move(listOf(a, b, wish), Location.FARM, today, ""))
        assertEquals(1, dex.movesFlow(b).first().size)
        assertNull(dex.entry(wish)!!.location)
    }

    @Test
    fun `a move is never dated before the registration`() = runTest {
        val id = dex.add(DexForm("Kikko"), owned = true, photo = null, acquired = today)
        dex.move(listOf(id), Location.FARM, today.minusDays(9), "")
        assertEquals(today, dex.movesFlow(id).first().first().movedOn)
    }

    @Test
    fun `deleting a move puts the plant back, and the registration stays`() = runTest {
        val id = dex.add(DexForm("Kikko"), owned = true, photo = null)
        dex.move(listOf(id), Location.FARM, today, "")
        val (moved, registered) = dex.movesFlow(id).first()
        dex.deleteMove(registered.id)
        dex.deleteMove(moved.id)
        assertEquals(Location.INDOOR, dex.entry(id)!!.location)
        assertEquals(listOf(registered.id), dex.movesFlow(id).first().map { it.id })
    }

    @Test
    fun `repotted children stand where their parent is`() = runTest {
        val parent = dex.add(DexForm("Kikko"), owned = true, photo = null, location = Location.FARM)
        val pups = dex.repot(parent, 2)
        pups.forEach {
            assertEquals(Location.FARM, dex.entry(it)!!.location)
            assertTrue(dex.movesFlow(it).first().single().registered)
        }
    }

    @Test
    fun `deleting a plant deletes its log`() = runTest {
        val id = dex.add(DexForm("Kikko"), owned = true, photo = null)
        dex.delete(id)
        assertEquals(emptyList<Any>(), db.dexDao().moves(id))
    }

    @Test
    fun `a watering plant starts where it is added, an edit never moves it, and it moves like the rest`() = runTest {
        val id = plants.save(0, waterForm("Rak 1"), Location.FARM)
        assertEquals(Location.FARM, plants.plant(id)!!.location)
        assertEquals(today, plants.movesFlow(id).first().single { it.registered }.movedOn)

        plants.save(id, waterForm("Rak 1 renamed"), Location.INDOOR)
        assertEquals(Location.FARM, plants.plant(id)!!.location)

        assertEquals(1, plants.move(listOf(id), Location.INDOOR, today, "home"))
        assertEquals(Location.INDOOR, plants.plant(id)!!.location)
        plants.deleteMove(plants.movesFlow(id).first().first().id)
        assertEquals(Location.FARM, plants.plant(id)!!.location)
    }
}
