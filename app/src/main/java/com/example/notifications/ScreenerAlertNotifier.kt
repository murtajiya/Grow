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

/**
 * Dispatches audible Android notifications (with alarm/notification sound and vibration)
 * whenever a NEW stock enters a monitored screener's results.
 * Respects Android 13+ POST_NOTIFICATIONS runtime permission and system notification settings.
 */
object ScreenerAlertNotifier {

    const val CHANNEL_ID = "grow_screener_new_stock_alerts"
    private const val GROUP_KEY = "com.example.SCREENER_NEW_STOCK_ALERTS"
    private const val MAX_INDIVIDUAL_PER_BATCH = 5
    private const val SOUND_COOLDOWN_MS = 2_200L
    private val audioLock = Any()
    @Volatile
    private var lastAlertAudioAtMillis: Long = 0L

    private fun claimAudibleSlot(nowMillis: Long): Boolean = synchronized(audioLock) {
        if (nowMillis - lastAlertAudioAtMillis >= SOUND_COOLDOWN_MS) {
            lastAlertAudioAtMillis = nowMillis
            true
        } else {
            false
        }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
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
                        description = "Audible alerts when a new stock enters monitored screener results"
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
     * Posts individual notifications (including stock name and symbol) for each newly matched stock.
     * Plays sound and vibration on at most ONE lead notification per burst (with cooldown across
     * simultaneous screener bursts) and marks remaining batch items & summary silent so audio never
     * overlaps, stutters, or gets rate-limited by Android.
     */
    fun showNewStockAlerts(
        context: Context,
        screenerId: String,
        screenerName: String,
        newStocks: List<IntradayStock>,
        detectedAtMillis: Long = System.currentTimeMillis()
    ): Int {
        if (newStocks.isEmpty()) return 0
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return 0
        }

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val manager = NotificationManagerCompat.from(context)
        val detectedTimeText = ScreenerNewStockAlertTracker.formatDetectionTimeIst(detectedAtMillis)
        val playAudioForLead = claimAudibleSlot(System.currentTimeMillis())
        var postedCount = 0

        val toPost = newStocks.take(MAX_INDIVIDUAL_PER_BATCH)
        toPost.forEachIndexed { index, stock ->
            val isAudibleLead = playAudioForLead && index == 0
            val symbol = stock.metadata.symbol
            val ticker = stock.metadata.ticker.ifBlank { symbol }
            val companyName = stock.metadata.companyName.ifBlank { ticker }
            val priceText = "₹${Formatters.formatNumber(stock.lastPrice)}"
            val pctText = Formatters.formatSignedPercent(stock.changePercent)

            val title = "New Stock Alert • $ticker"
            val body = "$companyName ($symbol) entered $screenerName at $priceText ($pctText) • $detectedTimeText"

            val notifId = ("screener_new|$screenerId|$symbol").hashCode()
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
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setGroup(GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .setSilent(!isAudibleLead)
                .setOnlyAlertOnce(!isAudibleLead)
                .setContentIntent(pendingIntent)

            if (isAudibleLead) {
                builder.setVibrate(longArrayOf(0L, 280L, 120L, 280L))
                if (soundUri != null) {
                    builder.setSound(soundUri)
                }
            }

            try {
                manager.notify(notifId, builder.build())
                postedCount++
            } catch (_: SecurityException) {
                return postedCount
            } catch (_: Throwable) {
                // Ignore transient notification system errors
            }
        }

        if (newStocks.size > MAX_INDIVIDUAL_PER_BATCH) {
            val remaining = newStocks.size - MAX_INDIVIDUAL_PER_BATCH
            val extraTickers = newStocks.drop(MAX_INDIVIDUAL_PER_BATCH)
                .take(4)
                .joinToString(", ") { "${it.metadata.companyName.ifBlank { it.metadata.ticker }} (${it.metadata.symbol})" }
            val summaryTitle = "$screenerName: ${newStocks.size} new stocks matched"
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
