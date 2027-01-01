package com.example.data.local

import android.content.Context
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.SavedScreener
import com.example.notifications.NewDetectedStockEntry
import com.example.notifications.NewStockAlertNotificationItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Synchronous, low-latency SharedPreferences JSON mirror for critical user state and cached
 * market snapshots so:
 * 1) Cold-start frame 1 hydrates portfolio, watchlist, saved screeners, notification bell logs,
 *    and last viewed market quotes instantaneously with zero blank/loading flash.
 * 2) Triggered alert logs (Notification Bell), New Stocks Watchlist, and user-pinned Watchlist
 *    symbols are persisted immediately upon capture and never wiped across restarts or sync races.
 */
class FastLocalStateStore(context: Context) {

    private val appContext = context.applicationContext

    // Dedicated tiny preferences file for Frame-1 UI flags (theme, tab view mode, PnL range)
    // so Frame 1 never blocks waiting for Android to XML-parse large cached JSON files.
    private val themePrefs by lazy {
        appContext.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Dedicated preferences file for the large cached market snapshot JSON so smaller user-state
    // reads/writes never contend with multi-MB snapshot serialization.
    private val snapshotPrefs by lazy {
        appContext.getSharedPreferences(SNAPSHOT_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun getDarkTheme(defaultValue: Boolean = true): Boolean =
        themePrefs.getBoolean(KEY_DARK_THEME, defaultValue)

    fun saveDarkTheme(enabled: Boolean) {
        themePrefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
    }

    fun getThemeMode(defaultKey: String? = null): String? =
        themePrefs.getString(KEY_THEME_MODE, defaultKey)

    fun saveThemeMode(modeKey: String) {
        themePrefs.edit().putString(KEY_THEME_MODE, modeKey).apply()
    }

    fun hasWatchlistSymbols(): Boolean = prefs.getBoolean(KEY_HAS_WATCHLIST, false)

    fun getWatchlistSymbols(): Set<String>? {
        if (!hasWatchlistSymbols()) return null
        val raw = prefs.getString(KEY_WATCHLIST_JSON, null) ?: return null
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrNull()
    }

    fun saveWatchlistSymbols(symbols: Set<String>) {
        val encoded = runCatching { json.encodeToString(symbols.toList()) }.getOrNull() ?: return
        prefs.edit()
            .putBoolean(KEY_HAS_WATCHLIST, true)
            .putString(KEY_WATCHLIST_JSON, encoded)
            .apply()
    }

    fun hasNewStocksWatchlist(): Boolean = prefs.getBoolean(KEY_HAS_NEW_STOCKS_WATCHLIST, false)

    fun getNewStocksWatchlist(): List<NewDetectedStockEntry> {
        val raw = prefs.getString(KEY_NEW_STOCKS_WATCHLIST_JSON, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<NewDetectedStockEntry>>(raw) }
            .getOrElse { emptyList() }
    }

    fun saveNewStocksWatchlist(entries: List<NewDetectedStockEntry>) {
        val encoded = runCatching { json.encodeToString(entries) }.getOrNull() ?: return
        prefs.edit()
            .putBoolean(KEY_HAS_NEW_STOCKS_WATCHLIST, true)
            .putString(KEY_NEW_STOCKS_WATCHLIST_JSON, encoded)
            .apply()
    }

    fun hasAlertHistory(): Boolean = prefs.getBoolean(KEY_HAS_ALERT_HISTORY, false)

    fun getNewStockAlertHistory(): List<NewStockAlertNotificationItem> {
        val raw = prefs.getString(KEY_ALERT_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            com.example.notifications.ScreenerNewStockAlertTracker.normalizeAndDeduplicateHistory(
                json.decodeFromString<List<NewStockAlertNotificationItem>>(raw)
            )
        }.getOrElse { emptyList() }
    }

    fun saveNewStockAlertHistory(items: List<NewStockAlertNotificationItem>) {
        val encoded = runCatching { json.encodeToString(items) }.getOrNull() ?: return
        prefs.edit()
            .putBoolean(KEY_HAS_ALERT_HISTORY, true)
            .putString(KEY_ALERT_HISTORY_JSON, encoded)
            .apply()
    }

    fun hasPortfolioHoldings(): Boolean = prefs.getBoolean(KEY_HAS_PORTFOLIO_HOLDINGS, false)

    fun getPortfolioHoldings(): List<PortfolioHolding> {
        val raw = prefs.getString(KEY_PORTFOLIO_HOLDINGS_JSON, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PortfolioHolding>>(raw) }
            .getOrElse { emptyList() }
    }

    fun savePortfolioHoldings(holdings: List<PortfolioHolding>) {
        val encoded = runCatching { json.encodeToString(holdings) }.getOrNull() ?: return
        prefs.edit()
            .putBoolean(KEY_HAS_PORTFOLIO_HOLDINGS, true)
            .putString(KEY_PORTFOLIO_HOLDINGS_JSON, encoded)
            .apply()
    }

    fun getSavedScreeners(): List<SavedScreener> {
        val raw = prefs.getString(KEY_SAVED_SCREENERS_JSON, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedScreener>>(raw) }
            .getOrElse { emptyList() }
            .map { s -> s.copy(conditionConfig = s.conditionConfig.migrateToUnifiedConditionConfig()) }
    }

    fun saveSavedScreeners(screeners: List<SavedScreener>) {
        val encoded = runCatching { json.encodeToString(screeners) }.getOrNull() ?: return
        prefs.edit().putString(KEY_SAVED_SCREENERS_JSON, encoded).apply()
    }

    fun getBuiltInConfigs(): Map<GrowwScreenerTab, SavedScreener> {
        val raw = prefs.getString(KEY_BUILT_IN_CONFIGS_JSON, null) ?: return emptyMap()
        val list = runCatching { json.decodeFromString<List<SavedScreener>>(raw) }
            .getOrElse { emptyList() }
            .map { s -> s.copy(conditionConfig = s.conditionConfig.migrateToUnifiedConditionConfig()) }
        return list.associateBy { it.screenerTab }
    }

    fun saveBuiltInConfigs(configs: Map<GrowwScreenerTab, SavedScreener>) {
        val encoded = runCatching { json.encodeToString(configs.values.toList()) }.getOrNull() ?: return
        prefs.edit().putString(KEY_BUILT_IN_CONFIGS_JSON, encoded).apply()
    }

    fun getScreenerTombstones(): Map<String, Long> {
        val raw = prefs.getString(KEY_SCREENER_TOMBSTONES_JSON, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Long>>(raw) }
            .getOrElse { emptyMap() }
    }

    fun saveScreenerTombstones(tombstones: Map<String, Long>) {
        val bounded = if (tombstones.size > 300) {
            tombstones.entries.sortedByDescending { it.value }.take(300).associate { it.key to it.value }
        } else {
            tombstones
        }
        val encoded = runCatching { json.encodeToString(bounded) }.getOrNull() ?: return
        prefs.edit().putString(KEY_SCREENER_TOMBSTONES_JSON, encoded).apply()
    }

    fun getLastMarketSnapshot(): LastViewedMarketSnapshot? {
        val raw = snapshotPrefs.getString(KEY_LAST_MARKET_SNAPSHOT_JSON, null)
            ?: prefs.getString(KEY_LAST_MARKET_SNAPSHOT_JSON, null)
            ?: return null
        return runCatching { json.decodeFromString<LastViewedMarketSnapshot>(raw) }.getOrNull()
    }

    fun saveLastMarketSnapshot(snapshot: LastViewedMarketSnapshot) {
        val encoded = runCatching { json.encodeToString(snapshot) }.getOrNull() ?: return
        snapshotPrefs.edit().putString(KEY_LAST_MARKET_SNAPSHOT_JSON, encoded).apply()
    }

    fun getPortfolioPnlRangeName(): String? = themePrefs.getString(KEY_PORTFOLIO_PNL_RANGE, null)

    fun savePortfolioPnlRangeName(rangeName: String) {
        themePrefs.edit().putString(KEY_PORTFOLIO_PNL_RANGE, rangeName).apply()
    }

    fun getTabViewType(tabKey: String): String? = themePrefs.getString("${KEY_TAB_VIEW_TYPE_PREFIX}$tabKey", null)

    fun saveTabViewType(tabKey: String, modeName: String) {
        themePrefs.edit().putString("${KEY_TAB_VIEW_TYPE_PREFIX}$tabKey", modeName).apply()
    }

    fun getTableTsTimeframe(tabKey: String): String? =
        themePrefs.getString("${KEY_TABLE_TS_TIMEFRAME_PREFIX}$tabKey", null)

    fun saveTableTsTimeframe(tabKey: String, timeframeName: String) {
        themePrefs.edit().putString("${KEY_TABLE_TS_TIMEFRAME_PREFIX}$tabKey", timeframeName).apply()
    }

    fun getTableVgTimeframe(tabKey: String): String? =
        themePrefs.getString("${KEY_TABLE_VG_TIMEFRAME_PREFIX}$tabKey", null)

    fun saveTableVgTimeframe(tabKey: String, timeframeName: String) {
        themePrefs.edit().putString("${KEY_TABLE_VG_TIMEFRAME_PREFIX}$tabKey", timeframeName).apply()
    }

    fun getTableVgMetric(tabKey: String): String? =
        themePrefs.getString("${KEY_TABLE_VG_METRIC_PREFIX}$tabKey", null)

    fun saveTableVgMetric(tabKey: String, metricName: String) {
        themePrefs.edit().putString("${KEY_TABLE_VG_METRIC_PREFIX}$tabKey", metricName).apply()
    }

    fun getGlobalVgTimeframe(): String? =
        themePrefs.getString(KEY_GLOBAL_VG_TIMEFRAME, null)

    fun saveGlobalVgTimeframe(timeframeName: String) {
        themePrefs.edit().putString(KEY_GLOBAL_VG_TIMEFRAME, timeframeName).apply()
    }

    fun getAttrFilterMatchAll(tabKey: String, defaultValue: Boolean = false): Boolean =
        themePrefs.getBoolean("${KEY_ATTR_FILTER_MATCH_ALL_PREFIX}$tabKey", defaultValue)

    fun saveAttrFilterMatchAll(tabKey: String, matchAll: Boolean) {
        themePrefs.edit().putBoolean("${KEY_ATTR_FILTER_MATCH_ALL_PREFIX}$tabKey", matchAll).apply()
    }

    fun getAttrFilterMinMatch(tabKey: String, defaultValue: Int = 1): Int =
        themePrefs.getInt("${KEY_ATTR_FILTER_MIN_MATCH_PREFIX}$tabKey", defaultValue).coerceAtLeast(1)

    fun saveAttrFilterMinMatch(tabKey: String, minMatch: Int) {
        themePrefs.edit().putInt("${KEY_ATTR_FILTER_MIN_MATCH_PREFIX}$tabKey", minMatch.coerceAtLeast(1)).apply()
    }

    fun getTableReturnPeriod(tabKey: String): String? =
        themePrefs.getString("${KEY_TABLE_RETURN_PERIOD_PREFIX}$tabKey", null)

    fun saveTableReturnPeriod(tabKey: String, periodName: String) {
        themePrefs.edit().putString("${KEY_TABLE_RETURN_PERIOD_PREFIX}$tabKey", periodName).apply()
    }

    fun getTableSubMetric(columnKey: String, tabKey: String): String? =
        themePrefs.getString("${KEY_TABLE_SUB_METRIC_PREFIX}${columnKey}_$tabKey", null)

    fun saveTableSubMetric(columnKey: String, tabKey: String, metricName: String) {
        themePrefs.edit().putString("${KEY_TABLE_SUB_METRIC_PREFIX}${columnKey}_$tabKey", metricName).apply()
    }

    fun getTableColumnSchemaVersion(): Int =
        themePrefs.getInt(KEY_TABLE_COLUMN_SCHEMA_VER, 1)

    fun saveTableColumnSchemaVersion(version: Int) {
        themePrefs.edit().putInt(KEY_TABLE_COLUMN_SCHEMA_VER, version).apply()
    }

    fun clearAllTableColumnOrders() {
        val editor = themePrefs.edit()
        editor.remove(KEY_TABLE_COLUMN_ORDER)
        themePrefs.all.keys
            .filter { it.startsWith(KEY_TABLE_COLUMN_ORDER_PREFIX) }
            .forEach { editor.remove(it) }
        editor.apply()
    }

    fun getRiskFreeRatePct(defaultValue: Double = 6.5): Double {
        val raw = themePrefs.getFloat(KEY_RISK_FREE_RATE_PCT, defaultValue.toFloat()).toDouble()
        return if (raw.isFinite() && raw in 0.0..25.0) raw else defaultValue
    }

    fun saveRiskFreeRatePct(ratePct: Double) {
        val clamped = ratePct.coerceIn(0.0, 25.0)
        themePrefs.edit().putFloat(KEY_RISK_FREE_RATE_PCT, clamped.toFloat()).apply()
    }

    fun getTableHiddenColumns(): Set<String> {
        val raw = themePrefs.getString(KEY_TABLE_HIDDEN_COLUMNS, null) ?: return emptySet()
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }
            .getOrElse { emptySet() }
    }

    fun saveTableHiddenColumns(hiddenColumns: Set<String>) {
        val encoded = runCatching { json.encodeToString(hiddenColumns.sorted()) }.getOrNull() ?: return
        themePrefs.edit().putString(KEY_TABLE_HIDDEN_COLUMNS, encoded).apply()
    }

    fun getTableColumnOrder(): List<String> {
        val raw = themePrefs.getString(KEY_TABLE_COLUMN_ORDER, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }
            .getOrElse { emptyList() }
    }

    fun saveTableColumnOrder(order: List<String>) {
        val encoded = runCatching { json.encodeToString(order) }.getOrNull() ?: return
        themePrefs.edit().putString(KEY_TABLE_COLUMN_ORDER, encoded).apply()
    }

    fun getTableHiddenColumnsFor(tableKey: String): Set<String>? {
        val key = "${KEY_TABLE_HIDDEN_COLUMNS_PREFIX}$tableKey"
        if (!themePrefs.contains(key)) return null
        val raw = themePrefs.getString(key, null) ?: return null
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrNull()
    }

    fun saveTableHiddenColumnsFor(tableKey: String, hiddenColumns: Set<String>) {
        val encoded = runCatching { json.encodeToString(hiddenColumns.sorted()) }.getOrNull() ?: return
        themePrefs.edit().putString("${KEY_TABLE_HIDDEN_COLUMNS_PREFIX}$tableKey", encoded).apply()
    }

    fun getTableColumnOrderFor(tableKey: String): List<String>? {
        val key = "${KEY_TABLE_COLUMN_ORDER_PREFIX}$tableKey"
        if (!themePrefs.contains(key)) return null
        val raw = themePrefs.getString(key, null) ?: return null
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
    }

    fun saveTableColumnOrderFor(tableKey: String, order: List<String>) {
        val encoded = runCatching { json.encodeToString(order) }.getOrNull() ?: return
        themePrefs.edit().putString("${KEY_TABLE_COLUMN_ORDER_PREFIX}$tableKey", encoded).apply()
    }

    fun clearTableColumnOverridesFor(tableKey: String) {
        themePrefs.edit()
            .remove("${KEY_TABLE_HIDDEN_COLUMNS_PREFIX}$tableKey")
            .remove("${KEY_TABLE_COLUMN_ORDER_PREFIX}$tableKey")
            .apply()
    }

    fun getLiveBackgroundSyncEnabled(defaultValue: Boolean = false): Boolean =
        themePrefs.getBoolean(KEY_LIVE_BACKGROUND_SYNC_ENABLED, defaultValue)

    fun saveLiveBackgroundSyncEnabled(enabled: Boolean) {
        themePrefs.edit().putBoolean(KEY_LIVE_BACKGROUND_SYNC_ENABLED, enabled).apply()
    }

    fun getDataSaverEnabled(defaultValue: Boolean = false): Boolean =
        themePrefs.getBoolean(KEY_DATA_SAVER_ENABLED, defaultValue)

    fun saveDataSaverEnabled(enabled: Boolean) {
        themePrefs.edit().putBoolean(KEY_DATA_SAVER_ENABLED, enabled).apply()
    }

    fun getAnalystRatingsJson(): String? =
        snapshotPrefs.getString(KEY_ANALYST_RATINGS_JSON, null)

    fun saveAnalystRatingsJson(rawJson: String) {
        snapshotPrefs.edit().putString(KEY_ANALYST_RATINGS_JSON, rawJson).apply()
    }

    /**
     * Exports all table column orders, visibility sets, sub-metric selections, view modes,
     * and UI settings stored in `themePrefs` as typed key/value strings (`s:`, `b:`, `i:`, `f:`, `l:`).
     */
    fun exportTableAndUiPreferencesSnapshot(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((key, value) in themePrefs.all) {
            if (value == null) continue
            val encoded = when (value) {
                is Boolean -> "b:$value"
                is Int -> "i:$value"
                is Long -> "l:$value"
                is Float -> "f:$value"
                is String -> "s:$value"
                else -> continue
            }
            out[key] = encoded
        }
        return out
    }

    /**
     * Restores table column orders, visibility sets, sub-metric selections, view modes,
     * and UI settings into `themePrefs`.
     * When [replaceAll] is true, existing table/UI keys are cleared before applying [snapshot].
     * When [replaceAll] is false (merge), only keys present in [snapshot] are updated.
     */
    fun importTableAndUiPreferencesSnapshot(snapshot: Map<String, String>, replaceAll: Boolean) {
        if (snapshot.isEmpty() && !replaceAll) return
        val editor = themePrefs.edit()
        if (replaceAll) {
            editor.clear()
        }
        for ((key, encoded) in snapshot) {
            if (key.isBlank()) continue
            when {
                encoded.startsWith("b:") -> {
                    encoded.removePrefix("b:").toBooleanStrictOrNull()?.let { editor.putBoolean(key, it) }
                }
                encoded.startsWith("i:") -> {
                    encoded.removePrefix("i:").toIntOrNull()?.let { editor.putInt(key, it) }
                }
                encoded.startsWith("l:") -> {
                    encoded.removePrefix("l:").toLongOrNull()?.let { editor.putLong(key, it) }
                }
                encoded.startsWith("f:") -> {
                    encoded.removePrefix("f:").toFloatOrNull()?.let { editor.putFloat(key, it) }
                }
                encoded.startsWith("s:") -> {
                    editor.putString(key, encoded.removePrefix("s:"))
                }
                else -> {
                    // Graceful plain-string fallback for legacy keys
                    editor.putString(key, encoded)
                }
            }
        }
        editor.apply()
    }

    companion object {
        private const val THEME_PREFS_NAME = "grow_theme_pref_v1"
        private const val SNAPSHOT_PREFS_NAME = "grow_last_market_snapshot_v1"
        private const val PREFS_NAME = "grow_fast_local_state_v1"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_HAS_WATCHLIST = "has_watchlist"
        private const val KEY_WATCHLIST_JSON = "watchlist_symbols_json"
        private const val KEY_HAS_NEW_STOCKS_WATCHLIST = "has_new_stocks_watchlist"
        private const val KEY_NEW_STOCKS_WATCHLIST_JSON = "new_stocks_watchlist_json"
        private const val KEY_HAS_ALERT_HISTORY = "has_alert_history"
        private const val KEY_ALERT_HISTORY_JSON = "alert_history_json"
        private const val KEY_HAS_PORTFOLIO_HOLDINGS = "has_portfolio_holdings"
        private const val KEY_PORTFOLIO_HOLDINGS_JSON = "portfolio_holdings_json"
        private const val KEY_SAVED_SCREENERS_JSON = "saved_screeners_json"
        private const val KEY_BUILT_IN_CONFIGS_JSON = "built_in_configs_json"
        private const val KEY_SCREENER_TOMBSTONES_JSON = "screener_tombstones_json"
        private const val KEY_LAST_MARKET_SNAPSHOT_JSON = "last_market_snapshot_json"
        private const val KEY_PORTFOLIO_PNL_RANGE = "portfolio_pnl_growth_range"
        private const val KEY_TAB_VIEW_TYPE_PREFIX = "tab_view_type_"
        private const val KEY_TABLE_TS_TIMEFRAME_PREFIX = "table_ts_timeframe_"
        private const val KEY_TABLE_VG_TIMEFRAME_PREFIX = "table_vg_timeframe_"
        private const val KEY_TABLE_VG_METRIC_PREFIX = "table_vg_metric_"
        private const val KEY_GLOBAL_VG_TIMEFRAME = "global_vg_timeframe"
        private const val KEY_ATTR_FILTER_MATCH_ALL_PREFIX = "tv_attr_filter_match_all_"
        private const val KEY_ATTR_FILTER_MIN_MATCH_PREFIX = "tv_attr_filter_min_match_"
        private const val KEY_TABLE_RETURN_PERIOD_PREFIX = "table_return_period_"
        private const val KEY_TABLE_SUB_METRIC_PREFIX = "table_sub_metric_"
        private const val KEY_TABLE_COLUMN_SCHEMA_VER = "table_col_schema_ver"
        private const val KEY_RISK_FREE_RATE_PCT = "portfolio_risk_free_rate_pct"
        private const val KEY_TABLE_HIDDEN_COLUMNS = "table_hidden_columns_json"
        private const val KEY_TABLE_COLUMN_ORDER = "table_column_order_json"
        private const val KEY_TABLE_HIDDEN_COLUMNS_PREFIX = "table_hidden_columns_"
        private const val KEY_TABLE_COLUMN_ORDER_PREFIX = "table_column_order_"
        private const val KEY_LIVE_BACKGROUND_SYNC_ENABLED = "live_background_sync_enabled"
        private const val KEY_DATA_SAVER_ENABLED = "data_saver_enabled"
        private const val KEY_ANALYST_RATINGS_JSON = "analyst_ratings_cache_json"

        /**
         * Cleans up any legacy GitHub Gist SharedPreferences file left over from earlier versions.
         */
        fun clearLegacyGitHubGistPrefs(context: Context) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences("grow_github_gist_sync_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
            }
        }
    }
}
