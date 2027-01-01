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
import androidx.datastore.preferences.core.longPreferencesKey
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

    private val fastStore = FastLocalStateStore(context)

    val appContext: Context
        get() = context.applicationContext

    fun getCachedDarkThemeSync(): Boolean = getCachedThemeModeSync().isDark

    fun getCachedThemeModeSync(): com.example.ui.theme.AppThemeMode =
        com.example.ui.theme.AppThemeMode.fromStorageKey(
            raw = fastStore.getThemeMode(),
            fallbackDark = fastStore.getDarkTheme(defaultValue = true)
        )

    fun getCachedWatchlistSymbolsSync(): Set<String> =
        fastStore.getWatchlistSymbols() ?: DEFAULT_WATCHLIST_SYMBOLS

    fun getCachedNewStocksWatchlistSync(): List<NewDetectedStockEntry> =
        fastStore.getNewStocksWatchlist()

    fun getCachedNewStockAlertHistorySync(): List<NewStockAlertNotificationItem> =
        fastStore.getNewStockAlertHistory()

    fun getCachedPortfolioHoldingsSync(): List<PortfolioHolding> =
        fastStore.getPortfolioHoldings()

    fun getCachedSavedScreenersSync(): List<SavedScreener> =
        fastStore.getSavedScreeners()

    fun getCachedBuiltInConfigsSync(): Map<GrowwScreenerTab, SavedScreener> =
        fastStore.getBuiltInConfigs()

    fun getCachedScreenerTombstonesSync(): Map<String, Long> =
        fastStore.getScreenerTombstones()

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
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CHART_STYLE = stringPreferencesKey("chart_style")
        val CHART_INDICATOR_SETTINGS_JSON = stringPreferencesKey("chart_indicator_settings_json")
        val SAVED_SCREENERS_JSON = stringPreferencesKey("saved_screeners_json")
        val BUILT_IN_CONFIGS_JSON = stringPreferencesKey("built_in_screener_configs_json")
        val DELETED_BUILT_IN_TABS = stringSetPreferencesKey("deleted_built_in_screener_tabs")
        val SCREENER_TOMBSTONES_JSON = stringPreferencesKey("screener_tombstones_json")
        val PORTFOLIO_HOLDINGS_JSON = stringPreferencesKey("portfolio_holdings_json")
        val PRICE_ALERTS_JSON = stringPreferencesKey("price_alerts_json")
        val GROW_AUTO_REFRESH_ENABLED = booleanPreferencesKey("grow_auto_refresh_enabled")
        val GROW_AUTO_REFRESH_INTERVAL_SEC = intPreferencesKey("grow_auto_refresh_interval_sec")
        val GROW_AUTO_REFRESH_AFTER_HOURS = booleanPreferencesKey("grow_auto_refresh_after_hours")
        val SCREENER_ALERT_IDS = stringSetPreferencesKey("screener_alert_ids")
        val MANUALLY_DISABLED_ALERT_IDS = stringSetPreferencesKey("manually_disabled_screener_alert_ids")
        val ALERTS_DEFAULT_ON_INITIALIZED_V1 = booleanPreferencesKey("alerts_default_on_initialized_v1")
        val ALERTS_DEFAULT_ON_INITIALIZED_V2 = booleanPreferencesKey("alerts_default_on_initialized_v2")
        val ACTIVE_SCREENER_NEW_STOCK_ALERTS = booleanPreferencesKey("active_screener_new_stock_alerts")
        val ACTIVE_SCREENER_SNAPSHOT_JSON = stringPreferencesKey("active_screener_snapshot_json")
        val SCREENER_ALERT_SEEN_BASELINES_JSON = stringPreferencesKey("screener_alert_seen_baselines_json")
        val NEW_STOCKS_WATCHLIST_JSON = stringPreferencesKey("new_stocks_watchlist_json")
        val NEW_STOCK_ALERT_HISTORY_JSON = stringPreferencesKey("new_stock_alert_history_json")
        val LIVE_BACKGROUND_SYNC_ENABLED = booleanPreferencesKey("live_background_sync_enabled")
        val DATA_SAVER_ENABLED = booleanPreferencesKey("data_saver_enabled")
        val LAST_MASTER_SCAN_DATE = stringPreferencesKey("last_master_scan_date")
        val LAST_MASTER_SCAN_UPDATED_AT = longPreferencesKey("last_master_scan_updated_at")
        val MASTER_QUALITY_SEEDED = booleanPreferencesKey("master_quality_seeded")
        val DYNAMIC_SETUPS_SEEDED = booleanPreferencesKey("dynamic_setups_seeded")
        val CORRUPTED_TICKS_PURGED_V1 = booleanPreferencesKey("corrupted_ticks_purged_v1")
    }

    val watchlistSymbols: Flow<Set<String>> = safePrefsData.map { prefs ->
        val fromDs = prefs[Keys.WATCHLIST_SYMBOLS]
        when {
            fromDs != null -> {
                val cached = fastStore.getWatchlistSymbols()
                if (fromDs.isEmpty() && !cached.isNullOrEmpty()) {
                    cached
                } else {
                    fastStore.saveWatchlistSymbols(fromDs)
                    fromDs
                }
            }
            fastStore.hasWatchlistSymbols() -> fastStore.getWatchlistSymbols() ?: DEFAULT_WATCHLIST_SYMBOLS
            else -> DEFAULT_WATCHLIST_SYMBOLS
        }
    }

    val themeMode: Flow<com.example.ui.theme.AppThemeMode> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.THEME_MODE] ?: fastStore.getThemeMode()
        val fallbackDark = prefs[Keys.DARK_THEME] ?: fastStore.getDarkTheme(defaultValue = true)
        val resolved = com.example.ui.theme.AppThemeMode.fromStorageKey(raw, fallbackDark)
        fastStore.saveThemeMode(resolved.storageKey)
        fastStore.saveDarkTheme(resolved.isDark)
        resolved
    }

    val isDarkTheme: Flow<Boolean> = themeMode.map { it.isDark }

    /**
     * Opt-in foreground service toggle for continuous background market sync (default OFF).
     * When OFF, background alerts rely strictly on low-power WorkManager (15 min periodic) and
     * home-screen widgets refresh on screen-on / 60s interactive AlarmManager ticks.
     */
    val liveBackgroundSyncEnabled: Flow<Boolean> = safePrefsData.map { prefs ->
        val value = prefs[Keys.LIVE_BACKGROUND_SYNC_ENABLED]
            ?: fastStore.getLiveBackgroundSyncEnabled(defaultValue = false)
        fastStore.saveLiveBackgroundSyncEnabled(value)
        value
    }

    fun getCachedLiveBackgroundSyncEnabledSync(): Boolean =
        fastStore.getLiveBackgroundSyncEnabled(defaultValue = false)

    /**
     * Live Data mode (default ON during market hours): 5s quotes, live intraday candles, sweeps enabled.
     * Enabling Saver mode switches to 12s throttled polling to conserve data/battery.
     */
    val dataSaverEnabled: Flow<Boolean> = safePrefsData.map { prefs ->
        val value = prefs[Keys.DATA_SAVER_ENABLED]
            ?: fastStore.getDataSaverEnabled(defaultValue = false)
        fastStore.saveDataSaverEnabled(value)
        value
    }

    fun getCachedDataSaverEnabledSync(): Boolean =
        fastStore.getDataSaverEnabled(defaultValue = false)

    suspend fun saveDataSaverEnabled(enabled: Boolean) {
        fastStore.saveDataSaverEnabled(enabled)
        context.dataStore.edit { prefs ->
            prefs[Keys.DATA_SAVER_ENABLED] = enabled
        }
    }

    val lastMasterScanDate: Flow<String> = safePrefsData.map { prefs ->
        prefs[Keys.LAST_MASTER_SCAN_DATE].orEmpty()
    }

    suspend fun getLastMasterScanDate(): String {
        var result = ""
        context.dataStore.edit { prefs ->
            result = prefs[Keys.LAST_MASTER_SCAN_DATE].orEmpty()
        }
        return result
    }

    suspend fun setLastMasterScanDate(dateIst: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_MASTER_SCAN_DATE] = dateIst
        }
    }

    suspend fun getLastMasterScanUpdatedAt(): Long {
        var result = 0L
        context.dataStore.edit { prefs ->
            result = prefs[Keys.LAST_MASTER_SCAN_UPDATED_AT] ?: 0L
        }
        return result
    }

    suspend fun setLastMasterScanMeta(dateIst: String, updatedAtMillis: Long) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_MASTER_SCAN_DATE] = dateIst
            prefs[Keys.LAST_MASTER_SCAN_UPDATED_AT] = updatedAtMillis.coerceAtLeast(0L)
        }
    }

    suspend fun isCorruptedTicksPurgedV1(): Boolean {
        var result = false
        context.dataStore.edit { prefs ->
            result = prefs[Keys.CORRUPTED_TICKS_PURGED_V1] == true
        }
        return result
    }

    suspend fun setCorruptedTicksPurgedV1(purged: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CORRUPTED_TICKS_PURGED_V1] = purged
        }
    }

    /**
     * Removes any deprecated `default_quality_fundamental` screener and guarantees EXACTLY ONE
     * non-deletable `Master Quality Screener` pinned at index 0.
     * Existing user custom screeners retain their saved `basePoolMode` without resetting.
     */
    suspend fun ensureMasterQualitySeeded(
        defaultScreenerProvider: () -> SavedScreener
    ): List<SavedScreener> {
        var result: List<SavedScreener> = emptyList()
        context.dataStore.edit { prefs ->
            val existing = decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])
            val normalized = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                screeners = existing,
                defaultCreatedAtMillis = System.currentTimeMillis()
            )
            val dynamicId = com.example.domain.indicator.DYNAMIC_SETUPS_SCREENER_ID
            val hasDynamicEntry = existing.any { it.id == dynamicId }
            val needDynamicSeed = prefs[Keys.DYNAMIC_SETUPS_SEEDED] != true && !hasDynamicEntry
            val needsSeedUpdate = normalized != existing ||
                prefs[Keys.MASTER_QUALITY_SEEDED] != true ||
                needDynamicSeed
            val masterId = com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
            val currentAlerts = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            val manuallyDisabled = prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] ?: emptySet()
            var nextAlerts = currentAlerts - masterId
            val dynamicJustSeededOrUpgraded = needDynamicSeed || existing.any {
                it.id == dynamicId && it.updatedAtMillis == 0L &&
                    it.conditionConfig.filterGroups.none { g -> g.groupId == com.example.domain.indicator.DYNAMIC_SETUPS_BTST_GROUP_ID }
            }
            if (dynamicJustSeededOrUpgraded && dynamicId !in manuallyDisabled) {
                nextAlerts = nextAlerts + dynamicId
            }
            if (nextAlerts != currentAlerts) {
                prefs[Keys.SCREENER_ALERT_IDS] = nextAlerts
            }
            if (needsSeedUpdate) {
                var withProvided = if (normalized.any { com.example.domain.indicator.isMasterQualityScreener(it) }) {
                    normalized
                } else {
                    normalized + listOf(defaultScreenerProvider())
                }
                if (needDynamicSeed) {
                    val dynamicSeed = com.example.domain.indicator.defaultDynamicSetupsScreener(
                        createdAtMillis = System.currentTimeMillis()
                    )
                    withProvided = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                        screeners = listOf(dynamicSeed) + withProvided,
                        defaultCreatedAtMillis = System.currentTimeMillis()
                    )
                }
                runCatching { json.encodeToString(withProvided) }.getOrNull()?.let { encoded ->
                    prefs[Keys.SAVED_SCREENERS_JSON] = encoded
                }
                prefs[Keys.MASTER_QUALITY_SEEDED] = true
                prefs[Keys.DYNAMIC_SETUPS_SEEDED] = true
                fastStore.saveSavedScreeners(withProvided)
                result = withProvided
            } else {
                if (prefs[Keys.DYNAMIC_SETUPS_SEEDED] != true) {
                    prefs[Keys.DYNAMIC_SETUPS_SEEDED] = true
                }
                result = existing
            }
        }
        return result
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
        val raw = prefs[Keys.SAVED_SCREENERS_JSON]
        val decoded = decodeSavedScreeners(raw)
        if (raw == null) {
            fastStore.getSavedScreeners()
        } else {
            fastStore.saveSavedScreeners(decoded)
            decoded
        }
    }.flowOn(Dispatchers.Default)

    val builtInScreenerConfigs: Flow<Map<GrowwScreenerTab, SavedScreener>> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.BUILT_IN_CONFIGS_JSON]
        val decoded = decodeBuiltInConfigs(raw)
        if (raw == null) {
            fastStore.getBuiltInConfigs()
        } else {
            fastStore.saveBuiltInConfigs(decoded)
            decoded
        }
    }.flowOn(Dispatchers.Default)

    val deletedBuiltInTabs: Flow<Set<GrowwScreenerTab>> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.DELETED_BUILT_IN_TABS].orEmpty()
        raw.mapNotNull { name -> runCatching { GrowwScreenerTab.valueOf(name) }.getOrNull() }.toSet()
    }.flowOn(Dispatchers.Default)

    val portfolioHoldings: Flow<List<PortfolioHolding>> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.PORTFOLIO_HOLDINGS_JSON]
        val decoded = decodePortfolioHoldings(raw)
        if (raw == null && fastStore.hasPortfolioHoldings()) {
            fastStore.getPortfolioHoldings()
        } else {
            if (raw != null) fastStore.savePortfolioHoldings(decoded)
            decoded
        }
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
        (prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()) - com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
    }

    val manuallyDisabledAlertIds: Flow<Set<String>> = safePrefsData.map { prefs ->
        prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] ?: emptySet()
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
        val raw = prefs[Keys.NEW_STOCKS_WATCHLIST_JSON]
        val decoded = decodeNewStocksWatchlist(raw)
        when {
            raw == null && fastStore.hasNewStocksWatchlist() -> fastStore.getNewStocksWatchlist()
            decoded.isEmpty() && raw == null -> fastStore.getNewStocksWatchlist()
            else -> {
                val cached = fastStore.getNewStocksWatchlist()
                if (decoded.isEmpty() && cached.isNotEmpty() && raw.isNullOrBlank()) {
                    cached
                } else {
                    fastStore.saveNewStocksWatchlist(decoded)
                    decoded
                }
            }
        }
    }.flowOn(Dispatchers.Default)

    val newStockAlertHistory: Flow<List<NewStockAlertNotificationItem>> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON]
        val decoded = decodeNewStockAlertHistory(raw)
        val resolved = when {
            raw == null && fastStore.hasAlertHistory() -> fastStore.getNewStockAlertHistory()
            decoded.isEmpty() && raw == null -> fastStore.getNewStockAlertHistory()
            else -> {
                val cached = fastStore.getNewStockAlertHistory()
                if (decoded.isEmpty() && cached.isNotEmpty() && raw.isNullOrBlank()) {
                    cached
                } else {
                    decoded
                }
            }
        }
        val normalized = ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(resolved)
        fastStore.saveNewStockAlertHistory(normalized)
        normalized
    }.flowOn(Dispatchers.Default)

    suspend fun toggleWatchlist(symbol: String) {
        val currentCached = getCachedWatchlistSymbolsSync()
        val optimisticNext = if (symbol in currentCached) currentCached - symbol else currentCached + symbol
        fastStore.saveWatchlistSymbols(optimisticNext)
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.WATCHLIST_SYMBOLS] ?: currentCached
            val updated = if (symbol in current) current - symbol else current + symbol
            prefs[Keys.WATCHLIST_SYMBOLS] = updated
            fastStore.saveWatchlistSymbols(updated)
        }
    }

    suspend fun setThemeMode(mode: com.example.ui.theme.AppThemeMode) {
        fastStore.saveThemeMode(mode.storageKey)
        fastStore.saveDarkTheme(mode.isDark)
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.storageKey
            prefs[Keys.DARK_THEME] = mode.isDark
        }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        val nextMode = if (enabled) {
            val cached = getCachedThemeModeSync()
            if (cached == com.example.ui.theme.AppThemeMode.AMOLED) {
                com.example.ui.theme.AppThemeMode.AMOLED
            } else {
                com.example.ui.theme.AppThemeMode.DARK
            }
        } else {
            com.example.ui.theme.AppThemeMode.LIGHT
        }
        setThemeMode(nextMode)
    }

    suspend fun setLiveBackgroundSyncEnabled(enabled: Boolean) {
        fastStore.saveLiveBackgroundSyncEnabled(enabled)
        context.dataStore.edit { prefs ->
            prefs[Keys.LIVE_BACKGROUND_SYNC_ENABLED] = enabled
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

    val screenerTombstones: Flow<Map<String, Long>> = safePrefsData.map { prefs ->
        val raw = prefs[Keys.SCREENER_TOMBSTONES_JSON]
        if (raw == null) {
            fastStore.getScreenerTombstones()
        } else {
            val decoded = decodeScreenerTombstones(raw)
            fastStore.saveScreenerTombstones(decoded)
            decoded
        }
    }

    suspend fun saveScreener(screener: SavedScreener) {
        val safe = com.example.domain.indicator.normalizeMasterScreenerFlags(screener)
        context.dataStore.edit { prefs ->
            val tombstones = decodeScreenerTombstones(prefs[Keys.SCREENER_TOMBSTONES_JSON]).toMutableMap()
            val existingTombstoneTs = tombstones[safe.id] ?: 0L
            if (!safe.isSystemMaster && safe.isDeleted) {
                val deletedAt = safe.effectiveMutationTimestamp().takeIf { it > 0L } ?: System.currentTimeMillis()
                tombstones[safe.id] = maxOf(existingTombstoneTs, deletedAt)
                val capped = trimScreenerTombstones(tombstones)
                runCatching { json.encodeToString(capped) }.getOrNull()?.let { prefs[Keys.SCREENER_TOMBSTONES_JSON] = it }
                fastStore.saveScreenerTombstones(capped)
                return@edit
            }
            if (!safe.isSystemMaster && existingTombstoneTs > 0L && safe.updatedAtMillis <= existingTombstoneTs) {
                return@edit
            }
            if (existingTombstoneTs > 0L && safe.updatedAtMillis > existingTombstoneTs) {
                tombstones.remove(safe.id)
                val capped = trimScreenerTombstones(tombstones)
                runCatching { json.encodeToString(capped) }.getOrNull()?.let { prefs[Keys.SCREENER_TOMBSTONES_JSON] = it }
                fastStore.saveScreenerTombstones(capped)
            }
            val existing = decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])
            val idx = existing.indexOfFirst { it.id == safe.id }
            val updated = if (idx >= 0) {
                existing.toMutableList().apply { set(idx, safe) }
            } else {
                existing + safe
            }
            val pinned = com.example.domain.indicator.pinAndNormalizeMasterScreener(updated)
            runCatching { json.encodeToString(pinned) }.getOrNull()?.let { encoded ->
                prefs[Keys.SAVED_SCREENERS_JSON] = encoded
            }
            fastStore.saveSavedScreeners(pinned)
        }
    }

    suspend fun recordScreenerTombstones(newTombstones: Map<String, Long>) {
        if (newTombstones.isEmpty()) return
        context.dataStore.edit { prefs ->
            val merged = decodeScreenerTombstones(prefs[Keys.SCREENER_TOMBSTONES_JSON]).toMutableMap()
            var changed = false
            newTombstones.forEach { (id, ts) ->
                val cleanId = id.trim()
                if (cleanId.isNotEmpty() && !com.example.domain.indicator.isMasterQualityScreenerId(cleanId)) {
                    val safeTs = ts.coerceAtLeast(1L)
                    if (safeTs > (merged[cleanId] ?: 0L)) {
                        merged[cleanId] = safeTs
                        changed = true
                    }
                }
            }
            if (changed) {
                val capped = trimScreenerTombstones(merged)
                runCatching { json.encodeToString(capped) }.getOrNull()?.let { prefs[Keys.SCREENER_TOMBSTONES_JSON] = it }
                fastStore.saveScreenerTombstones(capped)
            }
        }
    }

    suspend fun clearScreenerTombstone(id: String) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return
        context.dataStore.edit { prefs ->
            val merged = decodeScreenerTombstones(prefs[Keys.SCREENER_TOMBSTONES_JSON]).toMutableMap()
            if (merged.remove(cleanId) != null) {
                val capped = trimScreenerTombstones(merged)
                runCatching { json.encodeToString(capped) }.getOrNull()?.let { prefs[Keys.SCREENER_TOMBSTONES_JSON] = it }
                fastStore.saveScreenerTombstones(capped)
            }
        }
    }

    suspend fun deleteSavedScreener(id: String, deletedAtMillis: Long = System.currentTimeMillis()) {
        if (com.example.domain.indicator.isMasterQualityScreenerId(id)) return
        val safeDeletedAt = deletedAtMillis.coerceAtLeast(1L)
        context.dataStore.edit { prefs ->
            val existing = decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])
            val target = existing.firstOrNull { it.id == id }
            if (target != null && (target.isSystemMaster || !target.canDelete)) return@edit
            val tombstones = decodeScreenerTombstones(prefs[Keys.SCREENER_TOMBSTONES_JSON]).toMutableMap()
            tombstones[id] = maxOf(tombstones[id] ?: 0L, safeDeletedAt)
            val capped = trimScreenerTombstones(tombstones)
            runCatching { json.encodeToString(capped) }.getOrNull()?.let { prefs[Keys.SCREENER_TOMBSTONES_JSON] = it }
            fastStore.saveScreenerTombstones(capped)

            val updated = existing.filterNot { it.id == id }
            runCatching { json.encodeToString(updated) }.getOrNull()?.let { encoded ->
                prefs[Keys.SAVED_SCREENERS_JSON] = encoded
            }
            fastStore.saveSavedScreeners(updated)
            val currentAlerts = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            if (id in currentAlerts) {
                prefs[Keys.SCREENER_ALERT_IDS] = currentAlerts - id
            }
            val currentDisabled = prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] ?: emptySet()
            if (id in currentDisabled) {
                prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] = currentDisabled - id
            }
        }
    }

    data class DefaultOnAlertMigrationResult(
        val didMigrate: Boolean = false,
        val migratedBuiltIns: Map<GrowwScreenerTab, SavedScreener> = emptyMap(),
        val migratedSavedScreeners: List<SavedScreener> = emptyList()
    )

    suspend fun initializeDefaultOnAlertsIfNeeded(): DefaultOnAlertMigrationResult {
        val masterId = com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
        var result = DefaultOnAlertMigrationResult()
        context.dataStore.edit { prefs ->
            val currentAlerts = (prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()) - masterId
            if (prefs[Keys.ALERTS_DEFAULT_ON_INITIALIZED_V2] == true) {
                if (prefs[Keys.SCREENER_ALERT_IDS]?.contains(masterId) == true) {
                    prefs[Keys.SCREENER_ALERT_IDS] = currentAlerts
                }
                return@edit
            }
            val deletedTabs = prefs[Keys.DELETED_BUILT_IN_TABS].orEmpty()
                .mapNotNull { runCatching { GrowwScreenerTab.valueOf(it) }.getOrNull() }
                .toSet()
            val builtInConfigs = decodeBuiltInConfigs(prefs[Keys.BUILT_IN_CONFIGS_JSON])
            val savedScreeners = decodeSavedScreeners(prefs[Keys.SAVED_SCREENERS_JSON])

            val defaultOnIds = linkedSetOf<String>()
            val migratedBuiltIns = linkedMapOf<GrowwScreenerTab, SavedScreener>()
            for (tab in GrowwScreenerTab.entries) {
                if (tab in deletedTabs) continue
                defaultOnIds.add(ScreenerNewStockAlertTracker.builtInAlertId(tab))
            }
            for ((tab, cfg) in builtInConfigs) {
                if (!cfg.alertEnabled) {
                    migratedBuiltIns[tab] = cfg.copy(alertEnabled = true)
                } else {
                    migratedBuiltIns[tab] = cfg
                }
            }
            if (migratedBuiltIns.isNotEmpty()) {
                runCatching { json.encodeToString(migratedBuiltIns.values.toList()) }.getOrNull()?.let { encoded ->
                    prefs[Keys.BUILT_IN_CONFIGS_JSON] = encoded
                }
                fastStore.saveBuiltInConfigs(migratedBuiltIns)
            }

            val migratedSaved = ArrayList<SavedScreener>(savedScreeners.size)
            val changedSaved = ArrayList<SavedScreener>()
            for (saved in savedScreeners) {
                val isMaster = com.example.domain.indicator.isMasterQualityScreener(saved)
                val normalized = when {
                    isMaster -> saved.copy(alertEnabled = false)
                    saved.isDeleted -> saved
                    !saved.alertEnabled -> saved.copy(alertEnabled = true).also { changedSaved.add(it) }
                    else -> saved
                }
                migratedSaved.add(normalized)
                if (!saved.isDeleted && !isMaster) {
                    defaultOnIds.add(saved.id)
                }
            }
            val pinnedSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(migratedSaved)
            if (pinnedSaved.isNotEmpty()) {
                runCatching { json.encodeToString(pinnedSaved) }.getOrNull()?.let { encoded ->
                    prefs[Keys.SAVED_SCREENERS_JSON] = encoded
                }
                fastStore.saveSavedScreeners(pinnedSaved)
            }

            val nextAlerts = (currentAlerts + defaultOnIds) - masterId
            prefs[Keys.SCREENER_ALERT_IDS] = nextAlerts
            // One-time V2 migration clears previously accidentally-toggled-off entries;
            // all future manual OFF choices in Edit Screen Settings persist and sync.
            prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] = emptySet()
            prefs[Keys.ALERTS_DEFAULT_ON_INITIALIZED_V1] = true
            prefs[Keys.ALERTS_DEFAULT_ON_INITIALIZED_V2] = true

            result = DefaultOnAlertMigrationResult(
                didMigrate = true,
                migratedBuiltIns = migratedBuiltIns.filter { (tab, cfg) ->
                    builtInConfigs[tab]?.alertEnabled == false && cfg.alertEnabled
                },
                migratedSavedScreeners = changedSaved
            )
        }
        return result
    }

    suspend fun syncAlertIdsFromCloud(
        alertIdsToEnable: Set<String>,
        alertIdsToDisable: Set<String>
    ) {
        val masterId = com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
        val safeEnable = alertIdsToEnable - masterId
        val safeDisable = alertIdsToDisable + masterId
        context.dataStore.edit { prefs ->
            val currentAlerts = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            val currentDisabled = prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] ?: emptySet()
            val nextAlerts = ((currentAlerts - safeDisable) + safeEnable) - masterId
            val nextDisabled = ((currentDisabled - safeEnable) + alertIdsToDisable) - masterId
            if (nextAlerts != currentAlerts) {
                prefs[Keys.SCREENER_ALERT_IDS] = nextAlerts
            }
            if (nextDisabled != currentDisabled) {
                prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] = nextDisabled
            }
        }
    }

    suspend fun setScreenerAlertEnabled(screenerId: String, enabled: Boolean) {
        val isMaster = com.example.domain.indicator.isMasterQualityScreenerId(screenerId)
        val effectiveEnabled = if (isMaster) false else enabled
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            val disabled = prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] ?: emptySet()
            prefs[Keys.SCREENER_ALERT_IDS] = if (effectiveEnabled) {
                current + screenerId
            } else {
                current - screenerId
            }
            if (!isMaster) {
                prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] = if (effectiveEnabled) {
                    disabled - screenerId
                } else {
                    disabled + screenerId
                }
            }
        }
    }

    suspend fun toggleScreenerAlert(screenerId: String): Boolean {
        if (com.example.domain.indicator.isMasterQualityScreenerId(screenerId)) {
            setScreenerAlertEnabled(screenerId, false)
            return false
        }
        var nextEnabled = false
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SCREENER_ALERT_IDS] ?: emptySet()
            val disabled = prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] ?: emptySet()
            nextEnabled = screenerId !in current
            prefs[Keys.SCREENER_ALERT_IDS] = if (nextEnabled) {
                current + screenerId
            } else {
                current - screenerId
            }
            prefs[Keys.MANUALLY_DISABLED_ALERT_IDS] = if (nextEnabled) {
                disabled - screenerId
            } else {
                disabled + screenerId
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
        val optimisticMerged = ScreenerNewStockAlertTracker.mergeNewDetectedWatchlist(
            existing = fastStore.getNewStocksWatchlist(),
            additions = entries
        )
        fastStore.saveNewStocksWatchlist(optimisticMerged)
        context.dataStore.edit { prefs ->
            val fromDs = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
            val base = if (fromDs.isEmpty()) fastStore.getNewStocksWatchlist() else fromDs
            val merged = ScreenerNewStockAlertTracker.mergeNewDetectedWatchlist(
                existing = base,
                additions = entries
            )
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(merged)
            fastStore.saveNewStocksWatchlist(merged)
        }
    }

    suspend fun removeNewDetectedStock(symbol: String) {
        val optimistic = fastStore.getNewStocksWatchlist()
            .filterNot { it.symbol.equals(symbol, ignoreCase = true) }
        fastStore.saveNewStocksWatchlist(optimistic)
        context.dataStore.edit { prefs ->
            val current = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
            val updated = current.filterNot { it.symbol.equals(symbol, ignoreCase = true) }
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(updated)
            fastStore.saveNewStocksWatchlist(updated)
        }
    }

    suspend fun clearNewDetectedStocks() {
        fastStore.saveNewStocksWatchlist(emptyList())
        context.dataStore.edit { prefs ->
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(emptyList<NewDetectedStockEntry>())
        }
    }

    /**
     * One-time safe migration: promotes any entries stored only in legacy `NEW_STOCKS_WATCHLIST_JSON`
     * (or carrying a newer `detectedAtMillis` than `newStockAlertHistory`) into the unified
     * symbol-keyed `newStockAlertHistory` so zero detected hits are ever lost.
     */
    suspend fun migrateLegacyNewStocksWatchlistIntoAlertHistory(): List<NewStockAlertNotificationItem> {
        var migratedResult: List<NewStockAlertNotificationItem> = emptyList()
        context.dataStore.edit { prefs ->
            val legacyWatchlist = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
                .ifEmpty { fastStore.getNewStocksWatchlist() }
            val currentHistory = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
                .ifEmpty { fastStore.getNewStockAlertHistory() }
            val currentNorm = ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(currentHistory)
            if (legacyWatchlist.isEmpty()) {
                migratedResult = currentNorm
                return@edit
            }
            val legacyAsHistory = legacyWatchlist.map { entry ->
                ScreenerNewStockAlertTracker.fromDetectedWatchlistEntry(entry)
            }
            val merged = ScreenerNewStockAlertTracker.mergeCloudAndLocalAlertHistory(
                local = currentNorm,
                cloud = legacyAsHistory
            )
            // Keep `isRead = false` only for symbols newly introduced or strictly newer from legacy watchlist
            val prevById = currentNorm.associateBy { it.id }
            val finalMerged = merged.map { item ->
                val prev = prevById[item.id]
                if (prev != null && prev.detectedAtMillis == item.detectedAtMillis) {
                    item.copy(isRead = prev.isRead, hitCount = maxOf(item.hitCount, prev.hitCount))
                } else {
                    item
                }
            }.sortedByDescending { it.detectedAtMillis }
            if (finalMerged != currentNorm) {
                prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(finalMerged)
                fastStore.saveNewStockAlertHistory(finalMerged)
            }
            val mirroredWatchlist = finalMerged.map { ScreenerNewStockAlertTracker.toDetectedWatchlistEntry(it) }
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(mirroredWatchlist)
            fastStore.saveNewStocksWatchlist(mirroredWatchlist)
            migratedResult = finalMerged
        }
        return migratedResult
    }

    suspend fun removeAlertHistoryEntry(symbol: String) {
        val targetKey = ScreenerNewStockAlertTracker.alertHistorySymbolKey(symbol)
        val optimisticHistory = fastStore.getNewStockAlertHistory()
            .filterNot { ScreenerNewStockAlertTracker.alertHistorySymbolKey(it.symbol.ifBlank { it.ticker }) == targetKey }
        fastStore.saveNewStockAlertHistory(optimisticHistory)
        val optimisticWatchlist = fastStore.getNewStocksWatchlist()
            .filterNot { ScreenerNewStockAlertTracker.alertHistorySymbolKey(it.symbol.ifBlank { it.ticker }) == targetKey }
        fastStore.saveNewStocksWatchlist(optimisticWatchlist)
        context.dataStore.edit { prefs ->
            val currentHistory = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val updatedHistory = currentHistory.filterNot {
                ScreenerNewStockAlertTracker.alertHistorySymbolKey(it.symbol.ifBlank { it.ticker }) == targetKey
            }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updatedHistory)
            fastStore.saveNewStockAlertHistory(updatedHistory)

            val currentWatchlist = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
            val updatedWatchlist = currentWatchlist.filterNot {
                ScreenerNewStockAlertTracker.alertHistorySymbolKey(it.symbol.ifBlank { it.ticker }) == targetKey
            }
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(updatedWatchlist)
            fastStore.saveNewStocksWatchlist(updatedWatchlist)
        }
    }

    suspend fun recordNewStockAlertNotifications(
        items: List<NewStockAlertNotificationItem>
    ): List<NewStockAlertNotificationItem> {
        if (items.isEmpty()) return emptyList()
        val optimisticUpdated = ScreenerNewStockAlertTracker.appendNotificationHistory(
            existing = fastStore.getNewStockAlertHistory(),
            additions = items
        )
        fastStore.saveNewStockAlertHistory(optimisticUpdated)
        val optimisticWatchlist = optimisticUpdated.map { ScreenerNewStockAlertTracker.toDetectedWatchlistEntry(it) }
        fastStore.saveNewStocksWatchlist(optimisticWatchlist)
        var finalUpdated = optimisticUpdated
        context.dataStore.edit { prefs ->
            val fromDs = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val base = if (fromDs.isEmpty()) fastStore.getNewStockAlertHistory() else fromDs
            val updated = ScreenerNewStockAlertTracker.appendNotificationHistory(
                existing = base,
                additions = items
            )
            finalUpdated = updated
            val mirroredWatchlist = updated.map { ScreenerNewStockAlertTracker.toDetectedWatchlistEntry(it) }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updated)
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(mirroredWatchlist)
            fastStore.saveNewStockAlertHistory(updated)
            fastStore.saveNewStocksWatchlist(mirroredWatchlist)
        }
        val affectedKeys = items.mapTo(HashSet(items.size)) {
            ScreenerNewStockAlertTracker.alertHistorySymbolKey(it.symbol.ifBlank { it.ticker })
        }
        return finalUpdated.filter { it.id in affectedKeys }
    }

    suspend fun mergeNewStockAlertHistoryFromCloud(
        cloudItems: List<NewStockAlertNotificationItem>
    ): List<NewStockAlertNotificationItem> {
        var mergedResult: List<NewStockAlertNotificationItem> = emptyList()
        context.dataStore.edit { prefs ->
            val fromDs = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val baseHistory = if (fromDs.isEmpty() && fastStore.hasAlertHistory()) {
                fastStore.getNewStockAlertHistory()
            } else {
                fromDs
            }
            val legacyWatchlist = decodeNewStocksWatchlist(prefs[Keys.NEW_STOCKS_WATCHLIST_JSON])
                .ifEmpty { fastStore.getNewStocksWatchlist() }
            val localWithLegacy = if (legacyWatchlist.isNotEmpty()) {
                ScreenerNewStockAlertTracker.mergeCloudAndLocalAlertHistory(
                    local = baseHistory,
                    cloud = legacyWatchlist.map { ScreenerNewStockAlertTracker.fromDetectedWatchlistEntry(it) }
                )
            } else {
                baseHistory
            }
            val merged = ScreenerNewStockAlertTracker.mergeCloudAndLocalAlertHistory(
                local = localWithLegacy,
                cloud = cloudItems
            )
            mergedResult = merged
            val mirroredWatchlist = merged.map { ScreenerNewStockAlertTracker.toDetectedWatchlistEntry(it) }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(merged)
            prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(mirroredWatchlist)
            fastStore.saveNewStockAlertHistory(merged)
            fastStore.saveNewStocksWatchlist(mirroredWatchlist)
        }
        return mergedResult
    }

    suspend fun markNewStockAlertRead(alertId: String): NewStockAlertNotificationItem? {
        val optimistic = ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(
            fastStore.getNewStockAlertHistory()
        ).map { item ->
            if (item.id == alertId && !item.isRead) item.copy(isRead = true) else item
        }
        fastStore.saveNewStockAlertHistory(optimistic)
        var updatedItem: NewStockAlertNotificationItem? = null
        context.dataStore.edit { prefs ->
            val current = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val base = if (current.isEmpty()) optimistic else current
            val updated = base.map { item ->
                if (item.id == alertId) {
                    val next = if (!item.isRead) item.copy(isRead = true) else item
                    updatedItem = next
                    next
                } else {
                    item
                }
            }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updated)
            fastStore.saveNewStockAlertHistory(updated)
        }
        return updatedItem
    }

    suspend fun markAllNewStockAlertsRead(): List<NewStockAlertNotificationItem> {
        val optimistic = ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(
            fastStore.getNewStockAlertHistory()
        ).map { item ->
            if (!item.isRead) item.copy(isRead = true) else item
        }
        fastStore.saveNewStockAlertHistory(optimistic)
        val markedItems = ArrayList<NewStockAlertNotificationItem>()
        context.dataStore.edit { prefs ->
            val current = decodeNewStockAlertHistory(prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON])
            val base = if (current.isEmpty()) optimistic else current
            val updated = base.map { item ->
                if (!item.isRead) {
                    val next = item.copy(isRead = true)
                    markedItems.add(next)
                    next
                } else {
                    item
                }
            }
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(updated)
            fastStore.saveNewStockAlertHistory(updated)
        }
        return markedItems
    }

    suspend fun clearNewStockAlertHistory() {
        fastStore.saveNewStockAlertHistory(emptyList())
        context.dataStore.edit { prefs ->
            prefs[Keys.NEW_STOCK_ALERT_HISTORY_JSON] = json.encodeToString(emptyList<NewStockAlertNotificationItem>())
        }
    }

    suspend fun saveBuiltInScreenerConfig(tab: GrowwScreenerTab, config: SavedScreener) {
        context.dataStore.edit { prefs ->
            val current = decodeBuiltInConfigs(prefs[Keys.BUILT_IN_CONFIGS_JSON]).toMutableMap()
            current[tab] = config
            runCatching { json.encodeToString(current.values.toList()) }.getOrNull()?.let { encoded ->
                prefs[Keys.BUILT_IN_CONFIGS_JSON] = encoded
            }
            fastStore.saveBuiltInConfigs(current)
        }
    }

    suspend fun resetBuiltInScreenerConfig(tab: GrowwScreenerTab) {
        context.dataStore.edit { prefs ->
            val current = decodeBuiltInConfigs(prefs[Keys.BUILT_IN_CONFIGS_JSON]).toMutableMap()
            current.remove(tab)
            runCatching { json.encodeToString(current.values.toList()) }.getOrNull()?.let { encoded ->
                prefs[Keys.BUILT_IN_CONFIGS_JSON] = encoded
            }
            fastStore.saveBuiltInConfigs(current)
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
        // Protect user-added local watchlist symbols from being wiped by an empty/stale cloud snapshot
        val localCached = fastStore.getWatchlistSymbols()
        if (symbols.isEmpty() && !localCached.isNullOrEmpty()) return
        fastStore.saveWatchlistSymbols(symbols)
        context.dataStore.edit { prefs ->
            prefs[Keys.WATCHLIST_SYMBOLS] = symbols
        }
    }

    suspend fun replaceScreenersFromCloud(
        saved: List<SavedScreener>,
        builtIns: Map<GrowwScreenerTab, SavedScreener>
    ) {
        fastStore.saveSavedScreeners(saved)
        fastStore.saveBuiltInConfigs(builtIns)
        context.dataStore.edit { prefs ->
            runCatching { json.encodeToString(saved) }.getOrNull()?.let { encoded ->
                prefs[Keys.SAVED_SCREENERS_JSON] = encoded
            }
            runCatching { json.encodeToString(builtIns.values.toList()) }.getOrNull()?.let { encoded ->
                prefs[Keys.BUILT_IN_CONFIGS_JSON] = encoded
            }
        }
    }

    suspend fun replaceScreenersAndDeletedTabsFromCloud(
        saved: List<SavedScreener>,
        builtIns: Map<GrowwScreenerTab, SavedScreener>,
        deletedBuiltIns: Set<GrowwScreenerTab>,
        tombstones: Map<String, Long>? = null
    ) {
        val dedupedSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
            saved.filterNot { it.isDeleted && !com.example.domain.indicator.isMasterQualityScreener(it) }
                .distinctBy { it.id }
        )
        fastStore.saveSavedScreeners(dedupedSaved)
        fastStore.saveBuiltInConfigs(builtIns)
        val cappedTombstones = tombstones?.let { trimScreenerTombstones(it) }
        if (cappedTombstones != null) {
            fastStore.saveScreenerTombstones(cappedTombstones)
        }
        context.dataStore.edit { prefs ->
            runCatching { json.encodeToString(dedupedSaved) }.getOrNull()?.let { encoded ->
                prefs[Keys.SAVED_SCREENERS_JSON] = encoded
            }
            runCatching { json.encodeToString(builtIns.values.toList()) }.getOrNull()?.let { encoded ->
                prefs[Keys.BUILT_IN_CONFIGS_JSON] = encoded
            }
            prefs[Keys.DELETED_BUILT_IN_TABS] = deletedBuiltIns.map { it.name }.toSet()
            if (cappedTombstones != null) {
                runCatching { json.encodeToString(cappedTombstones) }.getOrNull()?.let { encoded ->
                    prefs[Keys.SCREENER_TOMBSTONES_JSON] = encoded
                }
            }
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
            fastStore.savePortfolioHoldings(current)
        }
    }

    suspend fun removePortfolioHolding(symbol: String) {
        context.dataStore.edit { prefs ->
            val updated = decodePortfolioHoldings(prefs[Keys.PORTFOLIO_HOLDINGS_JSON])
                .filterNot { it.symbol.equals(symbol, ignoreCase = true) }
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(updated)
            fastStore.savePortfolioHoldings(updated)
        }
    }

    suspend fun replacePortfolioFromCloud(holdings: List<PortfolioHolding>) {
        fastStore.savePortfolioHoldings(holdings)
        context.dataStore.edit { prefs ->
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(holdings)
        }
    }

    fun exportTableAndUiPreferencesSnapshot(): Map<String, String> =
        fastStore.exportTableAndUiPreferencesSnapshot()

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
        priceAlerts: List<StockPriceAlert>,
        newStocksWatchlist: List<NewDetectedStockEntry>? = null,
        themeModeKey: String? = null,
        dataSaverEnabled: Boolean? = null,
        liveBackgroundSyncEnabled: Boolean? = null,
        tableAndUiPrefsSnapshot: Map<String, String>? = null,
        replaceTableAndUiPrefs: Boolean = true
    ) {
        val sanitizedSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
            savedScreeners.map { it.sanitizedForActiveConditions() }
        )
        val sanitizedBuiltIns = builtInConfigs.mapValues { (_, v) -> v.sanitizedForActiveConditions() }
        val resolvedThemeMode = com.example.ui.theme.AppThemeMode.fromStorageKey(
            raw = themeModeKey,
            fallbackDark = isDarkTheme
        )
        val filteredAlertIds = screenerAlertIds - com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID

        if (tableAndUiPrefsSnapshot != null) {
            fastStore.importTableAndUiPreferencesSnapshot(
                snapshot = tableAndUiPrefsSnapshot,
                replaceAll = replaceTableAndUiPrefs
            )
        }
        fastStore.savePortfolioHoldings(portfolioHoldings)
        fastStore.saveWatchlistSymbols(watchlistSymbols)
        fastStore.saveSavedScreeners(sanitizedSaved)
        fastStore.saveBuiltInConfigs(sanitizedBuiltIns)
        fastStore.saveThemeMode(resolvedThemeMode.storageKey)
        fastStore.saveDarkTheme(resolvedThemeMode.isDark)
        if (newStocksWatchlist != null) {
            fastStore.saveNewStocksWatchlist(newStocksWatchlist)
        }
        if (dataSaverEnabled != null) {
            fastStore.saveDataSaverEnabled(dataSaverEnabled)
        }
        if (liveBackgroundSyncEnabled != null) {
            fastStore.saveLiveBackgroundSyncEnabled(liveBackgroundSyncEnabled)
        }

        context.dataStore.edit { prefs ->
            prefs[Keys.PORTFOLIO_HOLDINGS_JSON] = json.encodeToString(portfolioHoldings)
            prefs[Keys.WATCHLIST_SYMBOLS] = watchlistSymbols
            prefs[Keys.SAVED_SCREENERS_JSON] = json.encodeToString(sanitizedSaved)
            prefs[Keys.BUILT_IN_CONFIGS_JSON] = json.encodeToString(sanitizedBuiltIns.values.toList())
            prefs[Keys.DELETED_BUILT_IN_TABS] = deletedBuiltInTabs.map { it.name }.toSet()
            prefs[Keys.DARK_THEME] = resolvedThemeMode.isDark
            prefs[Keys.THEME_MODE] = resolvedThemeMode.storageKey
            prefs[Keys.CHART_INDICATOR_SETTINGS_JSON] = json.encodeToString(chartIndicatorSettings)
            prefs[Keys.CHART_STYLE] = chartIndicatorSettings.resolvedChartStyle().name
            prefs[Keys.GROW_AUTO_REFRESH_ENABLED] = growAutoRefreshEnabled
            prefs[Keys.GROW_AUTO_REFRESH_INTERVAL_SEC] = growAutoRefreshIntervalSec.coerceIn(2, 60)
            prefs[Keys.GROW_AUTO_REFRESH_AFTER_HOURS] = growAutoRefreshAfterHours
            prefs[Keys.SCREENER_ALERT_IDS] = filteredAlertIds
            prefs[Keys.ACTIVE_SCREENER_NEW_STOCK_ALERTS] = activeScreenerNewStockAlertsEnabled
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(priceAlerts)
            if (newStocksWatchlist != null) {
                prefs[Keys.NEW_STOCKS_WATCHLIST_JSON] = json.encodeToString(newStocksWatchlist)
            }
            if (dataSaverEnabled != null) {
                prefs[Keys.DATA_SAVER_ENABLED] = dataSaverEnabled
            }
            if (liveBackgroundSyncEnabled != null) {
                prefs[Keys.LIVE_BACKGROUND_SYNC_ENABLED] = liveBackgroundSyncEnabled
            }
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

    suspend fun upsertPriceAlerts(alerts: List<StockPriceAlert>) {
        if (alerts.isEmpty()) return
        context.dataStore.edit { prefs ->
            val mergedById = LinkedHashMap<String, StockPriceAlert>()
            decodePriceAlerts(prefs[Keys.PRICE_ALERTS_JSON]).forEach { mergedById[it.id] = it }
            alerts.forEach { mergedById[it.id] = it }
            val merged = mergedById.values.sortedByDescending { it.createdAtMillis }
            prefs[Keys.PRICE_ALERTS_JSON] = json.encodeToString(merged)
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

    private fun SavedScreener.sanitizedForActiveConditions(): SavedScreener {
        val cleaned = runCatching { conditionConfig.withoutRemovedConditions() }.getOrDefault(conditionConfig)
        val migrated = if (cleaned.rootNode == null && (cleaned.isCustomized || cleaned.filterGroups.isNotEmpty())) {
            runCatching { cleaned.copy(rootNode = cleaned.toEffectiveRootNode()) }.getOrDefault(cleaned)
        } else {
            cleaned
        }
        return copy(
            selectedPresets = emptyList(),
            selectedCaps = emptyList(),
            selectedSectors = emptyList(),
            selectedRsiZones = emptyList(),
            selectedMacdFilters = emptyList(),
            selectedChanges = emptyList(),
            selectedPriceRanges = emptyList(),
            conditionConfig = migrated
        )
    }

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
        val decoded = runCatching {
            json.decodeFromString<ChartIndicatorSettings>(raw)
        }.getOrDefault(ChartIndicatorSettings(chartStyleName = fallbackStyle))
        return if (decoded.defaultsVersion < 2) {
            decoded.copy(
                showSma20 = false,
                showSma50 = false,
                showEma10 = true,
                showEma20 = true,
                showEma50 = false,
                showEma200 = false,
                showPriceAxis = true,
                defaultsVersion = 2
            )
        } else {
            decoded
        }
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

    private fun decodeScreenerTombstones(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, Long>>(raw)
                .filter { (k, v) -> k.isNotBlank() && v > 0L }
        }.getOrDefault(emptyMap())
    }

    private fun trimScreenerTombstones(tombstones: Map<String, Long>, maxEntries: Int = 300): Map<String, Long> {
        val cleaned = tombstones.filter { (k, v) -> k.isNotBlank() && v > 0L }
        if (cleaned.size <= maxEntries) return cleaned
        return cleaned.entries
            .sortedByDescending { it.value }
            .take(maxEntries)
            .associate { it.key to it.value }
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
            ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(
                json.decodeFromString<List<NewStockAlertNotificationItem>>(raw)
            )
        }.getOrDefault(emptyList())
    }

    companion object {
        val DEFAULT_WATCHLIST_SYMBOLS: Set<String> = setOf(
            "RELIANCE.NS",
            "HDFCBANK.NS",
            "TCS.NS",
            "TATAMOTORS.NS"
        )
    }
}
