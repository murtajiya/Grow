package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "market_pulse_events",
    indices = [
        Index(value = ["ticker", "eventDateMillis"]),
        Index(value = ["eventDateMillis"])
    ]
)
data class MarketPulseEventEntity(
    @PrimaryKey val id: String,
    val symbol: String,
    val ticker: String,
    val type: String,
    val sentiment: String,
    val eventDateMillis: Long,
    val dateLabel: String,
    val title: String,
    val summary: String,
    val source: String,
    val attachmentUrl: String? = null,
    val isUpcoming: Boolean = false,
    val isRoutine: Boolean = false,
    val fetchedAtMillis: Long = 0L
)

@Dao
interface MarketPulseEventDao {
    @Query("SELECT * FROM market_pulse_events ORDER BY eventDateMillis DESC")
    fun observeAll(): Flow<List<MarketPulseEventEntity>>

    @Query("SELECT * FROM market_pulse_events WHERE ticker IN (:tickers) ORDER BY eventDateMillis DESC")
    suspend fun getByTickers(tickers: List<String>): List<MarketPulseEventEntity>

    @Query("SELECT MAX(fetchedAtMillis) FROM market_pulse_events WHERE ticker = :ticker")
    suspend fun getLatestFetchTimeForTicker(ticker: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(events: List<MarketPulseEventEntity>)

    @Query("DELETE FROM market_pulse_events WHERE ticker = :ticker")
    suspend fun deleteByTicker(ticker: String)

    @Query("DELETE FROM market_pulse_events WHERE eventDateMillis < :cutoffMillis AND fetchedAtMillis < :staleBeforeMillis")
    suspend fun pruneOld(cutoffMillis: Long, staleBeforeMillis: Long)
}

@Entity(
    tableName = "notified_news_articles",
    indices = [
        Index(value = ["notifiedAtMillis"])
    ]
)
data class NotifiedNewsArticleEntity(
    @PrimaryKey val dedupKey: String,
    val symbol: String,
    val articleUrl: String? = null,
    val notifiedAtMillis: Long = 0L
)

@Dao
interface NotifiedNewsArticleDao {
    @Query("SELECT EXISTS(SELECT 1 FROM notified_news_articles WHERE dedupKey = :dedupKey LIMIT 1)")
    suspend fun exists(dedupKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entry: NotifiedNewsArticleEntity): Long

    @Query("DELETE FROM notified_news_articles WHERE notifiedAtMillis < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long)
}

