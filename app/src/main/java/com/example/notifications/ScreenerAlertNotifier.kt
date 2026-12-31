package com.example.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.IntradayStock
import com.example.ui.components.Formatters

/**
 * Dispatches audible Android notifications and plays a phone alert alarm with proper
 * AudioFocus management (MediaPlayer + RingtoneManager fallback) whenever a NEW stock
 * enters a monitored Grow Screener or Chartink Atlas widget.
 */
object ScreenerAlertNotifier {

    const val CHANNEL_ID = "grow_screener_new_stock_alerts_v2"
    private const val LEGACY_CHANNEL_ID = "grow_screener_new_stock_alerts"
    private const val GROUP_KEY = "com.example.SCREENER_NEW_STOCK_ALERTS"
    private const val MAX_INDIVIDUAL_PER_BATCH = 5
    private const val SOUND_COOLDOWN_MS = 2_200L
    private const val MAX_ALARM_DURATION_MS = 3_500L
    const val SYMBOL_SCREENER_COOLDOWN_MS = 12 * 60_000L

    private val audioLock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lastNotifiedBySymbolScreener = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Volatile
    private var lastAlertAudioAtMillis: Long = 0L
    private var activeMediaPlayer: MediaPlayer? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    fun canNotifySymbolForScreener(
        screenerId: String,
        symbol: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val key = "${screenerId.trim()}|${symbol.trim().uppercase(java.util.Locale.US)}"
        val last = lastNotifiedBySymbolScreener[key] ?: return true
        return (nowMillis - last) >= SYMBOL_SCREENER_COOLDOWN_MS
    }

    private fun markNotifiedSymbolForScreener(
        screenerId: String,
        symbol: String,
        nowMillis: Long
    ) {
        val key = "${screenerId.trim()}|${symbol.trim().uppercase(java.util.Locale.US)}"
        lastNotifiedBySymbolScreener[key] = nowMillis
        if (lastNotifiedBySymbolScreener.size > 2000) {
            val cutoff = nowMillis - (SYMBOL_SCREENER_COOLDOWN_MS * 2)
            lastNotifiedBySymbolScreener.entries.removeIf { it.value < cutoff }
        }
    }

    private fun claimAudibleSlot(nowMillis: Long): Boolean = synchronized(audioLock) {
        if (nowMillis - lastAlertAudioAtMillis >= SOUND_COOLDOWN_MS) {
            lastAlertAudioAtMillis = nowMillis
            true
        } else {
            false
        }
    }

    /**
     * Plays the phone's notification/alarm tone immediately with transient ducking AudioFocus
     * so foreground & background screener triggers are always heard cleanly without clipping.
     */
    fun playAlertSoundWithFocus(context: Context, forceBypassCooldown: Boolean = false) {
        if (!forceBypassCooldown && !claimAudibleSlot(System.currentTimeMillis())) return
        val appContext = context.applicationContext
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: return

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        fun releaseResourcesLocked() {
            runCatching {
                activeMediaPlayer?.let { mp ->
                    if (mp.isPlaying) mp.stop()
                    mp.reset()
                    mp.release()
                }
            }
            activeMediaPlayer = null
            if (audioManager != null) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        activeFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                        activeFocusRequest = null
                    } else {
                        @Suppress("DEPRECATION")
                        audioManager.abandonAudioFocus(null)
                    }
                }
            }
        }

        val playedViaMediaPlayer = synchronized(audioLock) {
            releaseResourcesLocked()
            if (audioManager != null) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(audioAttrs)
                            .setOnAudioFocusChangeListener { /* transient cue */ }
                            .build()
                        activeFocusRequest = req
                        audioManager.requestAudioFocus(req)
                    } else {
                        @Suppress("DEPRECATION")
                        audioManager.requestAudioFocus(
                            null,
                            AudioManager.STREAM_NOTIFICATION,
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                        )
                    }
                }
            }

            runCatching {
                val player = MediaPlayer().apply {
                    setAudioAttributes(audioAttrs)
                    setDataSource(appContext, soundUri)
                    isLooping = false
                    setOnCompletionListener {
                        synchronized(audioLock) { releaseResourcesLocked() }
                    }
                    setOnErrorListener { _, _, _ ->
                        synchronized(audioLock) { releaseResourcesLocked() }
                        true
                    }
                    prepare()
                    start()
                }
                activeMediaPlayer = player
                mainHandler.postDelayed({
                    synchronized(audioLock) {
                        if (activeMediaPlayer === player) {
                            releaseResourcesLocked()
                        }
                    }
                }, MAX_ALARM_DURATION_MS)
                true
            }.getOrElse {
                releaseResourcesLocked()
                false
            }
        }

        if (!playedViaMediaPlayer) {
            runCatching {
                val ringtone = RingtoneManager.getRingtone(appContext, soundUri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ringtone?.isLooping = false
                }
                ringtone?.audioAttributes = audioAttrs
                ringtone?.play()
                mainHandler.postDelayed({
                    runCatching { if (ringtone?.isPlaying == true) ringtone.stop() }
                }, MAX_ALARM_DURATION_MS)
            }
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                runCatching { mgr.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
                if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                    val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "New Screener Stock Alerts",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Audible heads-up alerts when a new stock enters monitored screener results"
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                        enableLights(true)
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0L, 280L, 120L, 280L)
                        if (soundUri != null) {
                            setSound(soundUri, audioAttrs)
                        }
                    }
                    mgr.createNotificationChannel(channel)
                }
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return PriceAlertNotifier.hasNotificationPermission(context)
    }

    /**
     * Plays an immediate audible alert alarm (with AudioFocus) and posts individual native
     * Android push notifications containing the symbol, screener/widget name, and live price.
     */
    fun showNewStockAlerts(
        context: Context,
        screenerId: String,
        screenerName: String,
        newStocks: List<IntradayStock>,
        detectedAtMillis: Long = System.currentTimeMillis(),
        freshnessLabelsBySymbol: Map<String, String> = emptyMap()
    ): Int {
        if (newStocks.isEmpty()) return 0
        ensureChannel(context)

        // Android 13+ compliance: always verify notification permission before playing alert sound
        if (!hasNotificationPermission(context)) {
            Log.w("ScreenerAlertNotifier", "Skipping mobile alert for $screenerName: POST_NOTIFICATIONS permission not granted")
            return 0
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return 0
        }

        val nowMillis = System.currentTimeMillis()
        val eligibleStocks = newStocks.filter { stock ->
            canNotifySymbolForScreener(screenerId, stock.metadata.symbol, nowMillis)
        }
        if (eligibleStocks.isEmpty()) return 0
        eligibleStocks.forEach { stock ->
            markNotifiedSymbolForScreener(screenerId, stock.metadata.symbol, nowMillis)
        }

        val playAudioForLead = claimAudibleSlot(nowMillis)
        if (playAudioForLead) {
            playAlertSoundWithFocus(context, forceBypassCooldown = true)
        }

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val manager = NotificationManagerCompat.from(context)
        val dayKey = ScreenerNewStockAlertTracker.istTradingDayKey(detectedAtMillis)
        val detectedTimeText = ScreenerNewStockAlertTracker.formatDetectionTimeIst(detectedAtMillis)
        var postedCount = 0

        val toPost = eligibleStocks.take(MAX_INDIVIDUAL_PER_BATCH)
        toPost.forEachIndexed { index, stock ->
            val isAudibleLead = playAudioForLead && index == 0
            val symbol = stock.metadata.symbol
            val ticker = stock.metadata.ticker.ifBlank { symbol.substringBefore('.') }
            val companyName = stock.metadata.companyName.ifBlank { ticker }
            val pricePart = if (stock.lastPrice > 0.0) {
                val priceText = "₹${Formatters.formatNumber(stock.lastPrice)}"
                val pctText = Formatters.formatSignedPercent(stock.changePercent)
                " at $priceText ($pctText)"
            } else {
                ""
            }

            val freshnessPart = freshnessLabelsBySymbol[symbol.trim().uppercase(java.util.Locale.US)]
                ?.takeIf { it.isNotBlank() }
                ?.let { " • $it" }
                .orEmpty()
            val title = "New Alert • $ticker ($screenerName)"
            val body = "$companyName ($symbol) entered $screenerName$pricePart$freshnessPart • $detectedTimeText"

            val notifId = ("screener_new|$dayKey|$screenerId|$symbol").hashCode()
            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL, symbol)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setGroup(GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setWhen(detectedAtMillis)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)

            if (isAudibleLead) {
                builder.setDefaults(NotificationCompat.DEFAULT_ALL)
                builder.setVibrate(longArrayOf(0L, 280L, 120L, 280L))
                if (soundUri != null) {
                    builder.setSound(soundUri)
                }
            } else {
                builder.setDefaults(NotificationCompat.DEFAULT_LIGHTS or NotificationCompat.DEFAULT_VIBRATE)
            }

            try {
                manager.notify(notifId, builder.build())
                postedCount++
            } catch (se: SecurityException) {
                Log.w("ScreenerAlertNotifier", "Notification SecurityException: ${se.message}")
                return postedCount
            } catch (t: Throwable) {
                Log.w("ScreenerAlertNotifier", "Notification notify failed: ${t.message}")
            }
        }

        if (eligibleStocks.size > MAX_INDIVIDUAL_PER_BATCH) {
            val remaining = eligibleStocks.size - MAX_INDIVIDUAL_PER_BATCH
            val extraTickers = eligibleStocks.drop(MAX_INDIVIDUAL_PER_BATCH)
                .take(4)
                .joinToString(", ") { "${it.metadata.companyName.ifBlank { it.metadata.ticker }} (${it.metadata.symbol})" }
            val summaryTitle = "$screenerName: ${eligibleStocks.size} new stocks matched"
            val summaryBody = "+$remaining more: $extraTickers"
            val summaryId = ("screener_summary|$screenerId").hashCode()

            val summaryNotification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(summaryTitle)
                .setContentText(summaryBody)
                .setStyle(NotificationCompat.BigTextStyle().bigText(summaryBody))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setGroup(GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setGroupSummary(true)
                .setSilent(true)
                .setAutoCancel(true)
                .build()
            try {
                manager.notify(summaryId, summaryNotification)
            } catch (_: Throwable) {
                // Ignore
            }
        }

        return postedCount
    }
}
