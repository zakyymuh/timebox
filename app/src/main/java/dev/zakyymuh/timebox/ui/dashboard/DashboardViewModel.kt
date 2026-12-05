package dev.zakyymuh.timebox.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zakyymuh.timebox.core.feed.ActivityPost
import dev.zakyymuh.timebox.core.feed.Feed
import dev.zakyymuh.timebox.core.feed.NextWatering
import dev.zakyymuh.timebox.core.feed.WaterToday
import dev.zakyymuh.timebox.core.feed.WateringPosts
import dev.zakyymuh.timebox.core.plants.FunFact
import dev.zakyymuh.timebox.core.plants.FunFacts
import dev.zakyymuh.timebox.data.DexRepository
import dev.zakyymuh.timebox.data.PlantRepository
import dev.zakyymuh.timebox.data.SaleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate

/** The home feed. [date] is null until the database has answered, so nothing flashes. */
data class DashboardState(
    val date: LocalDate? = null,
    /** What to water today, or what was watered. */
    val waterToday: WaterToday? = null,
    /** The soonest watering after today; null when nothing is scheduled. */
    val next: NextWatering? = null,
    /** One fact a day, about a species you keep when there is one. */
    val fact: FunFact? = null,
    /** The last two weeks in the collection, newest first. */
    val posts: List<ActivityPost> = emptyList(),
)

class DashboardViewModel(
    private val plants: PlantRepository,
    private val dex: DexRepository,
    private val sales: SaleRepository,
    private val clock: Clock,
) : ViewModel() {

    private val todayDate = MutableStateFlow(LocalDate.now(clock))

    private val watering = combine(plants.plantsFlow(), plants.wateringsFlow(), todayDate) { plantList, waterings, date ->
        Triple(date, WateringPosts.today(plantList, waterings, date), WateringPosts.next(plantList, waterings, date))
    }

    val state: StateFlow<DashboardState> = combine(
        watering,
        dex.entriesFlow(),
        sales.salesFlow(),
        dex.plantMovesFlow(),
    ) { (date, today, next), entries, sold, moves ->
        val kept = entries.filter { it.owned }.flatMap { listOf(it.species, it.name) }.filter { it.isNotBlank() }
        DashboardState(
            date = date,
            waterToday = today,
            next = next,
            fact = FunFacts.forDay(date, kept),
            posts = Feed.activity(entries, sold, moves, date),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    /** Re-reads today, for when the app comes back after midnight. */
    fun refresh() {
        todayDate.value = LocalDate.now(clock)
    }
}
