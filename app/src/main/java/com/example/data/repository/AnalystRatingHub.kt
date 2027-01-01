package com.example.data.repository

import androidx.compose.runtime.Immutable
import com.example.data.local.AnalystRatingDao
import com.example.data.local.AnalystRatingEntity
import com.example.data.local.FastLocalStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Standardized analyst consensus rating buckets aligned with TradingView / Yahoo recommendation
 * scales (1.0 = Strong Buy ... 5.0 = Strong Sell).
 */
@Serializable
enum class AnalystRatingCode(
    val shortLabel: String,
    val badgeLabel: String,
    val estimatedBadgeLabel: String,
    val fullLabel: String,
    val rank: Int
) {
    STRONG_BUY("SB", "▲ SB", "eSB", "Strong Buy", 5),
    BUY("B", "B", "eB", "Buy", 4),
    HOLD("H", "H", "eH", "Hold / Neutral", 3),
    SELL("S", "S", "eS", "Sell", 2),
    STRONG_SELL("SS", "▼ SS", "eSS", "Strong Sell", 1)
}

/**
 * Single source of truth snapshot for a stock's analyst consensus rating.
 * Backed by Room (`analyst_rating_cache`) with a 24-hour refresh TTL and a 90-day freshness cutoff.
 */
@Immutable
@Serializable
data class AnalystRatingSnapshot(
    val symbol: String,
    val ratingCode: AnalystRatingCode,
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
    val lastAttemptedAtMillis: Long = 0L,
    val isEstimated: Boolean = false
) {
    val hasValidData: Boolean
        get() = isEstimated || totalAnalysts > 0 ||
            (recommendationMean != null && recommendationMean.isFinite() && recommendationMean in 1.0..5.0) ||
            (targetMeanPrice != null && targetMeanPrice.isFinite() && targetMeanPrice > 0.0)

    val combinedBuyCount: Int get() = (strongBuyCount + buyCount).coerceAtLeast(0)
    val combinedSellCount: Int get() = (strongSellCount + sellCount).coerceAtLeast(0)

    fun isFresh(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isEstimated) return true
        if (!hasValidData || updatedAtMillis <= 0L) return false
        val age = nowMillis - updatedAtMillis
        return age in 0L..AnalystRatingHub.MAX_FRESHNESS_AGE_MS
    }

    fun isStale(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (isEstimated) return false
        if (!hasValidData || updatedAtMillis <= 0L) return false
        return (nowMillis - updatedAtMillis) > AnalystRatingHub.MAX_FRESHNESS_AGE_MS
    }

    fun upsidePctAgainst(livePrice: Double?): Double? {
        val target = targetMeanPrice?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val price = livePrice?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        return ((target - price) / price) * 100.0
    }

    fun formattedUpdatedDate(): String {
        if (updatedAtMillis <= 0L) return "Unknown"
        return runCatching {
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US).format(Date(updatedAtMillis))
        }.getOrDefault("Unknown")
    }

    /**
     * Numeric sort score (higher = more bullish). External coverage ranks slightly above
     * estimated Portfolio fallback badges of the same tier so verified calls lead.
     */
    fun sortScore(): Double {
        val meanBonus = recommendationMean?.takeIf { it.isFinite() && it in 1.0..5.0 }
            ?.let { (5.0 - it) * 0.1 } ?: 0.0
        val coverageBias = if (isEstimated) -0.02 else 0.0
        return ratingCode.rank.toDouble() + meanBonus + coverageBias
    }
}

/**
 * Shared in-memory + Room-backed (`analyst_rating_cache`) hub for live analyst consensus ratings
 * across all tabs. Enforces a 24-hour refresh TTL per symbol while supporting instant manual
 * refresh on tap and keeping last known values on transient network errors.
 */
object AnalystRatingHub {
    const val REFRESH_TTL_MS: Long = 24L * 60L * 60L * 1000L
    const val MAX_FRESHNESS_AGE_MS: Long = 90L * 24L * 60L * 60L * 1000L
    private const val MAX_PERSISTED_ITEMS = 3000

    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    @Volatile
    private var ratingDao: AnalystRatingDao? = null

    @Volatile
    private var prefsStore: FastLocalStateStore? = null

    @Volatile
    private var loadedFromPrefs = false

    @Volatile
    private var loadedFromRoom = false

    @Volatile
    private var lastPersistMillis = 0L

    private val backingMap = ConcurrentHashMap<String, AnalystRatingSnapshot>()
    private val missAttemptMap = ConcurrentHashMap<String, Long>()
    private val _ratings = MutableStateFlow<Map<String, AnalystRatingSnapshot>>(emptyMap())
    val ratings: StateFlow<Map<String, AnalystRatingSnapshot>> = _ratings.asStateFlow()

    private val _refreshingSymbols = MutableStateFlow<Set<String>>(emptySet())
    val refreshingSymbols: StateFlow<Set<String>> = _refreshingSymbols.asStateFlow()

    fun setSymbolRefreshing(symbol: String, refreshing: Boolean) {
        val key = normalizeSymbol(symbol)
        if (key.isEmpty()) return
        val current = _refreshingSymbols.value
        val next = if (refreshing) current + key else current - key
        if (next != current) {
            _refreshingSymbols.value = next
        }
    }

    fun attachDao(dao: AnalystRatingDao) {
        ratingDao = dao
    }

    suspend fun hydrateFromRoom() {
        val dao = ratingDao ?: return
        if (loadedFromRoom) return
        loadedFromRoom = true
        runCatching {
            val now = System.currentTimeMillis()
            val entities = dao.getAllOnce()
            var changed = false
            for (entity in entities) {
                val snap = entity.toSnapshot()
                if (!snap.hasValidData && snap.lastAttemptedAtMillis > 0L) {
                    missAttemptMap[normalizeSymbol(snap.symbol)] = snap.lastAttemptedAtMillis
                    continue
                }
                if (snap.updatedAtMillis <= 0L) continue
                if (now - snap.updatedAtMillis > MAX_FRESHNESS_AGE_MS * 2L) continue
                val key = normalizeSymbol(snap.symbol)
                if (key.isNotEmpty() && mergeIntoBacking(key, snap)) {
                    changed = true
                }
            }
            if (changed) {
                _ratings.value = HashMap(backingMap)
            }
            // Migrate any pre-Room FastLocalStateStore items into Room silently
            if (entities.isEmpty() && backingMap.isNotEmpty()) {
                val toSave = backingMap.values.map { AnalystRatingEntity.fromSnapshot(it) }
                runCatching { dao.upsertAll(toSave) }
            }
        }
    }

    fun attachPreferencesStore(store: FastLocalStateStore) {
        prefsStore = store
        if (!loadedFromPrefs) {
            synchronized(this) {
                if (!loadedFromPrefs) {
                    loadedFromPrefs = true
                    runCatching {
                        val raw = store.getAnalystRatingsJson() ?: return@runCatching
                        val decoded = json.decodeFromString<List<AnalystRatingSnapshot>>(raw)
                        val now = System.currentTimeMillis()
                        var added = 0
                        for (snap in decoded) {
                            if (!snap.hasValidData || snap.updatedAtMillis <= 0L) continue
                            if (now - snap.updatedAtMillis > MAX_FRESHNESS_AGE_MS * 2L) continue
                            val key = normalizeSymbol(snap.symbol)
                            if (key.isEmpty()) continue
                            if (mergeIntoBacking(key, snap)) added++
                        }
                        if (added > 0) {
                            _ratings.value = HashMap(backingMap)
                        }
                    }
                }
            }
        }
    }

    fun needsLiveRefresh(symbol: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val key = normalizeSymbol(symbol)
        if (key.isEmpty()) return false
        val existing = resolve(backingMap, key)
        if (existing != null && !existing.isEstimated) {
            val age = nowMillis - existing.updatedAtMillis
            if (age in 0L..REFRESH_TTL_MS && existing.sourceName.contains("Yahoo", ignoreCase = true)) {
                return false
            }
            val attemptAge = nowMillis - existing.lastAttemptedAtMillis
            if (existing.lastAttemptedAtMillis > 0L && attemptAge in 0L..REFRESH_TTL_MS) {
                return false
            }
        }
        val lastMiss = missAttemptMap[key] ?: missAttemptMap[key.substringBefore('.')] ?: 0L
        if (lastMiss > 0L && (nowMillis - lastMiss) in 0L..REFRESH_TTL_MS) {
            return false
        }
        return true
    }

    fun recordCoverageMiss(symbol: String, nowMillis: Long = System.currentTimeMillis()) {
        val key = normalizeSymbol(symbol)
        if (key.isEmpty()) return
        missAttemptMap[key] = nowMillis
        val base = key.substringBefore('.')
        if (base.isNotEmpty()) missAttemptMap[base] = nowMillis
        val dao = ratingDao
        if (dao != null && backingMap[key] == null) {
            ioScope.launch {
                runCatching {
                    val existing = dao.getBySymbol(key)
                    if (existing != null) {
                        dao.upsert(existing.copy(lastAttemptedAtMillis = nowMillis))
                    } else {
                        dao.upsert(
                            AnalystRatingEntity(
                                symbol = key,
                                ratingCode = AnalystRatingCode.HOLD.name,
                                recommendationMean = null,
                                targetMeanPrice = null,
                                totalAnalysts = 0,
                                sourceName = "No External Coverage",
                                updatedAtMillis = 0L,
                                lastAttemptedAtMillis = nowMillis
                            )
                        )
                    }
                }
            }
        }
    }

    private val dirtyFlag = AtomicBoolean(false)

    /**
     * O(1) non-publishing write used inside tight scanner row loops; follow with [flushStaged]
     * once per chunk/batch to avoid O(N²) StateFlow map copies.
     */
    fun stage(snap: AnalystRatingSnapshot) {
        if (!snap.hasValidData || snap.updatedAtMillis <= 0L) return
        val key = normalizeSymbol(snap.symbol)
        if (key.isEmpty()) return
        if (mergeIntoBacking(key, snap)) {
            dirtyFlag.set(true)
        }
    }

    fun flushStaged(forcePersist: Boolean = false) {
        if (!dirtyFlag.compareAndSet(true, false)) return
        _ratings.value = HashMap(backingMap)
        persistIfNeeded(forcePersist)
    }

    private fun mergeIntoBacking(key: String, snap: AnalystRatingSnapshot): Boolean {
        val existing = backingMap[key]
        val shouldReplace = when {
            existing == null -> true
            snap.sourceName.contains("Yahoo", ignoreCase = true) &&
                !existing.sourceName.contains("Yahoo", ignoreCase = true) -> true
            snap.updatedAtMillis > existing.updatedAtMillis + 60_000L -> {
                val keepDetailed = existing.sourceName.contains("Yahoo", ignoreCase = true) &&
                    existing.totalAnalysts > 0 &&
                    !snap.sourceName.contains("Yahoo", ignoreCase = true) &&
                    (snap.updatedAtMillis - existing.updatedAtMillis) < REFRESH_TTL_MS
                !keepDetailed
            }
            existing.totalAnalysts == 0 && snap.totalAnalysts > 0 -> true
            existing.targetMeanPrice == null && snap.targetMeanPrice != null -> true
            else -> false
        }
        if (shouldReplace) {
            backingMap[key] = snap.copy(symbol = key, isEstimated = false)
            missAttemptMap.remove(key)
            return true
        }
        return false
    }

    fun upsertAll(items: List<AnalystRatingSnapshot>, forcePersist: Boolean = false) {
        if (items.isEmpty()) return
        val accepted = ArrayList<AnalystRatingSnapshot>(items.size)
        for (snap in items) {
            if (!snap.hasValidData || snap.updatedAtMillis <= 0L) continue
            val key = normalizeSymbol(snap.symbol)
            if (key.isEmpty()) continue
            if (mergeIntoBacking(key, snap)) {
                backingMap[key]?.let { accepted.add(it) }
            }
        }
        if (accepted.isNotEmpty()) {
            dirtyFlag.set(false)
            _ratings.value = HashMap(backingMap)
            persistToRoom(accepted)
            persistIfNeeded(forcePersist)
        }
    }

    private fun persistToRoom(items: List<AnalystRatingSnapshot>) {
        val dao = ratingDao ?: return
        ioScope.launch {
            runCatching {
                dao.upsertAll(items.map { AnalystRatingEntity.fromSnapshot(it) })
            }
        }
    }

    fun resolve(
        map: Map<String, AnalystRatingSnapshot>,
        symbol: String
    ): AnalystRatingSnapshot? {
        if (map.isEmpty() || symbol.isBlank()) return null
        val upper = symbol.trim().uppercase(Locale.US)
        map[upper]?.let { return it }
        val base = upper.substringBefore('.')
        if (base.isNotEmpty()) {
            map[base]?.let { return it }
            map["$base.NS"]?.let { return it }
            map["$base.BO"]?.let { return it }
        }
        return null
    }

    /**
     * Generates a clearly labeled muted fallback estimate (`eSB`/`eB`/`eH`/`eS`/`eSS`) strictly
     * for Portfolio stocks that genuinely have zero external analyst coverage.
     */
    fun estimateFromScores(
        symbol: String,
        ossScore: Int?,
        ts1dScore: Int?,
        nowMillis: Long = System.currentTimeMillis()
    ): AnalystRatingSnapshot? {
        val validOss = ossScore?.takeIf { it in 0..100 }
        val validTs = ts1dScore?.takeIf { it in 0..100 }
        if (validOss == null && validTs == null) return null
        val composite = when {
            validOss != null && validTs != null -> (validOss * 0.65) + (validTs * 0.35)
            validOss != null -> validOss.toDouble()
            else -> validTs!!.toDouble()
        }
        val code = when {
            composite >= 76.0 -> AnalystRatingCode.STRONG_BUY
            composite >= 60.0 -> AnalystRatingCode.BUY
            composite >= 45.0 -> AnalystRatingCode.HOLD
            composite >= 30.0 -> AnalystRatingCode.SELL
            else -> AnalystRatingCode.STRONG_SELL
        }
        val estimatedMean = (5.0 - (composite / 100.0) * 4.0).coerceIn(1.0, 5.0)
        return AnalystRatingSnapshot(
            symbol = normalizeSymbol(symbol),
            ratingCode = code,
            recommendationMean = (estimatedMean * 100.0).roundToInt() / 100.0,
            totalAnalysts = 0,
            sourceName = "Estimated (OSS + TS 1D)",
            updatedAtMillis = nowMillis,
            lastAttemptedAtMillis = nowMillis,
            isEstimated = true
        )
    }

    fun resolveFreshForSort(
        map: Map<String, AnalystRatingSnapshot>,
        symbol: String,
        nowMillis: Long = System.currentTimeMillis()
    ): AnalystRatingSnapshot? = resolve(map, symbol)?.takeIf { it.isFresh(nowMillis) }

    fun codeFromMean(mean: Double): AnalystRatingCode = when {
        mean <= 1.5 -> AnalystRatingCode.STRONG_BUY
        mean <= 2.5 -> AnalystRatingCode.BUY
        mean <= 3.5 -> AnalystRatingCode.HOLD
        mean <= 4.5 -> AnalystRatingCode.SELL
        else -> AnalystRatingCode.STRONG_SELL
    }

    fun fromTradingViewBatch(
        symbol: String,
        mark: Double?,
        strongBuy: Int,
        buy: Int,
        hold: Int,
        sell: Int,
        strongSell: Int,
        total: Int,
        fetchedAtMillis: Long,
        targetMeanPrice: Double? = null
    ): AnalystRatingSnapshot? {
        val safeMark = mark?.takeIf { it.isFinite() && it in 1.0..5.0 }
        val sumCounts = strongBuy + buy + hold + sell + strongSell
        val effectiveTotal = maxOf(total, sumCounts).coerceAtLeast(0)
        if (safeMark == null && effectiveTotal <= 0) return null
        val effectiveMean = safeMark ?: if (sumCounts > 0) {
            ((strongBuy * 1.0) + (buy * 2.0) + (hold * 3.0) + (sell * 4.0) + (strongSell * 5.0)) / sumCounts
        } else {
            null
        }
        val code = if (effectiveMean != null) codeFromMean(effectiveMean) else AnalystRatingCode.HOLD
        return AnalystRatingSnapshot(
            symbol = normalizeSymbol(symbol),
            ratingCode = code,
            recommendationMean = effectiveMean?.let { (it * 100.0).roundToInt() / 100.0 },
            targetMeanPrice = targetMeanPrice?.takeIf { it.isFinite() && it > 0.0 },
            strongBuyCount = strongBuy.coerceAtLeast(0),
            buyCount = buy.coerceAtLeast(0),
            holdCount = hold.coerceAtLeast(0),
            sellCount = sell.coerceAtLeast(0),
            strongSellCount = strongSell.coerceAtLeast(0),
            totalAnalysts = effectiveTotal,
            sourceName = "TradingView Consensus",
            updatedAtMillis = fetchedAtMillis,
            lastAttemptedAtMillis = fetchedAtMillis,
            isEstimated = false
        )
    }

    fun fromYahooQuoteSummary(
        symbol: String,
        recommendationKey: String?,
        recommendationMean: Double?,
        numberOfAnalystOpinions: Int,
        strongBuy: Int,
        buy: Int,
        hold: Int,
        sell: Int,
        strongSell: Int,
        fetchedAtMillis: Long,
        targetMeanPrice: Double? = null
    ): AnalystRatingSnapshot? {
        val safeMean = recommendationMean?.takeIf { it.isFinite() && it in 1.0..5.0 }
        val safeTarget = targetMeanPrice?.takeIf { it.isFinite() && it > 0.0 }
        val sumCounts = strongBuy + buy + hold + sell + strongSell
        val effectiveTotal = maxOf(numberOfAnalystOpinions, sumCounts).coerceAtLeast(0)
        val normKey = recommendationKey?.trim()?.lowercase(Locale.US).orEmpty()
        if (safeMean == null && effectiveTotal <= 0 && (normKey.isBlank() || normKey == "none")) {
            return null
        }
        val code = when {
            normKey == "strong_buy" || normKey == "strongbuy" -> AnalystRatingCode.STRONG_BUY
            normKey == "buy" -> AnalystRatingCode.BUY
            normKey == "hold" || normKey == "neutral" -> AnalystRatingCode.HOLD
            normKey == "underperform" || normKey == "sell" -> AnalystRatingCode.SELL
            normKey == "strong_sell" || normKey == "strongsell" -> AnalystRatingCode.STRONG_SELL
            safeMean != null -> codeFromMean(safeMean)
            sumCounts > 0 -> {
                val computedMean = ((strongBuy * 1.0) + (buy * 2.0) + (hold * 3.0) + (sell * 4.0) + (strongSell * 5.0)) / sumCounts
                codeFromMean(computedMean)
            }
            else -> return null
        }
        val finalMean = safeMean ?: if (sumCounts > 0) {
            ((strongBuy * 1.0) + (buy * 2.0) + (hold * 3.0) + (sell * 4.0) + (strongSell * 5.0)) / sumCounts
        } else {
            null
        }
        return AnalystRatingSnapshot(
            symbol = normalizeSymbol(symbol),
            ratingCode = code,
            recommendationMean = finalMean?.let { (it * 100.0).roundToInt() / 100.0 },
            targetMeanPrice = safeTarget,
            strongBuyCount = strongBuy.coerceAtLeast(0),
            buyCount = buy.coerceAtLeast(0),
            holdCount = hold.coerceAtLeast(0),
            sellCount = sell.coerceAtLeast(0),
            strongSellCount = strongSell.coerceAtLeast(0),
            totalAnalysts = effectiveTotal,
            sourceName = "Yahoo Finance Consensus",
            updatedAtMillis = fetchedAtMillis,
            lastAttemptedAtMillis = fetchedAtMillis,
            isEstimated = false
        )
    }

    private fun persistIfNeeded(force: Boolean) {
        val store = prefsStore ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastPersistMillis < 3_000L) return
        lastPersistMillis = now
        val dao = ratingDao
        if (dao != null) {
            ioScope.launch {
                runCatching {
                    val trimmed = backingMap.values
                        .sortedByDescending { it.updatedAtMillis }
                        .take(MAX_PERSISTED_ITEMS)
                    dao.upsertAll(trimmed.map { AnalystRatingEntity.fromSnapshot(it) })
                }
            }
        }
        runCatching {
            val trimmed = backingMap.values
                .sortedByDescending { it.updatedAtMillis }
                .take(MAX_PERSISTED_ITEMS)
            store.saveAnalystRatingsJson(json.encodeToString(trimmed))
        }
    }

    private fun normalizeSymbol(symbol: String): String = symbol.trim().uppercase(Locale.US)
}
