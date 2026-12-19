package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LinkHistoryDao {
    @Query("SELECT * FROM link_history ORDER BY createdAt DESC LIMIT 100")
    fun observeAll(): Flow<List<LinkHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: LinkHistoryEntity): Long

    @Query("DELETE FROM link_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM link_history")
    suspend fun clearAll()
}
