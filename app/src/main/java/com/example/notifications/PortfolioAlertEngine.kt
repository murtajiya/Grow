package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.MarketPulseEventDao
import com.example.data.local.NotifiedNewsArticleDao
import com.example.data.local.NotifiedNewsArticleEntity
import com.example.data.local.PortfolioAlertRuleDao
import com.example.data.local.PortfolioAlertRuleEntity
import com.example.data.repository.MasterVolumeGainerHub
import com.example.data.repository.TechnicalScoreHub
import com.example.domain.indicator.MvgTimeframe
import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.TechnicalIndicators
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.OhlcCandle
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class PortfolioTriggeredAlert(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val triggerType: String,
    val reason: String,
    val currentPrice: Double,
    val detectedAtMillis: Long,
    val timeframeLabel: String = "",
    val candleTimestampSec: Long = 0L,
    val isHighPriority: Boolean = false
)

/**
 * Dedicated Portfolio-only entry/exit alert engine.
 *
 * Strictly evaluates **only** symbols currently in the user's Portfolio using already-cached
 * `QuoteHub`, `UnifiedScoreEngine`, price-confirmed `UnifiedVolumeGainerEngine`, and Room
 * `MarketPulseEventEntity` news rows — **zero extra network calls, zero extra polling**.
 */
object PortfolioAlertEngine {

    private const val TAG = "PortfolioAlertEngine"
    const val CHANNEL_ID = "stockpulse_portfolio_alerts_v1"
    private const val GROUP_KEY = "com.example.PORTFOLIO_ALERTS"
    private const val PREFS_NAME = "portfolio_alert_dedup_v1"
    private const val KEY_COOLDOWN_PREFIX = "cd_"
    private const val KEY_SEEN_NEWS_PREFIX = "news_"
    private const val KEY_MTF_CANDLE_KEYS = "mtf_candle_keys_v2"
    private const val MAX_STORED_COOLDOWNS = 400
    private const val MAX_STORED_CANDLE_KEYS = 600

    private val MONITORED_TIMEFRAMES: List<Pair<String, ChartTimeframe>> = listOf(
        "5m" to ChartTimeframe.M5,
        "10m" to ChartTimeframe.M10,
        "15m" to ChartTimeframe.M15,
        "30m" to ChartTimeframe.M30,
        "1h" to ChartTimeframe.H1,
        "1D" to ChartTimeframe.D1
    )

    private val SWING_AND_INTRADAY_MVG_TFS: List<MvgTimeframe> = listOf(
        MvgTimeframe.M15,
        MvgTimeframe.M30,
        MvgTimeframe.H1,
        MvgTimeframe.D1
    )

    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )

    private val _rulesBySymbol = MutableStateFlow<Map<String, PortfolioAlertRuleEntity>>(emptyMap())
    val rulesBySymbol: StateFlow<Map<String, PortfolioAlertRuleEntity>> = _rulesBySymbol.asStateFlow()

    @Volatile
    private var ruleDao: PortfolioAlertRuleDao? = null

    @Volatile
    private var newsDao: MarketPulseEventDao? = null

    @Volatile
    private var notifiedNewsDao: NotifiedNewsArticleDao? = null

    private val hydrated = AtomicBoolean(false)
    private val candleKeysHydrated = AtomicBoolean(false)

    // Previous tick snapshots strictly for genuine transition/crossover detection
    private val lastPriceBySym = ConcurrentHashMap<String, Double>()
    private val lastTsSignalBySym = ConcurrentHashMap<String, String>()
    private val lastMacdBullBySym = ConcurrentHashMap<String, Boolean>()
    private val lastSuperTrendDirBySym = ConcurrentHashMap<String, Double>()
    private val lastCooldownMillis = ConcurrentHashMap<String, Long>()
    private val seenNewsIds = ConcurrentHashMap.newKeySet<String>()
    private val firedCandleDedupKeys = ConcurrentHashMap.newKeySet<String>()

    fun normalizeSymbol(rawSymbol: String): String =
        MasterVolumeGainerHub.normalizeSymbol(rawSymbol)

    fun attachDaos(
        portfolioAlertRuleDao: PortfolioAlertRuleDao,
        marketPulseEventDao: MarketPulseEventDao,
        notifiedNewsArticleDao: NotifiedNewsArticleDao? = null
    ) {
        ruleDao = portfolioAlertRuleDao
        newsDao = marketPulseEventDao
        if (notifiedNewsArticleDao != null) {
            notifiedNewsDao = notifiedNewsArticleDao
        }
        if (hydrated.compareAndSet(false, true)) {
            ioScope.launch {
                runCatching {
                    val saved = portfolioAlertRuleDao.getAllOnce()
                    val map = LinkedHashMap<String, PortfolioAlertRuleEntity>(saved.size)
                    saved.forEach { map[normalizeSymbol(it.symbol)] = it }
                    _rulesBySymbol.value = map
                }.onFailure { err ->
                    Log.w(TAG, "Failed to hydrate portfolio alert rules: ${err.message}")
                }
                runCatching {
                    notifiedNewsDao?.pruneOlderThan(System.currentTimeMillis() - 14L * 86_400_000L)
                }
            }
        }
    }

    fun getOrDefaultRule(symbol: String): PortfolioAlertRuleEntity {
        val norm = normalizeSymbol(symbol)
        return _rulesBySymbol.value[norm] ?: PortfolioAlertRuleEntity(symbol = norm)
    }

    fun saveRule(rule: PortfolioAlertRuleEntity) {
        val normalized = rule.copy(
            symbol = normalizeSymbol(rule.symbol),
            volumeSurgeThreshold = rule.volumeSurgeThreshold.coerceIn(40, 100),
            momentumThreshold = rule.momentumThreshold.coerceIn(40, 100),
            cooldownMinutes = rule.cooldownMinutes.coerceIn(5, 1440),
            updatedAtMillis = System.currentTimeMillis()
        )
        _rulesBySymbol.update { current ->
            val next = LinkedHashMap(current)
            next[normalized.symbol] = normalized
            next
        }
        ioScope.launch {
            runCatching { ruleDao?.upsert(normalized) }
                .onFailure { Log.w(TAG, "Failed to persist alert rule: ${it.message}") }
        }
    }

    fun deleteRule(symbol: String) {
        val norm = normalizeSymbol(symbol)
        _rulesBySymbol.update { current ->
            if (norm !in current) current else current - norm
        }
        ioScope.launch {
            runCatching { ruleDao?.deleteBySymbol(norm) }
                .onFailure { Log.w(TAG, "Failed to delete alert rule: ${it.message}") }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null && existing.importance >= NotificationManager.IMPORTANCE_HIGH) return
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Portfolio Entry & Exit Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Stock-specific technical, volume surge, momentum, and news alerts for your Portfolio holdings only."
            enableVibration(true)
            setSound(soundUri, audioAttrs)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun canFireWithCooldown(
        context: Context,
        dedupKey: String,
        cooldownMs: Long,
        nowMillis: Long
    ): Boolean {
        val memTs = lastCooldownMillis[dedupKey]
        if (memTs != null && (nowMillis - memTs) < cooldownMs) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefKey = KEY_COOLDOWN_PREFIX + dedupKey
        val savedTs = prefs.getLong(prefKey, 0L)
        if (savedTs > 0L && (nowMillis - savedTs) < cooldownMs) {
            lastCooldownMillis[dedupKey] = savedTs
            return false
        }
        lastCooldownMillis[dedupKey] = nowMillis
        runCatching {
            val editor = prefs.edit().putLong(prefKey, nowMillis)
            if (prefs.all.size > MAX_STORED_COOLDOWNS) {
                val cutoff = nowMillis - (3L * 86_400_000L)
                prefs.all.forEach { (k, v) ->
                    if (k.startsWith(KEY_COOLDOWN_PREFIX) && v is Long && v < cutoff) {
                        editor.remove(k)
                    }
                }
            }
            editor.apply()
        }
        return true
    }

    internal fun isSameIstTradingDay(eventMillis: Long, nowMillis: Long): Boolean {
        if (eventMillis <= 0L || nowMillis <= 0L) return false
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return fmt.format(Date(eventMillis)) == fmt.format(Date(nowMillis))
    }

    internal fun buildCandleDedupKey(
        symbol: String,
        timeframe: String,
        signal: String,
        candleTimestampSec: Long
    ): String = "${normalizeSymbol(symbol)}|${timeframe.trim().uppercase(Locale.US)}|${signal.trim().uppercase(Locale.US)}|$candleTimestampSec"

    private fun markCandleSignalFiredIfNew(
        context: Context,
        symbol: String,
        timeframe: String,
        signal: String,
        candleTimestampSec: Long
    ): Boolean {
        val key = buildCandleDedupKey(symbol, timeframe, signal, candleTimestampSec)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (candleKeysHydrated.compareAndSet(false, true)) {
            prefs.getStringSet(KEY_MTF_CANDLE_KEYS, emptySet())?.let { firedCandleDedupKeys.addAll(it) }
        }
        if (!firedCandleDedupKeys.add(key)) return false
        runCatching {
            val next = HashSet(firedCandleDedupKeys)
            while (next.size > MAX_STORED_CANDLE_KEYS) {
                val iter = next.iterator()
                if (iter.hasNext()) {
                    iter.next()
                    iter.remove()
                }
            }
            firedCandleDedupKeys.clear()
            firedCandleDedupKeys.addAll(next)
            prefs.edit().putStringSet(KEY_MTF_CANDLE_KEYS, next).apply()
        }
        return true
    }

    private fun resolveSma(closes: DoubleArray, endInclusive: Int, period: Int): Double? {
        if (endInclusive < period - 1 || period <= 0) return null
        var sum = 0.0
        for (i in (endInclusive - period + 1)..endInclusive) {
            val v = closes[i]
            if (!v.isFinite() || v <= 0.0) return null
            sum += v
        }
        return sum / period.toDouble()
    }

    private fun resolveCandlesForTimeframe(
        stock: IntradayStock,
        chartTf: ChartTimeframe
    ): List<OhlcCandle> {
        stock.candlesByTimeframe[chartTf]?.takeIf { it.size >= 2 }?.let { return it }
        if (chartTf == ChartTimeframe.M10) {
            val base5m = stock.candlesByTimeframe[ChartTimeframe.M5]
                ?: stock.candlesByTimeframe[ChartTimeframe.M1]
            if (!base5m.isNullOrEmpty() && base5m.size >= 4) {
                return TechnicalIndicators.resampleIntradayCandles(base5m, 600L)
            }
        }
        if (chartTf == ChartTimeframe.M15) {
            val base5m = stock.candlesByTimeframe[ChartTimeframe.M5]
            if (!base5m.isNullOrEmpty() && base5m.size >= 6) {
                return TechnicalIndicators.resampleIntradayCandles(base5m, 900L)
            }
        }
        if (chartTf == ChartTimeframe.M30) {
            val base5m = stock.candlesByTimeframe[ChartTimeframe.M5]
            if (!base5m.isNullOrEmpty() && base5m.size >= 12) {
                return TechnicalIndicators.resampleIntradayCandles(base5m, 1800L)
            }
        }
        if (chartTf == ChartTimeframe.H1) {
            val base5m = stock.candlesByTimeframe[ChartTimeframe.M5]
            if (!base5m.isNullOrEmpty() && base5m.size >= 24) {
                return TechnicalIndicators.resampleIntradayCandles(base5m, 3600L)
            }
        }
        return emptyList()
    }

    private suspend fun markNewsSeenIfNew(
        context: Context,
        newsId: String,
        articleUrl: String?,
        symbol: String,
        nowMillis: Long
    ): Boolean {
        val cleanId = newsId.trim()
        val cleanUrl = articleUrl?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
        val urlKey = cleanUrl?.let { "url:$it" }
        val idKey = "id:$cleanId"

        if (!seenNewsIds.add(idKey)) return false
        if (urlKey != null && !seenNewsIds.add(urlKey)) return false

        val dao = notifiedNewsDao
        if (dao != null) {
            val alreadyInRoom = runCatching {
                dao.exists(idKey) || (urlKey != null && dao.exists(urlKey))
            }.getOrDefault(false)
            if (alreadyInRoom) return false
            runCatching {
                dao.insertIgnore(NotifiedNewsArticleEntity(idKey, normalizeSymbol(symbol), cleanUrl, nowMillis))
                if (urlKey != null) {
                    dao.insertIgnore(NotifiedNewsArticleEntity(urlKey, normalizeSymbol(symbol), cleanUrl, nowMillis))
                }
            }
            return true
        }

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedSet = prefs.getStringSet(KEY_SEEN_NEWS_PREFIX + "ids", emptySet()).orEmpty()
        if (idKey in savedSet || (urlKey != null && urlKey in savedSet)) return false
        val updated = HashSet(savedSet).apply {
            add(idKey)
            if (urlKey != null) add(urlKey)
            while (size > 400) {
                val iter = iterator()
                if (iter.hasNext()) {
                    iter.next()
                    iter.remove()
                }
            }
        }
        prefs.edit().putStringSet(KEY_SEEN_NEWS_PREFIX + "ids", updated).apply()
        return true
    }

    fun clearForTesting() {
        lastPriceBySym.clear()
        lastTsSignalBySym.clear()
        lastMacdBullBySym.clear()
        lastSuperTrendDirBySym.clear()
        lastCooldownMillis.clear()
        seenNewsIds.clear()
        firedCandleDedupKeys.clear()
        candleKeysHydrated.set(false)
    }

    /**
     * Evaluates Portfolio-only technical, price-confirmed VG-MTF, momentum, and cached Room news
     * triggers. Never fires for symbols outside [portfolioSymbols].
     */
    suspend fun evaluateLiveStocks(
        context: Context,
        portfolioSymbols: Set<String>,
        stocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<PortfolioTriggeredAlert> {
        if (portfolioSymbols.isEmpty() || stocks.isEmpty()) return emptyList()
        val allowedNorm = portfolioSymbols.mapTo(HashSet(portfolioSymbols.size * 2)) { normalizeSymbol(it) }
        val rulesSnapshot = _rulesBySymbol.value
        val events = ArrayList<PortfolioTriggeredAlert>()

        val tickersForNews = ArrayList<String>(allowedNorm.size)
        val stockByTicker = HashMap<String, IntradayStock>(allowedNorm.size * 2)

        for (stock in stocks) {
            val normSym = normalizeSymbol(stock.metadata.symbol)
            if (normSym !in allowedNorm) continue
            val rule = rulesSnapshot[normSym] ?: PortfolioAlertRuleEntity(symbol = normSym)
            if (!rule.isEnabled) continue

            val ticker = stock.metadata.ticker.trim().uppercase(Locale.US)
            if (ticker.isNotEmpty()) {
                tickersForNews.add(ticker)
                stockByTicker[ticker] = stock
            }

            val price = stock.lastPrice.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val prevPrice = lastPriceBySym.put(normSym, price)
            val cooldownMs = rule.cooldownMinutes.coerceIn(5, 1440) * 60_000L
            val tech = stock.technicals

            // 1. TS Signal Flip
            val curSignal = tech.primarySignal.name
            val prevSignal = lastTsSignalBySym.put(normSym, curSignal)
            if (rule.tsFlipEnabled && prevSignal != null && prevSignal != curSignal) {
                if (canFireWithCooldown(context, "ts|$normSym|$curSignal", cooldownMs, nowMillis)) {
                    events.add(
                        PortfolioTriggeredAlert(
                            symbol = stock.metadata.symbol,
                            ticker = ticker,
                            companyName = stock.metadata.companyName,
                            triggerType = "TS_FLIP",
                            reason = "TS flipped $prevSignal → $curSignal at ${Formatters.formatInr(price)}",
                            currentPrice = price,
                            detectedAtMillis = nowMillis
                        )
                    )
                }
            }

            // 2. VWAP Crossover (above / below)
            val vwap = tech.vwap
            if (rule.vwapCrossEnabled && prevPrice != null && vwap.isFinite() && vwap > 0.0) {
                val crossedUp = prevPrice < vwap && price >= vwap
                val crossedDown = prevPrice > vwap && price <= vwap
                if (crossedUp || crossedDown) {
                    val dir = if (crossedUp) "ABOVE" else "BELOW"
                    val label = if (crossedUp) "crossed above" else "crossed below"
                    if (canFireWithCooldown(context, "vwap|$normSym|$dir", cooldownMs, nowMillis)) {
                        events.add(
                            PortfolioTriggeredAlert(
                                symbol = stock.metadata.symbol,
                                ticker = ticker,
                                companyName = stock.metadata.companyName,
                                triggerType = "VWAP_CROSS",
                                reason = "Price $label VWAP (${Formatters.formatInr(vwap)}) at ${Formatters.formatInr(price)}",
                                currentPrice = price,
                                detectedAtMillis = nowMillis
                            )
                        )
                    }
                }
            }

            // 3. SuperTrend Flip (reuses PriceIndicatorCalculator.computeSupertrendSeries)
            val candles = stock.candlesByTimeframe[ChartTimeframe.M15]?.takeIf { it.size >= 15 }
                ?: stock.candlesByTimeframe[ChartTimeframe.M5]?.takeIf { it.size >= 15 }
                ?: stock.candlesByTimeframe[ChartTimeframe.D1]?.takeIf { it.size >= 15 }
            if (rule.superTrendFlipEnabled && candles != null) {
                val highs = DoubleArray(candles.size) { candles[it].high }
                val lows = DoubleArray(candles.size) { candles[it].low }
                val closes = DoubleArray(candles.size) { candles[it].close }
                val dirs = PriceIndicatorCalculator.computeSupertrendSeries(
                    highs = highs,
                    lows = lows,
                    closes = closes,
                    period = 10,
                    multiplier = 3.0,
                    returnDirection = true
                )
                val latestDir = dirs.lastOrNull()?.takeIf { it.isFinite() && it != 0.0 }
                if (latestDir != null) {
                    val prevDir = lastSuperTrendDirBySym.put(normSym, latestDir)
                    if (prevDir != null && (prevDir > 0) != (latestDir > 0)) {
                        val state = if (latestDir > 0) "Bullish" else "Bearish"
                        if (canFireWithCooldown(context, "st|$normSym|$state", cooldownMs, nowMillis)) {
                            events.add(
                                PortfolioTriggeredAlert(
                                    symbol = stock.metadata.symbol,
                                    ticker = ticker,
                                    companyName = stock.metadata.companyName,
                                    triggerType = "SUPERTREND_FLIP",
                                    reason = "SuperTrend flipped $state at ${Formatters.formatInr(price)}",
                                    currentPrice = price,
                                    detectedAtMillis = nowMillis
                                )
                            )
                        }
                    }
                }
            }

            // 4. MACD Crossover (bull / bear)
            val curMacdBull = tech.isMacdBullish
            val prevMacdBull = lastMacdBullBySym.put(normSym, curMacdBull)
            if (rule.macdCrossEnabled && prevMacdBull != null && prevMacdBull != curMacdBull) {
                val label = if (curMacdBull) "Bullish" else "Bearish"
                if (canFireWithCooldown(context, "macd|$normSym|$label", cooldownMs, nowMillis)) {
                    events.add(
                        PortfolioTriggeredAlert(
                            symbol = stock.metadata.symbol,
                            ticker = ticker,
                            companyName = stock.metadata.companyName,
                            triggerType = "MACD_CROSS",
                            reason = "MACD $label crossover at ${Formatters.formatInr(price)}",
                            currentPrice = price,
                            detectedAtMillis = nowMillis
                        )
                    )
                }
            }

            // 5. Support / Resistance breaks (S1, S2, R1, R2)
            if (rule.supportResistanceEnabled && prevPrice != null) {
                val pivots = tech.pivots
                val checks = listOf(
                    Triple("R1", pivots.r1, true),
                    Triple("R2", pivots.r2, true),
                    Triple("S1", pivots.s1, false),
                    Triple("S2", pivots.s2, false)
                )
                for ((lvlName, lvlPrice, isRes) in checks) {
                    if (!lvlPrice.isFinite() || lvlPrice <= 0.0) continue
                    val hit = if (isRes) {
                        prevPrice < lvlPrice && price >= lvlPrice
                    } else {
                        prevPrice > lvlPrice && price <= lvlPrice
                    }
                    if (hit && canFireWithCooldown(context, "sr|$normSym|$lvlName", cooldownMs, nowMillis)) {
                        val action = if (isRes) "broke above resistance" else "broke below support"
                        events.add(
                            PortfolioTriggeredAlert(
                                symbol = stock.metadata.symbol,
                                ticker = ticker,
                                companyName = stock.metadata.companyName,
                                triggerType = "SR_BREAK",
                                reason = "$action $lvlName (${Formatters.formatInr(lvlPrice)}) at ${Formatters.formatInr(price)}",
                                currentPrice = price,
                                detectedAtMillis = nowMillis
                            )
                        )
                    }
                }
            }

            // 6. Centralized Bullish MVG Volume Surge (requires bullish pressure status)
            if (rule.volumeSurgeEnabled) {
                val activeMvgTf = com.example.data.repository.MasterVolumeGainerHub.globalTimeframe.value
                val mvgRes = com.example.data.repository.MasterVolumeGainerHub.resolve(stock.metadata.symbol, activeMvgTf)
                    ?.takeIf { it.hasData }
                    ?: com.example.data.repository.MasterVolumeGainerHub.resolve(
                        stock.metadata.symbol,
                        com.example.domain.indicator.MvgTimeframe.D1
                    )?.takeIf { it.hasData }
                val bullScore = mvgRes?.bullishScore
                if (mvgRes != null && mvgRes.isBullish && bullScore != null && bullScore >= rule.volumeSurgeThreshold) {
                    if (canFireWithCooldown(context, "mvg|$normSym|${mvgRes.timeframe.key}", cooldownMs, nowMillis)) {
                        events.add(
                            PortfolioTriggeredAlert(
                                symbol = stock.metadata.symbol,
                                ticker = ticker,
                                companyName = stock.metadata.companyName,
                                triggerType = "VOLUME_SURGE",
                                reason = "${mvgRes.pressureStatus.label} MVG (${mvgRes.timeframe.shortLabel}) surged to $bullScore/100 at ${Formatters.formatInr(price)}",
                                currentPrice = price,
                                detectedAtMillis = nowMillis
                            )
                        )
                    }
                }
            }

            // 7. Momentum Gainer (MS / TS spike from UnifiedScoreEngine)
            if (rule.momentumGainerEnabled) {
                val uScores = UnifiedScoreEngine.resolve(UnifiedScoreEngine.scores.value, stock.metadata.symbol)
                val ms = uScores?.msScore ?: 0
                val ts = uScores?.tsScore ?: tech.technicalScore
                val topScore = maxOf(ms, ts)
                if (topScore >= rule.momentumThreshold && stock.changePercent >= 1.5) {
                    val metricLabel = if (ms >= ts) "MS $ms" else "TS $ts"
                    if (canFireWithCooldown(context, "mom|$normSym", cooldownMs, nowMillis)) {
                        events.add(
                            PortfolioTriggeredAlert(
                                symbol = stock.metadata.symbol,
                                ticker = ticker,
                                companyName = stock.metadata.companyName,
                                triggerType = "MOMENTUM_GAINER",
                                reason = "Momentum spike ($metricLabel, ${Formatters.formatSignedPercent(stock.changePercent)}) at ${Formatters.formatInr(price)}",
                                currentPrice = price,
                                detectedAtMillis = nowMillis
                            )
                        )
                    }
                }
            }

            // 8. Multi-Timeframe High-Priority Crossovers & Technical Signals (5m, 10m, 15m, 30m, 1h, 1D)
            val tsHubSnap = TechnicalScoreHub.scores.value
            for ((tfLabel, chartTf) in MONITORED_TIMEFRAMES) {
                val tfCandles = resolveCandlesForTimeframe(stock, chartTf)
                val lastCandleTs = tfCandles.lastOrNull()?.timestampSec ?: (nowMillis / 60_000L * 60L)
                if (tfCandles.size >= 201) {
                    val closes = DoubleArray(tfCandles.size) { tfCandles[it].close }
                    val lastIdx = closes.lastIndex
                    val prev50 = resolveSma(closes, lastIdx - 1, 50)
                    val prev200 = resolveSma(closes, lastIdx - 1, 200)
                    val curr50 = resolveSma(closes, lastIdx, 50)
                    val curr200 = resolveSma(closes, lastIdx, 200)
                    if (prev50 != null && prev200 != null && curr50 != null && curr200 != null) {
                        val isGoldenCross = prev50 <= prev200 && curr50 > curr200
                        val isDeathCross = prev50 >= prev200 && curr50 < curr200
                        if (isGoldenCross || isDeathCross) {
                            val sigCode = if (isGoldenCross) "GOLDEN_CROSS" else "DEATH_CROSS"
                            val sigTitle = if (isGoldenCross) "Golden Cross (50/200)" else "Death Cross (50/200)"
                            if (markCandleSignalFiredIfNew(context, normSym, tfLabel, sigCode, lastCandleTs)) {
                                events.add(
                                    PortfolioTriggeredAlert(
                                        symbol = stock.metadata.symbol,
                                        ticker = ticker,
                                        companyName = stock.metadata.companyName,
                                        triggerType = sigCode,
                                        reason = "⚡ $sigTitle on $tfLabel at ${Formatters.formatInr(price)}",
                                        currentPrice = price,
                                        detectedAtMillis = nowMillis,
                                        timeframeLabel = tfLabel,
                                        candleTimestampSec = lastCandleTs,
                                        isHighPriority = true
                                    )
                                )
                            }
                        }
                    }
                }

                // RSI Oversold (<=30) / Overbought (>=70), MACD Bullish, & Technical Very Strong / Strong / Strong Sell
                val tfScore = TechnicalScoreHub.resolve(tsHubSnap, normSym, tfLabel)
                if (tfScore != null) {
                    if (tfScore.rsi.isFinite() && tfScore.rsi > 0.0) {
                        when {
                            tfScore.rsi <= 30.0 -> {
                                if (markCandleSignalFiredIfNew(context, normSym, tfLabel, "RSI_OVERSOLD", lastCandleTs)) {
                                    events.add(
                                        PortfolioTriggeredAlert(
                                            symbol = stock.metadata.symbol,
                                            ticker = ticker,
                                            companyName = stock.metadata.companyName,
                                            triggerType = "RSI_OVERSOLD",
                                            reason = "RSI Oversold (${String.format(Locale.US, "%.1f", tfScore.rsi)}) on $tfLabel at ${Formatters.formatInr(price)}",
                                            currentPrice = price,
                                            detectedAtMillis = nowMillis,
                                            timeframeLabel = tfLabel,
                                            candleTimestampSec = lastCandleTs
                                        )
                                    )
                                }
                            }
                            tfScore.rsi >= 70.0 -> {
                                if (markCandleSignalFiredIfNew(context, normSym, tfLabel, "RSI_OVERBOUGHT", lastCandleTs)) {
                                    events.add(
                                        PortfolioTriggeredAlert(
                                            symbol = stock.metadata.symbol,
                                            ticker = ticker,
                                            companyName = stock.metadata.companyName,
                                            triggerType = "RSI_OVERBOUGHT",
                                            reason = "RSI Overbought (${String.format(Locale.US, "%.1f", tfScore.rsi)}) on $tfLabel at ${Formatters.formatInr(price)}",
                                            currentPrice = price,
                                            detectedAtMillis = nowMillis,
                                            timeframeLabel = tfLabel,
                                            candleTimestampSec = lastCandleTs
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (rule.macdCrossEnabled && tfScore.isMacdBullish && tfCandles.size >= 27) {
                        val closesList = tfCandles.map { it.close }
                        val hist = TechnicalIndicators.computeMacdSeries(closesList).histogram
                        if (hist.size >= 2 && hist[hist.size - 2] <= 0.0 && hist.last() > 0.0) {
                            if (markCandleSignalFiredIfNew(context, normSym, tfLabel, "MACD_BULLISH", lastCandleTs)) {
                                events.add(
                                    PortfolioTriggeredAlert(
                                        symbol = stock.metadata.symbol,
                                        ticker = ticker,
                                        companyName = stock.metadata.companyName,
                                        triggerType = "MACD_BULLISH",
                                        reason = "MACD Bullish crossover on $tfLabel at ${Formatters.formatInr(price)}",
                                        currentPrice = price,
                                        detectedAtMillis = nowMillis,
                                        timeframeLabel = tfLabel,
                                        candleTimestampSec = lastCandleTs
                                    )
                                )
                            }
                        }
                    }
                    if (rule.tsFlipEnabled && (tfLabel == "15m" || tfLabel == "30m" || tfLabel == "1h" || tfLabel == "1D")) {
                        val tsBand = when {
                            tfScore.score >= 80 -> "TS_VERY_STRONG" to "Technical Very Strong (${tfScore.score}/100)"
                            tfScore.score >= 65 -> "TS_STRONG_BULLISH" to "Technical Strong Bullish (${tfScore.score}/100)"
                            tfScore.score <= 25 -> "TS_STRONG_SELL" to "Technical Strong Sell (${tfScore.score}/100)"
                            else -> null
                        }
                        if (tsBand != null && markCandleSignalFiredIfNew(context, normSym, tfLabel, tsBand.first, lastCandleTs)) {
                            events.add(
                                PortfolioTriggeredAlert(
                                    symbol = stock.metadata.symbol,
                                    ticker = ticker,
                                    companyName = stock.metadata.companyName,
                                    triggerType = tsBand.first,
                                    reason = "${tsBand.second} on $tfLabel at ${Formatters.formatInr(price)}",
                                    currentPrice = price,
                                    detectedAtMillis = nowMillis,
                                    timeframeLabel = tfLabel,
                                    candleTimestampSec = lastCandleTs
                                )
                            )
                        }
                    }
                }
            }

            // 9. Intraday / BTST / Swing MVG & Volume Surge Alerts (15m, 30m, 1h, 1D)
            if (rule.volumeSurgeEnabled) {
                for (mvgTf in SWING_AND_INTRADAY_MVG_TFS) {
                    val mvg = MasterVolumeGainerHub.resolve(normSym, mvgTf)?.takeIf { it.hasData } ?: continue
                    val bullScore = mvg.bullishScore
                    val candleTs = mvg.lastCandleTimestampSec.takeIf { it > 0L } ?: (nowMillis / 60_000L * 60L)
                    if (mvg.isBullish && bullScore != null && bullScore >= rule.volumeSurgeThreshold) {
                        if (markCandleSignalFiredIfNew(context, normSym, mvgTf.shortLabel, "MVG_SURGED", candleTs)) {
                            events.add(
                                PortfolioTriggeredAlert(
                                    symbol = stock.metadata.symbol,
                                    ticker = ticker,
                                    companyName = stock.metadata.companyName,
                                    triggerType = "MVG_SURGED",
                                    reason = "Volume Surged • ${mvg.pressureStatus.label} MVG (${mvgTf.shortLabel}) $bullScore/100 at ${Formatters.formatInr(price)}",
                                    currentPrice = price,
                                    detectedAtMillis = nowMillis,
                                    timeframeLabel = mvgTf.shortLabel,
                                    candleTimestampSec = candleTs
                                )
                            )
                        }
                    }
                }
            }
        }

        // 10. Strict Same-Day IST News Pulse alerts (Portfolio-only, Room-deduplicated by ID & URL)
        val nDao = newsDao
        if (nDao != null && tickersForNews.isNotEmpty()) {
            val cachedNews = runCatching { nDao.getByTickers(tickersForNews) }.getOrDefault(emptyList())
            for (item in cachedNews) {
                // Strictly require the article's published eventDateMillis to fall on the current IST trading day
                if (!isSameIstTradingDay(item.eventDateMillis, nowMillis)) continue
                val stock = stockByTicker[item.ticker.uppercase(Locale.US)] ?: continue
                val normSym = normalizeSymbol(stock.metadata.symbol)
                if (normSym !in allowedNorm) continue
                val rule = rulesSnapshot[normSym] ?: PortfolioAlertRuleEntity(symbol = normSym)
                if (!rule.isEnabled) continue
                val sentimentUpper = item.sentiment.uppercase(Locale.US)
                val isGood = "POS" in sentimentUpper || "BULL" in sentimentUpper || "GOOD" in sentimentUpper
                val isBad = "NEG" in sentimentUpper || "BEAR" in sentimentUpper || "BAD" in sentimentUpper
                val shouldNotify = (isGood && rule.goodNewsEnabled) ||
                    (isBad && rule.badNewsEnabled) ||
                    (!isGood && !isBad && rule.inNewsEnabled)
                if (!shouldNotify) continue
                if (!markNewsSeenIfNew(context, item.id, item.attachmentUrl, stock.metadata.symbol, nowMillis)) continue
                val tag = when {
                    isGood -> "Good News"
                    isBad -> "Bad News"
                    else -> "Breaking News"
                }
                events.add(
                    PortfolioTriggeredAlert(
                        symbol = stock.metadata.symbol,
                        ticker = stock.metadata.ticker,
                        companyName = stock.metadata.companyName,
                        triggerType = "NEWS_PULSE_$tag",
                        reason = "News Pulse ($tag): ${item.title.take(110)}",
                        currentPrice = stock.lastPrice,
                        detectedAtMillis = nowMillis,
                        isHighPriority = isBad || isGood
                    )
                )
            }
        }

        return events
    }

    fun dispatchNotifications(context: Context, events: List<PortfolioTriggeredAlert>) {
        if (events.isEmpty() || !hasNotificationPermission(context)) return
        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)
        events.take(6).forEachIndexed { idx, event ->
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_stock_symbol", event.symbol)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                (event.symbol + event.triggerType).hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = buildString {
                if (event.isHighPriority) append("⚡ ")
                append(event.ticker)
                if (event.timeframeLabel.isNotBlank()) append(" (${event.timeframeLabel})")
                append(" • Portfolio Alert")
            }
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(event.reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText("${event.companyName}\n${event.reason}"))
                .setPriority(if (event.isHighPriority) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setContentIntent(pendingIntent)
                .build()
            runCatching {
                manager.notify(("pf_alert_" + event.symbol + "_" + event.triggerType + "_" + event.timeframeLabel).hashCode() + idx, notif)
            }
        }
    }
}
