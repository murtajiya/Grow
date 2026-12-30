package com.example.domain.indicator

import com.example.domain.model.NewsFeedSourceType
import com.example.domain.model.NewsHeadlineSentiment
import com.example.domain.model.NewsSentiment
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OverallNewsSentiment
import com.example.domain.model.StockNewsArticle
import com.example.domain.model.StockNewsHeadline
import com.example.domain.model.StockNewsSentimentSummary
import java.util.Locale
import kotlin.math.exp
import kotlin.math.roundToInt

data class RawNewsHeadline(
    val id: String,
    val title: String,
    val publisher: String,
    val link: String,
    val publishedAtMillis: Long,
    val sourceFeed: String = "Market News"
)

object NewsSentimentAnalyzer {

    private val bullishKeywords = mapOf(
        "surge" to 2,
        "surges" to 2,
        "rally" to 2,
        "rallies" to 2,
        "jump" to 2,
        "jumps" to 2,
        "soar" to 2,
        "soars" to 2,
        "beat" to 2,
        "beats" to 2,
        "outperform" to 2,
        "upgrade" to 2,
        "upgraded" to 2,
        "breakout" to 2,
        "record" to 2,
        "boost" to 2,
        "boosts" to 2,
        "bags" to 2,
        "strong" to 1,
        "growth" to 1,
        "profit" to 1,
        "gain" to 1,
        "gains" to 1,
        "rise" to 1,
        "rises" to 1,
        "buy" to 2,
        "bullish" to 2,
        "order win" to 2,
        "wins order" to 2,
        "deal win" to 2,
        "mega deal" to 2,
        "contract" to 1,
        "expansion" to 1,
        "dividend" to 1,
        "buyback" to 2,
        "approval" to 1,
        "approved" to 1,
        "rebound" to 1,
        "boom" to 2,
        "positive" to 1,
        "momentum" to 1,
        "margin expansion" to 2,
        "higher" to 1,
        "upside" to 2,
        "target raised" to 2,
        "bonus" to 2,
        "stock split" to 1,
        "interim dividend" to 2,
        "final dividend" to 2,
        "capex" to 1,
        "commissioning" to 2,
        "commercial production" to 2,
        "credit rating upgrade" to 2,
        "rating upgrade" to 2,
        "bagged" to 2,
        "letter of award" to 2,
        "work order" to 2,
        "new order" to 2,
        "supply order" to 2,
        "capacity expansion" to 2,
        "profit jumps" to 2,
        "profit rises" to 2,
        "pat rises" to 2,
        "pat jumps" to 2,
        "net profit up" to 2,
        "record revenue" to 2,
        "joint venture" to 1,
        "partnership" to 1,
        "stake increase" to 1
    )

    private val bearishKeywords = mapOf(
        "plunge" to 2,
        "plunges" to 2,
        "slump" to 2,
        "slumps" to 2,
        "crash" to 2,
        "tumble" to 2,
        "tumbles" to 2,
        "selloff" to 2,
        "sell-off" to 2,
        "fall" to 1,
        "falls" to 1,
        "drop" to 1,
        "drops" to 1,
        "decline" to 1,
        "declines" to 1,
        "miss" to 2,
        "misses" to 2,
        "missed" to 2,
        "downgrade" to 2,
        "downgraded" to 2,
        "sell" to 2,
        "bearish" to 2,
        "loss" to 2,
        "losses" to 2,
        "weak" to 1,
        "weakness" to 1,
        "penalty" to 2,
        "fine" to 2,
        "probe" to 2,
        "investigation" to 2,
        "fraud" to 3,
        "default" to 3,
        "cut" to 1,
        "cuts" to 1,
        "warning" to 2,
        "slowdown" to 2,
        "pressure" to 1,
        "downside" to 2,
        "negative" to 1,
        "lower" to 1,
        "target cut" to 2,
        "margin pressure" to 2,
        "resign" to 1,
        "recall" to 2,
        "show cause" to 2,
        "gst demand" to 2,
        "tax demand" to 2,
        "insolvency" to 3,
        "nclt" to 2,
        "rating downgrade" to 2,
        "credit rating downgrade" to 2,
        "auditor resign" to 3,
        "resignation of auditor" to 3,
        "profit falls" to 2,
        "profit drops" to 2,
        "net loss" to 2,
        "pat falls" to 2,
        "pat drops" to 2,
        "sebi order" to 2,
        "sebi notice" to 2,
        "shutdown" to 2,
        "litigation" to 1
    )

    private val negations = setOf(
        "not", "no", "never", "despite", "without", "avoids", "avoid", "unlikely", "fails", "failed"
    )

    private data class DetailedHeadlineScore(
        val sentiment: NewsSentiment,
        val headlineSentiment: NewsHeadlineSentiment,
        val normalizedScoreInt: Int,
        val normalizedScoreDouble: Double,
        val matchedSignals: List<String>
    )

    private fun analyzeTitle(title: String): DetailedHeadlineScore {
        val lower = title.lowercase(Locale.US)
        val tokens = lower.replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        var rawScore = 0
        val signals = mutableListOf<String>()

        for ((phrase, weight) in bullishKeywords) {
            if (' ' in phrase && lower.contains(phrase)) {
                rawScore += weight
                signals.add(phrase)
            }
        }
        for ((phrase, weight) in bearishKeywords) {
            if (' ' in phrase && lower.contains(phrase)) {
                rawScore -= weight
                signals.add(phrase)
            }
        }

        for (i in tokens.indices) {
            val tok = tokens[i]
            val lookbackStart = (i - 3).coerceAtLeast(0)
            val negated = (lookbackStart until i).any { tokens[it] in negations }
            val bullWeight = bullishKeywords[tok] ?: 0
            val bearWeight = bearishKeywords[tok] ?: 0
            if (bullWeight > 0) {
                rawScore += if (negated) -bullWeight else bullWeight
                signals.add(if (negated) "not $tok" else tok)
            }
            if (bearWeight > 0) {
                rawScore += if (negated) bearWeight else -bearWeight
                signals.add(if (negated) "not $tok" else tok)
            }
        }

        val normalizedInt = (rawScore * 20).coerceIn(-100, 100)
        val normalizedDouble = (normalizedInt / 100.0).coerceIn(-1.0, 1.0)
        val sentiment = when {
            rawScore >= 1 -> NewsSentiment.BULLISH
            rawScore <= -1 -> NewsSentiment.BEARISH
            else -> NewsSentiment.NEUTRAL
        }
        val headlineSentiment = when (sentiment) {
            NewsSentiment.BULLISH -> NewsHeadlineSentiment.BULLISH
            NewsSentiment.BEARISH -> NewsHeadlineSentiment.BEARISH
            NewsSentiment.NEUTRAL -> NewsHeadlineSentiment.NEUTRAL
        }
        return DetailedHeadlineScore(
            sentiment = sentiment,
            headlineSentiment = headlineSentiment,
            normalizedScoreInt = normalizedInt,
            normalizedScoreDouble = normalizedDouble,
            matchedSignals = signals.distinct().take(6)
        )
    }

    fun scoreHeadline(title: String): Pair<NewsSentiment, Int> {
        val result = analyzeTitle(title)
        return result.sentiment to result.normalizedScoreInt
    }

    private val noiseHeadlinePatterns = listOf(
        "share price target",
        "market cap -",
        "market cap –",
        "share price today",
        "live nse/bse",
        "nse/bse live",
        "stock price live",
        "share price live",
        "stock price today",
        "live updates today"
    )

    fun isNoiseHeadline(title: String): Boolean {
        val lower = title.lowercase(Locale.US).trim()
        if (lower.length < 10) return true
        return noiseHeadlinePatterns.any { lower.contains(it) }
    }

    fun catalystPriority(category: String, title: String): Int {
        val text = "$category $title".lowercase(Locale.US)
        return when {
            text.contains("result") || text.contains("earnings") || text.contains("dividend") ||
                text.contains("bonus") || text.contains("split") || text.contains("order win") ||
                text.contains("letter of award") || text.contains("acquisition") ||
                text.contains("credit rating") || text.contains("bulk deal") ||
                text.contains("block deal") || text.contains("penalty") ||
                text.contains("sebi order") || text.contains("gst demand") -> 0
            text.contains("board meeting") || text.contains("allotment") || text.contains("capex") -> 1
            text.contains("trading window") || text.contains("closure of trading") ||
                text.contains("newspaper publication") || text.contains("certificate under reg") -> 3
            else -> 2
        }
    }

    private const val HARD_MAX_AGE_MS = 14L * 24L * 3_600L * 1000L

    fun summarize(
        articles: List<StockNewsArticle>,
        ticker: String = "",
        companyName: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): NewsSentimentSummary {
        val filtered = articles.filter { art ->
            if (isNoiseHeadline(art.title)) return@filter false
            if (art.publishedAtSec <= 0L) return@filter true
            val ageMs = nowMillis - (art.publishedAtSec * 1000L)
            ageMs in (-24L * 3_600L * 1000L)..HARD_MAX_AGE_MS
        }.sortedWith(
            compareByDescending<StockNewsArticle> { it.publishedAtSec }
                .thenBy { catalystPriority(it.category, it.title) }
        )
        if (filtered.isEmpty()) return NewsSentimentSummary()
        val bullish = filtered.count { it.sentiment == NewsSentiment.BULLISH }
        val neutral = filtered.count { it.sentiment == NewsSentiment.NEUTRAL }
        val bearish = filtered.count { it.sentiment == NewsSentiment.BEARISH }
        val filingCount = filtered.count { it.sourceType == NewsFeedSourceType.NSE_FILING }
        val newsCount = filtered.size - filingCount
        val avgScore = filtered.map { it.sentimentScore }.average().roundToInt().coerceIn(-100, 100)
        val overall = when {
            avgScore >= 15 || (bullish > bearish && avgScore >= 8) -> NewsSentiment.BULLISH
            avgScore <= -15 || (bearish > bullish && avgScore <= -8) -> NewsSentiment.BEARISH
            else -> NewsSentiment.NEUTRAL
        }
        val briefSummary = buildBriefSummary(
            articles = filtered,
            ticker = ticker,
            companyName = companyName,
            filingCount = filingCount,
            newsCount = newsCount,
            bullish = bullish,
            neutral = neutral,
            bearish = bearish,
            overallScore = avgScore,
            overallSentiment = overall
        )
        return NewsSentimentSummary(
            articles = filtered,
            bullishCount = bullish,
            neutralCount = neutral,
            bearishCount = bearish,
            overallScore = avgScore,
            overallSentiment = overall,
            briefSummary = briefSummary,
            filingCount = filingCount,
            newsCount = newsCount
        )
    }

    private fun buildBriefSummary(
        articles: List<StockNewsArticle>,
        ticker: String,
        companyName: String,
        filingCount: Int,
        newsCount: Int,
        bullish: Int,
        neutral: Int,
        bearish: Int,
        overallScore: Int,
        overallSentiment: NewsSentiment
    ): String {
        val subject = ticker.trim().takeIf { it.isNotBlank() }
            ?: companyName.trim().takeIf { it.isNotBlank() }
            ?: "This stock"

        val triggerMatchers = listOf(
            "earnings & quarterly results" to listOf("financial result", "quarterly result", "earnings", "q1", "q2", "q3", "q4", "net profit", "revenue", "ebitda", "pat "),
            "board meeting updates" to listOf("board meeting", "outcome of board", "intimation of board"),
            "dividends & shareholder returns" to listOf("dividend", "buyback", "bonus", "stock split"),
            "order wins & expansion" to listOf("order", "contract", "letter of award", "loa", "capex", "expansion", "commissioning", "project", "mou", "deal"),
            "allotments & capital actions" to listOf("allotment", "preferential", "qip", "rights issue", "warrant", "fundraise", "debenture", "ncd"),
            "shareholding & insider disclosures" to listOf("shareholding", "insider", "sast", "pledge", "stake", "acquisition", "promoter", "bulk deal", "block deal"),
            "regulatory & corporate filings" to listOf("regulation 30", "sebi", "credit rating", "gst", "tax", "penalty", "clarification", "trading window", "press release", "investor presentation", "analyst", "agm", "egm")
        )

        val combinedText = articles.joinToString(" | ") {
            "${it.category} ${it.title}".lowercase(Locale.US)
        }
        val detectedTriggers = triggerMatchers.mapNotNull { (label, keywords) ->
            if (keywords.any { kw -> combinedText.contains(kw) }) label else null
        }.take(3)

        val triggersPhrase = when (detectedTriggers.size) {
            0 -> "recent corporate and market developments"
            1 -> detectedTriggers[0]
            2 -> "${detectedTriggers[0]} and ${detectedTriggers[1]}"
            else -> "${detectedTriggers[0]}, ${detectedTriggers[1]}, and ${detectedTriggers[2]}"
        }

        val coverageSentence = when {
            filingCount > 0 && newsCount > 0 -> {
                val fWord = if (filingCount == 1) "NSE filing" else "NSE filings"
                val nWord = if (newsCount == 1) "news update" else "news updates"
                "$subject shows $filingCount official $fWord and $newsCount verified $nWord, led by $triggersPhrase."
            }
            filingCount > 0 -> {
                val fWord = if (filingCount == 1) "official NSE corporate filing" else "official NSE corporate filings"
                "$subject has $filingCount recent $fWord covering $triggersPhrase."
            }
            else -> {
                val nWord = if (newsCount == 1) "verified news headline" else "verified news headlines"
                "$subject has $newsCount recent $nWord focused on $triggersPhrase."
            }
        }

        val leadArticle = articles.firstOrNull { it.sourceType == NewsFeedSourceType.NSE_FILING && it.sentiment != NewsSentiment.NEUTRAL }
            ?: articles.firstOrNull { it.sentiment != NewsSentiment.NEUTRAL }
            ?: articles.first()
        val leadClean = leadArticle.title
            .replace(Regex("\\s+"), " ")
            .trim()
            .let { if (it.length > 78) "${it.take(75).trimEnd()}…" else it }

        val scoreSigned = if (overallScore > 0) "+$overallScore" else "$overallScore"
        val toneSentence = "Latest highlight: \"$leadClean\". Sentiment is ${overallSentiment.label} ($scoreSigned) across $bullish positive, $neutral neutral, and $bearish negative signals."

        return "$coverageSentence $toneSentence"
    }

    fun aggregate(
        symbol: String,
        companyName: String,
        rawHeadlines: List<RawNewsHeadline>,
        nowMillis: Long = System.currentTimeMillis()
    ): StockNewsSentimentSummary {
        val cleanHeadlines = rawHeadlines.filter { raw ->
            if (isNoiseHeadline(raw.title)) return@filter false
            if (raw.publishedAtMillis <= 0L) return@filter true
            val ageMs = nowMillis - raw.publishedAtMillis
            ageMs in (-24L * 3_600L * 1000L)..HARD_MAX_AGE_MS
        }.sortedByDescending { it.publishedAtMillis }

        if (cleanHeadlines.isEmpty()) {
            return StockNewsSentimentSummary(
                symbol = symbol,
                companyName = companyName,
                score0To100 = 50,
                verdict = OverallNewsSentiment.NEUTRAL,
                bullishCount = 0,
                neutralCount = 0,
                bearishCount = 0,
                headlines = emptyList(),
                analyzedAtMillis = nowMillis
            )
        }

        val scoredHeadlines = mutableListOf<StockNewsHeadline>()
        var weightedSum = 0.0
        var totalWeight = 0.0

        for (raw in cleanHeadlines) {
            val detail = analyzeTitle(raw.title)
            val ageDays = if (raw.publishedAtMillis > 0L) {
                ((nowMillis - raw.publishedAtMillis).coerceAtLeast(0L)) / 86_400_000.0
            } else {
                3.0
            }
            // Recency exponential decay (half-life ~7 days) so fresh headlines dominate stale ones
            val recencyWeight = exp(-ageDays / 10.0).coerceIn(0.10, 1.0)
            weightedSum += detail.normalizedScoreDouble * recencyWeight
            totalWeight += recencyWeight

            scoredHeadlines.add(
                StockNewsHeadline(
                    id = raw.id,
                    title = raw.title,
                    publisher = raw.publisher,
                    link = raw.link,
                    publishedAtMillis = raw.publishedAtMillis,
                    sentiment = detail.headlineSentiment,
                    sentimentScore = detail.normalizedScoreDouble,
                    matchedSignals = detail.matchedSignals,
                    sourceFeed = raw.sourceFeed
                )
            )
        }

        val bullish = scoredHeadlines.count { it.sentiment == NewsHeadlineSentiment.BULLISH }
        val neutral = scoredHeadlines.count { it.sentiment == NewsHeadlineSentiment.NEUTRAL }
        val bearish = scoredHeadlines.count { it.sentiment == NewsHeadlineSentiment.BEARISH }

        val weightedAvg = if (totalWeight > 0.0) (weightedSum / totalWeight).coerceIn(-1.0, 1.0) else 0.0
        val score0To100 = ((weightedAvg + 1.0) * 50.0).roundToInt().coerceIn(0, 100)
        val verdict = when {
            score0To100 >= 72 -> OverallNewsSentiment.STRONG_BULLISH
            score0To100 >= 58 -> OverallNewsSentiment.BULLISH
            score0To100 <= 28 -> OverallNewsSentiment.STRONG_BEARISH
            score0To100 <= 42 -> OverallNewsSentiment.BEARISH
            else -> OverallNewsSentiment.NEUTRAL
        }

        return StockNewsSentimentSummary(
            symbol = symbol,
            companyName = companyName,
            score0To100 = score0To100,
            verdict = verdict,
            bullishCount = bullish,
            neutralCount = neutral,
            bearishCount = bearish,
            headlines = scoredHeadlines,
            analyzedAtMillis = nowMillis
        )
    }
}
