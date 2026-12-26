package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface QualityFundamentalStockDao {
    @Query("SELECT * FROM quality_fundamental_stocks ORDER BY fsScore DESC, symbol ASC")
    fun observeAll(): Flow<List<QualityFundamentalStock>>

    @Query("SELECT * FROM quality_fundamental_stocks WHERE status = 'ACTIVE' ORDER BY fsScore DESC, symbol ASC")
    fun observeActive(): Flow<List<QualityFundamentalStock>>

    @Query("SELECT symbol FROM quality_fundamental_stocks WHERE status = 'ACTIVE'")
    fun observeActiveSymbols(): Flow<List<String>>

    @Query("SELECT * FROM quality_fundamental_stocks")
    suspend fun getAll(): List<QualityFundamentalStock>

    @Query("SELECT * FROM quality_fundamental_stocks WHERE status = 'ACTIVE'")
    suspend fun getActive(): List<QualityFundamentalStock>

    @Query("SELECT * FROM quality_fundamental_stocks WHERE symbol IN (:symbols)")
    suspend fun getBySymbols(symbols: List<String>): List<QualityFundamentalStock>

    @Query("SELECT symbol FROM quality_fundamental_stocks WHERE status = 'ACTIVE'")
    suspend fun getActiveSymbols(): List<String>

    @Query("SELECT COUNT(*) FROM quality_fundamental_stocks WHERE status = 'ACTIVE'")
    suspend fun countActive(): Int

    @Query("SELECT COUNT(*) FROM quality_fundamental_stocks WHERE status = 'REMOVED'")
    suspend fun countRemoved(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<QualityFundamentalStock>)

    @Query("DELETE FROM quality_fundamental_stocks")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAllAtomic(entries: List<QualityFundamentalStock>) {
        clearAll()
        entries.chunked(250).forEach { batch ->
            upsertAll(batch)
        }
    }
}
