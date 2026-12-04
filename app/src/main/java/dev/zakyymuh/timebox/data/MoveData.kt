package dev.zakyymuh.timebox.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Move
import java.time.Instant
import java.time.LocalDate

/**
 * One line of a plant's move log (v18): a collection plant ([dexId]) or a watering plant
 * ([plantId]), never both, went to [location] on [movedOn]. Its first line is [registered],
 * where it started. Lines go with their plant. The plant's own location column is a copy
 * of its newest line, so lists and filters need no join.
 */
@Entity(
    tableName = "move",
    foreignKeys = [
        ForeignKey(entity = DexEntity::class, parentColumns = ["id"], childColumns = ["dexId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PlantEntity::class, parentColumns = ["id"], childColumns = ["plantId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("dexId"), Index("plantId")],
)
data class MoveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dexId: Long? = null,
    val plantId: Long? = null,
    val location: String,
    val movedOn: LocalDate,
    val note: String,
    val registered: Boolean,
    val createdAt: Instant,
) {
    fun toModel() = Move(id, Location.of(location) ?: Location.INDOOR, movedOn, note, registered)
}
