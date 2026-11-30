package com.example.data.local

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ChartIndicatorSettings
import com.example.domain.model.ChartStyle
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.SavedScreener
import com.example.domain.model.StockPriceAlert
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.notifications.ScreenerSeenBaseline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "intraday_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class UserPreferencesRepository(private val context: Context) {

    private val safePrefsData: Flow<Preferences> = context.dataStore.data
        .catch { err ->
            if (err is IOException) {
                Log.w("UserPrefsRepo", "Failed reading preferences; using defaults: ${err.message}")
                emit(emptyPreferences())
            } else {
                throw err
            }
        }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private object Keys {
        val WATCHLIST_SYMBOLS = stringSetPreferencesKey("watchlist_symbols")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val CHART_STYLE = stringPreferencesKey("chart_style")
        val CHART_INDICATOR_SETTINGS_JSON = stringPreferencesKey("chart_indicator_settings_json")
        val SAVED_SCREENERS_JSON = stringPreferencesKey("saved_screeners_json")
        val BUILT_IN_CONFIGS_JSON = stringPreferencesKey("built_in_screener_configs_json")
        val DELETED_BUILT_IN_TABS = stringSetPreferencesKey("deleted_built_in_screener_tabs")
        val PORTFOLIO_HOLDINGS_JSON = stringPreferencesKey("portfolio_holdings_json")
        val PRICE_ALERTS_JSON = stringPreferencesKey("price_alerts_json")
        val GROW_AUTO_REFRESH_ENABLED = booleanPreferencesKey("grow_auto_refresh_enabled")
        val GROW_AUTO_REFRESH_INTERVAL_SEC = intPreferencesKey("grow_auto_refresh_interval_sec")
        val GROW_AUTO_REFRESH_AFTER_HOURS = booleanPreferencesKey("grow_auto_refresh_after_hours")
        val SCREENER_ALERT_IDS = stringSetPreferencesKey("screener_alert_ids")
        val ACTIVE_SCREENER_NEW_STOCK_ALERTS = booleanPreferencesKey("active_screener_new_stock_alerts")
        val ACTIVE_SCREENER_SNAPSHOT_JSON = stringPreferencesKey("active_screener_snapshot_json")
        val SCREENER_ALERT_SEEN_BASELINES_JSON = stringPreferencesKey("screener_alert_seen_baselines_json")
        val NEW_STOCKS_WATCHLIST_JSON = stringPreferencesKey("new_stocks_watchlist_json")
        val NEW_STOCK_ALERT_HISTORY_JSON = stringPreferencesKey("new_stock_alert_history_json")
    }

    val watchlistSymbols: Flow<Set<String>> = safePrefsData.map { prefs ->
        prefs[Keys.WATCHLIST_SYMBOLS] ?: setOf("RELIANCE.NS", "HDFCBANK.NS", "TCS.NS", "TATAMOTORS.NS")
    }

    val isDarkTheme: Flow<Boolean> = safePrefsData.map { prefs ->
        prefs[Keys.DARK_THEME] ?: true
    }

    val chartStyle: Flow<ChartStyle> = safePrefsData.map { prefs ->
        when (prefs[Keys.CHART_STYLE]) {
            ChartStyle.AREA.name -> ChartStyle.AREA
            else -> ChartStyle.CANDLE
        }
    }

    val chartIndicatorSettings: Flow<ChartIndicatorSettings> = safePrefsData.map { prefs ->
        decodeChartIndicatorSettings(
            raw = prefs[Keys.CHART_INDICATOR_SETTINGS_JSON],
            legacyStyleName = prefs[Keys.CHART_STYLE]
        )
    }

    val savedScreeners: Flow<List<SavedScreener>> = safePrefsData.map { prefs ->
        decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])
    }.flowOn(Dispatchers.Default)

    val builtInScreenerConfigs: Flow<Map<GrowwScreenerTab, SavedScreener>> = safePrefsData.map { prefs ->
        decodeBuiltInConfigs(prefs[Keys.BUILT_IN_CONFIGS_JSON])
    }.flowOn(Dispatchers.Default)

    val deletedBuiltInTabs: Flow<Set<GrowwScreenerTab>> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.DELETED_BUILT_IN_TABS].orEmpty()
        raw.mapNotNull { name -> runCatching { GrowwScreenerTab.valueOf(name) }.getOrNull() }.toSet()
    }.flowOn(Dispatchers.Default)

    val portfolioHoldings: Flow<List<PortfolioHolding>> = safePrefsData.map { prefs ->
        decodePortfolioHoldings(prefs[Keys.PORTFOLIO_HOLDINGS_JSON])
    }.flowOn(Dispatchers.Default)

    val priceAlerts: Flow<List<StockPriceAlert>> = safePrefsData.map { prefs ->
        decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON])
    }.flowOn(Dispatchers.Default)

    val growAutoRefreshEnabled: Flow<Boolean> = safePrefsData.map { prefs ->
        prefs[Keys.GROW_AUTO_REFRESH_ENABLED] ?: true
    }

    val growAutoRefreshIntervalSec: Flow<Int> = safePrefsData.map { prefs ->
        (prefs[Keys.GROW_AUTO_REFRESH_INTERVAL_SEC] ?: 3).coerceIn(2, 60)
    }

    val growAutoRefreshAfterHours: Flow<Boolean> = safePrefsData.map { prefs ->
        prefs[Keys.GROW_AUTO_REFRESH_AFTER_HOURS] ?: false
    }

    val screenerAlertIds: Flow<Set<String>> = safePrefsData.map { prefs ->
        prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
    }

    val activeScreenerNewStockAlertsEnabled: Flow<Boolean> = safePrefsData.map { prefs ->
        prefs[Keys.ACTIVE_SCREENER_NEW_STOCK_ALERTS] ?: false
    }

    val activeScreenerSnapshot: Flow<SavedScreener?> = safePrefsData.map { prefs ->
        decodeActiveScreenerSnapshot(prefs[Keys.ACTIVE_SCREENER_SNAPSHOT_JSON])
    }.flowOn(Dispatchers.Default)

    val screenerAlertSeenBaselines: Flow<Map<String, ScreenerSeenBaseline>> = safePrefsData.map { prefs ->
        decodeScreenerSeenBaselines(prefs[Keys.SCREENER_ALERT_SEEN_BASELINES_JSON])
    }.flowOn(Dispatchers.Default)

    val newStocksWatchlist: Flow<List<NewDetectedStockEntry>> = safePrefsData.map { prefs ->
        decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
    }.flowOn(Dispatchers.Default)

    val newStockAlertHistory: Flow<List<NewStockAlertNotificationItem>> = safePrefsData.map { prefs ->
        decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
    }.flowOn(Dispatchers.Default)

    suspend fun toggleWatchlist(symbol: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.WATCHLIST_SYMBOLS] ?: setOf("RELIANCE.NS", "HDFCBANK.NS", "TCS.NS", "TATAMOTORS.NS")
            prefs[Keys.WATCHLIST_SYMBOLS] = if (symbol in current) current - symbol else current + symbol
        }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = enabled
        }
    }

    suspend fun setGrowAutoRefreshEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GROW_AUTO_REFRESH_ENABLED] = enabled
        }
    }

    suspend fun setGrowAutoRefreshIntervalSec(seconds: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GROW_AUTO_REFRESH_ENABLED] = true
            prefs[Keys.GROW_AUTO_REFRESH_INTERVAL_SEC] = seconds.coerceIn(2, 60)
        }
    }

    suspend fun setGrowAutoRefreshAfterHours(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GROW_AUTO_REFRESH_AFTER_HOURS] = enabled
        }
    }

    suspend fun setChartStyle(style: ChartStyle) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CHART_STYLE] = style.name
            val current = decodeChartIndicatorSettings(
                raw = prefs[Keys.CHART_INDICATOR_SETTINGS_JSON],
                legacyStyleName = style.name
            )
            prefs[Keys.CHART_INDICATOR_SETTINGS_JSON] = json.encodeToString(
                current.copy(chartStyleName = style.name)
            )
        }
    }

    suspend fun updateChartIndicatorSettings(
        transform: (ChartIndicatorSettings) -> ChartIndicatorSettings
    ) {
        context.dataStore.edit { prefs ->
            val current = decodeChartIndicatorSettings(
                raw = prefs[Keys.CHART_INDICATOR_SETTINGS_JSON],
                legacyStyleName = prefs[Keys.CHART_STYLE]
            )
            val updated = transform(current)
            prefs[Keys.CHART_INDICATOR_SETTINGS_JSON] = json.encodeToString(updated)
            prefs[Keys.CHART_STYLE] = updated.resolvedChartStyle().name
        }
    }

    suspend fun resetChartIndicatorSettings() {
        val defaults = ChartIndicatorSettings()
        context.dataStore.edit { prefs ->
            prefs[Keys.CHART_INDICATOR_SETTINGS_JSON] = json.encodeToString(defaults)
            prefs[Keys.CHART_STYLE] = defaults.resolvedChartStyle().name
        }
    }

    suspend fun saveScreener(screener: SavedScreener) {
        context.dataStore.edit { prefs ->
            val existing = decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])
            val idx = existing.indexOfFirst { it.id == screener.id }
            val updated = if (idx >= 0) {
                existing.toMutableList().apply { set(idx, screener) }
            } else {
                existing + screener
            }
            prefs[Keys.SAVED_SCREENERS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun deleteSavedScreener(id: String) {
        context.dataStore.edit { prefs ->
            val existing = decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])
            val updated = existing.filterNot { it.id == id }
            prefs[Keys.SAVED_SCREENERS_JSON] = json.encodeToString(updated)
            val currentAlerts = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            if (id in currentAlerts) {
                prefs[Keys.SCREENER_ALERT_IDS] = currentAlerts - id
            }
        }
    }

    suspend fun setScreenerAlertEnabled(screenerId: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            prefs[Keys.SCREENER_ALERT_IDS] = if (enabled) {
                current + screenerId
            } else {
                current - screenerId
            }
        }
    }

    suspend fun toggleScreenerAlert(screenerId: String): Boolean {
        var nextEnabled = false
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            nextEnabled = screenerId !in current
            prefs[Keys.SCREENER_ALERT_IDS] = if (nextEnabled) {
                current + screenerId
            } else {
                current - screenerId
            }
        }
        return nextEnabled
    }

    suspend fun setActiveScreenerNewStockAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SCREENER_NEW_STOCK_ALERTS] = enabled
        }
    }

    suspend fun saveActiveScreenerSnapshot(snapshot: SavedScreener) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SCREENER_SNAPSHOT_JSON] = json.encodeToString(snapshot)
        }
    }

    suspend fun saveScreenerAlertSeenBaselines(baselines: Map<String, ScreenerSeenBaseline>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SCREENER_ALERT_SEEN_BASELINES_JSON] = json.encodeToString(baselines)
        }
    }

    suspend fun addNewDetectedStocks(entries: List<NewDetectedStockEntry>) {
        if (entries.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
            val merged = ScreenerNewStockAlertTracker.mergeNewDetectedWatchlist(
                existing = current,
                additions = entries
            )
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(merged)
        }
    }

    suspend fun removeNewDetectedStock(symbol: String) {
        context.dataStore.edit { prefs ->
            val current = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
            val updated = current.filterNot { it.symbol.equals(symbol, ignoreCase = true) }
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearNewDetectedStocks() {
        context.dataStore.edit { prefs ->
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(emptyList<NewDetectedStockEntry>())
        }
    }

    suspend fun recordNewStockAlertNotifications(items: List<NewStockAlertNotificationItem>) {
        if (items.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val updated = ScreenerNewStockAlertTracker.appendNotificationHistory(
                existing = current,
                additions = items
            )
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun markNewStockAlertRead(alertId: String) {
        context.dataStore.edit { prefs ->
            val current = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val updated = current.map { item ->
                if (item.id == alertId && !item.isRead) item.copy(isRead = true) else item
            }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun markAllNewStockAlertsRead() {
        context.dataStore.edit { prefs ->
            val current = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val updated = current.map { item ->
                if (!item.isRead) item.copy(isRead = true) else item
            }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun clearNewStockAlertHistory() {
        context.dataStore.edit { prefs ->
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(emptyList<NewStockAlertNotificationItem>())
        }
    }

    suspend fun saveBuiltInScreenerConfig(tab: GrowwScreenerTab, config: SavedScreener) {
        context.dataStore.edit { prefs ->
            val current = decodeBuiltInConfigs(prefs[Keys.BUILT_IN_CONFIGS_JSON]).toMutableMap()
            current[tab] = config
            prefs[Keys.BUILT_IN_CONFIGS_JSON] = json.encodeToString(current.values.toList())
        }
    }

    suspend fun resetBuiltInScreenerConfig(tab: GrowwScreenerTab) {
        context.dataStore.edit { prefs ->
            val current = decodeBuiltInConfigs(prefs[Keys.BUILT_IN_CONFIGS_JSON]).toMutableMap()
            current.remove(tab)
            prefs[Keys.BUILT_IN_CONFIGS_JSON] = json.encodeToString(current.values.toList())
        }
    }

    suspend fun deleteBuiltInScreenerTab(tab: GrowwScreenerTab) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.DELETED_BUILT_IN_TABS] ?: emptySet()
            prefs[Keys.DELETED_BUILT_IN_TABS] = current + tab.name
        }
    }

    suspend fun restoreBuiltInScreenerTab(tab: GrowwScreenerTab) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.DELETED_BUILT_IN_TABS] ?: emptySet()
            prefs[Keys.DELETED_BUILT_IN_TABS] = current - tab.name
        }
    }

    suspend fun restoreAllBuiltInScreenerTabs() {
        context.dataStore.edit { prefs ->
            prefs[Keys.DELETED_BUILT_IN_TABS] = emptySet()
        }
    }

    suspend fun replaceWatchlistFromCloud(symbols: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.WATCHLIST_SYMBOLS] = symbols
        }
    }

    suspend fun replaceScreenersFromCloud(
        saved: List<SavedScreener>,
        builtIns: Map<GrowwScreenerTab, SavedScreener>
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SAVED_SCREENERS_JSON] = json.encodeToString(saved)
            prefs[Keys.BUILT_IN_CONFIGS_JSON] = json.encodeToString(builtIns.values.toList())
        }
    }

    suspend fun upsertPortfolioHolding(holding: PortfolioHolding) {
        upsertPortfolioHoldings(listOf(holding))
    }

    suspend fun upsertPortfolioHoldings(holdings: List<PortfolioHolding>) {
        if (holdings.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = decodePortfolioHoldings(prefs[Keys.PORTFOLIO_HOLDINGS_JSON]).toMutableList()
            for (holding in holdings) {
                val idx = current.indexOfFirst { it.symbol.equals(holding.symbol, ignoreCase = true) }
                if (idx >= 0) {
                    current[idx] = holding
                } else {
                    current.add(holding)
                }
            }
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun removePortfolioHolding(symbol: String) {
        context.dataStore.edit { prefs ->
            val updated = decodePortfolioHoldings(prefs[Keys.PORTFOLIO_HOLDINGS_JSON])
                .filterNot { it.symbol.equals(symbol, ignoreCase = true) }
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun replacePortfolioFromCloud(holdings: List<PortfolioHolding>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(holdings)
        }
    }

    suspend fun applyFullBackupRestore(
        portfolioHoldings: List<PortfolioHolding>,
        watchlistSymbols: Set<String>,
        savedScreeners: List<SavedScreener>,
        builtInConfigs: Map<GrowwScreenerTab, SavedScreener>,
        deletedBuiltInTabs: Set<GrowwScreenerTab>,
        isDarkTheme: Boolean,
        chartIndicatorSettings: ChartIndicatorSettings,
        growAutoRefreshEnabled: Boolean,
        growAutoRefreshIntervalSec: Int,
        growAutoRefreshAfterHours: Boolean,
        screenerAlertIds: Set<String>,
        activeScreenerNewStockAlertsEnabled: Boolean,
        priceAlerts: List<StockPriceAlert>
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(portfolioHoldings)
            prefs[Keys.WATCHLIST_SYMBOLS] = watchlistSymbols
            prefs[Keys.SAVED_SCREENERS_JSON] = json.encodeToString(
                savedScreeners.map { it.sanitizedForActiveConditions() }
            )
            prefs[Keys.BUILT_IN_CONFIGS_JSON] = json.encodeToString(
                builtInConfigs.values.map { it.sanitizedForActiveConditions() }
            )
            prefs[Keys.DELETED_BUILT_IN_TABS] = deletedBuiltInTabs.map { it.name }.toSet()
            prefs[Keys.DARK_THEME] = isDarkTheme
            prefs[Keys.CHART_INDICATOR_SETTINGS_JSON] = json.encodeToString(chartIndicatorSettings)
            prefs[Keys.CHART_STYLE] = chartIndicatorSettings.resolvedChartStyle().name
            prefs[Keys.GROW_AUTO_REFRESH_ENABLED] = growAutoRefreshEnabled
            prefs[Keys.GROW_AUTO_REFRESH_INTERVAL_SEC] = growAutoRefreshIntervalSec.coerceIn(2, 60)
            prefs[Keys.GROW_AUTO_REFRESH_AFTER_HOURS] = growAutoRefreshAfterHours
            prefs[Keys.SCREENER_ALERT_IDS] = screenerAlertIds
            prefs[Keys.ACTIVE_SCREENER_NEW_STOCK_ALERTS] = activeScreenerNewStockAlertsEnabled
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(priceAlerts)
        }
    }

    suspend fun addPriceAlert(alert: StockPriceAlert) {
        context.dataStore.edit { prefs ->
            val current = decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON]).toMutableList()
            current.removeAll { it.id == alert.id }
            current.add(0, alert)
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun togglePriceAlertEnabled(alertId: String) {
        context.dataStore.edit { prefs ->
            val updated = decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON]).map { a ->
                if (a.id == alertId) {
                    val nextEnabled = !a.isEnabled
                    a.copy(
                        isEnabled = nextEnabled,
                        isTriggered = if (nextEnabled) false else a.isTriggered
                    )
                } else a
            }
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun rearmPriceAlert(alertId: String) {
        context.dataStore.edit { prefs ->
            val updated = decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON]).map { a ->
                if (a.id == alertId) {
                    a.copy(
                        isEnabled = true,
                        isTriggered = false,
                        triggeredPrice = null,
                        triggeredAtMillis = null
                    )
                } else a
            }
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun deletePriceAlert(alertId: String) {
        context.dataStore.edit { prefs ->
            val updated = decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON]).filterNot { it.id == alertId }
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun markAlertsTriggered(
        triggered: List<Pair<StockPriceAlert, Double>>,
        triggeredAtMillis: Long = System.currentTimeMillis()
    ) {
        if (triggered.isEmpty()) return
        val byId = triggered.associate { it.first.id to it.second }
        context.dataStore.edit { prefs ->
            val updated = decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON]).map { a ->
                val hitPrice = byId[a.id]
                if (hitPrice != null) {
                    a.copy(
                        isEnabled = false,
                        isTriggered = true,
                        triggeredPrice = hitPrice,
                        triggeredAtMillis = triggeredAtMillis
                    )
                } else a
            }
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(updated)
        }
    }

    private fun decodeSavedScreeners(raw: String?): List<SavedScreener> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SavedScreener>>(raw).map { it.sanitizedForActiveConditions() }
        }.getOrElse {
            runCatching {
                json.parseToJsonElement(raw).jsonArray.mapNotNull { el ->
                    runCatching {
                        json.decodeFromJsonElement<SavedScreener>(el).sanitizedForActiveConditions()
                    }.getOrNull()
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun decodeBuiltInConfigs(raw: String?): Map<GrowwScreenerTab, SavedScreener> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<List<SavedScreener>>(raw)
                .map { it.sanitizedForActiveConditions() }
                .associateBy { it.screenerTab }
        }.getOrElse {
            runCatching {
                json.parseToJsonElement(raw).jsonArray.mapNotNull { el ->
                    runCatching {
                        json.decodeFromJsonElement<SavedScreener>(el).sanitizedForActiveConditions()
                    }.getOrNull()
                }.associateBy { it.screenerTab }
            }.getOrDefault(emptyMap())
        }
    }

    private fun SavedScreener.sanitizedForActiveConditions(): SavedScreener = copy(
        selectedPresets = emptyList(),
        selectedCaps = emptyList(),
        selectedSectors = emptyList(),
        selectedRsiZones = emptyList(),
        selectedMacdFilters = emptyList(),
        selectedChanges = emptyList(),
        selectedPriceRanges = emptyList(),
        conditionConfig = conditionConfig.withoutRemovedConditions()
    )

    private fun decodePortfolioHoldings(raw: String?): List<PortfolioHolding> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PortfolioHolding>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodePriceAlerts(raw: String?): List<StockPriceAlert> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<StockPriceAlert>>(raw) }.getOrDefault(emptyList())
    }

    private fun decodeChartIndicatorSettings(
        raw: String?,
        legacyStyleName: String?
    ): ChartIndicatorSettings {
        val fallbackStyle = when (legacyStyleName) {
            ChartStyle.AREA.name -> ChartStyle.AREA.name
            else -> ChartStyle.CANDLE.name
        }
        if (raw.isNullOrBlank()) {
            return ChartIndicatorSettings(chartStyleName = fallbackStyle)
        }
        return runCatching {
            json.decodeFromString<ChartIndicatorSettings>(raw)
        }.getOrDefault(ChartIndicatorSettings(chartStyleName = fallbackStyle))
    }

    private fun decodeActiveScreenerSnapshot(raw: String?): SavedScreener? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString<SavedScreener>(raw).sanitizedForActiveConditions()
        }.getOrNull()
    }

    private fun decodeScreenerSeenBaselines(raw: String?): Map<String, ScreenerSeenBaseline> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, ScreenerSeenBaseline>>(raw)
        }.getOrDefault(emptyMap())
    }

    private fun decodeNewStocksWatchlist(raw: String?): List<NewDetectedStockEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<NewDetectedStockEntry>>(raw)
                .sortedByDescending { it.detectedAtMillis }
        }.getOrDefault(emptyList())
    }

    private fun decodeNewStockAlertHistory(raw: String?): List<NewStockAlertNotificationItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<NewStockAlertNotificationItem>>(raw)
                .sortedByDescending { it.detectedAtMillis }
        }.getOrDefault(emptyList())
    }
}
