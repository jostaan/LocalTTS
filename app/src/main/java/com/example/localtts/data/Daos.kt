package com.example.localtts.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ModelProfileDao {
    @Query("SELECT * FROM model_profiles ORDER BY installedAt DESC")
    fun observeAll(): Flow<List<ModelProfile>>

    @Query("SELECT * FROM model_profiles ORDER BY installedAt DESC")
    suspend fun getAll(): List<ModelProfile>

    @Query("SELECT * FROM model_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ModelProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ModelProfile)

    @Query("DELETE FROM model_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ReadingHistoryDao {
    @Query("SELECT * FROM reading_history ORDER BY isPinned DESC, lastPlayedAt DESC LIMIT 100")
    fun observeAll(): Flow<List<ReadingHistoryItem>>

    @Query("SELECT * FROM reading_history WHERE text = :text LIMIT 1")
    suspend fun findExact(text: String): ReadingHistoryItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ReadingHistoryItem): Long

    @Query("UPDATE reading_history SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE reading_history SET lastPlayedAt = :timestamp, modelName = :modelName, speakerId = :speakerId, speed = :speed WHERE id = :id")
    suspend fun touchPlayed(id: Long, timestamp: Long, modelName: String, speakerId: Int, speed: Float)

    @Query("DELETE FROM reading_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reading_history WHERE isPinned = 0")
    suspend fun clearUnpinned()
}
