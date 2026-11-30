package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.UserPreferencesRepository
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.FundamentalSummary
import com.example.domain.model.IntradaySignal
import com.example.domain.model.IntradayStock
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.PivotLevels
import com.example.domain.model.ScoreRating
import com.example.domain.model.StockMetadata
import com.example.domain.model.TechnicalSummary
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.ScreenerAlertNotifier
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.ui.components.NewStockNotificationHistoryDialog
import com.example.ui.screens.NewStocksWatchlistScreen
import com.example.ui.screens.ScreenerScreen
import com.example.ui.theme.IntradayPulseTheme
import com.example.ui.viewmodel.ScreenerUiState
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewStockAlertsAndWatchlistTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleStock(
        symbol: String,
        ticker: String,
        companyName: String,
        price: Double = 1425.50,
        changePct: Double = 3.25
    ): IntradayStock {
        val prevClose = price / (1.0 + changePct / 100.0)
        val sampleFundamentals = com.example.domain.model.FundamentalMetrics(
            qoqGrowthPct = 12.0,
            qoqYoyGrowthPct = 18.0,
            ttmGrowthPct = 22.0,
            yoyGrowthPct = 20.0,
            peRatio = 22.0,
            roePct = 19.0
        )
        return IntradayStock(
            metadata = StockMetadata(
                symbol = symbol,
                ticker = ticker,
                companyName = companyName,
                sector = "Technology",
                marketCapCategory = MarketCapCategory.LARGE,
                marketCapCr = 500_000L,
                exchange = "NSE",
                fundamentals = sampleFundamentals
            ),
            lastPrice = price,
            previousClose = prevClose,
            openPrice = price * 0.99,
            dayHigh = price * 1.01,
            dayLow = price * 0.98,
            change = price - prevClose,
            changePercent = changePct,
            volume = 1_500_000L,
            weekAvgVolume = 900_000L,
            volumeVsWeekAvgPercent = 66.7,
            week52High = price * 1.10,
            week52Low = price * 0.75,
            downFrom52WHighPercent = -9.09,
            upFrom52WLowPercent = 33.33,
            candles = emptyList(),
            technicals = TechnicalSummary(
                rsi14 = 64.0,
                macdLine = 4.2,
                macdSignal = 2.1,
                macdHistogram = 2.1,
                isMacdBullish = true,
                vwap = price * 0.99,
                vwapSeries = emptyList(),
                ema20Series = emptyList(),
                ema50Series = emptyList(),
                volumeRatio = 1.67,
                pivots = PivotLevels(price, price * 1.01, price * 1.02, price * 0.99, price * 0.98, price * 1.03, price * 0.97),
                primarySignal = IntradaySignal.VWAP_BREAKOUT,
                technicalScore = 82,
                technicalRating = ScoreRating.STRONG_BUY
            ),
            fundamentalSummary = FundamentalSummary(
                metrics = sampleFundamentals,
                fundamentalScore = 78,
                fundamentalRating = ScoreRating.BUY
            ),
            lastUpdatedMillis = 1_764_222_000_000L,
            isFromCache = false
        )
    }

    private fun istMillis(year: Int, monthZeroBased: Int, day: Int, hour24: Int, minute: Int, second: Int): Long {
        return Calendar.getInstance(MarketHoursUtil.IST_TIME_ZONE).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun `tracker seeds existing stocks without alerting, alerts only once on new stocks, and handles criteria and day resets`() {
        val day1 = istMillis(2026, Calendar.NOVEMBER, 27, 10, 15, 30)
        val day2 = istMillis(2026, Calendar.NOVEMBER, 28, 9, 20, 0)
        val tcs = sampleStock("TCS.NS", "TCS", "Tata Consultancy Services")
        val infy = sampleStock("INFY.NS", "INFY", "Infosys Limited")
        val hdfc = sampleStock("HDFCBANK.NS", "HDFCBANK", "HDFC Bank Limited")

        // 1. Initial seed: existing stocks do NOT fire alerts
        val seed = ScreenerNewStockAlertTracker.diffNewStocks(
            currentMatches = listOf(tcs),
            previousBaseline = null,
            nowMillis = day1,
            criteriaHash = 101
        )
        assertTrue(seed.wasSeededOnly)
        assertTrue(seed.newMatches.isEmpty())
        assertEquals(setOf("TCS.NS"), seed.updatedBaseline.seenSymbols)

        // 2. New stock INFY appears -> alerts ONLY for INFY
        val second = ScreenerNewStockAlertTracker.diffNewStocks(
            currentMatches = listOf(tcs, infy),
            previousBaseline = seed.updatedBaseline,
            nowMillis = day1 + 60_000L,
            criteriaHash = 101
        )
        assertFalse(second.wasSeededOnly)
        assertEquals(listOf("INFY.NS"), second.newMatches.map { it.metadata.symbol })

        // 3. Same stock repeated or leaves & re-enters on same IST day -> 0 duplicate alerts
        val left = ScreenerNewStockAlertTracker.diffNewStocks(
            currentMatches = listOf(tcs),
            previousBaseline = second.updatedBaseline,
            nowMillis = day1 + 120_000L,
            criteriaHash = 101
        )
        assertTrue(left.newMatches.isEmpty())

        val reentered = ScreenerNewStockAlertTracker.diffNewStocks(
            currentMatches = listOf(tcs, infy),
            previousBaseline = left.updatedBaseline,
            nowMillis = day1 + 180_000L,
            criteriaHash = 101
        )
        assertTrue(reentered.newMatches.isEmpty())

        // 4. Switching screener criteria re-seeds baseline with 0 false alerts
        val switchedCriteria = ScreenerNewStockAlertTracker.diffNewStocks(
            currentMatches = listOf(hdfc),
            previousBaseline = reentered.updatedBaseline,
            nowMillis = day1 + 240_000L,
            criteriaHash = 202
        )
        assertTrue(switchedCriteria.wasSeededOnly)
        assertTrue(switchedCriteria.newMatches.isEmpty())

        // 5. Next IST trading day resets seen set cleanly
        val nextDay = ScreenerNewStockAlertTracker.diffNewStocks(
            currentMatches = listOf(hdfc),
            previousBaseline = switchedCriteria.updatedBaseline,
            nowMillis = day2,
            criteriaHash = 202
        )
        assertFalse(nextDay.wasSeededOnly)
        assertEquals(listOf("HDFCBANK.NS"), nextDay.newMatches.map { it.metadata.symbol })
    }

    @Test
    fun `notifier creates audible high-importance channel and posts stock name, symbol and IST detection time`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        val detectedAt = istMillis(2026, Calendar.NOVEMBER, 27, 10, 30, 45)
        val stock = sampleStock("INFY.NS", "INFY", "Infosys Limited", price = 1890.25, changePct = 2.45)

        val posted = ScreenerAlertNotifier.showNewStockAlerts(
            context = app,
            screenerId = ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID,
            screenerName = "Intraday",
            newStocks = listOf(stock),
            detectedAtMillis = detectedAt
        )

        assertEquals(1, posted)
        val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = mgr.getNotificationChannel(ScreenerAlertNotifier.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)

        val activeNotifs = shadowOf(mgr).allNotifications
        assertTrue(activeNotifs.isNotEmpty())
        val notif = activeNotifs.last()
        val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(title.contains("INFY"))
        assertTrue(text.contains("Infosys Limited"))
        assertTrue(text.contains("INFY.NS"))
        assertTrue(text.contains("10:30:45"))
        assertTrue(text.contains("IST"))
    }

    @Test
    fun `new stocks watchlist and alert history persist separately from existing watchlist across restarts`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = UserPreferencesRepository(context)
        val existingWatchlistBefore = repo1.watchlistSymbols.first()
        repo1.clearNewDetectedStocks()
        repo1.clearNewStockAlertHistory()

        val detectedAt = istMillis(2026, Calendar.NOVEMBER, 27, 11, 5, 12)
        val stock = sampleStock("SBIN.NS", "SBIN", "State Bank of India", price = 842.10, changePct = 1.95)

        val entries = ScreenerNewStockAlertTracker.toDetectedWatchlistEntries(
            screenerId = ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID,
            screenerName = "Intraday",
            newStocks = listOf(stock),
            detectedAtMillis = detectedAt
        )
        val historyItems = ScreenerNewStockAlertTracker.toNotificationHistoryItems(
            screenerId = ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID,
            screenerName = "Intraday",
            newStocks = listOf(stock),
            detectedAtMillis = detectedAt
        )

        repo1.addNewDetectedStocks(entries)
        repo1.recordNewStockAlertNotifications(historyItems)
        // Re-recording the exact same notification must NOT create duplicates
        repo1.recordNewStockAlertNotifications(historyItems)

        // Simulate app restart with a fresh repository instance
        val repo2 = UserPreferencesRepository(context)
        val persistedWatchlist = repo2.newStocksWatchlist.first()
        val persistedHistory = repo2.newStockAlertHistory.first()
        val existingWatchlistAfter = repo2.watchlistSymbols.first()

        assertEquals(existingWatchlistBefore, existingWatchlistAfter)
        assertEquals(1, persistedWatchlist.size)
        assertEquals("SBIN.NS", persistedWatchlist.first().symbol)
        assertEquals("State Bank of India", persistedWatchlist.first().companyName)
        assertEquals(detectedAt, persistedWatchlist.first().detectedAtMillis)

        assertEquals(1, persistedHistory.size)
        assertFalse(persistedHistory.first().isRead)

        // Mark alert as read and verify persistence
        repo2.markNewStockAlertRead(persistedHistory.first().id)
        val afterRead = repo2.newStockAlertHistory.first()
        assertTrue(afterRead.first().isRead)

        // Manual removal removes from New Stocks Watchlist only
        repo2.removeNewDetectedStock("SBIN.NS")
        assertTrue(repo2.newStocksWatchlist.first().isEmpty())
        assertEquals(existingWatchlistBefore, repo2.watchlistSymbols.first())
    }

    @Test
    fun `NewStocksWatchlistScreen displays name, symbol, detection timestamp, opens detail and removes stock`() {
        val detectedAt = istMillis(2026, Calendar.NOVEMBER, 27, 10, 45, 0)
        val entry = NewDetectedStockEntry(
            symbol = "LT.NS",
            ticker = "LT",
            companyName = "Larsen & Toubro Limited",
            exchange = "NSE",
            detectedAtMillis = detectedAt,
            screenerId = "scr_1",
            screenerName = "Intraday",
            detectedPrice = 3650.0,
            detectedChangePercent = 2.8
        )
        var clickedSymbol: String? = null
        var removedSymbol: String? = null

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                NewStocksWatchlistScreen(
                    entries = listOf(entry),
                    allStocks = emptyList(),
                    onStockClick = { clickedSymbol = it },
                    onRemoveStock = { removedSymbol = it },
                    onClearAll = {},
                    onBrowseScreener = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Larsen & Toubro Limited").assertIsDisplayed()
        composeRule.onNodeWithText("LT.NS").assertIsDisplayed()
        composeRule.onNodeWithTag("new_stock_time_LT.NS").assertTextContains("IST", substring = true)

        composeRule.onNodeWithTag("new_stock_item_LT.NS").performClick()
        composeRule.waitForIdle()
        assertEquals("LT.NS", clickedSymbol)

        composeRule.onNodeWithTag("remove_new_stock_LT.NS").performClick()
        composeRule.waitForIdle()
        assertEquals("LT.NS", removedSymbol)
    }

    @Test
    fun `notification bell beside refresh shows unread badge and dialog marks alerts read`() {
        val detectedAt = istMillis(2026, Calendar.NOVEMBER, 27, 13, 15, 0)
        val alert1 = NewStockAlertNotificationItem(
            id = "2026-11-27|active|TCS.NS",
            symbol = "TCS.NS",
            ticker = "TCS",
            companyName = "Tata Consultancy Services",
            screenerId = ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID,
            screenerName = "Intraday",
            detectedAtMillis = detectedAt,
            detectedPrice = 4120.0,
            detectedChangePercent = 1.85,
            isRead = false
        )
        val alert2 = NewStockAlertNotificationItem(
            id = "2026-11-27|active|INFY.NS",
            symbol = "INFY.NS",
            ticker = "INFY",
            companyName = "Infosys Limited",
            screenerId = ScreenerNewStockAlertTracker.ACTIVE_SCREENER_ALERT_ID,
            screenerName = "Intraday",
            detectedAtMillis = detectedAt - 60_000L,
            detectedPrice = 1880.0,
            detectedChangePercent = 1.40,
            isRead = false
        )
        var markedId: String? = null
        var markedAll = false

        composeRule.setContent {
            IntradayPulseTheme(darkTheme = true) {
                ScreenerScreen(
                    uiState = ScreenerUiState(
                        isLoading = false,
                        newStockAlertHistory = listOf(alert1, alert2)
                    ),
                    isDarkTheme = true,
                    onToggleTheme = {},
                    onRefresh = {},
                    onToggleAutoLive = {},
                    onClearActionFeedback = {},
                    onSetViewMode = {},
                    onSelectTimeframe = {},
                    onToggleConditionLogic = {},
                    onSelectConditionLogic = {},
                    onToggleMin1000Cr = {},
                    onSelectMarketCapMin = {},
                    onQueryChange = {},
                    onToggleCap = {},
                    onToggleSector = {},
                    onToggleRsi = {},
                    onToggleMacd = {},
                    onToggleChange = {},
                    onToggleVolWeekAvg = {},
                    onToggle52WHigh = {},
                    onToggle52WLow = {},
                    onToggleTsRating = {},
                    onToggleFsRating = {},
                    onSelectSort = {},
                    onClearFilters = {},
                    onResetConditionConfig = {},
                    onUpdateConditionConfig = {},
                    onSelectScreenerTab = {},
                    onSaveActiveScreener = {},
                    onSaveAsNewScreener = { _, _ -> },
                    onApplySavedScreener = {},
                    onDeleteSavedScreener = {},
                    onToggleWatchlist = {},
                    onStockClick = {},
                    onMarkNewStockAlertRead = { markedId = it },
                    onMarkAllNewStockAlertsRead = { markedAll = true }
                )
            }
        }
        composeRule.waitForIdle()

        // Bell icon with unread badge "2" is visible right beside Refresh
        composeRule.onNodeWithTag("refresh_market_button").assertIsDisplayed()
        composeRule.onNodeWithTag("new_stock_alerts_bell_button").assertIsDisplayed()
        composeRule.onNodeWithTag("new_stock_alerts_unread_badge").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()

        // Tap bell -> opens notification history with stock names and symbols
        composeRule.onNodeWithTag("new_stock_alerts_bell_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("new_stock_notification_history_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Tata Consultancy Services").assertIsDisplayed()
        composeRule.onNodeWithText("(TCS.NS)").assertIsDisplayed()
        composeRule.onNodeWithText("Infosys Limited").assertIsDisplayed()

        // Mark single alert as read
        composeRule.onNodeWithTag("mark_alert_read_${alert1.id}").performClick()
        composeRule.waitForIdle()
        assertEquals(alert1.id, markedId)

        // Mark all as read
        composeRule.onNodeWithTag("mark_all_alerts_read_button").performClick()
        composeRule.waitForIdle()
        assertTrue(markedAll)
    }
}
