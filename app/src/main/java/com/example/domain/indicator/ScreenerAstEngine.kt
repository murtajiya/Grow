package com.example.domain.indicator

import com.example.domain.model.AstMatchMode
import com.example.domain.model.AstTimeframe
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CompareOp
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.domain.model.Operand
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.ScreenerNode
import java.util.Locale
import kotlin.math.abs

/**
 * Short-circuit recursive AST evaluation engine for [ScreenerNode] trees.
 *
 * Strictly zero extra network calls: reads ONLY already-cached Room/in-memory candles,
 * [UnifiedScoreEngine] snapshots, and live [IntradayStock] / QuoteHub data.
 */
object ScreenerAstEngine {

    /**
     * Evaluates [node] against [snapshot].
     *
     * Returns `null` when [node.isActive] is `false` OR when a [ScreenerNode.Group] has
     * 0 active children (so disabled/empty groups are cleanly skipped by parent combinators).
     */
    private const val MAX_AST_DEPTH = 16

    fun evaluate(
        node: ScreenerNode,
        snapshot: IntradayStock,
        liveCandleMode: Boolean = true,
        scoresSnapshot: Map<String, StockScores>? = null
    ): Boolean? = evaluateInternal(node, snapshot, liveCandleMode, scoresSnapshot, depth = 0)

    private fun evaluateInternal(
        node: ScreenerNode,
        snapshot: IntradayStock,
        liveCandleMode: Boolean,
        scoresSnapshot: Map<String, StockScores>?,
        depth: Int
    ): Boolean? {
        if (!node.isActive || depth > MAX_AST_DEPTH) return null
        return when (node) {
            is ScreenerNode.Rule -> evaluateRule(node, snapshot, liveCandleMode, scoresSnapshot)
            is ScreenerNode.Group -> evaluateGroup(node, snapshot, liveCandleMode, scoresSnapshot, depth)
        }
    }

    private fun evaluateGroup(
        group: ScreenerNode.Group,
        snapshot: IntradayStock,
        liveCandleMode: Boolean,
        scoresSnapshot: Map<String, StockScores>?,
        depth: Int
    ): Boolean? {
        val activeChildren = group.children.filter { it.isActive }
        if (activeChildren.isEmpty()) return null

        val mode = group.matchMode
        var evaluatedCount = 0
        var trueCount = 0
        val requiredN = group.minMatches.coerceAtLeast(1)

        for (index in activeChildren.indices) {
            val child = activeChildren[index]
            val result = evaluateInternal(child, snapshot, liveCandleMode, scoresSnapshot, depth + 1) ?: continue
            evaluatedCount++
            if (result) trueCount++

            when (mode) {
                AstMatchMode.ALL -> {
                    // Short-circuit on first false
                    if (!result) return false
                }
                AstMatchMode.ANY -> {
                    // Short-circuit on first true
                    if (result) return true
                }
                AstMatchMode.NONE -> {
                    // Short-circuit on first true
                    if (result) return false
                }
                AstMatchMode.AT_LEAST_N -> {
                    val remainingUpperBound = activeChildren.size - 1 - index
                    if (trueCount >= requiredN) return true
                    if (trueCount + remainingUpperBound < requiredN) return false
                }
            }
        }

        if (evaluatedCount == 0) return null
        return when (mode) {
            AstMatchMode.ALL -> true
            AstMatchMode.ANY -> false
            AstMatchMode.NONE -> true
            AstMatchMode.AT_LEAST_N -> trueCount >= requiredN.coerceAtMost(evaluatedCount)
        }
    }

    private fun evaluateRule(
        rule: ScreenerNode.Rule,
        snapshot: IntradayStock,
        liveCandleMode: Boolean,
        scoresSnapshot: Map<String, StockScores>?
    ): Boolean? {
        // Legacy wrapped condition instances preserve 100% existing evaluation fidelity
        val legacy = rule.legacyInstance
        if (legacy != null) {
            return runCatching {
                ScreenerEvaluator.evaluateConditionInstance(snapshot, legacy.copy(enabled = true))
            }.getOrDefault(false)
        }

        // Text attribute comparison (Symbol / Sector)
        val leftText = resolveTextOperand(rule.left, snapshot)
        if (leftText != null) {
            val rightText = resolveTextOperand(rule.right, snapshot) ?: return false
            val eq = leftText.trim().equals(rightText.trim(), ignoreCase = true)
            return when (rule.operator) {
                CompareOp.EQ -> eq
                CompareOp.NEQ -> !eq
                else -> eq
            }
        }

        val leftVal = evaluateOperand(rule.left, snapshot, liveCandleMode, scoresSnapshot, extraOffset = 0)
            ?: return false
        val rightVal = evaluateOperand(rule.right, snapshot, liveCandleMode, scoresSnapshot, extraOffset = 0)
            ?: return false
        if (!leftVal.isFinite() || !rightVal.isFinite()) return false

        return when (rule.operator) {
            CompareOp.GT -> leftVal > rightVal
            CompareOp.GTE -> leftVal >= rightVal
            CompareOp.LT -> leftVal < rightVal
            CompareOp.LTE -> leftVal <= rightVal
            CompareOp.EQ -> abs(leftVal - rightVal) <= 1e-6
            CompareOp.NEQ -> abs(leftVal - rightVal) > 1e-6
            CompareOp.CROSSES_ABOVE -> {
                val prevLeft = evaluateOperand(rule.left, snapshot, liveCandleMode, scoresSnapshot, extraOffset = 1)
                    ?: return false
                val prevRight = evaluateOperand(rule.right, snapshot, liveCandleMode, scoresSnapshot, extraOffset = 1)
                    ?: return false
                prevLeft <= prevRight && leftVal > rightVal
            }
            CompareOp.CROSSES_BELOW -> {
                val prevLeft = evaluateOperand(rule.left, snapshot, liveCandleMode, scoresSnapshot, extraOffset = 1)
                    ?: return false
                val prevRight = evaluateOperand(rule.right, snapshot, liveCandleMode, scoresSnapshot, extraOffset = 1)
                    ?: return false
                prevLeft >= prevRight && leftVal < rightVal
            }
        }
    }

    fun evaluateOperand(
        operand: Operand,
        snapshot: IntradayStock,
        liveCandleMode: Boolean = true,
        scoresSnapshot: Map<String, StockScores>? = null,
        extraOffset: Int = 0
    ): Double? = when (operand) {
        is Operand.Constant -> operand.value.takeIf { it.isFinite() }
        is Operand.TextValue -> null
        is Operand.Indicator -> resolveIndicatorValue(
            key = operand.key,
            timeframe = operand.timeframe,
            offset = (operand.offset + extraOffset).coerceAtLeast(0),
            params = operand.params,
            snapshot = snapshot,
            liveCandleMode = liveCandleMode,
            scoresSnapshot = scoresSnapshot
        )
        is Operand.CustomFormula -> evaluateFormula(
            expression = operand.expression,
            timeframe = operand.timeframe,
            offset = extraOffset.coerceAtLeast(0),
            snapshot = snapshot,
            liveCandleMode = liveCandleMode,
            scoresSnapshot = scoresSnapshot
        )
    }

    private fun resolveTextOperand(operand: Operand, snapshot: IntradayStock): String? = when (operand) {
        is Operand.TextValue -> operand.value
        is Operand.Indicator -> when (operand.key.trim().lowercase(Locale.US)) {
            "symbol" -> snapshot.metadata.symbol
            "sector" -> snapshot.metadata.sector
            else -> null
        }
        else -> null
    }

    private fun resolveCandles(
        snapshot: IntradayStock,
        timeframe: AstTimeframe
    ): List<OhlcCandle> {
        if (timeframe == AstTimeframe.LATEST) return snapshot.candles
        val chartTf = timeframe.toChartTimeframe()
        if (chartTf != null) {
            snapshot.candlesByTimeframe[chartTf]?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val piTf = timeframe.toPriceIndicatorTimeframe()
        val resampled = PriceIndicatorCalculator.candlesForTimeframe(
            stock = snapshot,
            timeframe = piTf,
            useIncompleteCandle = true
        )
        if (resampled.isNotEmpty()) return resampled
        if (chartTf == ChartTimeframe.M15 && snapshot.candles.isNotEmpty()) return snapshot.candles
        return emptyList()
    }

    private fun candleAtOffset(
        candles: List<OhlcCandle>,
        offset: Int,
        liveCandleMode: Boolean
    ): OhlcCandle? {
        if (candles.isEmpty()) return null
        val baseShift = if (liveCandleMode || candles.size < 2) 0 else 1
        val idx = candles.lastIndex - baseShift - offset
        return candles.getOrNull(idx)
    }

    private fun resolveIndicatorValue(
        key: String,
        timeframe: AstTimeframe,
        offset: Int,
        params: List<Double>,
        snapshot: IntradayStock,
        liveCandleMode: Boolean,
        scoresSnapshot: Map<String, StockScores>?
    ): Double? {
        val k = key.trim().lowercase(Locale.US)
        val effectiveScoresMap = scoresSnapshot ?: UnifiedScoreEngine.scores.value
        val unified = UnifiedScoreEngine.resolve(effectiveScoresMap, snapshot.metadata.symbol)
        val candles = resolveCandles(snapshot, timeframe)
        val candle = candleAtOffset(candles, offset, liveCandleMode)
        val period = (params.firstOrNull()?.toInt() ?: defaultPeriodFor(k)).coerceIn(1, 500)

        return when (k) {
            "market_cap", "mcap" -> snapshot.metadata.marketCapCr.toDouble().takeIf { it > 0.0 }
            "ltp" -> snapshot.lastPrice.takeIf { it.isFinite() && it > 0.0 }
            "change_pct" -> snapshot.changePercent.takeIf { it.isFinite() }
            "prev_close" -> snapshot.previousClose.takeIf { it.isFinite() && it > 0.0 }
            "close" -> when {
                candle != null -> candle.close.takeIf { it.isFinite() && it > 0.0 }
                offset == 0 -> snapshot.lastPrice.takeIf { it.isFinite() && it > 0.0 }
                else -> null
            }
            "open" -> when {
                candle != null -> candle.open.takeIf { it.isFinite() && it > 0.0 }
                offset == 0 -> snapshot.openPrice.takeIf { it.isFinite() && it > 0.0 }
                else -> null
            }
            "high" -> when {
                candle != null -> candle.high.takeIf { it.isFinite() && it > 0.0 }
                offset == 0 -> snapshot.dayHigh.takeIf { it.isFinite() && it > 0.0 }
                else -> null
            }
            "low" -> when {
                candle != null -> candle.low.takeIf { it.isFinite() && it > 0.0 }
                offset == 0 -> snapshot.dayLow.takeIf { it.isFinite() && it > 0.0 }
                else -> null
            }
            "volume", "vol" -> when {
                candle != null -> candle.volume.toDouble().takeIf { it.isFinite() && it >= 0.0 }
                offset == 0 -> snapshot.volume.toDouble().takeIf { it >= 0.0 }
                offset == 1 && snapshot.oneDayAgoVolume > 0L -> snapshot.oneDayAgoVolume.toDouble()
                else -> null
            }
            "vwap" -> snapshot.technicals.vwapSeries.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            "ema" -> computeEmaAtOffset(candles, period, offset, liveCandleMode)
                ?: if (period == 20 && offset == 0) snapshot.technicals.ema20Series.lastOrNull() else null
                ?: if (period == 50 && offset == 0) snapshot.technicals.ema50Series.lastOrNull() else null
            "sma" -> computeSmaAtOffset(candles, period, offset, liveCandleMode)
            "vol_sma" -> computeVolumeSmaAtOffset(candles, period, offset, liveCandleMode)
                ?: if (offset == 0 && snapshot.dailyWeekAvgVolume > 0L && timeframe == AstTimeframe.DAILY) {
                    snapshot.dailyWeekAvgVolume.toDouble()
                } else null
            "rsi" -> computeRsiAtOffset(candles, period, offset, liveCandleMode)
                ?: if (offset == 0 && period == 14) {
                    snapshot.technicals.rsi14.takeIf { it.isFinite() }
                } else null
            "macd" -> {
                if (candles.size < 26) null else {
                    val baseShift = if (liveCandleMode || candles.size < 2) 0 else 1
                    val idx = candles.lastIndex - baseShift - offset
                    if (idx !in candles.indices) null else {
                        TechnicalIndicators.computeMacdSeries(candles.map { it.close }).macdLine.getOrNull(idx)?.takeIf { it.isFinite() }
                    }
                }
            }
            "supertrend" -> {
                PriceIndicatorCalculator.computeReading(
                    stock = snapshot,
                    operand = com.example.domain.model.PriceIndicatorOperand(
                        source = com.example.domain.model.PriceIndicatorSource.SUPERTREND,
                        timeframe = timeframe.toPriceIndicatorTimeframe(),
                        candleOffset = offset
                    ),
                    useIncompleteCandle = liveCandleMode,
                    precomputedCandles = candles
                )?.current?.takeIf { it.isFinite() }
            }
            "ts" -> (unified?.tsScore ?: snapshot.technicals.technicalScore).toDouble()
            "fs" -> (unified?.fsScore ?: snapshot.fundamentalSummary.fundamentalScore).toDouble()
            "rs" -> unified?.rsScore?.toDouble()
            "ss" -> unified?.ssScore?.toDouble()
            "ms" -> unified?.msScore?.toDouble()
            "mas" -> unified?.masScore?.toDouble()
            "tot" -> unified?.totalScore?.toDouble()
            "f_pct" -> (unified?.ssSummary?.pdfQoqPct ?: snapshot.shareholdingPdf?.qoqChangePct)?.takeIf { it.isFinite() }
            "vg_1m" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.M1)?.toDouble()
            "vg_5m" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.M5)?.toDouble()
            "vg_10m" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.M10)?.toDouble()
            "vg_15m" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.M15)?.toDouble()
            "vg_30m" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.M30)?.toDouble()
            "vg_1h" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.H1)?.toDouble()
            "vg_1d" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.D1)?.toDouble()
            "vg_1w" -> com.example.data.repository.UnifiedVolumeGainerEngine.getScore(snapshot.metadata.symbol, com.example.data.repository.VgTimeframe.W1)?.toDouble()
            "down_52w_high" -> abs(snapshot.downFrom52WHighPercent).takeIf { it.isFinite() }
            "up_52w_low" -> snapshot.upFrom52WLowPercent.takeIf { it.isFinite() }
            "high_52w", "high52" -> snapshot.week52High.takeIf { it.isFinite() && it > 0.0 }
            "low_52w", "low52" -> snapshot.week52Low.takeIf { it.isFinite() && it > 0.0 }
            "return_1d" -> (unified?.rsSummary?.return1D ?: snapshot.returnSummary.return1D ?: snapshot.changePercent).takeIf { it.isFinite() }
            "return_1w" -> (unified?.rsSummary?.return1W ?: snapshot.returnSummary.return1W)?.takeIf { it.isFinite() }
            "return_1m" -> (unified?.rsSummary?.return1M ?: snapshot.returnSummary.return1M)?.takeIf { it.isFinite() }
            "return_3m" -> (unified?.rsSummary?.return3M ?: snapshot.returnSummary.return3M)?.takeIf { it.isFinite() }
            "return_6m" -> (unified?.rsSummary?.return6M ?: snapshot.returnSummary.return6M)?.takeIf { it.isFinite() }
            "return_1y" -> (unified?.rsSummary?.return1Y ?: snapshot.returnSummary.return1Y)?.takeIf { it.isFinite() }
            "return_3y" -> (unified?.rsSummary?.return3Y ?: snapshot.returnSummary.return3Y)?.takeIf { it.isFinite() }
            "return_5y" -> (unified?.rsSummary?.return5Y ?: snapshot.returnSummary.return5Y)?.takeIf { it.isFinite() }
            "pe" -> snapshot.metadata.fundamentals.peRatio.takeIf { it.isFinite() && it > 0.0 }
            "roe" -> snapshot.metadata.fundamentals.roePct.takeIf { it.isFinite() }
            "opm" -> snapshot.metadata.fundamentals.operatingMarginPct?.takeIf { it.isFinite() }
            "npm" -> snapshot.metadata.fundamentals.netMarginPct?.takeIf { it.isFinite() }
            "ebitda" -> snapshot.metadata.fundamentals.ebitdaMarginPct?.takeIf { it.isFinite() }
            else -> null
        }
    }

    private fun defaultPeriodFor(key: String): Int = when (key) {
        "rsi" -> 14
        else -> 20
    }

    private fun computeSmaAtOffset(
        candles: List<OhlcCandle>,
        period: Int,
        offset: Int,
        liveCandleMode: Boolean
    ): Double? {
        val baseShift = if (liveCandleMode || candles.size < 2) 0 else 1
        val endIdx = candles.lastIndex - baseShift - offset
        val startIdx = endIdx - period + 1
        if (startIdx < 0 || endIdx >= candles.size) return null
        var sum = 0.0
        for (i in startIdx..endIdx) {
            val c = candles[i].close
            if (!c.isFinite()) return null
            sum += c
        }
        return (sum / period.toDouble()).takeIf { it.isFinite() }
    }

    private fun computeVolumeSmaAtOffset(
        candles: List<OhlcCandle>,
        period: Int,
        offset: Int,
        liveCandleMode: Boolean
    ): Double? {
        val baseShift = if (liveCandleMode || candles.size < 2) 0 else 1
        val endIdx = candles.lastIndex - baseShift - offset
        val startIdx = endIdx - period + 1
        if (startIdx < 0 || endIdx >= candles.size) return null
        var sum = 0.0
        for (i in startIdx..endIdx) {
            sum += candles[i].volume.toDouble()
        }
        return (sum / period.toDouble()).takeIf { it.isFinite() }
    }

    private fun computeEmaAtOffset(
        candles: List<OhlcCandle>,
        period: Int,
        offset: Int,
        liveCandleMode: Boolean
    ): Double? {
        val baseShift = if (liveCandleMode || candles.size < 2) 0 else 1
        val endIdx = candles.lastIndex - baseShift - offset
        if (endIdx + 1 < period || endIdx >= candles.size) return null
        var sum = 0.0
        for (i in 0 until period) {
            val c = candles[i].close
            if (!c.isFinite()) return null
            sum += c
        }
        var ema = sum / period.toDouble()
        val k = 2.0 / (period + 1).toDouble()
        for (i in period..endIdx) {
            val c = candles[i].close
            if (!c.isFinite()) return null
            ema = (c - ema) * k + ema
        }
        return ema.takeIf { it.isFinite() }
    }

    private fun computeRsiAtOffset(
        candles: List<OhlcCandle>,
        period: Int,
        offset: Int,
        liveCandleMode: Boolean
    ): Double? {
        val baseShift = if (liveCandleMode || candles.size < 2) 0 else 1
        val endIdx = candles.lastIndex - baseShift - offset
        if (endIdx < period || endIdx >= candles.size) return null
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val delta = candles[i].close - candles[i - 1].close
            if (delta >= 0) gainSum += delta else lossSum -= delta
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        for (i in (period + 1)..endIdx) {
            val delta = candles[i].close - candles[i - 1].close
            val g = if (delta >= 0) delta else 0.0
            val l = if (delta < 0) -delta else 0.0
            avgGain = ((avgGain * (period - 1)) + g) / period
            avgLoss = ((avgLoss * (period - 1)) + l) / period
        }
        if (avgLoss == 0.0) return 100.0
        val rs = avgGain / avgLoss
        return (100.0 - (100.0 / (1.0 + rs))).takeIf { it.isFinite() }
    }

    /**
     * Safe recursive-descent arithmetic expression evaluator for [Operand.CustomFormula].
     * Supports `+ - * / ( )`, numeric literals, and market variable identifiers.
     * Example: `(close * volume) / 10000000` (PV in ₹ Cr).
     */
    fun evaluateFormula(
        expression: String,
        timeframe: AstTimeframe,
        offset: Int,
        snapshot: IntradayStock,
        liveCandleMode: Boolean = true,
        scoresSnapshot: Map<String, StockScores>? = null
    ): Double? {
        if (expression.isBlank()) return null
        val parser = FormulaParser(expression) { ident ->
            when (ident.lowercase(Locale.US)) {
                "ema20" -> resolveIndicatorValue("ema", timeframe, offset, listOf(20.0), snapshot, liveCandleMode, scoresSnapshot)
                "ema50" -> resolveIndicatorValue("ema", timeframe, offset, listOf(50.0), snapshot, liveCandleMode, scoresSnapshot)
                "sma20" -> resolveIndicatorValue("sma", timeframe, offset, listOf(20.0), snapshot, liveCandleMode, scoresSnapshot)
                "sma50" -> resolveIndicatorValue("sma", timeframe, offset, listOf(50.0), snapshot, liveCandleMode, scoresSnapshot)
                else -> resolveIndicatorValue(ident, timeframe, offset, emptyList(), snapshot, liveCandleMode, scoresSnapshot)
            }
        }
        return parser.parseExpressionOrNull()?.takeIf { it.isFinite() }
    }

    private class FormulaParser(
        private val input: String,
        private val resolveVar: (String) -> Double?
    ) {
        private var pos = 0
        private var depth = 0

        fun parseExpressionOrNull(): Double? {
            val result = parseAddSub() ?: return null
            skipWhitespace()
            return if (pos == input.length && result.isFinite()) result else null
        }

        private fun parseAddSub(): Double? {
            if (++depth > 32) return null
            return try {
                var left = parseMulDiv() ?: return null
                while (true) {
                    skipWhitespace()
                    val ch = input.getOrNull(pos) ?: break
                    if (ch == '+' || ch == '-') {
                        pos++
                        val right = parseMulDiv() ?: return null
                        left = if (ch == '+') left + right else left - right
                        if (!left.isFinite()) return null
                    } else break
                }
                left
            } finally {
                depth--
            }
        }

        private fun parseMulDiv(): Double? {
            var left = parseUnary() ?: return null
            while (true) {
                skipWhitespace()
                val ch = input.getOrNull(pos) ?: break
                if (ch == '*' || ch == '/') {
                    pos++
                    val right = parseUnary() ?: return null
                    if (ch == '/') {
                        if (abs(right) <= 1e-12) return null
                        left /= right
                    } else {
                        left *= right
                    }
                    if (!left.isFinite()) return null
                } else break
            }
            return left
        }

        private fun parseUnary(): Double? {
            if (++depth > 32) return null
            return try {
                skipWhitespace()
                val ch = input.getOrNull(pos) ?: return null
                if (ch == '+') {
                    pos++
                    return parseUnary()
                }
                if (ch == '-') {
                    pos++
                    return parseUnary()?.let { -it }
                }
                parsePrimary()
            } finally {
                depth--
            }
        }

        private fun parsePrimary(): Double? {
            skipWhitespace()
            val ch = input.getOrNull(pos) ?: return null
            if (ch == '(') {
                pos++
                val v = parseAddSub() ?: return null
                skipWhitespace()
                if (input.getOrNull(pos) != ')') return null
                pos++
                return v
            }
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
                return input.substring(start, pos).toDoubleOrNull()
            }
            if (ch.isLetter() || ch == '_') {
                val start = pos
                while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_')) pos++
                val name = input.substring(start, pos)
                return resolveVar(name)
            }
            return null
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }
    }
}
