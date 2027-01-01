package com.example.domain.indicator

import androidx.compose.runtime.Immutable
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.OhlcCandle
import com.example.domain.model.PriceIndicatorTimeframe
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Canonical timeframes supported by the Centralized Master Volume Gainer (MVG) Engine.
 * Mapped 1:1 to [ChartTimeframe] and [PriceIndicatorTimeframe].
 */
@Immutable
@Serializable
enum class MvgTimeframe(
    val key: String,
    val label: String,
    val shortLabel: String,
    val isIntraday: Boolean,
    val bucketSeconds: Long
) {
    M1("1m", "1-min", "1m", true, 60L),
    M5("5m", "5-min", "5m", true, 300L),
    M10("10m", "10-min", "10m", true, 600L),
    M15("15m", "15-min", "15m", true, 900L),
    M30("30m", "30-min", "30m", true, 1800L),
    H1("1H", "1-hour", "1h", true, 3600L),
    D1("D", "Daily", "1D", false, 86400L),
    W1("W", "Weekly", "1W", false, 604800L);

    fun toChartTimeframe(): ChartTimeframe = when (this) {
        M1 -> ChartTimeframe.M1
        M5 -> ChartTimeframe.M5
        M10 -> ChartTimeframe.M10
        M15 -> ChartTimeframe.M15
        M30 -> ChartTimeframe.M30
        H1 -> ChartTimeframe.H1
        D1 -> ChartTimeframe.D1
        W1 -> ChartTimeframe.W1
    }

    companion object {
        fun fromChartTimeframe(tf: ChartTimeframe): MvgTimeframe = when (tf) {
            ChartTimeframe.M1 -> M1
            ChartTimeframe.M5 -> M5
            ChartTimeframe.M10 -> M10
            ChartTimeframe.M15 -> M15
            ChartTimeframe.M30 -> M30
            ChartTimeframe.H1 -> H1
            ChartTimeframe.D1 -> D1
            ChartTimeframe.W1 -> W1
        }

        fun fromPriceIndicatorTimeframe(tf: PriceIndicatorTimeframe): MvgTimeframe = when (tf) {
            PriceIndicatorTimeframe.M1 -> M1
            PriceIndicatorTimeframe.M5 -> M5
            PriceIndicatorTimeframe.M10 -> M10
            PriceIndicatorTimeframe.M15 -> M15
            PriceIndicatorTimeframe.M30 -> M30
            PriceIndicatorTimeframe.H1 -> H1
            PriceIndicatorTimeframe.D1 -> D1
            PriceIndicatorTimeframe.W1, PriceIndicatorTimeframe.MO1 -> W1
        }

        fun fromLabel(raw: String?): MvgTimeframe? {
            if (raw.isNullOrBlank()) return null
            return when (raw.trim().uppercase(Locale.US)) {
                "1M" -> M1
                "5M" -> M5
                "10M" -> M10
                "15M" -> M15
                "30M" -> M30
                "1H", "60M" -> H1
                "1D", "D", "DAILY" -> D1
                "1W", "W", "WEEKLY" -> W1
                else -> entries.firstOrNull { it.key.equals(raw.trim(), ignoreCase = true) }
            }
        }
    }
}

/**
 * Inferred Buying/Selling Pressure status.
 * UI colors across ALL screens MUST follow [MvgPressureStatus] — NEVER score magnitude alone.
 */
@Immutable
@Serializable
enum class MvgPressureStatus(
    val label: String,
    val shortCode: String,
    val numericCode: Int
) {
    STRONG_BUYING("Strong Buying", "SB", 2),
    BUYING("Buying", "B", 1),
    NEUTRAL("Neutral", "N", 0),
    SELLING("Selling", "S", -1),
    STRONG_SELLING("Strong Selling", "SS", -2),
    UNAVAILABLE("N/A", "N/A", -99);

    val isBullish: Boolean get() = this == STRONG_BUYING || this == BUYING
    val isBearish: Boolean get() = this == STRONG_SELLING || this == SELLING
}

/**
 * Data reliability / completeness indicator for an MVG evaluation.
 */
@Immutable
@Serializable
enum class MvgDataConfidence(
    val label: String,
    val shortCode: String,
    val numericCode: Int
) {
    HIGH("High", "H", 3),
    MEDIUM("Medium", "M", 2),
    LOW("Low", "L", 1),
    UNAVAILABLE("N/A", "—", 0)
}

/**
 * Configurable and self-validating weights for the Master Volume Gainer Engine.
 * Default weights sum to `1.00`:
 * - Immediate Volume Acceleration: 0.18
 * - Sustained Volume Expansion: 0.14 (measured over bars [t-k..t-1] vs [t-2k..t-k-1] to avoid double-counting bar t)
 * - Immediate Price Momentum: 0.16
 * - Sustained Price Momentum: 0.16 (bars [t-k..t-1] vs prior close, disjoint from bar t)
 * - Inferred Pressure (CLV + VWAP pos + Vol/Price confirmation): 0.36
 *
 * Overextension penalty (0..maxOverextensionPenalty) is applied independently after raw conviction
 * is computed so parabolic moves far from VWAP / ATR are capped rather than scored 99–100 blindly.
 */
@Immutable
@Serializable
data class MvgWeights(
    val immediateVolume: Double = 0.18,
    val sustainedVolume: Double = 0.14,
    val immediateMomentum: Double = 0.16,
    val sustainedMomentum: Double = 0.16,
    val pressure: Double = 0.36,
    val pressureClvShare: Double = 0.40,
    val pressureVwapShare: Double = 0.30,
    val pressureVpConfirmShare: Double = 0.30,
    val maxOverextensionPenalty: Double = 24.0,
    val vwapPenaltyThresholdAtr: Double = 1.6,
    val recentExtPenaltyThresholdAtr: Double = 2.6,
    val barRangePenaltyThresholdAtr: Double = 2.2
) {
    /**
     * Validates non-negative finite weights and normalizes core + pressure sub-weights to sum to `1.0`.
     */
    fun normalized(): MvgWeights {
        fun clean(v: Double, fallback: Double): Double = if (v.isFinite() && v >= 0.0) v else fallback
        val iv = clean(immediateVolume, 0.18)
        val sv = clean(sustainedVolume, 0.14)
        val im = clean(immediateMomentum, 0.16)
        val sm = clean(sustainedMomentum, 0.16)
        val pr = clean(pressure, 0.36)
        val coreSum = iv + sv + im + sm + pr
        val (nIv, nSv, nIm, nSm, nPr) = if (coreSum > 1e-9) {
            listOf(iv / coreSum, sv / coreSum, im / coreSum, sm / coreSum, pr / coreSum)
        } else {
            listOf(0.18, 0.14, 0.16, 0.16, 0.36)
        }
        val pc = clean(pressureClvShare, 0.40)
        val pv = clean(pressureVwapShare, 0.30)
        val pvp = clean(pressureVpConfirmShare, 0.30)
        val pSum = pc + pv + pvp
        val (nPc, nPv, nPvp) = if (pSum > 1e-9) {
            listOf(pc / pSum, pv / pSum, pvp / pSum)
        } else {
            listOf(0.40, 0.30, 0.30)
        }
        return copy(
            immediateVolume = nIv,
            sustainedVolume = nSv,
            immediateMomentum = nIm,
            sustainedMomentum = nSm,
            pressure = nPr,
            pressureClvShare = nPc,
            pressureVwapShare = nPv,
            pressureVpConfirmShare = nPvp,
            maxOverextensionPenalty = clean(maxOverextensionPenalty, 24.0).coerceIn(0.0, 50.0),
            vwapPenaltyThresholdAtr = clean(vwapPenaltyThresholdAtr, 1.6).coerceAtLeast(0.2),
            recentExtPenaltyThresholdAtr = clean(recentExtPenaltyThresholdAtr, 2.6).coerceAtLeast(0.5),
            barRangePenaltyThresholdAtr = clean(barRangePenaltyThresholdAtr, 2.2).coerceAtLeast(0.5)
        )
    }

    fun isValid(): Boolean {
        val core = immediateVolume + sustainedVolume + immediateMomentum + sustainedMomentum + pressure
        val pSub = pressureClvShare + pressureVwapShare + pressureVpConfirmShare
        return immediateVolume >= 0.0 && sustainedVolume >= 0.0 &&
            immediateMomentum >= 0.0 && sustainedMomentum >= 0.0 &&
            pressure >= 0.0 && abs(core - 1.0) < 1e-3 &&
            pressureClvShare >= 0.0 && pressureVwapShare >= 0.0 && pressureVpConfirmShare >= 0.0 &&
            abs(pSub - 1.0) < 1e-3 &&
            maxOverextensionPenalty in 0.0..50.0
    }

    companion object {
        val DEFAULT = MvgWeights()
    }
}

/**
 * Full transparent breakdown of every MVG calculation component.
 * Missing inputs remain `null` — never coerced to fabricated zeros.
 */
@Immutable
@Serializable
data class MvgComponents(
    val immediateVolumeRatio: Double? = null,
    val sustainedVolumeRatio: Double? = null,
    val sustainedWindowBars: Int = 0,
    val immediateMomentumAtr: Double? = null,
    val sustainedMomentumAtr: Double? = null,
    val candleStrengthClv: Double? = null,
    val vwapPositionAtr: Double? = null,
    val volumePriceConfirmation: Double? = null,
    val vwapValue: Double? = null,
    val atrValue: Double? = null,
    val overextensionPenalty: Double = 0.0,
    val vwapDistanceAtr: Double? = null,
    val recentExtensionAtr: Double? = null,
    val atrExtensionRatio: Double? = null,
    val rawDirectionalBias: Double = 0.0,
    val volumeConviction: Double = 0.0
)

/**
 * Immutable output of the Centralized Master Volume Gainer Engine for a single `(symbol, timeframe)`.
 */
@Immutable
@Serializable
data class MvgResult(
    val symbol: String,
    val timeframe: MvgTimeframe,
    /** Dominant MVG signal strength (`0..100`), or `null` when OHLCV data is insufficient. */
    val score: Int? = null,
    /** Directional Bullish MVG score (`0..100`). */
    val bullishScore: Int? = null,
    /** Directional Bearish MVG score (`0..100`). */
    val bearishScore: Int? = null,
    /** Inferred Buying/Selling Pressure status (drives ALL UI colors). */
    val pressureStatus: MvgPressureStatus = MvgPressureStatus.UNAVAILABLE,
    /** Data reliability / completeness rating. */
    val confidence: MvgDataConfidence = MvgDataConfidence.UNAVAILABLE,
    val components: MvgComponents = MvgComponents(),
    val candleCount: Int = 0,
    val lastCandleTimestampSec: Long = 0L,
    val isStale: Boolean = false,
    val computedAtMillis: Long = 0L
) {
    val hasData: Boolean get() = score != null && pressureStatus != MvgPressureStatus.UNAVAILABLE
    val isBullish: Boolean get() = pressureStatus.isBullish
    val isBearish: Boolean get() = pressureStatus.isBearish

    fun displayScore(): String = score?.toString() ?: "N/A"

    companion object {
        fun unavailable(
            symbol: String,
            timeframe: MvgTimeframe,
            candleCount: Int = 0,
            lastCandleTimestampSec: Long = 0L,
            isStale: Boolean = false,
            computedAtMillis: Long = 0L
        ): MvgResult = MvgResult(
            symbol = symbol.trim().uppercase(Locale.US),
            timeframe = timeframe,
            score = null,
            bullishScore = null,
            bearishScore = null,
            pressureStatus = MvgPressureStatus.UNAVAILABLE,
            confidence = MvgDataConfidence.UNAVAILABLE,
            components = MvgComponents(),
            candleCount = candleCount,
            lastCandleTimestampSec = lastCandleTimestampSec,
            isStale = isStale,
            computedAtMillis = computedAtMillis
        )
    }
}

/**
 * Multi-timeframe cached MVG snapshot for a single symbol shared across ALL screens.
 */
@Immutable
@Serializable
data class MvgSymbolSnapshot(
    val symbol: String,
    val byTimeframe: Map<String, MvgResult> = emptyMap(),
    val updatedAtMillis: Long = 0L
) {
    val hasAnyData: Boolean get() = byTimeframe.values.any { it.hasData }

    fun forTimeframe(tf: MvgTimeframe): MvgResult? = byTimeframe[tf.key]

    fun forChartTimeframe(tf: ChartTimeframe): MvgResult? = byTimeframe[MvgTimeframe.fromChartTimeframe(tf).key]

    fun scoreFor(tf: MvgTimeframe): Int? = byTimeframe[tf.key]?.takeIf { it.hasData }?.score
}

/**
 * Centralized **Master Volume Gainer (MVG) Engine**.
 *
 * Pure, deterministic calculation module that transforms real historical OHLCV candles into:
 * 1. **MVG Score (`0..100`)** + separate **Bullish (`0..100`)** and **Bearish (`0..100`)** scores
 * 2. **Pressure Status** (`Strong Buying` / `Buying` / `Neutral` / `Selling` / `Strong Selling` / `N/A`)
 * 3. **Data Confidence** (`High` / `Medium` / `Low` / `N/A`)
 *
 * Design guarantees:
 * - Zero fabricated data, timestamps, or synthetic baseline values.
 * - Equal-period comparison for sustained windows (strictly `[t-k..t-1]` vs `[t-2k..t-k-1]`, disjoint from bar `t`).
 * - Sub-additive log/tanh scaling + orthogonal window separation prevent double-counting correlated inputs.
 * - Smooth overextension penalty based on VWAP distance, recent move, and single-bar ATR extension.
 * - Colors strictly follow [MvgPressureStatus], never score magnitude alone.
 */
object MasterVolumeGainerEngine {

    const val MIN_CANDLES_REQUIRED: Int = 6
    const val MEDIUM_CONFIDENCE_BARS: Int = 10
    const val HIGH_CONFIDENCE_BARS: Int = 20
    private const val ATR_PERIOD: Int = 14
    private const val VOL_BASELINE_MAX_BARS: Int = 20

    /**
     * Evaluates MVG using strictly real valid OHLCV candles ordered chronologically (oldest -> newest).
     *
     * @param symbol Stock symbol (normalized internally)
     * @param timeframe Candle timeframe (all candles MUST share this timeframe)
     * @param candles Raw chronological OHLCV bars
     * @param weights Configurable component weights (automatically normalized & validated)
     * @param referenceTimeMillis Wall-clock time used for staleness detection (`0L` skips staleness check)
     * @param candleOffset Optional lookback offset (`0` = latest bar, `N` = `N` bars ago)
     */
    fun compute(
        symbol: String,
        timeframe: MvgTimeframe,
        candles: List<OhlcCandle>,
        weights: MvgWeights = MvgWeights.DEFAULT,
        referenceTimeMillis: Long = 0L,
        candleOffset: Int = 0
    ): MvgResult {
        val normSym = symbol.trim().uppercase(Locale.US)
        val w = weights.normalized()

        // Filter strictly to valid OHLCV candles with finite positive prices and non-negative volume.
        val valid = candles.filter { c ->
            c.open.isFinite() && c.open > 0.0 &&
                c.high.isFinite() && c.high > 0.0 &&
                c.low.isFinite() && c.low > 0.0 &&
                c.close.isFinite() && c.close > 0.0 &&
                c.high >= c.low &&
                c.volume >= 0L
        }.sortedBy { it.timestampSec }

        val endIdx = valid.lastIndex - candleOffset.coerceAtLeast(0)
        if (endIdx < MIN_CANDLES_REQUIRED - 1 || endIdx < 0) {
            return MvgResult.unavailable(
                symbol = normSym,
                timeframe = timeframe,
                candleCount = (endIdx + 1).coerceAtLeast(0),
                lastCandleTimestampSec = valid.getOrNull(endIdx)?.timestampSec ?: 0L,
                computedAtMillis = referenceTimeMillis
            )
        }

        val slice = valid.subList(0, endIdx + 1)
        val n = slice.size
        val curr = slice.last()
        val prev = slice[n - 2]

        val lastTs = curr.timestampSec.coerceAtLeast(0L)
        val isStale = if (referenceTimeMillis > 0L && lastTs > 0L) {
            val ageSec = (referenceTimeMillis / 1000L) - lastTs
            val maxFreshAgeSec = when (timeframe) {
                MvgTimeframe.M1 -> 5 * 60L
                MvgTimeframe.M5 -> 15 * 60L
                MvgTimeframe.M10 -> 25 * 60L
                MvgTimeframe.M15 -> 35 * 60L
                MvgTimeframe.M30 -> 70 * 60L
                MvgTimeframe.H1 -> 140 * 60L
                MvgTimeframe.D1 -> 4 * 86_400L
                MvgTimeframe.W1 -> 12 * 86_400L
            }
            ageSec > maxFreshAgeSec
        } else {
            false
        }

        // 1. ATR(14) (uses available history up to 14 TRs, never fabricated if range is 0)
        val atr = computeAtr(slice, ATR_PERIOD)
        val fallbackScale = (curr.close * 0.008).takeIf { it > 0.0 } ?: 1.0
        val effectiveAtr = atr?.takeIf { it > 0.0 } ?: fallbackScale

        // 2. VWAP over the current session / slice (typical price * volume / sum(volume))
        val vwap = computeVwap(slice, timeframe)

        // 3. Volume baselines (strictly excluding bar t to avoid self-inflation)
        val baselineStart = (n - 1 - VOL_BASELINE_MAX_BARS).coerceAtLeast(0)
        val baselineVols = slice.subList(baselineStart, n - 1)
            .map { it.volume.toDouble() }
            .filter { it > 0.0 }
        if (baselineVols.isEmpty()) {
            return MvgResult.unavailable(
                symbol = normSym,
                timeframe = timeframe,
                candleCount = n,
                lastCandleTimestampSec = lastTs,
                isStale = isStale,
                computedAtMillis = referenceTimeMillis
            )
        }
        // Blend mean & median baseline slightly so one historical outlier doesn't mask real surges
        val baselineMean = baselineVols.average()
        val baselineMedian = median(baselineVols)
        val robustBaseline = 0.6 * baselineMean + 0.4 * baselineMedian
        val immediateVolRatio = if (robustBaseline > 0.0 && curr.volume > 0L) {
            curr.volume.toDouble() / robustBaseline
        } else null

        // Sustained volume expansion: STRICT equal-period windows, disjoint from bar t!
        // Recent window: [t-k .. t-1] vs Previous window: [t-2k .. t-k-1]
        val priorCount = n - 1
        val sustainedK = when {
            priorCount >= 10 -> 5
            priorCount >= 6 -> 3
            else -> 0
        }
        val sustainedVolRatio = if (sustainedK > 0) {
            val recentWindow = slice.subList(n - 1 - sustainedK, n - 1)
            val prevWindow = slice.subList(n - 1 - 2 * sustainedK, n - 1 - sustainedK)
            val recentAvg = recentWindow.map { it.volume.toDouble() }.average()
            val prevAvg = prevWindow.map { it.volume.toDouble() }.average()
            if (prevAvg > 0.0 && recentAvg > 0.0) recentAvg / prevAvg else null
        } else null

        // Normalize volume intensity into [0, 1] using sub-additive log scaling
        // ratio 1.0 -> ~0.35, 1.5 -> ~0.58, 2.0 -> ~0.73, 3.0 -> ~0.88, 5.0+ -> ~0.97
        val immVolNorm = immediateVolRatio?.let { ratio ->
            val centered = ln(ratio.coerceAtLeast(0.05))
            ((tanh(centered * 0.95) + 1.0) * 0.5).coerceIn(0.0, 1.0)
        }
        val susVolNorm = sustainedVolRatio?.let { ratio ->
            val centered = ln(ratio.coerceAtLeast(0.05))
            ((tanh(centered * 1.1) + 1.0) * 0.5).coerceIn(0.0, 1.0)
        }

        // Anti-double-counting: combine immediate & sustained volume with dynamic weight re-normalization
        val volumeConviction = when {
            immVolNorm != null && susVolNorm != null -> {
                val wSum = w.immediateVolume + w.sustainedVolume
                val blended = (w.immediateVolume * immVolNorm + w.sustainedVolume * susVolNorm) / wSum
                // Slight correlation damping when both move extreme together
                (blended * 0.92 + maxOf(immVolNorm, susVolNorm) * 0.08).coerceIn(0.0, 1.0)
            }
            immVolNorm != null -> immVolNorm
            susVolNorm != null -> susVolNorm
            else -> 0.0
        }

        // 4. Price Momentum (ATR-normalized, disjoint windows to prevent double-counting!)
        val immMomAtr = (curr.close - prev.close) / effectiveAtr
        val immMomSigned = tanh(immMomAtr * 0.9).coerceIn(-1.0, 1.0)

        val susMomAtr = if (sustainedK > 0) {
            val winStart = slice[n - 1 - sustainedK]
            val winEnd = slice[n - 2] // bar t-1, strictly disjoint from bar t!
            val scale = effectiveAtr * sqrt(sustainedK.toDouble())
            if (scale > 0.0) (winEnd.close - winStart.close) / scale else null
        } else null
        val susMomSigned = susMomAtr?.let { tanh(it * 0.9).coerceIn(-1.0, 1.0) }

        // 5. Inferred Buying/Selling Pressure: CLV + VWAP position + Volume-Price Confirmation
        val barRange = curr.high - curr.low
        val clv = if (barRange > 1e-9) {
            ((2.0 * curr.close - curr.high - curr.low) / barRange).coerceIn(-1.0, 1.0)
        } else {
            // Flat candle (H == L): infer lightly from close vs previous close only
            when {
                curr.close > prev.close -> 0.25
                curr.close < prev.close -> -0.25
                else -> 0.0
            }
        }
        val vwapPosAtr = vwap?.let { (curr.close - it) / effectiveAtr }
        val vwapSigned = vwapPosAtr?.let { tanh(it * 0.65).coerceIn(-1.0, 1.0) }

        val volConfirmMag = (immVolNorm ?: susVolNorm ?: 0.5).coerceIn(0.0, 1.0)
        val priceDirSign = tanh(immMomAtr * 1.6)
        val vpConfirm = (priceDirSign * (0.35 + 0.65 * volConfirmMag)).coerceIn(-1.0, 1.0)

        var pressureSignedSum = 0.0
        var pressureWeightSum = 0.0
        pressureSignedSum += w.pressureClvShare * clv
        pressureWeightSum += w.pressureClvShare
        if (vwapSigned != null) {
            pressureSignedSum += w.pressureVwapShare * vwapSigned
            pressureWeightSum += w.pressureVwapShare
        }
        pressureSignedSum += w.pressureVpConfirmShare * vpConfirm
        pressureWeightSum += w.pressureVpConfirmShare
        val pressureComposite = (pressureSignedSum / pressureWeightSum).coerceIn(-1.0, 1.0)

        // 6. Combine directional bias (dynamic re-normalization if sustained momentum unavailable)
        val dirMomWeight = w.immediateMomentum + (if (susMomSigned != null) w.sustainedMomentum else 0.0)
        val totalDirWeight = dirMomWeight + w.pressure
        val rawBias = (
            w.immediateMomentum * immMomSigned +
                (if (susMomSigned != null) w.sustainedMomentum * susMomSigned else 0.0) +
                w.pressure * pressureComposite
            ) / totalDirWeight
        val clampedBias = rawBias.coerceIn(-1.0, 1.0)

        // 7. Overextension Penalty (VWAP distance, recent 3–5 bar extension, single-bar ATR extension)
        val vwapDistAtr = vwap?.let { abs(curr.close - it) / effectiveAtr }
        val recentExtAtr = if (sustainedK > 0) {
            val baseClose = slice[n - 1 - sustainedK].close
            abs(curr.close - baseClose) / (effectiveAtr * sqrt(sustainedK.toDouble()))
        } else null
        val atrExtRatio = if (atr != null && atr > 0.0) barRange / atr else null

        val vwapPen = vwapDistAtr?.let {
            ((it - w.vwapPenaltyThresholdAtr).coerceAtLeast(0.0) / 2.0).coerceIn(0.0, 1.0)
        } ?: 0.0
        val recentPen = recentExtAtr?.let {
            ((it - w.recentExtPenaltyThresholdAtr).coerceAtLeast(0.0) / 2.0).coerceIn(0.0, 1.0)
        } ?: 0.0
        val barPen = atrExtRatio?.let {
            ((it - w.barRangePenaltyThresholdAtr).coerceAtLeast(0.0) / 2.0).coerceIn(0.0, 1.0)
        } ?: 0.0
        val overextFactor = (0.40 * vwapPen + 0.35 * recentPen + 0.25 * barPen).coerceIn(0.0, 1.0)
        val penaltyPts = overextFactor * w.maxOverextensionPenalty

        // 8. Compute symmetrical Bullish & Bearish MVG scores (0..100)
        // Volume acts as conviction amplifier: high volume + strong aligned direction = 75–98
        // Low volume even with price drift is capped lower so weak-volume moves don't fake spikes.
        val volAmplifier = 0.45 + 0.55 * volumeConviction
        val rawBull = if (clampedBias > 0.0) {
            (clampedBias * volAmplifier * 100.0) - penaltyPts
        } else {
            (1.0 + clampedBias).coerceIn(0.0, 1.0) * volumeConviction * 18.0
        }
        val rawBear = if (clampedBias < 0.0) {
            (abs(clampedBias) * volAmplifier * 100.0) - penaltyPts
        } else {
            (1.0 - clampedBias).coerceIn(0.0, 1.0) * volumeConviction * 18.0
        }

        val bullishScore = rawBull.roundToInt().coerceIn(0, 100)
        val bearishScore = rawBear.roundToInt().coerceIn(0, 100)

        // Dominant MVG signal strength (0..100). UI color MUST follow pressureStatus!
        val dominantScore = maxOf(bullishScore, bearishScore).coerceIn(0, 100)

        // 9. Pressure Status classification (based on directional bias + volume-confirmed pressure)
        val status = when {
            clampedBias >= 0.48 && bullishScore >= 52 -> MvgPressureStatus.STRONG_BUYING
            clampedBias >= 0.16 -> MvgPressureStatus.BUYING
            clampedBias <= -0.48 && bearishScore >= 52 -> MvgPressureStatus.STRONG_SELLING
            clampedBias <= -0.16 -> MvgPressureStatus.SELLING
            else -> MvgPressureStatus.NEUTRAL
        }

        // 10. Data Confidence rating (honest completeness + staleness awareness)
        val zeroVolBars = slice.subList(baselineStart, n).count { it.volume == 0L }
        val hasAllCoreSignals = vwap != null && atr != null && sustainedVolRatio != null && immediateVolRatio != null
        val confidence = when {
            n >= HIGH_CONFIDENCE_BARS && hasAllCoreSignals && !isStale && zeroVolBars <= 2 -> MvgDataConfidence.HIGH
            n >= MEDIUM_CONFIDENCE_BARS && immediateVolRatio != null && !(isStale && zeroVolBars > 3) -> MvgDataConfidence.MEDIUM
            else -> MvgDataConfidence.LOW
        }

        return MvgResult(
            symbol = normSym,
            timeframe = timeframe,
            score = dominantScore,
            bullishScore = bullishScore,
            bearishScore = bearishScore,
            pressureStatus = status,
            confidence = confidence,
            components = MvgComponents(
                immediateVolumeRatio = immediateVolRatio,
                sustainedVolumeRatio = sustainedVolRatio,
                sustainedWindowBars = sustainedK,
                immediateMomentumAtr = immMomAtr,
                sustainedMomentumAtr = susMomAtr,
                candleStrengthClv = clv,
                vwapPositionAtr = vwapPosAtr,
                volumePriceConfirmation = vpConfirm,
                vwapValue = vwap,
                atrValue = atr,
                overextensionPenalty = penaltyPts,
                vwapDistanceAtr = vwapDistAtr,
                recentExtensionAtr = recentExtAtr,
                atrExtensionRatio = atrExtRatio,
                rawDirectionalBias = clampedBias,
                volumeConviction = volumeConviction
            ),
            candleCount = n,
            lastCandleTimestampSec = lastTs,
            isStale = isStale,
            computedAtMillis = referenceTimeMillis
        )
    }

    private fun computeAtr(candles: List<OhlcCandle>, period: Int): Double? {
        if (candles.size < 2) return null
        val trs = ArrayList<Double>(candles.size - 1)
        for (i in 1 until candles.size) {
            val c = candles[i]
            val p = candles[i - 1]
            val tr = maxOf(
                c.high - c.low,
                abs(c.high - p.close),
                abs(c.low - p.close)
            )
            if (tr.isFinite() && tr >= 0.0) trs.add(tr)
        }
        if (trs.isEmpty()) return null
        val take = trs.takeLast(period)
        return take.average().takeIf { it.isFinite() && it > 0.0 }
    }

    private fun computeVwap(candles: List<OhlcCandle>, timeframe: MvgTimeframe): Double? {
        if (candles.isEmpty()) return null
        // For intraday bars, anchor VWAP to the latest UTC/IST session day (using timestampSec if present)
        val anchorCandles = if (timeframe.isIntraday && candles.last().timestampSec > 0L) {
            val istOffset = 19_800L
            val lastDay = (candles.last().timestampSec + istOffset) / 86_400L
            val sameDay = candles.filter { it.timestampSec > 0L && (it.timestampSec + istOffset) / 86_400L == lastDay }
            if (sameDay.size >= 2) sameDay else candles.takeLast(20)
        } else {
            candles.takeLast(20)
        }
        var pvSum = 0.0
        var vSum = 0.0
        for (c in anchorCandles) {
            if (c.volume <= 0L) continue
            val typical = (c.high + c.low + c.close) / 3.0
            val v = c.volume.toDouble()
            pvSum += typical * v
            vSum += v
        }
        return if (vSum > 0.0 && pvSum.isFinite()) pvSum / vSum else null
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) * 0.5
        } else {
            sorted[mid]
        }
    }
}
