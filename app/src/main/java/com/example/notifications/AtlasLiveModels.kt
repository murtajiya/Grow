package com.example.notifications

import kotlinx.serialization.Serializable

/**
 * Persisted real-time scan snapshot extracted directly from an embedded Chartink Atlas
 * dashboard widget table (never fabricated or populated with dummy stocks).
 */
@Serializable
data class AtlasWidgetSnapshot(
    val widgetName: String,
    val tickers: List<String> = emptyList(),
    val updatedAtMillis: Long = 0L
)
