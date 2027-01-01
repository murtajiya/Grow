package com.example

import com.example.data.repository.QuoteHub
import com.example.notifications.PortfolioAlertEngine
import com.example.util.MarketHoursUtil
import com.example.widget.WidgetAlarmScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PortfolioFiveRealtimeUpdatesTest {

    @Test
    fun portfolioTabBypassesDataSaverAndPowerSaveThrottling() {
        val throttledOtherTab = QuoteHub.computeNextDelayMillis(
            marketOpen = true,
            afterHoursEnabled = false,
            isBackgroundOnly = false,
            screenInteractive = true,
            dataSaverEnabled = true,
            powerConstrained = true,
            consecutiveFailures = 0,
            isPortfolioTabActive = false
        )
        val unthrottledPortfolio = QuoteHub.computeNextDelayMillis(
            marketOpen = true,
            afterHoursEnabled = false,
            isBackgroundOnly = false,
            screenInteractive = true,
            dataSaverEnabled = true,
            powerConstrained = true,
            consecutiveFailures = 0,
            isPortfolioTabActive = true
        )

        assertEquals(QuoteHub.FOREGROUND_OPEN_POLL_MS, unthrottledPortfolio)
        assertTrue(unthrottledPortfolio < throttledOtherTab)
    }

    @Test
    fun isSameIstTradingDayAcceptsSameDayAndRejectsPreviousDayOrZero() {
        val nowCal = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            set(2026, Calendar.MAY, 14, 14, 22, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val sameDayMorning = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            set(2026, Calendar.MAY, 14, 0, 5, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val prevDayLateNight = Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            set(2026, Calendar.MAY, 13, 23, 55, 0)
            set(Calendar.MILLISECOND, 0)
        }

        assertTrue(PortfolioAlertEngine.isSameIstTradingDay(sameDayMorning.timeInMillis, nowCal.timeInMillis))
        assertFalse(PortfolioAlertEngine.isSameIstTradingDay(prevDayLateNight.timeInMillis, nowCal.timeInMillis))
        assertFalse(PortfolioAlertEngine.isSameIstTradingDay(0L, nowCal.timeInMillis))
        assertFalse(PortfolioAlertEngine.isSameIstTradingDay(nowCal.timeInMillis, 0L))
    }

    @Test
    fun normalizeSymbolAndCandleDedupKeyMatchExpectedFormat() {
        assertEquals("RELIANCE", PortfolioAlertEngine.normalizeSymbol("NSE:RELIANCE.NS"))
        assertEquals("TCS", PortfolioAlertEngine.normalizeSymbol("tcs-eq"))
        assertEquals("INFY", PortfolioAlertEngine.normalizeSymbol("BSE:INFY.BO"))

        val keyA = PortfolioAlertEngine.buildCandleDedupKey("NSE:RELIANCE.NS", "5m", "golden_cross", 1700000100L)
        val keyB = PortfolioAlertEngine.buildCandleDedupKey("reliance-eq", "5M", "GOLDEN_CROSS", 1700000100L)
        val keyDiffCandle = PortfolioAlertEngine.buildCandleDedupKey("RELIANCE", "5m", "GOLDEN_CROSS", 1700000400L)
        val keyDiffTf = PortfolioAlertEngine.buildCandleDedupKey("RELIANCE", "15m", "GOLDEN_CROSS", 1700000100L)

        assertEquals(keyA, keyB)
        assertNotEquals(keyA, keyDiffCandle)
        assertNotEquals(keyA, keyDiffTf)
    }

    @Test
    fun widgetRefreshCadenceConstantsMatchRealtimeTargets() {
        assertEquals(10_000L, QuoteHub.WIDGET_PUSH_MIN_INTERVAL_MS)
        assertEquals(45_000L, QuoteHub.WIDGET_UNCHANGED_SKIP_MS)
        assertEquals(45_000L, WidgetAlarmScheduler.WIDGET_INTERACTIVE_TICK_INTERVAL_MS)
    }
}
