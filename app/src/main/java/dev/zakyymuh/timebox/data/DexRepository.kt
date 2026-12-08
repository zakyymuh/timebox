package dev.zakyymuh.timebox.data

import dev.zakyymuh.timebox.core.feed.PlantMove

import dev.zakyymuh.timebox.core.collection.Cross
import dev.zakyymuh.timebox.core.collection.Dex
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.collection.DexForm
import dev.zakyymuh.timebox.core.collection.DexOrigin
import dev.zakyymuh.timebox.core.collection.DexPhotos
import dev.zakyymuh.timebox.core.collection.DexShot
import dev.zakyymuh.timebox.core.collection.Lineage
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Move
import dev.zakyymuh.timebox.core.location.Moves
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/** Removes a stored photo by file name. The real one is [PhotoStore]. */
fun interface PhotoFiles {
    fun delete(name: String)
}

/** The only door to the collection and wishlist. */
class DexRepository(
    private val dao: DexDao,
    private val clock: Clock,
    private val photos: PhotoFiles,
) {
    /** Number handout is read-then-insert; one at a time so two adds never share a number. */
    private val numbering = Mutex()

    fun todayDate(): LocalDate = LocalDate.now(clock)

    fun entriesFlow(): Flow<List<DexEntry>> = dao.entriesFlow().map { it.map(DexEntity::toModel) }

    suspend fun entry(id: Long): DexEntry? = dao.entry(id)?.toModel()

    /** A plant's photo diary, newest first. */
    fun photosFlow(id: Long): Flow<List<DexShot>> = dao.photosFlow(id).map { it.map(DexPhotoEntity::toModel) }

    /**
     * Adds to the collection ([owned]) or the wishlist; a [photo] starts its diary. A
     * collected plant starts at [location], registered there on the day it was got. A wish
     * has no place. Returns the new id.
     */
    suspend fun add(
        form: DexForm,
        owned: Boolean,
        photo: String?,
        acquired: LocalDate? = null,
        location: Location = Location.INDOOR,
    ): Long {
        require(form.isValid) { "invalid dex form" }
        val got = if (owned) acquired ?: todayDate() else null
        val id = numbering.withLock {
            val entry = DexEntity(
                number = Dex.nextNumber(dao.numbers()),
                name = form.title,
                species = form.species.trim(),
                owned = owned,
                photo = photo,
                acquired = got,
                note = form.note.trim(),
                createdAt = clock.instant(),
                priceLow = form.priceLow,
                priceHigh = form.priceHigh,
                location = if (owned) location.name else null,
            )
            if (got != null) dao.insertRegistered(entry, registered(location, got)) else dao.insert(entry)
        }
        if (photo != null) insertPhoto(id, photo, "")
        return id
    }

    /** Changes the words, and for a collected plant the date it was got. Number and photo stay. */
    suspend fun update(id: Long, form: DexForm, acquired: LocalDate? = null) {
        require(form.isValid) { "invalid dex form" }
        val existing = dao.entry(id) ?: return
        dao.update(
            existing.copy(
                name = form.title,
                species = form.species.trim(),
                note = form.note.trim(),
                acquired = if (existing.owned) acquired ?: existing.acquired else null,
                priceLow = form.priceLow,
                priceHigh = form.priceHigh,
            ),
        )
    }

    /** Stars [id] for the ★ filter, or with false takes the star off. */
    suspend fun setStarred(id: Long, on: Boolean) = dao.setStarred(id, on)

    /** Adds a photo to [id]'s diary and makes it the cover. Older photos stay. */
    suspend fun addPhoto(id: Long, photo: String, note: String) {
        val existing = dao.entry(id) ?: return photos.delete(photo)
        insertPhoto(id, photo, note)
        if (!existing.coverPinned) dao.update(existing.copy(photo = photo))
    }

    /** Makes photo [photoId] its plant's default picture; it stays the cover until another is chosen. */
    suspend fun setCover(photoId: Long) {
        val shot = dao.photo(photoId) ?: return
        val entry = dao.entry(shot.dexId) ?: return
        dao.update(entry.copy(photo = shot.file, coverPinned = true))
    }

    /** Changes the note on one photo; the photo and its place stay. */
    suspend fun setPhotoNote(photoId: Long, note: String) = dao.setPhotoNote(photoId, DexPhotos.note(note))

    /**
     * Removes one photo from its plant's diary, and its file from the phone unless something
     * still uses it. When it was the cover, the newest photo left takes over, or none.
     */
    suspend fun deletePhoto(photoId: Long) {
        val shot = dao.photo(photoId) ?: return
        dao.deletePhoto(photoId)
        val left = dao.photos(shot.dexId)
        val entry = dao.entry(shot.dexId)
        if (entry != null && entry.photo == shot.file) dao.update(entry.copy(photo = left.firstOrNull()?.file, coverPinned = false))
        if (left.none { it.file == shot.file }) photos.delete(shot.file)
    }

    /** Adds [files] in the order picked, each with [note]; the last one becomes the cover. */
    suspend fun addPhotos(id: Long, files: List<String>, note: String) {
        val existing = dao.entry(id) ?: return files.forEach(photos::delete)
        if (files.isEmpty()) return
        files.forEach { insertPhoto(id, it, note) }
        if (!existing.coverPinned) dao.update(existing.copy(photo = files.last()))
    }

    private suspend fun insertPhoto(id: Long, photo: String, note: String) {
        dao.insertPhoto(
            DexPhotoEntity(dexId = id, file = photo, note = DexPhotos.note(note), takenOn = todayDate(), createdAt = clock.instant()),
        )
    }

    /** [id]'s move log, newest first. */
    fun movesFlow(id: Long): Flow<List<Move>> = dao.movesFlow(id).map { log -> Moves.newestFirst(log.map(MoveEntity::toModel)) }

    /**
     * Moves the collection plants [ids] to [to] on [on], each with [note]. Plants already
     * there, wishes and sold plants stay put. A move is never dated before the plant was
     * registered. Returns how many moved.
     */
    suspend fun move(ids: Collection<Long>, to: Location, on: LocalDate, note: String): Int {
        val where = ids.distinct().associateWith { id -> dao.entry(id)?.toModel()?.takeIf { it.inCollection }?.location }
        val moving = Moves.moving(where, to)
        moving.forEach { id ->
            val registeredOn = dao.moves(id).firstOrNull { it.registered }?.movedOn
            dao.moveTo(
                MoveEntity(
                    dexId = id,
                    location = to.name,
                    movedOn = Moves.date(on, registeredOn),
                    note = Moves.note(note),
                    registered = false,
                    createdAt = clock.instant(),
                ),
            )
        }
        return moving.size
    }

    /** Takes back one move; the plant goes back to where it was before. A registration stays. */
    suspend fun deleteMove(moveId: Long) = dao.unmove(moveId)

    /** Every collection plant's moves, for the home feed. */
    fun plantMovesFlow(): Flow<List<PlantMove>> =
        dao.allMovesFlow().map { log -> log.mapNotNull { m -> m.dexId?.let { PlantMove(it, m.toModel()) } } }

    /**
     * Plant [id] died [on] (never after today), with an optional [note]. It leaves the
     * collection and the sales shelf, but keeps its page, photos and history. Only a plant
     * still in the collection can die.
     */
    suspend fun markDied(id: Long, on: LocalDate, note: String) {
        val row = dao.entry(id) ?: return
        if (!row.toModel().inCollection) return
        dao.update(
            row.copy(
                diedOn = minOf(on, todayDate()),
                diedNote = note.trim().take(Dex.MAX_DIED_NOTE),
                forSale = false,
                forSaleSince = null,
            ),
        )
    }

    /** Takes back a death marked by mistake: the plant is back in the collection. */
    suspend fun undoDied(id: Long) = dao.setDied(id, null, "")

    private fun registered(location: Location, on: LocalDate) = MoveEntity(
        location = location.name,
        movedOn = on,
        note = "",
        registered = true,
        createdAt = clock.instant(),
    )

    /** Where [id] came from; null for a plant that was simply got. */
    fun originFlow(id: Long): Flow<DexOrigin?> = dao.originFlow(id).map { it?.toModel() }

    /** Plants repotted out of [id] or grown from a cross it was a parent in. */
    fun childrenFlow(id: Long): Flow<List<DexEntry>> = dao.childrenFlow(id).map { it.map(DexEntity::toModel) }

    /** Plants grown from cross [crossId]. */
    fun seedlingsFlow(crossId: Long): Flow<List<DexEntry>> = dao.seedlingsFlow(crossId).map { it.map(DexEntity::toModel) }

    /**
     * Repots [parentId] into [count] new collection plants of its kind, titled like it,
     * each remembering it as their mother. The parent stays unless [removeParent] (an
     * emptied bulk pot). Returns the new ids; none if the parent is gone or only wished.
     */
    suspend fun repot(parentId: Long, count: Int, removeParent: Boolean = false): List<Long> {
        val parent = dao.entry(parentId)?.takeIf { it.owned } ?: return emptyList()
        val origin = DexOriginEntity(dexId = 0, motherId = parent.id, fatherId = null, motherName = parent.name, fatherName = null, crossId = null)
        // The new pots stand where the old one did.
        val at = Location.of(parent.location) ?: Location.INDOOR
        val ids = addChildren(parent.name, parent.species, count, origin, at)
        if (removeParent) delete(parent.id)
        return ids
    }

    /** Adds [count] seedlings of [cross] to the collection, titled after it, each remembering both parents. */
    suspend fun sow(cross: Cross, count: Int): List<Long> {
        val origin = DexOriginEntity(
            dexId = 0,
            motherId = cross.motherId?.takeIf { dao.entry(it) != null },
            fatherId = cross.fatherId?.takeIf { dao.entry(it) != null },
            motherName = cross.motherName,
            fatherName = cross.fatherName,
            crossId = cross.id,
        )
        return addChildren(cross.name, "", count, origin, Location.INDOOR)
    }

    /** Same-titled plants are told apart by their photos; each still has its own id. */
    private suspend fun addChildren(title: String, species: String, count: Int, origin: DexOriginEntity, at: Location): List<Long> =
        numbering.withLock {
            val first = Dex.nextNumber(dao.numbers())
            val children = (0 until Lineage.count(count)).map { i ->
                DexEntity(
                    number = first + i,
                    name = title.trim(),
                    species = species,
                    owned = true,
                    photo = null,
                    acquired = todayDate(),
                    note = "",
                    createdAt = clock.instant(),
                    location = at.name,
                )
            }
            dao.insertChildren(children, origin, registered(at, todayDate()))
        }

    /** A wished plant comes home: into the collection, same number, dated today, registered Indoor. */
    suspend fun gotIt(id: Long) {
        val existing = dao.entry(id) ?: return
        if (existing.owned) return
        val today = todayDate()
        val got = Dex.gotIt(existing.toModel(), today)
        dao.updateRegistered(
            existing.copy(owned = true, acquired = got.acquired, location = Location.INDOOR.name),
            registered(Location.INDOOR, today),
        )
    }

    suspend fun delete(id: Long) {
        val existing = dao.entry(id) ?: return
        val files = dao.photos(id).map { it.file } + listOfNotNull(existing.photo)
        dao.delete(id)
        files.distinct().forEach(photos::delete)
    }
}
