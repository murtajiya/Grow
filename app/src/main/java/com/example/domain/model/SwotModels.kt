package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class CorporateAnnouncement(
    val title: String,
    val category: String = "",
    val dateText: String = "",
    val exchange: String = "NSE",
    val attachmentUrl: String = "",
    val publishedAtSec: Long = 0L
)

@Serializable
data class SwotFinding(
    val title: String,
    val detail: String,
    val metricTag: String? = null
)

@Serializable
data class StockSwotAnalysis(
    val canonicalKey: String,
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val exchange: String,
    val overallStance: String,
    val executiveSummary: String,
    val strengths: List<SwotFinding>,
    val weaknesses: List<SwotFinding>,
    val opportunities: List<SwotFinding>,
    val threats: List<SwotFinding>,
    val sourceReferences: List<String>,
    val dataLimitationsNote: String? = null,
    val dataFingerprint: String,
    val analyzedAtMillis: Long
)

sealed interface SwotUiState {
    data object Idle : SwotUiState
    data class Loading(
        val cachedAnalysis: StockSwotAnalysis? = null,
        val statusMessage: String = "Gathering verified financials & generating SWOT..."
    ) : SwotUiState

    data class Success(
        val analysis: StockSwotAnalysis,
        val isFromCache: Boolean = false
    ) : SwotUiState

    data class Error(
        val message: String,
        val cachedAnalysis: StockSwotAnalysis? = null
    ) : SwotUiState
}
