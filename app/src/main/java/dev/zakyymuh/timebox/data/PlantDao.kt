package dev.zakyymuh.timebox.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.zakyymuh.timebox.core.location.Moves
import kotlinx.coroutines.flow.Flow

@Dao
interface PlantDao {

    @Query("SELECT * FROM plant ORDER BY name")
    fun plantsFlow(): Flow<List<PlantEntity>>

    @Query("SELECT * FROM plant ORDER BY name")
    suspend fun plants(): List<PlantEntity>

    @Query("SELECT * FROM plant WHERE id = :id")
    suspend fun plant(id: Long): PlantEntity?

    @Query("SELECT * FROM watering")
    fun wateringsFlow(): Flow<List<WateringEntity>>

    @Query("SELECT * FROM watering")
    suspend fun waterings(): List<WateringEntity>

    /** Returns the new row id on insert, -1 on update. */
    @Upsert
    suspend fun upsertPlant(plant: PlantEntity): Long

    @Query("DELETE FROM plant WHERE id = :id")
    suspend fun deletePlant(id: Long)

    @Insert
    suspend fun insertWatering(watering: WateringEntity): Long

    @Query("SELECT id FROM watering WHERE plantId = :plantId AND date = :date LIMIT 1")
    suspend fun wateringOn(plantId: Long, date: java.time.LocalDate): Long?

    @Query("UPDATE plant SET snoozedUntil = :until WHERE id = :id")
    suspend fun setSnooze(id: Long, until: java.time.LocalDate?)

    @Query("UPDATE plant SET everyDays = :days WHERE id = :id AND everyDays IS NOT NULL")
    suspend fun setEveryDays(id: Long, days: Int)

    /** Waterings of any plant logged after [after]; drives the soil-sample reminder. */
    @Query("SELECT COUNT(*) FROM watering WHERE wateredAt > :after")
    fun wateringsAfterFlow(after: java.time.Instant): Flow<Int>

    @Query("SELECT COUNT(*) FROM watering WHERE wateredAt > :after")
    suspend fun wateringsAfter(after: java.time.Instant): Int

    @Query("DELETE FROM watering WHERE id = :id")
    suspend fun deleteWatering(id: Long)

    @Insert
    suspend fun insertMove(move: MoveEntity): Long

    /** [id]'s move log, in no particular order: :core sorts it. */
    @Query("SELECT * FROM move WHERE plantId = :id")
    fun movesFlow(id: Long): Flow<List<MoveEntity>>

    @Query("SELECT * FROM move WHERE plantId = :id")
    suspend fun moves(id: Long): List<MoveEntity>

    @Query("SELECT * FROM move WHERE id = :moveId AND plantId IS NOT NULL")
    suspend fun move(moveId: Long): MoveEntity?

    @Query("DELETE FROM move WHERE id = :moveId")
    suspend fun deleteMove(moveId: Long)

    @Query("UPDATE plant SET location = :location WHERE id = :id")
    suspend fun setLocation(id: Long, location: String)

    /** One move: its log line and the plant's location, together. */
    @Transaction
    suspend fun moveTo(move: MoveEntity) {
        insertMove(move)
        setLocation(move.plantId ?: return, move.location)
    }

    /**
     * Takes back move [moveId]: the plant is wherever the newest line left says. The
     * registered line never goes.
     */
    @Transaction
    suspend fun unmove(moveId: Long) {
        val gone = move(moveId)?.takeUnless { it.registered } ?: return
        val plantId = gone.plantId ?: return
        deleteMove(moveId)
        setLocation(plantId, Moves.current(moves(plantId).map(MoveEntity::toModel))?.name ?: gone.location)
    }
}
