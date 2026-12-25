package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Entity(
    tableName = "tier_freshness",
    primaryKeys = ["symbol", "tier"]
)
data class TierFreshnessEntity(
    val symbol: String,
    val tier: String,
    val fetchedAtMillis: Long
)

@Dao
interface TierFreshnessDao {
    @Query("SELECT * FROM tier_freshness")
    suspend fun getAll(): List<TierFreshnessEntity>

    @Query("SELECT fetchedAtMillis FROM tier_freshness WHERE symbol = :symbol AND tier = :tier LIMIT 1")
    suspend fun getFetchedAt(symbol: String, tier: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TierFreshnessEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<TierFreshnessEntity>)

    @Query("DELETE FROM tier_freshness WHERE symbol = :symbol")
    suspend fun clearSymbol(symbol: String)
}
