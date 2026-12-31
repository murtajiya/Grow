package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Per-symbol entry/exit alert configuration restricted exclusively to stocks in the user's
 * Portfolio. Persisted locally in Room with zero extra market-data network calls.
 */
@Entity(tableName = "portfolio_alert_rules")
data class PortfolioAlertRuleEntity(
    @PrimaryKey val symbol: String,
    val isEnabled: Boolean = true,
    val tsFlipEnabled: Boolean = true,
    val vwapCrossEnabled: Boolean = true,
    val superTrendFlipEnabled: Boolean = true,
    val macdCrossEnabled: Boolean = true,
    val supportResistanceEnabled: Boolean = true,
    val volumeSurgeEnabled: Boolean = true,
    val volumeSurgeThreshold: Int = 70,
    val momentumGainerEnabled: Boolean = true,
    val momentumThreshold: Int = 70,
    val inNewsEnabled: Boolean = true,
    val goodNewsEnabled: Boolean = true,
    val badNewsEnabled: Boolean = true,
    val cooldownMinutes: Int = 30,
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val activeTriggerCount: Int
        get() = listOf(
            tsFlipEnabled,
            vwapCrossEnabled,
            superTrendFlipEnabled,
            macdCrossEnabled,
            supportResistanceEnabled,
            volumeSurgeEnabled,
            momentumGainerEnabled,
            inNewsEnabled,
            goodNewsEnabled,
            badNewsEnabled
        ).count { it }
}

@Dao
interface PortfolioAlertRuleDao {
    @Query("SELECT * FROM portfolio_alert_rules")
    fun observeAll(): Flow<List<PortfolioAlertRuleEntity>>

    @Query("SELECT * FROM portfolio_alert_rules")
    suspend fun getAllOnce(): List<PortfolioAlertRuleEntity>

    @Query("SELECT * FROM portfolio_alert_rules WHERE symbol = :symbol LIMIT 1")
    suspend fun getBySymbol(symbol: String): PortfolioAlertRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: PortfolioAlertRuleEntity)

    @Query("DELETE FROM portfolio_alert_rules WHERE symbol = :symbol")
    suspend fun deleteBySymbol(symbol: String)
}
