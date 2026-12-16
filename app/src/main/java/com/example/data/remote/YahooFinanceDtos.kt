package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class YahooChartResponse(
    @Json(name = "chart") val chart: ChartContainer? = null
)

@JsonClass(generateAdapter = true)
data class ChartContainer(
    @Json(name = "result") val result: List<ChartResult>? = null,
    @Json(name = "error") val error: ChartError? = null
)

@JsonClass(generateAdapter = true)
data class ChartError(
    @Json(name = "code") val code: String? = null,
    @Json(name = "description") val description: String? = null
)

@JsonClass(generateAdapter = true)
data class ChartResult(
    @Json(name = "meta") val meta: ChartMeta? = null,
    @Json(name = "timestamp") val timestamp: List<Long>? = null,
    @Json(name = "indicators") val indicators: ChartIndicators? = null
)

@JsonClass(generateAdapter = true)
data class ChartMeta(
    @Json(name = "symbol") val symbol: String? = null,
    @Json(name = "regularMarketPrice") val regularMarketPrice: Double? = null,
    @Json(name = "chartPreviousClose") val chartPreviousClose: Double? = null,
    @Json(name = "previousClose") val previousClose: Double? = null,
    @Json(name = "regularMarketDayHigh") val regularMarketDayHigh: Double? = null,
    @Json(name = "regularMarketDayLow") val regularMarketDayLow: Double? = null,
    @Json(name = "regularMarketVolume") val regularMarketVolume: Long? = null,
    @Json(name = "fiftyTwoWeekHigh") val fiftyTwoWeekHigh: Double? = null,
    @Json(name = "fiftyTwoWeekLow") val fiftyTwoWeekLow: Double? = null,
    @Json(name = "regularMarketTime") val regularMarketTime: Long? = null,
    @Json(name = "regularMarketChange") val regularMarketChange: Double? = null,
    @Json(name = "regularMarketChangePercent") val regularMarketChangePercent: Double? = null,
    @Json(name = "exchangeDataDelayedBy") val exchangeDataDelayedBy: Int? = null
)

@JsonClass(generateAdapter = true)
data class ChartIndicators(
    @Json(name = "quote") val quote: List<QuoteIndicator>? = null
)

@JsonClass(generateAdapter = true)
data class QuoteIndicator(
    @Json(name = "open") val open: List<Double?>? = null,
    @Json(name = "high") val high: List<Double?>? = null,
    @Json(name = "low") val low: List<Double?>? = null,
    @Json(name = "close") val close: List<Double?>? = null,
    @Json(name = "volume") val volume: List<Long?>? = null
)

@JsonClass(generateAdapter = true)
data class YahooSearchResponse(
    @Json(name = "quotes") val quotes: List<YahooSearchQuote>? = null,
    @Json(name = "news") val news: List<YahooNewsItem>? = null
)

@JsonClass(generateAdapter = true)
data class YahooSearchQuote(
    @Json(name = "symbol") val symbol: String? = null,
    @Json(name = "exchange") val exchange: String? = null,
    @Json(name = "quoteType") val quoteType: String? = null,
    @Json(name = "shortname") val shortName: String? = null,
    @Json(name = "longname") val longName: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooNewsItem(
    @Json(name = "uuid") val uuid: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "publisher") val publisher: String? = null,
    @Json(name = "link") val link: String? = null,
    @Json(name = "providerPublishTime") val providerPublishTime: Long? = null,
    @Json(name = "type") val type: String? = null,
    @Json(name = "relatedTickers") val relatedTickers: List<String>? = null
)
