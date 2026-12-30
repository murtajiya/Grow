package com.example.domain.indicator

import androidx.compose.runtime.Immutable
import kotlin.math.abs

/**
 * Configurable weights for the Overall Stock Score (`OSS`) formula so weights can be tuned
 * or backtested without altering core calculation logic.
 *
 * Initial weights:
 * `OSS = (FS×0.20) + (MS×0.15) + (RS×0.15) + (SS×0.15) + (TS×0.20) + (MAS×0.15)`
 */
@Immutable
data class OssWeights(
    val fs: Double = DEFAULT_FS,
    val ms: Double = DEFAULT_MS,
    val rs: Double = DEFAULT_RS,
    val ss: Double = DEFAULT_SS,
    val ts: Double = DEFAULT_TS,
    val mas: Double = DEFAULT_MAS
) {
    val totalWeight: Double
        get() = fs + ms + rs + ss + ts + mas

    fun normalized(): OssWeights {
        val sum = totalWeight
        if (!sum.isFinite() || sum <= 0.0) return DEFAULT
        if (abs(sum - 1.0) <= 1e-9) return this
        return OssWeights(
            fs = fs / sum,
            ms = ms / sum,
            rs = rs / sum,
            ss = ss / sum,
            ts = ts / sum,
            mas = mas / sum
        )
    }

    fun weightFor(code: String): Double = when (code.uppercase()) {
        "FS" -> fs
        "MS" -> ms
        "RS" -> rs
        "SS" -> ss
        "TS" -> ts
        "MAS" -> mas
        else -> 0.0
    }

    fun pctLabel(code: String): String = "${(weightFor(code) * 100.0).toInt()}%"

    companion object {
        const val DEFAULT_FS = 0.20
        const val DEFAULT_MS = 0.15
        const val DEFAULT_RS = 0.15
        const val DEFAULT_SS = 0.15
        const val DEFAULT_TS = 0.20
        const val DEFAULT_MAS = 0.15

        val DEFAULT: OssWeights = OssWeights()
    }
}

/**
 * Configurable minimum coverage guardrails for IPO / limited-history stocks so missing
 * historical data is always marked `N/A` and proportionately re-weighted rather than
 * zeroed out or unfairly excluded from discovery.
 */
@Immutable
data class OssCoveragePolicy(
    val minCoverageForRankingPct: Int = DEFAULT_MIN_RANKING_PCT,
    val minCoverageForStrongRatingPct: Int = DEFAULT_MIN_STRONG_RATING_PCT,
    val limitedHistoryDailyCandles: Int = DEFAULT_LIMITED_HISTORY_CANDLES
) {
    companion object {
        const val DEFAULT_MIN_RANKING_PCT = 50
        const val DEFAULT_MIN_STRONG_RATING_PCT = 70
        const val DEFAULT_LIMITED_HISTORY_CANDLES = 60

        val DEFAULT: OssCoveragePolicy = OssCoveragePolicy()
    }
}

/**
 * Single auditable factor row inside a component score breakdown (`FS`, `VAL`, `MS`, `RS`, `SS`, `TS`, `MAS`).
 * Never fabricates missing values: when unavailable, [isAvailable] is `false`, [actualValue] is `"N/A"`,
 * and [warningNote] explains why the data is absent or excluded.
 */
@Immutable
data class ScoreFactorBreakdown(
    val name: String,
    val actualValue: String,
    val previousValue: String? = null,
    val deltaText: String? = null,
    val internalWeightPct: Double? = null,
    val normalizedScore: Double? = null,
    val contribution: Double? = null,
    val source: String = "Cached Feed",
    val updatedAtMillis: Long = 0L,
    val warningNote: String? = null,
    val isAvailable: Boolean = true
)

/**
 * Full breakdown for one OSS component (`FS`, `MS`, `RS`, `SS`, `TS`, `MAS`, or display-only `VAL`).
 */
@Immutable
data class ComponentScoreBreakdown(
    val code: String,
    val title: String,
    val score: Int?,
    val ossWeightPct: Double,
    val weightedContribution: Double?,
    val ratingLabel: String,
    val sourceLabel: String,
    val updatedAtMillis: Long = 0L,
    val isDataStale: Boolean = false,
    val missingDataWarning: String? = null,
    val formulaNote: String = "",
    val factors: List<ScoreFactorBreakdown> = emptyList()
)

/**
 * Complete reconciliation model for **Overall Stock Score (`OSS`)**.
 * Exposes exact weighted contributions, separate timestamps for live market vs quarterly
 * fundamental/shareholding data, partial-data/IPO coverage guardrails, standalone Valuation subscore,
 * and side-by-side legacy `TOT` value for transparent auditability.
 */
@Immutable
data class OssBreakdown(
    val ossScore: Int?,
    val isPartial: Boolean,
    val confidencePct: Int,
    val availableWeightPct: Double,
    val availableComponents: List<String>,
    val missingComponents: List<String>,
    val weights: OssWeights = OssWeights.DEFAULT,
    val liveMarketTimestampMillis: Long = 0L,
    val fundamentalTimestampMillis: Long = 0L,
    val shareholdingTimestampMillis: Long = 0L,
    val valuationSubscore: Int? = null,
    val legacyTotScore: Int? = null,
    val tsDedupedFromMa: Boolean = true,
    val components: Map<String, ComponentScoreBreakdown> = emptyMap(),
    val warnings: List<String> = emptyList(),
    val isLimitedHistory: Boolean = false,
    val meetsRankingCoverage: Boolean = !isPartial,
    val meetsStrongRatingCoverage: Boolean = !isPartial
) {
    val coveragePct: Int get() = confidencePct

    val formulaSummary: String
        get() {
            val w = weights.normalized()
            return "FS×${(w.fs * 100).toInt()}% + MS×${(w.ms * 100).toInt()}% + RS×${(w.rs * 100).toInt()}% + SS×${(w.ss * 100).toInt()}% + TS×${(w.ts * 100).toInt()}% + MAS×${(w.mas * 100).toInt()}%"
        }
}

/**
 * Detailed Moving Average Score (`MAS`, 0–100) structural breakdown keeping all
 * EMA/SMA alignment, crossover structure, MA slope, price distance, and multi-TF
 * confirmation isolated inside `MAS` (preventing duplication inside `TS`).
 */
@Immutable
data class MasBreakdown(
    val score: Int?,
    val aboveCount: Int = 0,
    val availableCount: Int = 0,
    val alignment: MasEmaAlignment = MasEmaAlignment(),
    val alignmentSubScore: Double? = null,
    val crossoverSubScore: Double? = null,
    val slopeSubScore: Double? = null,
    val distanceSubScore: Double? = null,
    val mtfSubScore: Double? = null,
    val ema20DistancePct: Double? = null,
    val ema50DistancePct: Double? = null,
    val ema200DistancePct: Double? = null,
    val ema20SlopePct: Double? = null,
    val ema50SlopePct: Double? = null,
    val sma50Above200: Boolean? = null,
    val mtfBullishCount: Int = 0,
    val mtfAvailableCount: Int = 0,
    val sourceLabel: String = "Daily Candles",
    val factors: List<ScoreFactorBreakdown> = emptyList()
)

/**
 * Separately visible Valuation analysis subscore (0–100) folded into `FS` valuation discipline
 * without adding duplicate standalone weight to `OSS`.
 */
@Immutable
data class ValuationSubscoreSummary(
    val score: Int?,
    val peRatio: Double? = null,
    val forwardPe: Double? = null,
    val historicalPe: Double? = null,
    val industryPe: Double? = null,
    val pegRatio: Double? = null,
    val pbRatio: Double? = null,
    val evToEbitda: Double? = null,
    val label: String = "N/A",
    val factors: List<ScoreFactorBreakdown> = emptyList()
)
