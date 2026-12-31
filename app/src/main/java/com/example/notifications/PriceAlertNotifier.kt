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
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.model.PriceAlertType
import com.example.domain.model.StockPriceAlert
import java.util.Locale

object PriceAlertNotifier {

    const val CHANNEL_ID = "grow_price_alerts_v2"
    const val EXTRA_ALERT_SYMBOL = "extra_alert_symbol"
    private val VIBRATION_PATTERN = longArrayOf(0L, 280L, 140L, 320L)

    private fun resolveAlertSoundUri(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val existing = mgr.getNotificationChannel(CHANNEL_ID)
                if (existing == null) {
                    val soundUri = resolveAlertSoundUri()
                    val audioAttrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Stock Price Alerts",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Real-time Buy and Sell target price alerts from live market data"
                        enableVibration(true)
                        vibrationPattern = VIBRATION_PATTERN
                        enableLights(true)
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
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun showAlertTriggeredNotification(
        context: Context,
        alert: StockPriceAlert,
        livePrice: Double,
        freshnessLabel: String? = null
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        ScreenerAlertNotifier.playAlertSoundWithFocus(context)

        val actionWord = if (alert.alertType == PriceAlertType.BUY) "BUY Target Hit" else "SELL Target Hit"
        val cmpSign = if (alert.alertType == PriceAlertType.BUY) "<=" else ">="
        val title = "$actionWord: ${alert.ticker}"
        val freshnessSuffix = freshnessLabel?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
        val body = String.format(
            Locale.US,
            "%s reached ₹%.2f (%s target ₹%.2f)%s",
            alert.companyName.ifBlank { alert.ticker },
            livePrice,
            cmpSign,
            alert.targetPrice,
            freshnessSuffix
        )

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_ALERT_SYMBOL, alert.symbol)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            alert.id.hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val soundUri = resolveAlertSoundUri()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVibrate(VIBRATION_PATTERN)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
        if (soundUri != null) {
            builder.setSound(soundUri)
        }
        val notification = builder.build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        try {
            NotificationManagerCompat.from(context).notify(alert.id.hashCode(), notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        } catch (_: Throwable) {
            // Ignore notification dispatch failures
        }
    }
}
