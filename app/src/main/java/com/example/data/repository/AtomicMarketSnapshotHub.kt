package com.example.data.repository

import androidx.compose.runtime.Immutable
import com.example.domain.indicator.MvgSymbolSnapshot
import com.example.domain.indicator.StockScores
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.OhlcCandle
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Single atomic immutable snapshot consumed simultaneously across ALL Table Views
 * (Screener, Master Quality Screener, Dynamic Setups, Portfolio, Watchlist,
 * New Stocks Watchlist, Peer Comparison) so prices, TS, MVG, Unified Scores,
 * and cached 52W High/Low ranges update together on the exact same frame.
 */
@Immutable
data class AtomicMarketSnapshot(
    val liveQuotes: Map<String, LiveQuoteSnapshot> = emptyMap(),
    val hubScores: Map<String, TechnicalScoreResult> = emptyMap(),
    val vgResults: Map<String, VolumeGainerResult> = emptyMap(),
    val unifiedVgResults: Map<String, UnifiedVolumeGainerSnapshot> = emptyMap(),
    val mvgResults: Map<String, MvgSymbolSnapshot> = emptyMap(),
    val unifiedScores: Map<String, StockScores> = emptyMap(),
    val ranges52W: Map<String, Cached52WeekRange> = emptyMap(),
    val dataVersion: Long = 0L
)

@Immutable
data class Cached52WeekRange(
    val high52W: Double,
    val low52W: Double,
    val updatedAtMillis: Long = 0L
)

/**
 * Shared single-source-of-truth invalidation & atomic snapshot hub driving all
 * tables and screeners with zero extra network calls.
 */
object AtomicMarketSnapshotHub {

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> }
    )

    private val dataVersionFlow = MutableStateFlow(0L)
    private val rangesLock = Any()
    private val ranges52WCache = ConcurrentHashMap<String, Cached52WeekRange>(512)
    private val _ranges52W = MutableStateFlow<Map<String, Cached52WeekRange>>(emptyMap())
    val ranges52W: StateFlow<Map<String, Cached52WeekRange>> = _ranges52W

    private fun normalize(rawSymbol: String): String {
        var s = rawSymbol.trim().uppercase(Locale.US)
        if (s.startsWith("NSE:")) s = s.removePrefix("NSE:")
        else if (s.startsWith("BSE:")) s = s.removePrefix("BSE:")
        s = s.trim()
        if (s.endsWith(".NS")) s = s.removeSuffix(".NS")
        else if (s.endsWith(".BO")) s = s.removeSuffix(".BO")
        if (s.endsWith("-EQ")) s = s.removeSuffix("-EQ")
        return s.trim()
    }

    /**
     * Publishes a freshly observed 52W High/Low range derived from cached 1Y daily candles
     * or quote metadata. Never overwrites a wider valid range with narrower partial data.
     */
    fun record52WeekRange(
        symbol: String,
        high52W: Double,
        low52W: Double,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (merge52WeekRange(symbol, high52W, low52W, updatedAtMillis)) {
            synchronized(rangesLock) {
                _ranges52W.value = HashMap(ranges52WCache)
            }
            notifyDataUpdated()
        }
    }

    /**
     * Batch-merges 52W High/Low ranges and publishes at most ONE immutable map snapshot
     * and ONE version increment instead of one per symbol.
     */
    fun record52WeekRangesBatch(
        entries: List<Triple<String, Double, Double>>,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (entries.isEmpty()) return
        var anyChanged = false
        for ((symbol, high52W, low52W) in entries) {
            if (merge52WeekRange(symbol, high52W, low52W, updatedAtMillis)) {
                anyChanged = true
            }
        }
        if (anyChanged) {
            synchronized(rangesLock) {
                _ranges52W.value = HashMap(ranges52WCache)
            }
            notifyDataUpdated()
        }
    }

    private fun merge52WeekRange(
        symbol: String,
        high52W: Double,
        low52W: Double,
        updatedAtMillis: Long
    ): Boolean {
        val norm = normalize(symbol)
        if (norm.isEmpty()) return false
        val validHigh = high52W.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val validLow = low52W.takeIf { it.isFinite() && it > 0.0 && it <= validHigh } ?: return false
        val existing = ranges52WCache[norm]
        if (existing != null && existing.high52W == validHigh && existing.low52W == validLow) {
            return false
        }
        val mergedHigh = if (existing != null && updatedAtMillis - existing.updatedAtMillis < 12 * 3600_000L) {
            maxOf(existing.high52W, validHigh)
        } else {
            validHigh
        }
        val mergedLow = if (existing != null && updatedAtMillis - existing.updatedAtMillis < 12 * 3600_000L) {
            minOf(existing.low52W, validLow)
        } else {
            validLow
        }
        val next = Cached52WeekRange(
            high52W = mergedHigh,
            low52W = mergedLow,
            updatedAtMillis = updatedAtMillis
        )
        if (existing == next) return false
        ranges52WCache[norm] = next
        return true
    }

    fun record52WeekRangeFromCandles(
        symbol: String,
        candles: List<OhlcCandle>,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (candles.isEmpty()) return
        val cutoffSec = (nowMillis / 1000L) - 366L * 86_400L
        var maxH = 0.0
        var minL = Double.POSITIVE_INFINITY
        var found = false
        for (c in candles) {
            if (c.timestampSec > 0L && c.timestampSec < cutoffSec) continue
            val h = c.high
            val l = c.low
            if (h.isFinite() && h > 0.0 && h > maxH) {
                maxH = h
                found = true
            }
            if (l.isFinite() && l > 0.0 && l < minL) {
                minL = l
                found = true
            }
        }
        if (found && maxH > 0.0 && minL.isFinite() && minL > 0.0 && minL <= maxH) {
            record52WeekRange(symbol, maxH, minL, nowMillis)
        }
    }

    fun resolve52WeekRange(
        map: Map<String, Cached52WeekRange>,
        symbol: String
    ): Cached52WeekRange? {
        if (map.isEmpty() || symbol.isBlank()) return null
        val norm = normalize(symbol)
        if (norm.isEmpty()) return null
        return map[norm] ?: map[symbol.trim().uppercase(Locale.US)]
    }

    /**
     * Triggers one atomic invalidation bump after QuoteHub / Room / candle caches update.
     */
    fun notifyDataUpdated() {
        dataVersionFlow.update { it + 1L }
    }

    private data class CoreFlowTuple(
        val liveQuotes: Map<String, LiveQuoteSnapshot>,
        val hubScores: Map<String, TechnicalScoreResult>,
        val vgResults: Map<String, VolumeGainerResult>,
        val unifiedVgResults: Map<String, UnifiedVolumeGainerSnapshot>,
        val mvgResults: Map<String, MvgSymbolSnapshot>
    )

    val snapshot: StateFlow<AtomicMarketSnapshot> = combine(
        combine(
            QuoteHub.sharedLiveQuotes,
            TechnicalScoreHub.scores,
            VolumeGainerEngine.results,
            UnifiedVolumeGainerEngine.snapshots,
            MasterVolumeGainerHub.snapshots
        ) { live, hub, vg, uvg, mvg -> CoreFlowTuple(live, hub, vg, uvg, mvg) },
        UnifiedScoreEngine.scores,
        _ranges52W,
        dataVersionFlow
    ) { core, unified, ranges, version ->
        AtomicMarketSnapshot(
            liveQuotes = core.liveQuotes,
            hubScores = core.hubScores,
            vgResults = core.vgResults,
            unifiedVgResults = core.unifiedVgResults,
            mvgResults = core.mvgResults,
            unifiedScores = unified,
            ranges52W = ranges,
            dataVersion = version
        )
    }
        .conflate()
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = AtomicMarketSnapshot(
                liveQuotes = QuoteHub.sharedLiveQuotes.value,
                hubScores = TechnicalScoreHub.scores.value,
                vgResults = VolumeGainerEngine.results.value,
                unifiedVgResults = UnifiedVolumeGainerEngine.snapshots.value,
                mvgResults = MasterVolumeGainerHub.snapshots.value,
                unifiedScores = UnifiedScoreEngine.scores.value,
                ranges52W = _ranges52W.value,
                dataVersion = dataVersionFlow.value
            )
        )
}
