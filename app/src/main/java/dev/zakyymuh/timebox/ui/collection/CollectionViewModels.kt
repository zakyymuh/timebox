package dev.zakyymuh.timebox.ui.collection

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.collection.DexForm
import dev.zakyymuh.timebox.core.collection.DexOrigin
import dev.zakyymuh.timebox.core.collection.DexShot
import dev.zakyymuh.timebox.core.collection.Dex
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Move
import dev.zakyymuh.timebox.data.DexRepository
import dev.zakyymuh.timebox.data.PhotoStore
import dev.zakyymuh.timebox.data.SaleRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The collection page's grid (a plant up for sale sits under Sales instead) and the wishlist. */
data class CollectionLists(val grid: List<DexEntry>, val wishlist: List<DexEntry>)

/** The two tabs. Null until loaded, so the empty message never flashes. */
class CollectionViewModel(private val repo: DexRepository) : ViewModel() {
    val lists: StateFlow<CollectionLists?> = repo.entriesFlow()
        .map { all -> CollectionLists(grid = Dex.grid(all), wishlist = all.filterNot { it.owned }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun todayDate(): LocalDate = repo.todayDate()

    private var busy = false

    /** Moves the picked plants; [onDone] gets how many actually moved. */
    fun move(ids: Collection<Long>, to: Location, on: LocalDate, note: String, onDone: (Int) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val moved = repo.move(ids, to, on, note)
            busy = false
            onDone(moved)
        }
    }
}

/** [entry] is null before loading ([loaded] false) and after a delete ([loaded] true). */
data class DexDetailState(val loaded: Boolean = false, val entry: DexEntry? = null)

/** One plant's page. After a delete the entry is gone, which sends the screen back. */
class DexDetailViewModel(
    private val repo: DexRepository,
    private val photos: PhotoStore,
    private val id: Long,
    private val sales: SaleRepository,
) : ViewModel() {
    val state: StateFlow<DexDetailState> = repo.entriesFlow()
        .map { list -> DexDetailState(loaded = true, entry = list.firstOrNull { it.id == id }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DexDetailState())

    /** The photo diary, newest first. Null until loaded. */
    val shots: StateFlow<List<DexShot>?> = repo.photosFlow(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Where this plant came from; null for one simply got. */
    val origin: StateFlow<DexOrigin?> = repo.originFlow(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Plants repotted out of this one or grown from its crosses. */
    val children: StateFlow<List<DexEntry>> = repo.childrenFlow(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Its move log, newest first. */
    val moves: StateFlow<List<Move>> = repo.movesFlow(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun todayDate(): LocalDate = repo.todayDate()

    fun move(to: Location, on: LocalDate, note: String) {
        viewModelScope.launch { repo.move(listOf(id), to, on, note) }
    }

    fun deleteMove(moveId: Long) {
        viewModelScope.launch { repo.deleteMove(moveId) }
    }

    private var busy = false

    fun gotIt() {
        viewModelScope.launch { repo.gotIt(id) }
    }

    /** Repots into [count] new plants; [onDone] gets how many were added. */
    fun repot(count: Int, removeParent: Boolean, onDone: (Int) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val added = repo.repot(id, count, removeParent).size
            busy = false
            onDone(added)
        }
    }

    /** Puts it up for sale at [asking] (or changes the price), or with false takes it back into the collection. */
    fun setForSale(forSale: Boolean, asking: Long?) {
        viewModelScope.launch { sales.setForSale(id, forSale, asking) }
    }

    /**
     * Sold today, at [negotiated] or else the asking price. [onDone] gets whether the sale was
     * kept (false with no price at all, or a plant already sold).
     */
    fun sold(negotiated: Long?, onDone: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val kept = sales.sold(id, negotiated) != null
            busy = false
            onDone(kept)
        }
    }

    fun setNote(photoId: Long, note: String) {
        viewModelScope.launch { repo.setPhotoNote(photoId, note) }
    }

    fun setCover(photoId: Long) {
        viewModelScope.launch { repo.setCover(photoId) }
    }

    fun deletePhoto(photoId: Long) {
        viewModelScope.launch { repo.deletePhoto(photoId) }
    }

    /**
     * Imports the picked photos, in order, into the diary, each with [note]. [onResult] gets
     * how many could not be read (0 when all went in).
     */
    fun addPhotos(uris: List<Uri>, note: String, onResult: (failed: Int) -> Unit) {
        viewModelScope.launch {
            val names = uris.mapNotNull { photos.import(it) }
            repo.addPhotos(id, names, note)
            onResult(uris.size - names.size)
        }
    }
}

/** Adding to the collection or wishlist ([id] 0), or editing an entry. */
class DexEditViewModel(
    private val repo: DexRepository,
    private val photos: PhotoStore,
    private val id: Long,
    ownedIfNew: Boolean,
) : ViewModel() {
    val isNew = id == 0L

    private val _form = MutableStateFlow(DexForm())
    val form: StateFlow<DexForm> = _form.asStateFlow()

    private val _owned = MutableStateFlow(ownedIfNew)
    val owned: StateFlow<Boolean> = _owned.asStateFlow()

    private val _photo = MutableStateFlow<String?>(null)
    val photo: StateFlow<String?> = _photo.asStateFlow()

    private val _acquired = MutableStateFlow(repo.todayDate())
    val acquired: StateFlow<LocalDate> = _acquired.asStateFlow()

    private val _loaded = MutableStateFlow(isNew)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** A new plant's place, Indoor unless changed. An existing one shows where it is: moving is on its page. */
    private val _location = MutableStateFlow<Location?>(Location.INDOOR)
    val location: StateFlow<Location?> = _location.asStateFlow()

    /** True once a new entry is saved, so its photo is not cleaned up as an orphan. */
    private var saved = false
    private var busy = false

    init {
        if (!isNew) {
            viewModelScope.launch {
                repo.entry(id)?.let { e ->
                    _form.value = DexForm(e.name, e.species, e.note, e.priceLow, e.priceHigh)
                    _owned.value = e.owned
                    _photo.value = e.photo
                    e.acquired?.let { _acquired.value = it }
                    _location.value = e.location
                }
                _loaded.value = true
            }
        }
    }

    fun update(form: DexForm) {
        _form.value = form
    }

    fun setAcquired(date: LocalDate) {
        _acquired.value = date
    }

    fun setLocation(location: Location) {
        if (isNew) _location.value = location
    }

    /** A new entry holds its photo until Save; an existing one adds it to the diary straight away. */
    fun changePhoto(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val name = photos.import(uri)
            if (name != null) {
                if (isNew) {
                    _photo.value?.let(photos::delete)
                } else {
                    repo.addPhoto(id, name, "")
                }
                _photo.value = name
            }
            onResult(name != null)
        }
    }

    fun save(onDone: () -> Unit) {
        if (busy || !_form.value.isValid) return
        busy = true
        viewModelScope.launch {
            if (isNew) {
                repo.add(_form.value, _owned.value, _photo.value, _acquired.value, _location.value ?: Location.INDOOR)
                saved = true
            } else {
                repo.update(id, _form.value, _acquired.value)
            }
            onDone()
        }
    }

    fun delete(onDone: () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            repo.delete(id)
            onDone()
        }
    }

    override fun onCleared() {
        // A photo taken for a new entry that was never saved belongs to nothing.
        if (isNew && !saved) _photo.value?.let(photos::delete)
    }
}
