package com.redditfa.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TranslationDao {

    @Query("SELECT * FROM translations WHERE sourceTextHash = :hash LIMIT 1")
    suspend fun getByHash(hash: String): TranslationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TranslationEntity): Long

    @Query("DELETE FROM translations WHERE timestamp < :threshold")
    suspend fun deleteOld(threshold: Long): Int

    @Query("SELECT * FROM translations ORDER BY timestamp DESC")
    fun getAll(): Flow<List<TranslationEntity>>

    @Query("DELETE FROM translations")
    suspend fun clearAll()
}
