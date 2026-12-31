package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.repository.AnalystRatingCode
import com.example.data.repository.AnalystRatingSnapshot

@Entity(tableName = "analyst_rating_cache")
data class AnalystRatingEntity(
    @PrimaryKey val symbol: String,
    val ratingCode: String,
    val recommendationMean: Double? = null,
    val targetMeanPrice: Double? = null,
    val strongBuyCount: Int = 0,
    val buyCount: Int = 0,
    val holdCount: Int = 0,
    val sellCount: Int = 0,
    val strongSellCount: Int = 0,
    val totalAnalysts: Int = 0,
    val sourceName: String = "Consensus Feed",
    val updatedAtMillis: Long = 0L,
    val lastAttemptedAtMillis: Long = 0L
) {
    fun toSnapshot(): AnalystRatingSnapshot {
        val code = runCatching { AnalystRatingCode.valueOf(ratingCode) }
            .getOrDefault(AnalystRatingCode.HOLD)
        return AnalystRatingSnapshot(
            symbol = symbol,
            ratingCode = code,
            recommendationMean = recommendationMean,
            targetMeanPrice = targetMeanPrice,
            strongBuyCount = strongBuyCount,
            buyCount = buyCount,
            holdCount = holdCount,
            sellCount = sellCount,
            strongSellCount = strongSellCount,
            totalAnalysts = totalAnalysts,
            sourceName = sourceName,
            updatedAtMillis = updatedAtMillis,
            lastAttemptedAtMillis = lastAttemptedAtMillis,
            isEstimated = false
        )
    }

    companion object {
        fun fromSnapshot(snap: AnalystRatingSnapshot): AnalystRatingEntity = AnalystRatingEntity(
            symbol = snap.symbol.trim().uppercase(),
            ratingCode = snap.ratingCode.name,
            recommendationMean = snap.recommendationMean,
            targetMeanPrice = snap.targetMeanPrice,
            strongBuyCount = snap.strongBuyCount,
            buyCount = snap.buyCount,
            holdCount = snap.holdCount,
            sellCount = snap.sellCount,
            strongSellCount = snap.strongSellCount,
            totalAnalysts = snap.totalAnalysts,
            sourceName = snap.sourceName,
            updatedAtMillis = snap.updatedAtMillis,
            lastAttemptedAtMillis = snap.lastAttemptedAtMillis
        )
    }
}
