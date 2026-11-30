package com.example.ui.components

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Formatters {
    private val indianLocale = Locale("en", "IN")

    fun formatInr(value: Double, decimals: Int = 2): String {
        val formatter = NumberFormat.getCurrencyInstance(indianLocale).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }
        return formatter.format(value)
    }

    fun formatNumber(value: Double, decimals: Int = 2): String {
        return String.format(indianLocale, "%,.${decimals}f", value)
    }

    fun formatSignedChange(change: Double, changePercent: Double): String {
        val sign = if (change >= 0) "+" else "-"
        return String.format(
            indianLocale,
            "%s%.2f (%s%.2f%%)",
            sign,
            abs(change),
            sign,
            abs(changePercent)
        )
    }

    fun formatSignedPercent(changePercent: Double): String {
        val sign = if (changePercent >= 0) "+" else "-"
        return String.format(indianLocale, "%s%.2f%%", sign, abs(changePercent))
    }

    fun formatVolume(volume: Long): String {
        return when {
            volume >= 10_000_000L -> String.format(indianLocale, "%.2f Cr", volume / 10_000_000.0)
            volume >= 100_000L -> String.format(indianLocale, "%.2f L", volume / 100_000.0)
            volume >= 1_000L -> String.format(indianLocale, "%.1f K", volume / 1_000.0)
            else -> volume.toString()
        }
    }

    fun formatTime(timestampSec: Long): String {
        val sdf = SimpleDateFormat("HH:mm", indianLocale).apply {
            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
        }
        return sdf.format(Date(timestampSec * 1000L))
    }

    fun formatDateTime(timestampSec: Long): String {
        val sdf = SimpleDateFormat("dd MMM, HH:mm", indianLocale).apply {
            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
        }
        return sdf.format(Date(timestampSec * 1000L))
    }

    fun formatUpdatedTime(millis: Long): String {
        if (millis <= 0L) return "—"
        val sdf = SimpleDateFormat("HH:mm:ss", indianLocale).apply {
            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
        }
        return sdf.format(Date(millis))
    }

    fun formatLastUpdated(millis: Long): String {
        if (millis <= 0L) return ""
        val sdf = SimpleDateFormat("dd MMM, hh:mm:ss a", indianLocale).apply {
            timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
        }
        return "Updated ${sdf.format(Date(millis))} IST"
    }
}
