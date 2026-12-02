package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_profiles")
data class CachedProfileEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val age: Long,
    val bio: String,
    val cityLabel: String,
    val approxLat: Double,
    val approxLng: Double,
    val publicKeyB64: String,
    val photoDataUri: String,
    val interestsJoined: String,
    val verified: Boolean,
    val verificationScore: Double,
    val swipedDirection: String?,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_conversations")
data class CachedConversationEntity(
    @PrimaryKey val conversationId: String,
    val title: String,
    val type: String,
    val creatorId: String,
    val memberUidsJoined: String,
    val memberNamesEncoded: String,
    val wrappedKeysEncoded: String,
    val lastDecryptedPreview: String,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_messages")
data class CachedMessageEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val msgType: String,
    val plaintextBody: String,
    val mediaDataUri: String,
    val syncStatus: String, // "SYNCED" or "PENDING_SYNC"
    val createdAtMillis: Long
)

@Entity(tableName = "pending_outbox")
data class PendingOutboxEntity(
    @PrimaryKey(autoGenerate = true) val outboxId: Long = 0L,
    val ownerUserId: String,
    val actionType: String, // "SWIPE" or "MESSAGE"
    val targetId: String,
    val payloadPrimary: String,
    val payloadSecondary: String,
    val payloadExtra: String,
    val createdAtMillis: Long
)

@Dao
interface KindredDao {
    @Query("SELECT * FROM cached_profiles ORDER BY verified DESC, updatedAtMillis DESC")
    fun observeCachedProfiles(): Flow<List<CachedProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfiles(profiles: List<CachedProfileEntity>)

    @Query("UPDATE cached_profiles SET swipedDirection = :direction WHERE userId = :targetUserId")
    suspend fun markProfileSwiped(targetUserId: String, direction: String)

    @Query("SELECT * FROM cached_conversations ORDER BY updatedAtMillis DESC")
    fun observeConversations(): Flow<List<CachedConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(conversations: List<CachedConversationEntity>)

    @Query("SELECT * FROM cached_messages WHERE conversationId = :conversationId ORDER BY createdAtMillis ASC")
    fun observeMessages(conversationId: String): Flow<List<CachedMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<CachedMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOutbox(entry: PendingOutboxEntity): Long

    @Query("SELECT * FROM pending_outbox WHERE ownerUserId = :ownerUserId ORDER BY createdAtMillis ASC")
    suspend fun getOutboxForUser(ownerUserId: String): List<PendingOutboxEntity>

    @Query("SELECT COUNT(*) FROM pending_outbox WHERE ownerUserId = :ownerUserId")
    fun observePendingCount(ownerUserId: String): Flow<Int>

    @Query("DELETE FROM pending_outbox WHERE outboxId = :outboxId")
    suspend fun deleteOutbox(outboxId: Long)

    @Query("DELETE FROM cached_messages WHERE messageId = :messageId")
    suspend fun deleteCachedMessage(messageId: String)
}

@Database(
    entities = [
        CachedProfileEntity::class,
        CachedConversationEntity::class,
        CachedMessageEntity::class,
        PendingOutboxEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class KindredDatabase : RoomDatabase() {
    abstract fun kindredDao(): KindredDao

    companion object {
        @Volatile
        private var instance: KindredDatabase? = null

        fun getInstance(context: Context): KindredDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KindredDatabase::class.java,
                    "kindred_offline_cache.db"
                ).build().also { instance = it }
            }
        }
    }
}
