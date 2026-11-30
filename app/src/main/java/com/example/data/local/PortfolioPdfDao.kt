package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PortfolioPdfDao {
    @Query("SELECT * FROM portfolio_pdfs ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<PortfolioPdfEntity>>

    @Query("SELECT * FROM portfolio_pdfs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PortfolioPdfEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PortfolioPdfEntity)

    @Query("DELETE FROM portfolio_pdfs WHERE id = :id")
    suspend fun deleteById(id: String)
}
