package com.example.chartink

/** App-wide constants for Chartink Atlas. The dashboard URL is fixed by requirement and must not change. */
object Config {
    const val HOME_URL = "https://chartink.com/dashboard/488230"

    /** Supported real-time auto-refresh intervals in seconds (5s, 10s, 15s, 30s, 1m). */
    val AUTO_REFRESH_INTERVALS_SEC = listOf(5, 10, 15, 30, 60)

    /** Formats an interval in seconds cleanly as 15s, 30s, 1m, etc. */
    fun formatIntervalLabel(seconds: Int): String =
        if (seconds >= 60 && seconds % 60 == 0) "${seconds / 60}m" else "${seconds}s"

    /** Default fast auto-refresh cadence in seconds while the NSE session is open. */
    const val DEFAULT_REFRESH_INTERVAL_SEC = 10

    /** Minimum allowed auto-refresh cadence to keep Chartink responsive and safe. */
    const val MIN_REFRESH_INTERVAL_MS = 5_000L

    /** Default auto refresh cadence while the NSE session is open. */
    const val REFRESH_INTERVAL_MS = DEFAULT_REFRESH_INTERVAL_SEC * 1_000L

    /** Hard stop for a single refresh cycle so a stuck request can never block the next one. */
    const val REFRESH_TIMEOUT_MS = 15_000L

    /**
     * "DATA DELAYED" is shown only when the page itself shows a timestamp that is older than this
     * while the market is open. Intraday scans run on candles, so some lag is normal.
     */
    const val DELAYED_AFTER_MS = 15 * 60_000L
}
