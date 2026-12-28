package com.example.util

import android.os.Build
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class DashboardRefreshState(val label: String) {
  UPDATING("Updating..."),
  UPDATED_JUST_NOW("Updated just now"),
  UPDATED_60S("Updated (1m)"),
  REFRESH_FAILED("Refresh failed"),
  MARKET_CLOSED("MARKET CLOSED")
}

enum class ActualMarketDataStatus(val label: String) {
  REAL_TIME("REAL-TIME"),
  DELAYED("DELAYED"),
  STALE_DATA("STALE DATA"),
  MARKET_CLOSED("MARKET CLOSED")
}

data class SpecialTradingSession(
  val dateIso: String, // YYYY-MM-DD in IST
  val sessionName: String,
  val openHour: Int,
  val openMinute: Int,
  val closeHour: Int,
  val closeMinute: Int
) {
  val startMinuteOfDay: Int get() = openHour * 60 + openMinute
  val endMinuteOfDay: Int get() = closeHour * 60 + closeMinute
}

data class MarketSessionInfo(
  val isOpen: Boolean,
  val statusLabel: String, // "PRE-MARKET", "OPEN", or "MARKET CLOSED"
  val reason: String, // e.g., "Regular NSE/BSE Equity Session", "Weekend (Saturday)", "NSE Holiday: Diwali", "Pre-Market Live (09:00 AM – 09:15 AM IST)"
  val nextOpenDescription: String, // e.g., "Mon, 09 Nov • 09:00 AM IST" or "Today • 09:00 AM IST"
  val currentIstTimeFormatted: String,
  val isHoliday: Boolean = false,
  val holidayName: String? = null,
  val isSpecialSession: Boolean = false,
  val specialSessionName: String? = null,
  val isPreMarket: Boolean = false
)

data class MarketDataTelemetry(
  val marketStatus: String = if (MarketHoursUtil.isIndianMarketOpen()) "OPEN" else "MARKET CLOSED",
  val isMarketOpen: Boolean = MarketHoursUtil.isIndianMarketOpen(),
  val refreshState: DashboardRefreshState = if (MarketHoursUtil.isIndianMarketOpen()) DashboardRefreshState.UPDATED_60S else DashboardRefreshState.MARKET_CLOSED,
  val dataStatus: ActualMarketDataStatus = if (MarketHoursUtil.isIndianMarketOpen()) ActualMarketDataStatus.DELAYED else ActualMarketDataStatus.MARKET_CLOSED,
  val exchangeDataTime: String = "--:--:--",
  val lastFetchTime: String = "--:--:--",
  val actualDelaySeconds: Long = 0L,
  val actualDelayFormatted: String = "Checking feed...",
  val dataProvider: String = "Chartink Web / NSE Feed",
  val nextMarketOpenText: String = MarketHoursUtil.evaluateMarketSession().nextOpenDescription,
  val sessionReason: String = MarketHoursUtil.evaluateMarketSession().reason,
  val subscriptionNote: String? = null,
  val dataTimestampMillis: Long = System.currentTimeMillis()
)

object MarketHoursUtil {

  const val IST_ZONE_ID: String = "Asia/Kolkata"
  val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone(IST_ZONE_ID)

  const val PRE_MARKET_OPEN_MINUTE = 9 * 60     // 09:00 AM IST = 540 (NSE/BSE Pre-Open Call Auction)
  const val PRE_MARKET_OPEN_SECOND = PRE_MARKET_OPEN_MINUTE * 60L
  const val REGULAR_OPEN_MINUTE = 9 * 60 + 15   // 09:15 AM IST = 555
  const val REGULAR_CLOSE_MINUTE = 15 * 60 + 30 // 03:30 PM IST = 930
  const val REGULAR_OPEN_SECOND = REGULAR_OPEN_MINUTE * 60L
  const val REGULAR_CLOSE_SECOND = REGULAR_CLOSE_MINUTE * 60L

  /**
   * Synchronizes the JVM default timezone inside the app process to Asia/Kolkata (IST)
   * so simulator/emulator devices configured in non-IST timezones still evaluate and format
   * dates/times in IST while staying anchored to actual system epoch time.
   */
  fun ensureIstDefaultTimeZone() {
    val ist = TimeZone.getTimeZone(IST_ZONE_ID)
    if (TimeZone.getDefault().id != ist.id) {
      TimeZone.setDefault(ist)
    }
  }

  fun istCalendar(epochMillis: Long = System.currentTimeMillis()): Calendar {
    return Calendar.getInstance(TimeZone.getTimeZone(IST_ZONE_ID), Locale.US).apply {
      timeInMillis = epochMillis
    }
  }

  fun istDateFormat(pattern: String, locale: Locale = Locale.US): SimpleDateFormat {
    return SimpleDateFormat(pattern, locale).apply {
      timeZone = TimeZone.getTimeZone(IST_ZONE_ID)
    }
  }

  /**
   * Queries the Asia/Kolkata timezone definition directly for the offset at [epochSeconds]
   * instead of using hardcoded manual UTC offsets.
   */
  fun istOffsetSecondsAt(epochSeconds: Long): Long {
    return IST_TIME_ZONE.getOffset(epochSeconds * 1000L) / 1000L
  }

  fun istEpochDay(epochSeconds: Long): Long {
    return Math.floorDiv(epochSeconds + istOffsetSecondsAt(epochSeconds), 86_400L)
  }

  fun istSecondsIntoDay(epochSeconds: Long): Long {
    return Math.floorMod(epochSeconds + istOffsetSecondsAt(epochSeconds), 86_400L)
  }

  /**
   * ISO week index (Monday–Sunday) derived from the Asia/Kolkata calendar day.
   */
  fun istIsoWeekIndex(epochSeconds: Long): Long {
    return Math.floorDiv(istEpochDay(epochSeconds) + 3L, 7L)
  }

  /**
   * Calendar (year * 12 + month0) index derived from the Asia/Kolkata calendar day.
   */
  fun istYearMonthIndex(epochSeconds: Long): Int {
    val z = istEpochDay(epochSeconds) + 719468L
    val era = Math.floorDiv(z, 146097L)
    val doe = z - era * 146097L
    val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
    val y = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val m = mp + if (mp < 10L) 3L else -9L
    val year = (y + if (m <= 2L) 1L else 0L).toInt()
    val month0 = (m - 1L).toInt()
    return year * 12 + month0
  }

  fun isIstWeekCompleted(candleTimestampSec: Long, referenceTimeSec: Long): Boolean {
    val candleWeek = istIsoWeekIndex(candleTimestampSec)
    val refWeek = istIsoWeekIndex(referenceTimeSec)
    return when {
      candleWeek < refWeek -> true
      candleWeek > refWeek -> false
      else -> {
        val refCal = istCalendar(referenceTimeSec * 1000L)
        val dow = refCal.get(Calendar.DAY_OF_WEEK)
        val refSecIntoDay = istSecondsIntoDay(referenceTimeSec)
        dow == Calendar.SATURDAY ||
          dow == Calendar.SUNDAY ||
          (dow == Calendar.FRIDAY && refSecIntoDay >= REGULAR_CLOSE_SECOND)
      }
    }
  }

  /**
   * Official NSE / BSE Equity Trading Holidays (2025 & 2026).
   * Format: "YYYY-MM-DD" to Holiday Name.
   */
  private val officialNseBseHolidays = mutableMapOf(
    // 2025 NSE/BSE Holidays
    "2025-02-26" to "Maha Shivratri",
    "2025-03-14" to "Holi",
    "2025-03-31" to "Id-Ul-Fitr (Ramzan Id)",
    "2025-04-10" to "Shri Mahavir Jayanti",
    "2025-04-14" to "Dr. Baba Saheb Ambedkar Jayanti",
    "2025-04-18" to "Good Friday",
    "2025-05-01" to "Maharashtra Day",
    "2025-08-15" to "Independence Day",
    "2025-08-27" to "Ganesh Chaturthi",
    "2025-10-02" to "Mahatma Gandhi Jayanti / Dussehra",
    "2025-10-21" to "Diwali Laxmi Pujan",
    "2025-10-22" to "Diwali Balipratipada",
    "2025-11-05" to "Prakash Gurpurb Sri Guru Nanak Dev",
    "2025-12-25" to "Christmas",
    // 2026 NSE/BSE Holidays
    "2026-01-26" to "Republic Day",
    "2026-03-03" to "Holi",
    "2026-03-20" to "Id-Ul-Fitr (Ramzan Id)",
    "2026-03-31" to "Shri Mahavir Jayanti",
    "2026-04-03" to "Good Friday",
    "2026-04-14" to "Dr. Baba Saheb Ambedkar Jayanti",
    "2026-05-01" to "Maharashtra Day",
    "2026-05-27" to "Bakri Id",
    "2026-06-26" to "Muharram",
    "2026-09-14" to "Ganesh Chaturthi",
    "2026-10-02" to "Mahatma Gandhi Jayanti",
    "2026-10-20" to "Dussehra",
    "2026-11-09" to "Diwali Balipratipada",
    "2026-11-24" to "Gurunanak Jayanti",
    "2026-12-25" to "Christmas"
  )

  /**
   * Official Special Trading Sessions (including Diwali Muhurat Trading).
   * During a special session, auto-refresh runs ONLY within [openHour:openMinute, closeHour:closeMinute).
   */
  private val specialTradingSessions = mutableMapOf(
    "2025-10-21" to SpecialTradingSession(
      dateIso = "2025-10-21",
      sessionName = "Diwali Muhurat Trading",
      openHour = 18,
      openMinute = 0,
      closeHour = 19,
      closeMinute = 0
    )
  )

  fun registerSpecialSession(session: SpecialTradingSession) {
    specialTradingSessions[session.dateIso] = session
  }

  fun removeSpecialSession(dateIso: String) {
    specialTradingSessions.remove(dateIso)
  }

  fun registerHoliday(dateIso: String, name: String) {
    officialNseBseHolidays[dateIso] = name
  }

  private fun formatDateIso(cal: Calendar): String {
    val year = cal.get(Calendar.YEAR)
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
  }

  private fun formatTime12h(cal: Calendar): String {
    val sdf = SimpleDateFormat("hh:mm:ss a", Locale.US)
    sdf.timeZone = IST_TIME_ZONE
    return "${sdf.format(cal.time)} IST"
  }

  private fun formatHourMinute12h(hour: Int, minute: Int): String {
    val amPm = if (hour >= 12) "PM" else "AM"
    val h12 = when {
      hour == 0 -> 12
      hour > 12 -> hour - 12
      else -> hour
    }
    return String.format(Locale.US, "%02d:%02d %s IST", h12, minute, amPm)
  }

  private fun istDateTimeFields(nowMillis: Long): IstDateTimeFields {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val zdt = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.of(IST_ZONE_ID))
      val calDow = when (zdt.dayOfWeek) {
        DayOfWeek.SUNDAY -> Calendar.SUNDAY
        DayOfWeek.MONDAY -> Calendar.MONDAY
        DayOfWeek.TUESDAY -> Calendar.TUESDAY
        DayOfWeek.WEDNESDAY -> Calendar.WEDNESDAY
        DayOfWeek.THURSDAY -> Calendar.THURSDAY
        DayOfWeek.FRIDAY -> Calendar.FRIDAY
        DayOfWeek.SATURDAY -> Calendar.SATURDAY
      }
      val iso = String.format(Locale.US, "%04d-%02d-%02d", zdt.year, zdt.monthValue, zdt.dayOfMonth)
      IstDateTimeFields(
        dateIso = iso,
        dayOfWeekCalendar = calDow,
        hour = zdt.hour,
        minute = zdt.minute,
        second = zdt.second
      )
    } else {
      val cal = istCalendar(nowMillis)
      IstDateTimeFields(
        dateIso = formatDateIso(cal),
        dayOfWeekCalendar = cal.get(Calendar.DAY_OF_WEEK),
        hour = cal.get(Calendar.HOUR_OF_DAY),
        minute = cal.get(Calendar.MINUTE),
        second = cal.get(Calendar.SECOND)
      )
    }
  }

  private data class IstDateTimeFields(
    val dateIso: String,
    val dayOfWeekCalendar: Int,
    val hour: Int,
    val minute: Int,
    val second: Int
  )

  /**
   * Computes milliseconds until the next IST market session check, capped at [maxDelayMs]
   * so polling never sleeps past 09:00 / 09:15 IST even if the app opened before market hours.
   */
  fun millisUntilNextSessionOpen(
    nowMillis: Long = System.currentTimeMillis(),
    maxDelayMs: Long = 60_000L
  ): Long {
    val fields = istDateTimeFields(nowMillis)
    val isWeekend = fields.dayOfWeekCalendar == Calendar.SATURDAY || fields.dayOfWeekCalendar == Calendar.SUNDAY
    val isHoliday = officialNseBseHolidays.containsKey(fields.dateIso)
    val currentSec = fields.hour * 3600L + fields.minute * 60L + fields.second
    if (!isWeekend && !isHoliday && currentSec < PRE_MARKET_OPEN_SECOND) {
      val waitMs = (PRE_MARKET_OPEN_SECOND - currentSec) * 1000L
      return waitMs.coerceIn(1_000L, maxDelayMs)
    }
    if (!isWeekend && !isHoliday && currentSec < REGULAR_OPEN_SECOND) {
      val waitMs = (REGULAR_OPEN_SECOND - currentSec) * 1000L
      return waitMs.coerceIn(1_000L, maxDelayMs)
    }
    val special = specialTradingSessions[fields.dateIso]
    if (special != null) {
      val specialStartSec = special.startMinuteOfDay * 60L
      if (currentSec < specialStartSec) {
        return ((specialStartSec - currentSec) * 1000L).coerceIn(1_000L, maxDelayMs)
      }
    }
    return maxDelayMs
  }

  /**
   * Evaluates the Indian stock market session status at the given timestamp (defaults to current time in IST).
   * Explicitly uses [ZoneId.of]("Asia/Kolkata") on API 26+ (with IST [TimeZone] fallback on API 24–25)
   * so market-hours detection is immune to device timezone settings.
   * Note: Market closes at 03:30 PM sharp (minute 930), so valid regular open minutes are 555 until 930 (09:15:00 to 15:29:59).
   */
  fun evaluateMarketSession(nowMillis: Long = System.currentTimeMillis()): MarketSessionInfo {
    val cal = istCalendar(nowMillis)
    val ist = istDateTimeFields(nowMillis)
    val dateIso = ist.dateIso
    val dayOfWeek = ist.dayOfWeekCalendar
    val hour = ist.hour
    val minute = ist.minute
    val currentMinuteOfDay = hour * 60 + minute
    val currentTimeStr = formatTime12h(cal)

    // 1. Check if a Special Trading Session (e.g., Muhurat Trading) is scheduled for today
    val specialSession = specialTradingSessions[dateIso]
    if (specialSession != null) {
      val isInSpecialWindow = currentMinuteOfDay in specialSession.startMinuteOfDay until specialSession.endMinuteOfDay
      return if (isInSpecialWindow) {
        MarketSessionInfo(
          isOpen = true,
          statusLabel = "OPEN",
          reason = "${specialSession.sessionName} (${formatHourMinute12h(specialSession.openHour, specialSession.openMinute)} – ${formatHourMinute12h(specialSession.closeHour, specialSession.closeMinute)})",
          nextOpenDescription = "Active Now (${specialSession.sessionName})",
          currentIstTimeFormatted = currentTimeStr,
          isSpecialSession = true,
          specialSessionName = specialSession.sessionName
        )
      } else if (currentMinuteOfDay < specialSession.startMinuteOfDay) {
        MarketSessionInfo(
          isOpen = false,
          statusLabel = "MARKET CLOSED",
          reason = "Scheduled: ${specialSession.sessionName}",
          nextOpenDescription = "Today • ${formatHourMinute12h(specialSession.openHour, specialSession.openMinute)} (${specialSession.sessionName})",
          currentIstTimeFormatted = currentTimeStr,
          isSpecialSession = true,
          specialSessionName = specialSession.sessionName
        )
      } else {
        MarketSessionInfo(
          isOpen = false,
          statusLabel = "MARKET CLOSED",
          reason = "${specialSession.sessionName} Ended",
          nextOpenDescription = computeNextOpeningString(cal),
          currentIstTimeFormatted = currentTimeStr,
          isSpecialSession = true,
          specialSessionName = specialSession.sessionName
        )
      }
    }

    // 2. Check Official NSE/BSE Holiday
    val holidayName = officialNseBseHolidays[dateIso]
    if (holidayName != null) {
      return MarketSessionInfo(
        isOpen = false,
        statusLabel = "MARKET CLOSED",
        reason = "NSE/BSE Holiday ($holidayName)",
        nextOpenDescription = computeNextOpeningString(cal),
        currentIstTimeFormatted = currentTimeStr,
        isHoliday = true,
        holidayName = holidayName
      )
    }

    // 3. Check Weekend (Saturday / Sunday)
    if (dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY) {
      val dayName = if (dayOfWeek == Calendar.SATURDAY) "Saturday" else "Sunday"
      return MarketSessionInfo(
        isOpen = false,
        statusLabel = "MARKET CLOSED",
        reason = "Weekend ($dayName)",
        nextOpenDescription = computeNextOpeningString(cal),
        currentIstTimeFormatted = currentTimeStr
      )
    }

    // 4. Weekday Live Market Session (Pre-Market 09:00 AM – 09:15 AM IST, Regular 09:15 AM – 03:30 PM IST)
    return when {
      currentMinuteOfDay < PRE_MARKET_OPEN_MINUTE -> {
        MarketSessionInfo(
          isOpen = false,
          statusLabel = "MARKET CLOSED",
          reason = "Pre-Open (Pre-Market starts at 09:00 AM IST)",
          nextOpenDescription = "Today • 09:00 AM IST",
          currentIstTimeFormatted = currentTimeStr
        )
      }
      currentMinuteOfDay in PRE_MARKET_OPEN_MINUTE until REGULAR_OPEN_MINUTE -> {
        MarketSessionInfo(
          isOpen = true,
          statusLabel = "PRE-MARKET",
          reason = "NSE/BSE Pre-Market Live Session (09:00 AM – 09:15 AM IST)",
          nextOpenDescription = "Pre-Market Live (Regular 09:15 AM IST)",
          currentIstTimeFormatted = currentTimeStr,
          isPreMarket = true
        )
      }
      currentMinuteOfDay in REGULAR_OPEN_MINUTE until REGULAR_CLOSE_MINUTE -> {
        MarketSessionInfo(
          isOpen = true,
          statusLabel = "OPEN",
          reason = "NSE/BSE Regular Session (09:15 AM – 03:30 PM IST)",
          nextOpenDescription = "Open Now (Closes 03:30 PM IST)",
          currentIstTimeFormatted = currentTimeStr
        )
      }
      else -> {
        MarketSessionInfo(
          isOpen = false,
          statusLabel = "MARKET CLOSED",
          reason = "Post-Market (Closed at 03:30 PM IST)",
          nextOpenDescription = computeNextOpeningString(cal),
          currentIstTimeFormatted = currentTimeStr
        )
      }
    }
  }

  private fun computeNextOpeningString(fromCal: Calendar): String {
    val probe = (fromCal.clone() as Calendar).apply {
      add(Calendar.DAY_OF_YEAR, 1)
    }
    val dateFormat = SimpleDateFormat("EEE, dd MMM", Locale.US).apply {
      timeZone = IST_TIME_ZONE
    }
    for (i in 0 until 15) {
      val iso = formatDateIso(probe)
      val special = specialTradingSessions[iso]
      if (special != null) {
        val dayStr = dateFormat.format(probe.time)
        return "$dayStr • ${formatHourMinute12h(special.openHour, special.openMinute)} (${special.sessionName})"
      }
      val dow = probe.get(Calendar.DAY_OF_WEEK)
      val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
      val isHoliday = officialNseBseHolidays.containsKey(iso)
      if (!isWeekend && !isHoliday) {
        val dayStr = dateFormat.format(probe.time)
        return "$dayStr • 09:00 AM IST"
      }
      probe.add(Calendar.DAY_OF_YEAR, 1)
    }
    return "Next Trading Day • 09:00 AM IST"
  }

  fun isIndianMarketOpen(nowMillis: Long = System.currentTimeMillis()): Boolean {
    return evaluateMarketSession(nowMillis).isOpen
  }

  fun isPreMarketSession(nowMillis: Long = System.currentTimeMillis()): Boolean {
    return evaluateMarketSession(nowMillis).isPreMarket
  }

  /**
   * Returns 60 seconds during active market hours, or 0 (stopped) when market is closed.
   */
  fun getRecommendedRefreshIntervalSec(nowMillis: Long = System.currentTimeMillis()): Int {
    return if (isIndianMarketOpen(nowMillis)) 60 else 0
  }

  fun getMarketStatusLabel(nowMillis: Long = System.currentTimeMillis()): String {
    return evaluateMarketSession(nowMillis).statusLabel
  }

  /**
   * Returns the most recent NSE/BSE trading date in IST formatted as e.g. "26 Dec".
   * Walks backwards past weekends and known exchange holidays; before 09:00 AM IST on a
   * trading day it steps back to the previous completed session.
   */
  fun getLastTradingDateLabelIst(nowMillis: Long = System.currentTimeMillis()): String {
    val cal = istCalendar(nowMillis)
    val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    if (minuteOfDay < PRE_MARKET_OPEN_MINUTE) {
      cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    for (i in 0 until 20) {
      val iso = formatDateIso(cal)
      val dow = cal.get(Calendar.DAY_OF_WEEK)
      val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
      val isHoliday = officialNseBseHolidays.containsKey(iso)
      val hasSpecialSession = specialTradingSessions.containsKey(iso)
      if ((!isWeekend && !isHoliday) || hasSpecialSession) {
        val sdf = SimpleDateFormat("dd MMM", Locale.US).apply {
          timeZone = IST_TIME_ZONE
        }
        return sdf.format(cal.time)
      }
      cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    val sdf = SimpleDateFormat("dd MMM", Locale.US).apply {
      timeZone = IST_TIME_ZONE
    }
    return sdf.format(cal.time)
  }

  /**
   * Formats a quote timestamp consistently across all tabs:
   * - When NSE/BSE is CLOSED (after-hours, weekends, holidays): returns
   *   "CLOSED • <dd MMM>, 15:30 IST" (or "CLOSED 15:30" when [compact] is true),
   *   avoiding misleading evening local-fetch timestamps like "22:52:42 IST".
   * - When NSE/BSE is OPEN: formats the actual exchange timestamp ([exchangeTimestampMillis])
   *   in IST, falling back to [fallbackUpdatedMillis] only when unavailable.
   */
  fun formatExchangeQuoteTimestamp(
    exchangeTimestampMillis: Long,
    fallbackUpdatedMillis: Long = 0L,
    nowMillis: Long = System.currentTimeMillis(),
    includeDateWhenClosed: Boolean = true,
    includeClosedPrefix: Boolean = true,
    compact: Boolean = false
  ): String {
    if (!isIndianMarketOpen(nowMillis)) {
      return when {
        compact -> "CLOSED 15:30"
        includeClosedPrefix && includeDateWhenClosed ->
          "CLOSED • ${getLastTradingDateLabelIst(nowMillis)}, 15:30 IST"
        includeClosedPrefix -> "CLOSED • 15:30 IST"
        includeDateWhenClosed -> "${getLastTradingDateLabelIst(nowMillis)}, 15:30 IST"
        else -> "15:30 IST"
      }
    }
    val effectiveTs = exchangeTimestampMillis.takeIf { it > 0L } ?: fallbackUpdatedMillis
    if (effectiveTs <= 0L) return "—"
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
      timeZone = IST_TIME_ZONE
    }
    val timePart = sdf.format(Date(effectiveTs))
    return if (compact) timePart else "$timePart IST"
  }

  /**
   * Parses a time string like "3:07 PM" or "15:07:20" on the current IST day and computes
   * the delay in seconds compared to [nowMillis].
   */
  fun calculateDataDelayFromTimeString(
    exchangeTimeStr: String,
    nowMillis: Long = System.currentTimeMillis()
  ): Long? {
    val clean = exchangeTimeStr.trim().uppercase(Locale.US)
    if (clean.isBlank()) return null

    // Match e.g. "3:07 PM", "03:07:15 PM", "15:07", "15:07:30"
    val regex = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(AM|PM)?""")
    val match = regex.find(clean) ?: return null
    val rawHour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    val second = match.groupValues[3].toIntOrNull() ?: 0
    val amPm = match.groupValues[4]

    val hour24 = when {
      amPm == "PM" && rawHour < 12 -> rawHour + 12
      amPm == "AM" && rawHour == 12 -> 0
      else -> rawHour
    }

    val nowCal = Calendar.getInstance(IST_TIME_ZONE).apply { timeInMillis = nowMillis }
    val dataCal = (nowCal.clone() as Calendar).apply {
      set(Calendar.HOUR_OF_DAY, hour24)
      set(Calendar.MINUTE, minute)
      set(Calendar.SECOND, second)
      set(Calendar.MILLISECOND, 0)
    }

    val diffSec = (nowCal.timeInMillis - dataCal.timeInMillis) / 1000L
    return diffSec.coerceAtLeast(0L)
  }

  fun formatDelayDuration(delaySeconds: Long): String {
    return when {
      delaySeconds <= 0L -> "0 seconds"
      delaySeconds < 60L -> "$delaySeconds seconds"
      delaySeconds < 3600L -> {
        val mins = delaySeconds / 60L
        val secs = delaySeconds % 60L
        if (secs == 0L) "$mins min" else "$mins min $secs sec"
      }
      else -> {
        val hrs = delaySeconds / 3600L
        val mins = (delaySeconds % 3600L) / 60L
        "${hrs}h ${mins}m"
      }
    }
  }

  /**
   * Determines the ActualMarketDataStatus strictly from market open state, fetch success,
   * whether the provider explicitly reports a delayed banner, and the measured data delay in seconds.
   * Never returns REAL_TIME unless the market is open, the source is not flagged delayed, and delay <= 60s.
   */
  fun resolveActualDataStatus(
    isMarketOpen: Boolean,
    hasFetchFailed: Boolean,
    isProviderFlaggedDelayed: Boolean,
    delaySeconds: Long
  ): ActualMarketDataStatus {
    if (!isMarketOpen) return ActualMarketDataStatus.MARKET_CLOSED
    if (hasFetchFailed || delaySeconds > 900L) return ActualMarketDataStatus.STALE_DATA
    if (isProviderFlaggedDelayed || delaySeconds > 60L) return ActualMarketDataStatus.DELAYED
    return ActualMarketDataStatus.REAL_TIME
  }

  /**
   * Evaluates 'REAL-TIME', 'DELAYED', or 'STALE' directly from the actual timestamp of incoming market data.
   * - <= 60 seconds old (and not flagged delayed): "REAL-TIME"
   * - 61 to 900 seconds (15m) old (or provider-flagged delayed): "DELAYED"
   * - > 900 seconds old, invalid timestamp (<= 0), or failed fetch: "STALE"
   */
  fun evaluateTimestampFreshnessStatus(
    dataTimestampMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    isProviderFlaggedDelayed: Boolean = false,
    hasFetchFailed: Boolean = false
  ): String {
    if (hasFetchFailed || dataTimestampMillis <= 0L) return "STALE"
    val ageSeconds = ((nowMillis - dataTimestampMillis) / 1000L).coerceAtLeast(0L)
    return when {
      ageSeconds > 900L -> "STALE"
      isProviderFlaggedDelayed || ageSeconds > 60L -> "DELAYED"
      else -> "REAL-TIME"
    }
  }
}
