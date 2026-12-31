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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.IntradayStock
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class TechnicalCrossDirection(val label: String, val arrow: String) {
    ABOVE("Crossed Above", "↑"),
    BELOW("Crossed Below", "↓")
}

data class TechnicalLevelCrossEvent(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val levelName: String,
    val levelPrice: Double,
    val previousPrice: Double,
    val currentPrice: Double,
    val changePercent: Double,
    val direction: TechnicalCrossDirection,
    val detectedAtMillis: Long,
    val freshnessLabel: String = ""
)

/**
 * Thread-safe real-time crossover detector that monitors live IST quotes for Watchlist &
 * Portfolio stocks and fires audible push alerts + Notification Bell entries whenever a
 * stock's live price crosses key technical levels:
 *  - Intraday VWAP
 *  - Daily Standard Pivot Points (Pivot P, R1, R2, R3, S1, S2, S3)
 *
 * Uses strict previous-tick vs current-tick comparison so alerts fire ONLY on real live
 * crossovers, deduplicated per (symbol, level, direction, IST trading day).
 */
object TechnicalLevelAlertEngine {

    const val CHANNEL_ID = "grow_technical_level_alerts_v1"
    private const val GROUP_KEY = "com.example.TECHNICAL_LEVEL_ALERTS"
    private const val PREFS_NAME = "grow_tech_level_cross_dedup_v1"
    private const val KEY_DAY = "ist_day"
    private const val KEY_FIRED_SET = "fired_keys"

    private val lastObservedPriceBySymbol = ConcurrentHashMap<String, Double>()
    private val firedKeysToday = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var loadedIstDay: String? = null
    private val dedupLock = Any()

    private fun currentIstDayKey(nowMillis: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return fmt.format(Date(nowMillis))
    }

    private fun ensureDayLoaded(context: Context, dayKey: String) {
        if (loadedIstDay == dayKey) return
        synchronized(dedupLock) {
            if (loadedIstDay == dayKey) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedDay = prefs.getString(KEY_DAY, null)
            firedKeysToday.clear()
            if (savedDay == dayKey) {
                prefs.getStringSet(KEY_FIRED_SET, emptySet())?.let { firedKeysToday.addAll(it) }
            } else {
                lastObservedPriceBySymbol.clear()
                prefs.edit().putString(KEY_DAY, dayKey).putStringSet(KEY_FIRED_SET, emptySet()).apply()
            }
            loadedIstDay = dayKey
        }
    }

    private fun markKeyFired(context: Context, dayKey: String, dedupKey: String): Boolean {
        ensureDayLoaded(context, dayKey)
        if (!firedKeysToday.add(dedupKey)) return false
        runCatching {
            val snapshot = synchronized(dedupLock) { HashSet(firedKeysToday) }
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DAY, dayKey)
                .putStringSet(KEY_FIRED_SET, snapshot)
                .apply()
        }
        return true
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
            "Technical Level Alerts (VWAP & Pivots)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Instant sound & push alerts when monitored stocks cross VWAP or Daily Pivot Points (P, R1–R3, S1–S3)."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 180L, 100L, 220L)
            setSound(soundUri, audioAttrs)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Evaluates a batch of live stocks against VWAP and Daily Pivot levels.
     * Safe against NaN/Infinity/null values and concurrent threads.
     */
    fun evaluateLiveCrossovers(
        context: Context,
        monitoredStocks: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<TechnicalLevelCrossEvent> {
        if (monitoredStocks.isEmpty()) return emptyList()
        if (!MarketHoursUtil.isIndianMarketOpen(nowMillis)) return emptyList()

        val dayKey = currentIstDayKey(nowMillis)
        ensureDayLoaded(context, dayKey)

        val events = ArrayList<TechnicalLevelCrossEvent>()

        for (stock in monitoredStocks) {
            runCatching {
                val assessment = com.example.data.repository.QuoteFreshnessEvaluator.evaluateStock(
                    stock = stock,
                    nowMillis = nowMillis,
                    marketOpen = true
                )
                if (!assessment.isEligibleForPriceAlert) return@runCatching
                val sym = stock.metadata.symbol.trim().uppercase(Locale.US)
                if (sym.isEmpty()) return@runCatching
                val currPrice = stock.lastPrice
                if (!currPrice.isFinite() || currPrice <= 0.0) return@runCatching

                val prevPrice = lastObservedPriceBySymbol.put(sym, currPrice)
                if (prevPrice == null || !prevPrice.isFinite() || prevPrice <= 0.0) return@runCatching
                if (kotlin.math.abs(currPrice - prevPrice) < 0.0001) return@runCatching

                val levels = buildKeyTechnicalLevels(stock)
                if (levels.isEmpty()) return@runCatching

                val ticker = stock.metadata.ticker.ifBlank { sym.substringBefore('.') }
                val company = stock.metadata.companyName.ifBlank { ticker }
                val safeChangePct = stock.changePercent.takeIf { it.isFinite() } ?: 0.0

                for ((levelName, levelPrice) in levels) {
                    if (!levelPrice.isFinite() || levelPrice <= 0.0) continue
                    val direction = when {
                        prevPrice < levelPrice && currPrice >= levelPrice -> TechnicalCrossDirection.ABOVE
                        prevPrice > levelPrice && currPrice <= levelPrice -> TechnicalCrossDirection.BELOW
                        else -> null
                    } ?: continue

                    val dedupKey = "$dayKey|$sym|$levelName|${direction.name}"
                    if (markKeyFired(context, dayKey, dedupKey)) {
                        events.add(
                            TechnicalLevelCrossEvent(
                                symbol = stock.metadata.symbol,
                                ticker = ticker,
                                companyName = company,
                                levelName = levelName,
                                levelPrice = levelPrice,
                                previousPrice = prevPrice,
                                currentPrice = currPrice,
                                changePercent = safeChangePct,
                                direction = direction,
                                detectedAtMillis = nowMillis,
                                freshnessLabel = assessment.shortAlertLabel()
                            )
                        )
                    }
                }
            }
        }

        return events
    }

    private fun buildKeyTechnicalLevels(stock: IntradayStock): List<Pair<String, Double>> {
        val levels = ArrayList<Pair<String, Double>>(8)

        val vwap = stock.technicals.vwap
        if (vwap.isFinite() && vwap > 0.0) {
            levels.add("VWAP" to vwap)
        }

        // Compute standard Daily Pivot Points from real prior-session / session OHLC
        val prevClose = stock.previousClose.takeIf { it.isFinite() && it > 0.0 }
        val dayHigh = stock.dayHigh.takeIf { it.isFinite() && it > 0.0 }
        val dayLow = stock.dayLow.takeIf { it.isFinite() && it > 0.0 }
        if (prevClose != null && dayHigh != null && dayLow != null && dayHigh >= dayLow) {
            val pivot = (dayHigh + dayLow + prevClose) / 3.0
            val range = dayHigh - dayLow
            val r1 = 2.0 * pivot - dayLow
            val s1 = 2.0 * pivot - dayHigh
            val r2 = pivot + range
            val s2 = pivot - range
            val r3 = dayHigh + 2.0 * (pivot - dayLow)
            val s3 = dayLow - 2.0 * (dayHigh - pivot)

            if (pivot.isFinite() && pivot > 0.0) levels.add("Daily Pivot (P)" to pivot)
            if (r1.isFinite() && r1 > 0.0) levels.add("Pivot R1" to r1)
            if (r2.isFinite() && r2 > 0.0) levels.add("Pivot R2" to r2)
            if (r3.isFinite() && r3 > 0.0) levels.add("Pivot R3" to r3)
            if (s1.isFinite() && s1 > 0.0) levels.add("Pivot S1" to s1)
            if (s2.isFinite() && s2 > 0.0) levels.add("Pivot S2" to s2)
            if (s3.isFinite() && s3 > 0.0) levels.add("Pivot S3" to s3)
        }

        return levels
    }

    fun dispatchNotifications(context: Context, events: List<TechnicalLevelCrossEvent>) {
        if (events.isEmpty()) return
        val appContext = context.applicationContext
        ensureChannel(appContext)
        ScreenerAlertNotifier.playAlertSoundWithFocus(appContext)

        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return

        val manager = NotificationManagerCompat.from(appContext)
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        events.take(5).forEachIndexed { idx, ev ->
            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL, ev.symbol)
            }
            val requestCode = ("tech_lvl_${ev.symbol}_${ev.levelName}_${ev.direction.name}").hashCode()
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                requestCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = "${ev.direction.arrow} ${ev.ticker} ${ev.direction.label} ${ev.levelName}"
            val priceStr = "₹${Formatters.formatNumber(ev.currentPrice)}"
            val lvlStr = "₹${Formatters.formatNumber(ev.levelPrice)}"
            val pctStr = Formatters.formatSignedPercent(ev.changePercent)
            val freshnessPart = ev.freshnessLabel.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
            val body = "LTP $priceStr ($pctStr) crossed ${ev.levelName} at $lvlStr$freshnessPart • Tap to view Chart"

            val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setGroup(GROUP_KEY)
                .setContentIntent(pendingIntent)
                .setWhen(ev.detectedAtMillis)
                .setShowWhen(true)
            if (idx == 0) {
                builder.setSound(soundUri)
            } else {
                builder.setSilent(true)
            }

            runCatching {
                manager.notify(requestCode, builder.build())
            }
        }
    }

    fun toHistoryItems(events: List<TechnicalLevelCrossEvent>): List<NewStockAlertNotificationItem> =
        events.map { ev ->
            val screenerId = "tech_${ev.levelName.lowercase(Locale.US)}_${ev.direction.name.lowercase(Locale.US)}"
            NewStockAlertNotificationItem(
                id = ScreenerNewStockAlertTracker.alertHistoryKey(screenerId, ev.symbol),
                symbol = ev.symbol,
                ticker = ev.ticker,
                companyName = ev.companyName,
                screenerId = screenerId,
                screenerName = "${ev.direction.arrow} ${ev.direction.label} ${ev.levelName} (₹${Formatters.formatNumber(ev.levelPrice)})",
                detectedPrice = ev.currentPrice,
                detectedChangePercent = ev.changePercent,
                detectedAtMillis = ev.detectedAtMillis,
                isRead = false,
                hitCount = 1
            )
        }
}
