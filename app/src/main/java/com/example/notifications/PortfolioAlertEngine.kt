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
import com.example.data.local.PortfolioAlertRuleDao
import com.example.data.local.PortfolioAlertRuleEntity
import com.example.data.repository.UnifiedVolumeGainerEngine
import com.example.data.repository.VgTimeframe
import com.example.domain.indicator.PriceIndicatorCalculator
import com.example.domain.indicator.UnifiedScoreEngine
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.ui.components.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val detectedAtMillis: Long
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
    private const val MAX_STORED_COOLDOWNS = 400

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _rulesBySymbol = MutableStateFlow<Map<String, PortfolioAlertRuleEntity>>(emptyMap())
    val rulesBySymbol: StateFlow<Map<String, PortfolioAlertRuleEntity>> = _rulesBySymbol.asStateFlow()

    @Volatile
    private var ruleDao: PortfolioAlertRuleDao? = null

    @Volatile
    private var newsDao: MarketPulseEventDao? = null

    private val hydrated = AtomicBoolean(false)

    // Previous tick snapshots strictly for genuine transition/crossover detection
    private val lastPriceBySym = ConcurrentHashMap<String, Double>()
    private val lastTsSignalBySym = ConcurrentHashMap<String, String>()
    private val lastMacdBullBySym = ConcurrentHashMap<String, Boolean>()
    private val lastSuperTrendDirBySym = ConcurrentHashMap<String, Double>()
    private val lastCooldownMillis = ConcurrentHashMap<String, Long>()
    private val seenNewsIds = ConcurrentHashMap.newKeySet<String>()

    fun normalizeSymbol(rawSymbol: String): String =
        rawSymbol.trim().uppercase(Locale.US)

    fun attachDaos(
        portfolioAlertRuleDao: PortfolioAlertRuleDao,
        marketPulseEventDao: MarketPulseEventDao
    ) {
        ruleDao = portfolioAlertRuleDao
        newsDao = marketPulseEventDao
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

    private fun markNewsSeenIfNew(context: Context, newsId: String): Boolean {
        if (!seenNewsIds.add(newsId)) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedSet = prefs.getStringSet(KEY_SEEN_NEWS_PREFIX + "ids", emptySet()).orEmpty()
        if (newsId in savedSet) return false
        val updated = HashSet(savedSet).apply {
            add(newsId)
            while (size > 300) {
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
        }

        // 8. Cached Room News alerts (zero extra polling)
        val nDao = newsDao
        if (nDao != null && tickersForNews.isNotEmpty()) {
            val recentCutoff = nowMillis - (24L * 3_600_000L)
            val cachedNews = runCatching { nDao.getByTickers(tickersForNews) }.getOrDefault(emptyList())
            for (item in cachedNews) {
                if (item.eventDateMillis < recentCutoff && item.fetchedAtMillis < recentCutoff) continue
                val stock = stockByTicker[item.ticker.uppercase(Locale.US)] ?: continue
                val normSym = normalizeSymbol(stock.metadata.symbol)
                val rule = rulesSnapshot[normSym] ?: PortfolioAlertRuleEntity(symbol = normSym)
                if (!rule.isEnabled) continue
                val sentimentUpper = item.sentiment.uppercase(Locale.US)
                val isGood = "POS" in sentimentUpper || "BULL" in sentimentUpper || "GOOD" in sentimentUpper
                val isBad = "NEG" in sentimentUpper || "BEAR" in sentimentUpper || "BAD" in sentimentUpper
                val shouldNotify = (isGood && rule.goodNewsEnabled) ||
                    (isBad && rule.badNewsEnabled) ||
                    (!isGood && !isBad && rule.inNewsEnabled)
                if (!shouldNotify) continue
                if (!markNewsSeenIfNew(context, item.id)) continue
                val tag = when {
                    isGood -> "Good News"
                    isBad -> "Bad News"
                    else -> "In News"
                }
                events.add(
                    PortfolioTriggeredAlert(
                        symbol = stock.metadata.symbol,
                        ticker = stock.metadata.ticker,
                        companyName = stock.metadata.companyName,
                        triggerType = "NEWS_$tag",
                        reason = "$tag: ${item.title.take(90)}",
                        currentPrice = stock.lastPrice,
                        detectedAtMillis = nowMillis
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
            val title = "${event.ticker} • Portfolio Alert"
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(event.reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText("${event.companyName}\n${event.reason}"))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setContentIntent(pendingIntent)
                .build()
            runCatching {
                manager.notify(("pf_alert_" + event.symbol + "_" + event.triggerType).hashCode() + idx, notif)
            }
        }
    }
}
