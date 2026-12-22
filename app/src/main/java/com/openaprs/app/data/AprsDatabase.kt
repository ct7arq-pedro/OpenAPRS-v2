package com.openaprs.app.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "stations")
data class StationEntity(
    @PrimaryKey val callsign: String,
    val latitude: Double,
    val longitude: Double,
    val comment: String,
    val lastHeard: Long = System.currentTimeMillis(),
    val viaInternet: Boolean = false,
    val tacticalName: String? = null
)

enum class DeliveryState { PENDING, SENT, ACKED, FAILED }

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val recipient: String,
    val text: String,
    val msgId: String?,
    val isOutgoing: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val deliveryState: DeliveryState = DeliveryState.PENDING,
    val retries: Int = 0,
    val ackedAt: Long? = null
)

@Dao
interface StationDao {
    @Query("SELECT * FROM stations ORDER BY lastHeard DESC")
    fun getAll(): Flow<List<StationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(station: StationEntity)

    @Query("DELETE FROM stations WHERE lastHeard < :cutoff")
    suspend fun purgeOlderThan(cutoff: Long)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT 300")
    fun getAll(): Flow<List<MessageEntity>>

    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Query("UPDATE messages SET deliveryState = :state, ackedAt = :ackedAt WHERE msgId = :msgId AND isOutgoing = 1")
    suspend fun updateState(msgId: String, state: DeliveryState, ackedAt: Long? = null)

    @Query("UPDATE messages SET retries = retries + 1 WHERE msgId = :msgId AND isOutgoing = 1")
    suspend fun incrementRetries(msgId: String)

    @Query("SELECT * FROM messages WHERE isOutgoing = 1 AND deliveryState = 'PENDING'")
    suspend fun getPendingOutgoing(): List<MessageEntity>
}

@Database(
    entities = [StationEntity::class, MessageEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stationDao(): StationDao
    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null
        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "openaprs.db"
                ).fallbackToDestructiveMigration()
                    .build().also { INSTANCE = it }
            }
    }
}
