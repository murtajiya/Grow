package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

enum class SearchHistoryEntryType {
    QUERY,
    STOCK,
    SCREENER
}

@Entity(tableName = "recent_search_queries")
data class RecentSearchEntity(
    @PrimaryKey val normalizedKey: String,
    val queryText: String,
    val entryType: String,
    val targetId: String? = null,
    val subtitle: String? = null,
    val timestampMillis: Long = System.currentTimeMillis()
) {
    fun resolvedType(): SearchHistoryEntryType =
        SearchHistoryEntryType.entries.firstOrNull { it.name == entryType } ?: SearchHistoryEntryType.QUERY
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM recent_search_queries ORDER BY timestampMillis DESC LIMIT 10")
    fun observeRecentSearches(): Flow<List<RecentSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearch(entity: RecentSearchEntity)

    @Query(
        """
        DELETE FROM recent_search_queries
        WHERE normalizedKey NOT IN (
            SELECT normalizedKey FROM recent_search_queries
            ORDER BY timestampMillis DESC
            LIMIT 10
        )
        """
    )
    suspend fun trimToLastTen()

    @Query("DELETE FROM recent_search_queries WHERE normalizedKey = :normalizedKey")
    suspend fun deleteByKey(normalizedKey: String)

    @Query("DELETE FROM recent_search_queries")
    suspend fun clearAll()

    @Transaction
    suspend fun recordAndTrim(entity: RecentSearchEntity) {
        upsertSearch(entity)
        trimToLastTen()
    }
}
