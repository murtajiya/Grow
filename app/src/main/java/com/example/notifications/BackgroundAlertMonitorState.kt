package com.example.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.IntradayStock
import com.example.ui.components.Formatters
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class AlertMonitorStatus(val shortLabel: String) {
    ACTIVE("ACTIVE"),
    PAUSED_MARKET_CLOSED("MARKET CLOSED"),
    PAUSED_BY_USER("PAUSED"),
    PAUSED_NO_ALERT_SCREENERS("NO ALERTS ON"),
    OFFLINE_WAITING("OFFLINE"),
    RECONNECTING_BACKOFF("RETRYING"),
    DEGRADED_BATTERY_SAVER("BATTERY SAVER"),
    LIMITED_PERMISSION_DENIED("PERMISSION NEEDED"),
    LIMITED_BACKGROUND_START("LIMITED • BG START"),
    LIMITED_OS_TIMEOUT("LIMITED • 15M FALLBACK")
}

data class AlertMonitorSnapshot(
    val status: AlertMonitorStatus = AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS,
    val armedScreenerCount: Int = 0,
    val eligibleSymbolCount: Int = 0,
    val lastSuccessfulFetchMillis: Long = 0L,
    val currentCadenceSeconds: Int = 10,
    val technicalCadenceSeconds: Int = 15,
    val isUsingFallbackWorker: Boolean = false,
    val isBatteryOptimized: Boolean = false,
    val isPausedByUser: Boolean = false,
    val isScreenInteractive: Boolean = true,
    val isServiceRunning: Boolean = false,
    val dailyFgsRuntimeUsedMillis: Long = 0L,
    val dailyFgsRuntimeLimitMillis: Long = 0L,
    val limitationReason: String? = null,
    val lastErrorMessage: String? = null
)

data class VolumeBreakoutAlertEvent(
    val symbol: String,
    val ticker: String,
    val companyName: String,
    val lastPrice: Double,
    val changePercent: Double,
    val volume: Long,
    val volumeRatio: Double,
    val volumeVsWeekAvgPct: Double,
    val matchedScreenerNames: List<String>,
    val detectedAtMillis: Long,
    val freshnessLabel: String = ""
)

/**
 * Single process-wide status store, persistent cross-restart alert deduplication engine,
 * Android 13/14/15+ capability helper, and screener-gated volume breakout detector.
 */
object BackgroundAlertMonitorStore {

    const val VOLUME_BREAKOUT_CHANNEL_ID = "grow_volume_breakout_alerts_v1"
    private const val VOLUME_BREAKOUT_GROUP_KEY = "com.example.VOLUME_BREAKOUT_ALERTS"
    private const val PREFS_NAME = "grow_bg_alert_monitor_v1"
    private const val KEY_USER_PAUSED = "user_paused"
    private const val KEY_LAST_FETCH_MILLIS = "last_successful_fetch_millis"
    private const val KEY_DEDUP_DAY = "dedup_ist_day"
    private const val KEY_DEDUP_ENTRIES = "dedup_entries_map"
    private const val KEY_FGS_DAY = "fgs_runtime_ist_day"
    private const val KEY_FGS_USED_MS = "fgs_runtime_used_ms"
    private const val KEY_FGS_TIMED_OUT_DAY = "fgs_timed_out_ist_day"

    // Android 15 (API 35+) dataSync rolling budget limit (~6 hours per 24h window).
    const val ANDROID_15_DATA_SYNC_LIMIT_MS = 6L * 60L * 60L * 1000L

    // Thresholds for genuine live volume breakout alerts on screener-eligible stocks.
    const val MIN_VOLUME_BREAKOUT_RATIO = 2.0
    const val MIN_VOLUME_VS_WEEK_AVG_PCT = 100.0
    const val VOLUME_ALERT_COOLDOWN_MS = 30L * 60L * 1000L
    const val PRICE_ALERT_COOLDOWN_MS = 12L * 60L * 1000L

    private val _state = MutableStateFlow(AlertMonitorSnapshot())
    val state: StateFlow<AlertMonitorSnapshot> = _state.asStateFlow()

    private val dedupLock = Any()
    private val inMemoryDedup = ConcurrentHashMap<String, Long>()
    @Volatile
    private var loadedDedupDay: String? = null
    @Volatile
    private var initializedFromPrefs = false

    fun istDayKey(nowMillis: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return fmt.format(Date(nowMillis))
    }

    fun formatIstTime(epochMillis: Long): String {
        if (epochMillis <= 0L) return "Waiting for live data"
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = MarketHoursUtil.IST_TIME_ZONE
        }
        return "${fmt.format(Date(epochMillis))} IST"
    }

    fun hydrateIfNeeded(context: Context) {
        if (initializedFromPrefs) return
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val paused = prefs.getBoolean(KEY_USER_PAUSED, false)
        val lastFetch = prefs.getLong(KEY_LAST_FETCH_MILLIS, 0L)
        val batteryOpt = isBatteryOptimizationActive(appContext)
        val isApi35Plus = Build.VERSION.SDK_INT >= 35
        val today = istDayKey()
        val fgsUsed = if (isApi35Plus && prefs.getString(KEY_FGS_DAY, null) == today) {
            prefs.getLong(KEY_FGS_USED_MS, 0L)
        } else {
            0L
        }
        ensureDedupLoaded(appContext, today)
        initializedFromPrefs = true
        _state.value = _state.value.copy(
            isPausedByUser = paused,
            lastSuccessfulFetchMillis = maxOf(_state.value.lastSuccessfulFetchMillis, lastFetch),
            isBatteryOptimized = batteryOpt,
            dailyFgsRuntimeUsedMillis = fgsUsed,
            dailyFgsRuntimeLimitMillis = if (isApi35Plus) ANDROID_15_DATA_SYNC_LIMIT_MS else 0L
        )
    }

    fun updateState(transform: (AlertMonitorSnapshot) -> AlertMonitorSnapshot) {
        _state.value = transform(_state.value)
    }

    fun recordSuccessfulFetch(context: Context, fetchedAtMillis: Long) {
        if (fetchedAtMillis <= 0L) return
        val appContext = context.applicationContext
        val prev = _state.value.lastSuccessfulFetchMillis
        if (fetchedAtMillis > prev) {
            runCatching {
                appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LAST_FETCH_MILLIS, fetchedAtMillis)
                    .apply()
            }
            _state.value = _state.value.copy(
                lastSuccessfulFetchMillis = fetchedAtMillis,
                lastErrorMessage = null
            )
        }
    }

    fun isUserPaused(context: Context): Boolean {
        val appContext = context.applicationContext
        return runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_USER_PAUSED, false)
        }.getOrDefault(false)
    }

    fun setUserPaused(context: Context, paused: Boolean) {
        val appContext = context.applicationContext
        runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_USER_PAUSED, paused)
                .apply()
        }
        _state.value = _state.value.copy(
            isPausedByUser = paused,
            status = if (paused) AlertMonitorStatus.PAUSED_BY_USER else _state.value.status,
            limitationReason = if (paused) "Paused by you. Resume anytime during market hours." else null
        )
    }

    /**
     * Tracks cumulative `dataSync` FGS runtime ONLY on Android 15 (API 35+) where the OS
     * enforces a ~6-hour rolling timeout. Android 13 (Realme Narzo 50A) and Android 14
     * (Nothing Phone) are never shown an irrelevant 6-hour limit warning.
     */
    fun addFgsRuntimeMillisIfApi35(context: Context, deltaMillis: Long): Long {
        if (Build.VERSION.SDK_INT < 35 || deltaMillis <= 0L) return 0L
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = istDayKey()
        val existing = if (prefs.getString(KEY_FGS_DAY, null) == today) {
            prefs.getLong(KEY_FGS_USED_MS, 0L)
        } else {
            0L
        }
        val updated = (existing + deltaMillis).coerceAtLeast(0L)
        prefs.edit()
            .putString(KEY_FGS_DAY, today)
            .putLong(KEY_FGS_USED_MS, updated)
            .apply()
        _state.value = _state.value.copy(
            dailyFgsRuntimeUsedMillis = updated,
            dailyFgsRuntimeLimitMillis = ANDROID_15_DATA_SYNC_LIMIT_MS
        )
        return updated
    }

    fun markFgsTimedOutToday(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val appContext = context.applicationContext
        val today = istDayKey()
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FGS_TIMED_OUT_DAY, today)
            .apply()
        _state.value = _state.value.copy(
            status = AlertMonitorStatus.LIMITED_OS_TIMEOUT,
            isUsingFallbackWorker = true,
            isServiceRunning = false,
            limitationReason = "Android 15+ daily 6h live-service cap reached. Switched to 15m battery-safe checks."
        )
    }

    fun hasFgsTimedOutToday(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 35) return false
        val appContext = context.applicationContext
        val today = istDayKey()
        return appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FGS_TIMED_OUT_DAY, null) == today
    }

    fun refreshBatteryOptimizationState(context: Context): Boolean {
        val optimized = isBatteryOptimizationActive(context)
        if (_state.value.isBatteryOptimized != optimized) {
            _state.value = _state.value.copy(isBatteryOptimized = optimized)
        }
        return optimized
    }

    /**
     * Returns true if Android battery optimization is currently restricting this app.
     * Uses standard [PowerManager.isIgnoringBatteryOptimizations] — requires zero special permissions.
     */
    fun isBatteryOptimizationActive(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm != null && !pm.isIgnoringBatteryOptimizations(context.applicationContext.packageName)
        } else {
            false
        }
    }.getOrDefault(false)

    /**
     * Play-policy-compliant helper opening standard Android App Info / Battery Optimization settings
     * (never uses the restricted `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission).
     */
    fun openBatterySettings(context: Context) {
        val appContext = context.applicationContext
        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", appContext.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val batteryListIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // App Details directly exposes Battery -> Unrestricted on Realme UI (Android 13) & Nothing OS (Android 14).
        val launched = runCatching { appContext.startActivity(appDetailsIntent) }.isSuccess
        if (!launched) {
            runCatching { appContext.startActivity(batteryListIntent) }
        }
    }

    fun openNotificationSettings(context: Context) {
        val appContext = context.applicationContext
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, appContext.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", appContext.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { appContext.startActivity(intent) }
    }

    private fun ensureDedupLoaded(context: Context, dayKey: String) {
        if (loadedDedupDay == dayKey) return
        synchronized(dedupLock) {
            if (loadedDedupDay == dayKey) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedDay = prefs.getString(KEY_DEDUP_DAY, null)
            inMemoryDedup.clear()
            if (savedDay == dayKey) {
                val raw = prefs.getStringSet(KEY_DEDUP_ENTRIES, emptySet()).orEmpty()
                for (entry in raw) {
                    val splitIdx = entry.lastIndexOf('=')
                    if (splitIdx > 0) {
                        val key = entry.substring(0, splitIdx)
                        val ts = entry.substring(splitIdx + 1).toLongOrNull() ?: continue
                        inMemoryDedup[key] = ts
                    }
                }
            } else {
                prefs.edit()
                    .putString(KEY_DEDUP_DAY, dayKey)
                    .putStringSet(KEY_DEDUP_ENTRIES, emptySet())
                    .apply()
            }
            loadedDedupDay = dayKey
        }
    }

    /**
     * Persistent cross-restart deduplication gate.
     * Returns true and records [nowMillis] if [alertKey] has not fired within [cooldownMs]
     * (or on the current IST trading day when [oncePerIstDay] is true).
     */
    fun canFireAndMark(
        context: Context,
        alertKey: String,
        cooldownMs: Long = VOLUME_ALERT_COOLDOWN_MS,
        oncePerIstDay: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val dayKey = istDayKey(nowMillis)
        ensureDedupLoaded(context, dayKey)
        synchronized(dedupLock) {
            val prevTs = inMemoryDedup[alertKey]
            if (prevTs != null) {
                if (oncePerIstDay) return false
                if ((nowMillis - prevTs) in 0L until cooldownMs) return false
            }
            inMemoryDedup[alertKey] = nowMillis
            // Bound persisted entries so SharedPreferences stays tiny
            if (inMemoryDedup.size > 800) {
                val oldestKeys = inMemoryDedup.entries
                    .sortedBy { it.value }
                    .take(inMemoryDedup.size - 600)
                    .map { it.key }
                oldestKeys.forEach { inMemoryDedup.remove(it) }
            }
            val serialized = inMemoryDedup.entries.mapTo(HashSet(inMemoryDedup.size)) { "${it.key}=${it.value}" }
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_DEDUP_DAY, dayKey)
                    .putStringSet(KEY_DEDUP_ENTRIES, serialized)
                    .apply()
            }
            return true
        }
    }

    fun ensureVolumeBreakoutChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val existing = nm.getNotificationChannel(VOLUME_BREAKOUT_CHANNEL_ID)
        if (existing != null && existing.importance >= NotificationManager.IMPORTANCE_HIGH) return
        val soundUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channel = NotificationChannel(
            VOLUME_BREAKOUT_CHANNEL_ID,
            "Volume Breakout Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when stocks inside your alert-enabled screeners hit a live volume breakout."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 200L, 120L, 240L)
            if (soundUri != null) setSound(soundUri, audioAttrs)
        }
        nm.createNotificationChannel(channel)
    }

    /**
     * Evaluates genuine live volume breakout spikes strictly for stocks inside alert-enabled
     * screeners ([eligibleScreenerNamesBySymbol]).
     */
    fun evaluateVolumeBreakouts(
        context: Context,
        stocks: List<IntradayStock>,
        eligibleScreenerNamesBySymbol: Map<String, List<String>>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<VolumeBreakoutAlertEvent> {
        if (stocks.isEmpty() || eligibleScreenerNamesBySymbol.isEmpty()) return emptyList()
        if (!MarketHoursUtil.isIndianMarketOpen(nowMillis)) return emptyList()

        val events = ArrayList<VolumeBreakoutAlertEvent>()
        for (stock in stocks) {
            val assessment = com.example.data.repository.QuoteFreshnessEvaluator.evaluateStock(
                stock = stock,
                nowMillis = nowMillis,
                marketOpen = true
            )
            if (!assessment.isEligibleForPriceAlert) continue
            val symUpper = stock.metadata.symbol.trim().uppercase(Locale.US)
            val matchedScreeners = eligibleScreenerNamesBySymbol[symUpper] ?: continue
            if (matchedScreeners.isEmpty()) continue
            if (stock.volume <= 0L || !stock.lastPrice.isFinite() || stock.lastPrice <= 0.0) continue

            val ratio = stock.technicals.volumeRatio.takeIf { it.isFinite() } ?: 0.0
            val vsAvgPct = stock.volumeVsWeekAvgPercent.takeIf { it.isFinite() } ?: 0.0
            val isBreakout = ratio >= MIN_VOLUME_BREAKOUT_RATIO || vsAvgPct >= MIN_VOLUME_VS_WEEK_AVG_PCT
            if (!isBreakout) continue

            val key = "vol_brk|$symUpper"
            if (canFireAndMark(
                    context = context,
                    alertKey = key,
                    cooldownMs = VOLUME_ALERT_COOLDOWN_MS,
                    oncePerIstDay = true,
                    nowMillis = nowMillis
                )
            ) {
                val ticker = stock.metadata.ticker.ifBlank { symUpper.substringBefore('.') }
                events.add(
                    VolumeBreakoutAlertEvent(
                        symbol = stock.metadata.symbol,
                        ticker = ticker,
                        companyName = stock.metadata.companyName.ifBlank { ticker },
                        lastPrice = stock.lastPrice,
                        changePercent = stock.changePercent.takeIf { it.isFinite() } ?: 0.0,
                        volume = stock.volume,
                        volumeRatio = ratio,
                        volumeVsWeekAvgPct = vsAvgPct,
                        matchedScreenerNames = matchedScreeners.distinct(),
                        detectedAtMillis = nowMillis,
                        freshnessLabel = assessment.shortAlertLabel()
                    )
                )
            }
        }
        return events
    }

    fun dispatchVolumeBreakoutNotifications(
        context: Context,
        events: List<VolumeBreakoutAlertEvent>
    ) {
        if (events.isEmpty()) return
        val appContext = context.applicationContext
        if (!ScreenerAlertNotifier.hasNotificationPermission(appContext)) return
        ensureVolumeBreakoutChannel(appContext)
        ScreenerAlertNotifier.playAlertSoundWithFocus(appContext)

        val nm = NotificationManagerCompat.from(appContext)
        events.take(5).forEachIndexed { idx, ev ->
            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL, ev.symbol)
            }
            val requestCode = ("vol_brk_${ev.symbol}").hashCode()
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                requestCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val spikeLabel = if (ev.volumeRatio >= MIN_VOLUME_BREAKOUT_RATIO) {
                String.format(Locale.US, "%.1fx avg vol", ev.volumeRatio)
            } else {
                String.format(Locale.US, "+%.0f%% vs wk avg", ev.volumeVsWeekAvgPct)
            }
            val scrLabel = ev.matchedScreenerNames.joinToString(", ")
            val freshnessPart = ev.freshnessLabel.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
            val title = "Volume Breakout: ${ev.ticker} ($spikeLabel)"
            val body = "LTP ₹${Formatters.formatNumber(ev.lastPrice)} (${Formatters.formatSignedPercent(ev.changePercent)}) • Screener: $scrLabel$freshnessPart"

            val builder = NotificationCompat.Builder(appContext, VOLUME_BREAKOUT_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setGroup(VOLUME_BREAKOUT_GROUP_KEY)
                .setContentIntent(pendingIntent)
                .setWhen(ev.detectedAtMillis)
                .setShowWhen(true)
            if (idx > 0) {
                builder.setSilent(true)
            }
            runCatching {
                nm.notify(requestCode, builder.build())
            }
        }
    }

    fun volumeEventsToHistoryItems(events: List<VolumeBreakoutAlertEvent>): List<NewStockAlertNotificationItem> =
        events.map { ev ->
            val spikeLabel = if (ev.volumeRatio >= MIN_VOLUME_BREAKOUT_RATIO) {
                String.format(Locale.US, "%.1fx Vol", ev.volumeRatio)
            } else {
                String.format(Locale.US, "+%.0f%% Vol", ev.volumeVsWeekAvgPct)
            }
            val screenerLabel = ev.matchedScreenerNames.joinToString(", ")
            NewStockAlertNotificationItem(
                id = ScreenerNewStockAlertTracker.alertHistoryKey("vol_brk", ev.symbol),
                symbol = ev.symbol,
                ticker = ev.ticker,
                companyName = ev.companyName,
                screenerId = "vol_breakout",
                screenerName = "Volume Breakout ($spikeLabel) • $screenerLabel",
                detectedPrice = ev.lastPrice,
                detectedChangePercent = ev.changePercent,
                detectedAtMillis = ev.detectedAtMillis,
                isRead = false,
                hitCount = 1,
                matchedScreenerNames = ev.matchedScreenerNames
            )
        }

    fun notificationTitle(snapshot: AlertMonitorSnapshot): String = when (snapshot.status) {
        AlertMonitorStatus.ACTIVE -> {
            val scr = if (snapshot.armedScreenerCount == 1) "1 screener" else "${snapshot.armedScreenerCount} screeners"
            "Alert Monitor Active • $scr (${snapshot.eligibleSymbolCount})"
        }
        AlertMonitorStatus.DEGRADED_BATTERY_SAVER ->
            "Alert Monitor Reduced • Battery Saver"
        AlertMonitorStatus.OFFLINE_WAITING ->
            "Alert Monitor Offline • Waiting"
        AlertMonitorStatus.RECONNECTING_BACKOFF ->
            "Alert Monitor Reconnecting…"
        AlertMonitorStatus.PAUSED_BY_USER ->
            "Alert Monitor Paused"
        AlertMonitorStatus.PAUSED_MARKET_CLOSED ->
            "Alert Monitor Paused • Market Closed"
        AlertMonitorStatus.PAUSED_NO_ALERT_SCREENERS ->
            "Alert Monitor Idle • No Alert Screeners"
        AlertMonitorStatus.LIMITED_PERMISSION_DENIED ->
            "Alert Monitor Limited • Permission Needed"
        AlertMonitorStatus.LIMITED_BACKGROUND_START ->
            "Alert Monitor Limited • Open App to Resume"
        AlertMonitorStatus.LIMITED_OS_TIMEOUT ->
            "Alert Monitor Limited • 15m Fallback"
    }

    fun notificationSubtitle(snapshot: AlertMonitorSnapshot): String {
        val tsText = if (snapshot.lastSuccessfulFetchMillis > 0L) {
            "Last data ${formatIstTime(snapshot.lastSuccessfulFetchMillis)}"
        } else {
            "Waiting for live quote"
        }
        return when (snapshot.status) {
            AlertMonitorStatus.ACTIVE ->
                "$tsText • ${snapshot.currentCadenceSeconds}s check • Price, Vol & Tech"
            AlertMonitorStatus.DEGRADED_BATTERY_SAVER ->
                "$tsText • ${snapshot.currentCadenceSeconds}s reduced cadence"
            AlertMonitorStatus.OFFLINE_WAITING ->
                "$tsText • Auto-resumes when online"
            AlertMonitorStatus.RECONNECTING_BACKOFF ->
                "$tsText • Retrying in ${snapshot.currentCadenceSeconds}s"
            else ->
                snapshot.limitationReason?.takeIf { it.isNotBlank() } ?: tsText
        }
    }
}
