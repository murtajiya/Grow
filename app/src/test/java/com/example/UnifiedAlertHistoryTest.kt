package com.example

import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.ScreenerNewStockAlertTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedAlertHistoryTest {

    @Test
    fun `symbol key normalizes exchange suffixes and special characters`() {
        assertEquals("RELIGARE", ScreenerNewStockAlertTracker.alertHistorySymbolKey("RELIGARE.NS"))
        assertEquals("RELIGARE", ScreenerNewStockAlertTracker.alertHistorySymbolKey("RELIGARE.BO"))
        assertEquals("RELIGARE", ScreenerNewStockAlertTracker.alertHistorySymbolKey("religare"))
        assertEquals("M_AMP_M", ScreenerNewStockAlertTracker.alertHistorySymbolKey("M&M.NS"))
        // Backward-compatible helper ignores screenerId and keys strictly by symbol
        assertEquals(
            ScreenerNewStockAlertTracker.alertHistoryKey("scr_a", "RELIGARE.NS"),
            ScreenerNewStockAlertTracker.alertHistoryKey("scr_b", "RELIGARE")
        )
    }

    @Test
    fun `re-hit from different screener upserts by symbol, increments hitCount, resets isRead, and sorts DESC`() {
        val t1 = 1_764_220_000_000L
        val t2 = t1 + 60_000L
        val t3 = t2 + 60_000L

        val initial = listOf(
            NewStockAlertNotificationItem(
                id = "old_key",
                symbol = "RELIGARE.NS",
                ticker = "RELIGARE",
                companyName = "Religare Enterprises",
                screenerId = "scr_1",
                screenerName = "Intraday",
                detectedAtMillis = t1,
                detectedPrice = 240.0,
                detectedChangePercent = 1.5,
                isRead = true,
                hitCount = 1
            ),
            NewStockAlertNotificationItem(
                id = "pfocus_key",
                symbol = "PFOCUS.NS",
                ticker = "PFOCUS",
                companyName = "Prime Focus",
                screenerId = "scr_1",
                screenerName = "Intraday",
                detectedAtMillis = t2,
                detectedPrice = 150.0,
                detectedChangePercent = 2.0,
                isRead = true,
                hitCount = 1
            )
        )

        val reHit = listOf(
            NewStockAlertNotificationItem(
                id = "new_key",
                symbol = "RELIGARE",
                ticker = "RELIGARE",
                companyName = "Religare Enterprises",
                screenerId = "scr_2",
                screenerName = "Breakout",
                detectedAtMillis = t3,
                detectedPrice = 252.5,
                detectedChangePercent = 4.2,
                isRead = false,
                hitCount = 1
            )
        )

        val updated = ScreenerNewStockAlertTracker.appendNotificationHistory(initial, reHit)
        assertEquals(2, updated.size)
        assertEquals("RELIGARE", updated[0].id)
        assertEquals("PFOCUS", updated[1].id)
        assertEquals(t3, updated[0].detectedAtMillis)
        assertEquals("Breakout", updated[0].screenerName)
        assertEquals(252.5, updated[0].detectedPrice, 0.001)
        assertEquals(4.2, updated[0].detectedChangePercent, 0.001)
        assertEquals(2, updated[0].hitCount)
        assertFalse(updated[0].isRead)

        // Watchlist projection matches exact same order and timestamps
        val watchlist = updated.map { ScreenerNewStockAlertTracker.toDetectedWatchlistEntry(it) }
        assertEquals(updated.map { it.symbol }, watchlist.map { it.symbol })
        assertEquals(updated.map { it.detectedAtMillis }, watchlist.map { it.detectedAtMillis })
    }

    @Test
    fun `legacy watchlist entry converts into unified alert history and merges by latest timestamp`() {
        val tOld = 1_764_220_000_000L
        val tNew = tOld + 120_000L
        val legacyEntry = NewDetectedStockEntry(
            symbol = "BBL.NS",
            ticker = "BBL",
            companyName = "Bharat Bijlee",
            exchange = "NSE",
            detectedAtMillis = tNew,
            screenerId = "scr_atlas",
            screenerName = "Atlas",
            detectedPrice = 3420.0,
            detectedChangePercent = 5.1
        )
        val localHistory = listOf(
            NewStockAlertNotificationItem(
                id = "KSCL",
                symbol = "KSCL.NS",
                ticker = "KSCL",
                companyName = "Kaveri Seed",
                screenerId = "scr_1",
                screenerName = "Intraday",
                detectedAtMillis = tOld,
                detectedPrice = 910.0,
                detectedChangePercent = 1.2,
                isRead = true,
                hitCount = 1
            )
        )
        val merged = ScreenerNewStockAlertTracker.mergeCloudAndLocalAlertHistory(
            local = localHistory,
            cloud = listOf(ScreenerNewStockAlertTracker.fromDetectedWatchlistEntry(legacyEntry))
        )
        assertEquals(listOf("BBL", "KSCL"), merged.map { it.id })
        assertTrue(merged[1].isRead)
        assertFalse(merged[0].isRead)
    }
}
