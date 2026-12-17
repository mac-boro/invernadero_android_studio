package com.example.invernadero.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "readings",
    indices = [Index("uid")],
)
data class ReadingRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val uid: String,
    val airTemp: Double?,
    val airHum: Double?,
    val soilTemp: Double?,
    val soilHum: Double?,
    val fanState: Boolean,
    val irrigationState: Boolean,
    val tempThreshold: Double,
    val humThreshold: Double,
    val lastSeen: Long?,
    val integrity: String,
    val savedAt: Long,
) {
    fun hasSameReading(other: ReadingRecord): Boolean =
        (airTemp == other.airTemp) &&
            (airHum == other.airHum) &&
            (soilTemp == other.soilTemp) &&
            (soilHum == other.soilHum) &&
            (fanState == other.fanState) &&
            (irrigationState == other.irrigationState) &&
            (lastSeen == other.lastSeen)

    fun toGreenhouseData(): GreenhouseData =
        GreenhouseData(
            air = Reading(temp = airTemp, hum = airHum),
            soil = Reading(temp = soilTemp, hum = soilHum),
            fan = Actuator(state = fanState),
            irrigation = Actuator(state = irrigationState),
            config = Config(tempThreshold = tempThreshold, humThreshold = humThreshold),
            lastSeen = lastSeen,
        )

    companion object {
        fun fromValidated(
            uid: String,
            state: ValidatedGreenhouseState,
            savedAt: Long = System.currentTimeMillis(),
        ): ReadingRecord {
            val (d) = state
            return ReadingRecord(
                uid = uid,
                airTemp = d.air.temp,
                airHum = d.air.hum,
                soilTemp = d.soil.temp,
                soilHum = d.soil.hum,
                fanState = d.fan.state,
                irrigationState = d.irrigation.state,
                tempThreshold = d.config.tempThreshold,
                humThreshold = d.config.humThreshold,
                lastSeen = d.lastSeen,
                integrity = state.integrity.name,
                savedAt = savedAt,
            )
        }
    }
}

@Entity(
    tableName = "pending_commands",
    indices = [Index("uid")],
)
data class PendingCommand(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val uid: String,
    val tempThreshold: Double,
    val humThreshold: Double,
    val checksum: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface ReadingBufferDao {
    @Query("SELECT * FROM readings WHERE uid = :uid ORDER BY id DESC LIMIT 1")
    suspend fun getLatest(uid: String): ReadingRecord?

    @Query("SELECT * FROM readings WHERE uid = :uid ORDER BY id DESC LIMIT :limit")
    fun observeRecent(uid: String, limit: Int): Flow<List<ReadingRecord>>

    @Query("SELECT COUNT(*) FROM readings WHERE uid = :uid")
    fun observeCount(uid: String): Flow<Int>

    @Insert
    suspend fun insert(record: ReadingRecord): Long

    @Query(
        """
        DELETE FROM readings
        WHERE uid = :uid AND id NOT IN (
            SELECT id FROM readings WHERE uid = :uid ORDER BY id DESC LIMIT :capacity
        )
        """,
    )
    suspend fun trimToCapacity(uid: String, capacity: Int)

    @Transaction
    suspend fun appendCircular(record: ReadingRecord, capacity: Int = Limits.LOCAL_BUFFER_CAPACITY) {
        val latest = getLatest(record.uid)
        if (latest != null && latest.hasSameReading(record)) return
        insert(record)
        trimToCapacity(record.uid, capacity)
    }
}

@Dao
interface PendingCommandDao {
    @Query("SELECT COUNT(*) FROM pending_commands WHERE uid = :uid")
    fun observeCount(uid: String): Flow<Int>

    @Query("SELECT * FROM pending_commands WHERE uid = :uid ORDER BY id ASC")
    suspend fun getAll(uid: String): List<PendingCommand>

    @Insert
    suspend fun insert(command: PendingCommand): Long

    @Query("DELETE FROM pending_commands WHERE uid = :uid")
    suspend fun clearForUser(uid: String)

    @Query("DELETE FROM pending_commands WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Transaction
    suspend fun replacePendingThresholds(command: PendingCommand) {
        clearForUser(command.uid)
        insert(command)
    }
}

@Database(
    entities = [ReadingRecord::class, PendingCommand::class],
    version = 2,
    exportSchema = false,
)
abstract class LocalBufferDatabase : RoomDatabase() {
    abstract fun readingBufferDao(): ReadingBufferDao
    abstract fun pendingCommandDao(): PendingCommandDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_commands` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uid` TEXT NOT NULL,
                        `tempThreshold` REAL NOT NULL,
                        `humThreshold` REAL NOT NULL,
                        `checksum` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_commands_uid` ON `pending_commands` (`uid`)",
                )
            }
        }

        @Volatile
        private var instance: LocalBufferDatabase? = null

        fun getInstance(context: Context): LocalBufferDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalBufferDatabase::class.java,
                    "invernadero_local_buffer.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
