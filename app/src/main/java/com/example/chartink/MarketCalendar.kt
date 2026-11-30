package com.example.chartink

import java.util.Calendar
import java.util.TimeZone

/**
 * NSE equity session schedule in IST: Mon-Fri 09:15-15:30, minus listed holidays, plus optional
 * special sessions that replace a given day's schedule. Data comes from res/raw/market_calendar.txt.
 *
 * Uses Calendar + TimeZone("Asia/Kolkata") for full compatibility with minSdk 24+.
 */
class MarketCalendar(
    private val holidays: Set<DateKey>,
    private val specials: Map<DateKey, Session>,
) {
    data class DateKey(val year: Int, val month: Int, val day: Int)

    /** Minutes since midnight IST (e.g., 09:15 = 555, 15:30 = 930). */
    data class Session(val startMinuteOfDay: Int, val endMinuteOfDay: Int)

    fun isOpen(nowMs: Long = System.currentTimeMillis()): Boolean = isOpenAt(nowMs)

    fun isOpenAt(epochMs: Long): Boolean {
        val cal = Calendar.getInstance(IST_TIME_ZONE).apply { timeInMillis = epochMs }
        val date = DateKey(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        specials[date]?.let {
            return minuteOfDay >= it.startMinuteOfDay && minuteOfDay < it.endMinuteOfDay
        }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return false
        if (date in holidays) return false
        return minuteOfDay >= REGULAR_OPEN_MINUTE && minuteOfDay < REGULAR_CLOSE_MINUTE
    }

    companion object {
        val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
        const val REGULAR_OPEN_MINUTE = 9 * 60
        const val REGULAR_CLOSE_MINUTE = 15 * 60 + 30

        private fun parseDateKey(token: String): DateKey? {
            val parts = token.split("-")
            if (parts.size != 3) return null
            val y = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            val d = parts[2].toIntOrNull() ?: return null
            if (m !in 1..12 || d !in 1..31) return null
            return DateKey(y, m, d)
        }

        private fun parseTimeMinutes(token: String): Int? {
            val parts = token.split(":")
            if (parts.size < 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return h * 60 + m
        }

        /** Parses the text format documented at the top of market_calendar.txt. Bad lines are skipped. */
        fun parse(text: String): MarketCalendar {
            val holidays = HashSet<DateKey>()
            val specials = HashMap<DateKey, Session>()
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split(Regex("\\s+"))
                try {
                    when (parts[0].uppercase()) {
                        "HOLIDAY" -> parseDateKey(parts[1])?.let { holidays += it }
                        "SPECIAL" -> {
                            val date = parseDateKey(parts[1])
                            val start = parseTimeMinutes(parts[2])
                            val end = parseTimeMinutes(parts[3])
                            if (date != null && start != null && end != null) {
                                specials[date] = Session(start, end)
                            }
                        }
                    }
                } catch (_: Exception) {
                    // ignore malformed line
                }
            }
            return MarketCalendar(holidays, specials)
        }
    }
}
