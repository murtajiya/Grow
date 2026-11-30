package com.example.domain.model

enum class NewsHeadlineSentiment(val label: String) {
    BULLISH("Bullish"),
    NEUTRAL("Neutral"),
    BEARISH("Bearish")
}

enum class OverallNewsSentiment(val label: String) {
    STRONG_BEARISH("Strong Bearish"),
    BEARISH("Bearish"),
    NEUTRAL("Neutral"),
    BULLISH("Bullish"),
    STRONG_BULLISH("Strong Bullish")
}

data class StockNewsHeadline(
    val id: String,
    val title: String,
    val publisher: String,
    val link: String,
    val publishedAtMillis: Long,
    val sentiment: NewsHeadlineSentiment,
    val sentimentScore: Double,
    val matchedSignals: List<String> = emptyList(),
    val sourceFeed: String = "Market News"
)

data class StockNewsSentimentSummary(
    val symbol: String,
    val companyName: String,
    val score0To100: Int,
    val verdict: OverallNewsSentiment,
    val bullishCount: Int,
    val neutralCount: Int,
    val bearishCount: Int,
    val headlines: List<StockNewsHeadline>,
    val analyzedAtMillis: Long
) {
    val totalHeadlines: Int get() = headlines.size
}

sealed interface NewsSentimentUiState {
    data object Idle : NewsSentimentUiState
    data object Loading : NewsSentimentUiState
    data class Success(val summary: StockNewsSentimentSummary) : NewsSentimentUiState
    data class Empty(val message: String) : NewsSentimentUiState
    data class Error(val message: String) : NewsSentimentUiState
}
