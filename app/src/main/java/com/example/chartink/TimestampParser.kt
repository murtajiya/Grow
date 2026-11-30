package com.example.chartink

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * Turns timestamp-looking text found on a Chartink page (e.g. "Last updated: 14:31:05") into an
 * instant. Times without a zone are read as IST, because Chartink is an Indian-market site.
 * This is a best-effort reader of what the page displays; it never invents a timestamp.
 *
 * Implemented with Calendar/TimeZone for full compatibility with minSdk 24+.
 */
object TimestampParser {
    private val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    data class Parsed(val epochMs: Long, val raw: String, val hasSeconds: Boolean)

    private data class Ymd(val year: Int, val month: Int, val day: Int)

    private val TIME = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?::(\d{2}))?(?!\d)(?:\s*([AaPp])\.?[Mm]\.?)?""")
    private val D_DMY = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})[-/.](\d{4})(?!\d)""")
    private val D_YMD = Regex("""(?<!\d)(\d{4})-(\d{1,2})-(\d{1,2})(?!\d)""")
    private val D_D_MON_Y = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?[\s-]+([A-Za-z]{3,9})\.?,?[\s-]+(\d{4})""")
    private val D_MON_D_Y = Regex("""([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})""")
    private val D_D_MON = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?[\s-]+([A-Za-z]{3,9})\b""")
    private val D_MON_D = Regex("""\b([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?!\d)""")
    private val ISO_REGEX = Regex(
        """^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?(?:\.(\d{1,9}))?(Z|[+-]\d{2}:?\d{2})?$"""
    )

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private fun month(name: String): Int? {
        val i = MONTHS.indexOf(name.take(3).lowercase(Locale.ROOT))
        return if (i >= 0) i + 1 else null
    }

    private fun validYmd(year: Int, month: Int, day: Int): Ymd? {
        if (month !in 1..12 || day !in 1..31) return null
        val cal = GregorianCalendar(IST_TIME_ZONE).apply {
            isLenient = false
            clear()
            set(year, month - 1, day, 0, 0, 0)
        }
        return try {
            cal.timeInMillis
            Ymd(year, month, day)
        } catch (_: Exception) {
            null
        }
    }

    private fun ymdToEpochStartOfDay(ymd: Ymd): Long {
        val cal = GregorianCalendar(IST_TIME_ZONE).apply {
            clear()
            set(ymd.year, ymd.month - 1, ymd.day, 0, 0, 0)
        }
        return cal.timeInMillis
    }

    private fun findDate(text: String, today: Ymd): Ymd? {
        try {
            D_YMD.find(text)?.let {
                validYmd(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt())?.let { d -> return d }
            }
            D_DMY.find(text)?.let {
                validYmd(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt())?.let { d -> return d }
            }
            D_D_MON_Y.find(text)?.let { m ->
                month(m.groupValues[2])?.let { mon ->
                    validYmd(m.groupValues[3].toInt(), mon, m.groupValues[1].toInt())?.let { d -> return d }
                }
            }
            D_MON_D_Y.find(text)?.let { m ->
                month(m.groupValues[1])?.let { mon ->
                    validYmd(m.groupValues[3].toInt(), mon, m.groupValues[2].toInt())?.let { d -> return d }
                }
            }
            val noYear: Ymd? =
                D_D_MON.find(text)?.let { m -> month(m.groupValues[2])?.let { validYmd(today.year, it, m.groupValues[1].toInt()) } }
                    ?: D_MON_D.find(text)?.let { m -> month(m.groupValues[1])?.let { validYmd(today.year, it, m.groupValues[2].toInt()) } }
            if (noYear != null) {
                val tomorrowMs = ymdToEpochStartOfDay(today) + 86_400_000L
                val candidateMs = ymdToEpochStartOfDay(noYear)
                return if (candidateMs > tomorrowMs) {
                    validYmd(noYear.year - 1, noYear.month, noYear.day) ?: noYear
                } else {
                    noYear
                }
            }
        } catch (_: Exception) {
            // invalid calendar date such as 31 Feb
        }
        return null
    }

    private fun parseIso(text: String): Long? {
        val m = ISO_REGEX.matchEntire(text.trim()) ?: return null
        return try {
            val year = m.groupValues[1].toInt()
            val mon = m.groupValues[2].toInt()
            val day = m.groupValues[3].toInt()
            val hour = m.groupValues[4].toInt()
            val min = m.groupValues[5].toInt()
            val sec = m.groupValues[6].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            val frac = m.groupValues[7]
            val millis = if (frac.isNotEmpty()) frac.padEnd(3, '0').take(3).toInt() else 0
            val zoneToken = m.groupValues[8]
            val tz = when {
                zoneToken.isEmpty() -> IST_TIME_ZONE
                zoneToken == "Z" -> TimeZone.getTimeZone("UTC")
                else -> {
                    val normalized = if (zoneToken.contains(':')) zoneToken else {
                        zoneToken.substring(0, 3) + ":" + zoneToken.substring(3)
                    }
                    TimeZone.getTimeZone("GMT$normalized")
                }
            }
            val cal = GregorianCalendar(tz).apply {
                isLenient = false
                clear()
                set(year, mon - 1, day, hour, min, sec)
                set(Calendar.MILLISECOND, millis)
            }
            cal.timeInMillis
        } catch (_: Exception) {
            null
        }
    }

    /** Returns the epoch millis for one candidate string, or null when no usable time is in it. */
    fun parseOne(text: String, nowMs: Long): Pair<Long, Boolean>? {
        parseIso(text)?.let { return it to true }
        val nowCal = GregorianCalendar(IST_TIME_ZONE).apply { timeInMillis = nowMs }
        val today = Ymd(
            year = nowCal.get(Calendar.YEAR),
            month = nowCal.get(Calendar.MONTH) + 1,
            day = nowCal.get(Calendar.DAY_OF_MONTH)
        )
        val tm = TIME.find(text) ?: return null
        var h = tm.groupValues[1].toInt()
        val mi = tm.groupValues[2].toInt()
        val hasSeconds = tm.groupValues[3].isNotEmpty()
        val s = if (hasSeconds) tm.groupValues[3].toInt() else 0
        val ap = tm.groupValues[4]
        if (ap.isNotEmpty()) {
            if (h !in 1..12) return null
            h = h % 12 + if (ap.equals("p", ignoreCase = true)) 12 else 0
        }
        if (h > 23 || mi > 59 || s > 59) return null
        val rest = text.removeRange(tm.range)
        val date = findDate(rest, today)
        val targetDate = date ?: today
        val tsCal = GregorianCalendar(IST_TIME_ZONE).apply {
            clear()
            set(targetDate.year, targetDate.month - 1, targetDate.day, h, mi, s)
            set(Calendar.MILLISECOND, 0)
        }
        var tsMs = tsCal.timeInMillis
        if (date == null && tsMs > nowMs + 5 * 60_000L) {
            tsCal.add(Calendar.DAY_OF_MONTH, -1) // "15:30" read at 09:00 next day
            tsMs = tsCal.timeInMillis
        }
        if (tsMs > nowMs + 10 * 60_000L) return null // future timestamps are not credible
        return tsMs to hasSeconds
    }

    /** Newest usable timestamp among the strings found on the page. */
    fun newest(candidates: List<String>, nowMs: Long): Parsed? {
        var best: Parsed? = null
        for (c in candidates) {
            val (ms, sec) = parseOne(c, nowMs) ?: continue
            if (best == null || ms > best.epochMs) best = Parsed(ms, c.trim().take(80), sec)
        }
        return best
    }

    /** Short label such as "14:31:05" or "20 Nov 15:30" (date shown when not today). */
    fun label(p: Parsed, nowMs: Long): String {
        val tsCal = GregorianCalendar(IST_TIME_ZONE).apply { timeInMillis = p.epochMs }
        val nowCal = GregorianCalendar(IST_TIME_ZONE).apply { timeInMillis = nowMs }
        val isToday = tsCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
            tsCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
        val timeFmt = SimpleDateFormat(if (p.hasSeconds) "HH:mm:ss" else "HH:mm", Locale.ENGLISH).apply {
            timeZone = IST_TIME_ZONE
        }
        val date = Date(p.epochMs)
        val time = timeFmt.format(date)
        return if (isToday) {
            time
        } else {
            val dayFmt = SimpleDateFormat("d MMM", Locale.ENGLISH).apply {
                timeZone = IST_TIME_ZONE
            }
            "${dayFmt.format(date)} $time"
        }
    }
}
