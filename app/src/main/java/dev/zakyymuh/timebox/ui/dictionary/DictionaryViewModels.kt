package dev.zakyymuh.timebox.ui.dictionary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.dictionary.Dictionary
import dev.zakyymuh.timebox.core.dictionary.DictionaryRow
import dev.zakyymuh.timebox.data.DexRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Every species in the collection, A to Z. Null until loaded, so nothing flashes. */
class DictionaryViewModel(repo: DexRepository) : ViewModel() {
    val rows: StateFlow<List<DictionaryRow>?> = repo.entriesFlow()
        .map(Dictionary::rows)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** One species' page: its line, and its owned and wished plants. */
data class SpeciesState(val loaded: Boolean = false, val row: DictionaryRow? = null, val plants: List<DexEntry> = emptyList())

class SpeciesViewModel(repo: DexRepository, key: String) : ViewModel() {
    val state: StateFlow<SpeciesState> = repo.entriesFlow()
        .map { all ->
            val row = Dictionary.row(key, all)
            SpeciesState(loaded = true, row = row, plants = all.filter { row != null && it.id in row.plantIds })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SpeciesState())
}
