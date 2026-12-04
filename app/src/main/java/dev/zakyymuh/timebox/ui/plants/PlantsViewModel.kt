package dev.zakyymuh.timebox.ui.plants

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Moves
import dev.zakyymuh.timebox.core.plants.Plant
import dev.zakyymuh.timebox.core.plants.PlantsOverview
import dev.zakyymuh.timebox.data.PlantRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class PlantsViewModel(private val repo: PlantRepository) : ViewModel() {

    private val today = MutableStateFlow(repo.todayDate())

    private val _place = MutableStateFlow<Location?>(null)

    /** The page's filter: null is All, which it opens on. */
    val place: StateFlow<Location?> = _place

    /** Null until the database has answered, so the empty state does not flash. Only the filter's plants. */
    val overview: StateFlow<PlantsOverview?> =
        combine(repo.plantsFlow(), repo.wateringsFlow(), today, _place) { plants, waterings, date, place ->
            PlantsOverview.of(Moves.filter(plants, place) { it.location }, waterings, date)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The filter's plants by name, for picking several to move. */
    val plants: StateFlow<List<Plant>> =
        combine(repo.plantsFlow(), _place) { plants, place -> Moves.filter(plants, place) { it.location } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setPlace(place: Location?) {
        _place.value = place
    }

    private var moving = false

    /** Moves the picked plants; [onDone] gets how many actually moved. */
    fun move(ids: Collection<Long>, to: Location, on: LocalDate, note: String, onDone: (Int) -> Unit) {
        if (moving) return
        moving = true
        viewModelScope.launch {
            val moved = repo.move(ids, to, on, note)
            moving = false
            onDone(moved)
        }
    }

    val todayDate: StateFlow<LocalDate> = today

    private val _undo = MutableSharedFlow<PlantUndo>(extraBufferCapacity = 1)

    /** Each one-tap action, so the screen can offer Undo. */
    val undo: SharedFlow<PlantUndo> = _undo.asSharedFlow()

    fun water(plantId: Long) {
        viewModelScope.launch {
            val name = repo.plant(plantId)?.name ?: return@launch
            val wateringId = repo.water(plantId) ?: return@launch
            _undo.emit(PlantUndo.Watered(wateringId, name))
        }
    }

    /** "Soil still moist": due again in [days] days, and the schedule runs on from there. */
    fun snooze(plantId: Long, days: Int = 1) {
        viewModelScope.launch {
            val name = repo.plant(plantId)?.name ?: return@launch
            val previous = repo.snooze(plantId, days)
            _undo.emit(PlantUndo.Checked(plantId, name, previous))
        }
    }

    /** "Use N" from the interval tip. */
    fun useInterval(plantId: Long, days: Int) {
        viewModelScope.launch { repo.setInterval(plantId, days) }
    }

    fun undo(event: PlantUndo) {
        viewModelScope.launch {
            when (event) {
                is PlantUndo.Watered -> repo.removeWatering(event.wateringId)
                is PlantUndo.Checked -> repo.restoreSnooze(event.plantId, event.previous)
            }
        }
    }

    /** Re-reads today, for when the app comes back after midnight. */
    fun refresh() {
        today.value = repo.todayDate()
    }
}

/** What the plant page's Undo snackbar can put back. */
sealed interface PlantUndo {
    val name: String

    data class Watered(val wateringId: Long, override val name: String) : PlantUndo

    data class Checked(val plantId: Long, override val name: String, val previous: LocalDate?) : PlantUndo
}
