package com.example.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.local.UserPreferencesRepository
import com.example.domain.indicator.pinAndNormalizeMasterScreener
import com.example.domain.model.ChartIndicatorSettings
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.SavedScreener
import com.example.domain.model.StockPriceAlert
import com.example.notifications.NewDetectedStockEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BackupRestoreMode {
    REPLACE_ALL,
    MERGE
}

@Serializable
data class AppBackupSettings(
    val isDarkTheme: Boolean = true,
    val themeModeKey: String = "AMOLED",
    val dataSaverEnabled: Boolean = false,
    val liveBackgroundSyncEnabled: Boolean = false,
    val chartIndicatorSettings: ChartIndicatorSettings = ChartIndicatorSettings(),
    val growAutoRefreshEnabled: Boolean = true,
    val growAutoRefreshIntervalSec: Int = 3,
    val growAutoRefreshAfterHours: Boolean = false,
    val activeScreenerNewStockAlertsEnabled: Boolean = false
)

@Serializable
data class AppBackupPayload(
    val formatId: String = FORMAT_ID,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val appVersionCode: Int = BuildConfig.VERSION_CODE,
    val appVersionName: String = BuildConfig.VERSION_NAME,
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: List<SavedScreener> = emptyList(),
    val deletedBuiltInTabs: List<String> = emptyList(),
    val portfolioHoldings: List<PortfolioHolding> = emptyList(),
    val watchlistSymbols: List<String> = emptyList(),
    val newDetectedWatchlist: List<NewDetectedStockEntry> = emptyList(),
    val priceAlerts: List<StockPriceAlert> = emptyList(),
    val screenerAlertIds: List<String> = emptyList(),
    val tableAndUiPrefsSnapshot: Map<String, String> = emptyMap(),
    val settings: AppBackupSettings = AppBackupSettings()
) {
    fun summaryText(): String = buildString {
        append("${savedScreeners.size} Screeners")
        append(" • ${portfolioHoldings.size} Portfolio")
        append(" • ${watchlistSymbols.size} Watchlist")
        if (newDetectedWatchlist.isNotEmpty()) {
            append(" • ${newDetectedWatchlist.size} New Stocks")
        }
        if (priceAlerts.isNotEmpty()) {
            append(" • ${priceAlerts.size} Alerts")
        }
        if (tableAndUiPrefsSnapshot.isNotEmpty()) {
            append(" • Table & UI settings")
        }
    }

    companion object {
        const val FORMAT_ID = "stockpulse_grow_backup"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Full App Manual Backup & Restore manager (`.json` Export / Share Sheet / SAF Save & Import).
 *
 * Uses zero broad storage permissions — sharing uses `FileProvider` over `cacheDir/backups/`,
 * and file save/open uses Android's Storage Access Framework (`CreateDocument`/`OpenDocument`).
 */
object AppBackupManager {

    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val strictJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun suggestedFileName(nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(nowMillis))
        return "stockpulse_backup_$stamp.json"
    }

    fun encodeToJson(payload: AppBackupPayload): String =
        prettyJson.encodeToString(payload)

    /**
     * Validates and parses an imported `.json` backup string safely without mutating any state.
     */
    fun parseAndValidate(rawJson: String): Result<AppBackupPayload> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "Backup file is empty." }
        require(trimmed.startsWith("{")) { "Backup file is not a valid JSON object." }
        val payload = strictJson.decodeFromString<AppBackupPayload>(trimmed)
        require(payload.formatId == AppBackupPayload.FORMAT_ID) {
            "Unrecognized backup format. Please select a valid StockPulse backup .json file."
        }
        require(payload.schemaVersion in 1..AppBackupPayload.CURRENT_SCHEMA_VERSION) {
            "Unsupported backup schema version (${payload.schemaVersion}). Please update the app."
        }
        payload
    }

    /**
     * Captures a full snapshot of all user data from DataStore + FastLocalStateStore.
     */
    suspend fun createSnapshot(prefs: UserPreferencesRepository): AppBackupPayload =
        withContext(Dispatchers.IO) {
            val saved = prefs.savedScreeners.first()
            val builtIns = prefs.builtInScreenerConfigs.first().values.toList()
            val deletedTabs = prefs.deletedBuiltInTabs.first().map { it.name }.sorted()
            val holdings = prefs.portfolioHoldings.first()
            val watchlist = prefs.watchlistSymbols.first().sorted()
            val newStocks = prefs.newStocksWatchlist.first()
            val priceAlerts = prefs.priceAlerts.first()
            val screenerAlertIds = prefs.screenerAlertIds.first().sorted()
            val themeMode = prefs.themeMode.first()
            val dataSaver = prefs.dataSaverEnabled.first()
            val liveBgSync = prefs.liveBackgroundSyncEnabled.first()
            val chartSettings = prefs.chartIndicatorSettings.first()
            val autoRefreshEnabled = prefs.growAutoRefreshEnabled.first()
            val autoRefreshSec = prefs.growAutoRefreshIntervalSec.first()
            val autoRefreshAfterHours = prefs.growAutoRefreshAfterHours.first()
            val activeNewStockAlerts = prefs.activeScreenerNewStockAlertsEnabled.first()
            val uiSnapshot = prefs.exportTableAndUiPreferencesSnapshot()

            AppBackupPayload(
                exportedAtMillis = System.currentTimeMillis(),
                appVersionCode = BuildConfig.VERSION_CODE,
                appVersionName = BuildConfig.VERSION_NAME,
                savedScreeners = saved,
                builtInConfigs = builtIns,
                deletedBuiltInTabs = deletedTabs,
                portfolioHoldings = holdings,
                watchlistSymbols = watchlist,
                newDetectedWatchlist = newStocks,
                priceAlerts = priceAlerts,
                screenerAlertIds = screenerAlertIds,
                tableAndUiPrefsSnapshot = uiSnapshot,
                settings = AppBackupSettings(
                    isDarkTheme = themeMode.isDark,
                    themeModeKey = themeMode.storageKey,
                    dataSaverEnabled = dataSaver,
                    liveBackgroundSyncEnabled = liveBgSync,
                    chartIndicatorSettings = chartSettings,
                    growAutoRefreshEnabled = autoRefreshEnabled,
                    growAutoRefreshIntervalSec = autoRefreshSec,
                    growAutoRefreshAfterHours = autoRefreshAfterHours,
                    activeScreenerNewStockAlertsEnabled = activeNewStockAlerts
                )
            )
        }

    suspend fun exportJson(prefs: UserPreferencesRepository): String =
        withContext(Dispatchers.Default) {
            encodeToJson(createSnapshot(prefs))
        }

    /**
     * Writes the backup `.json` to `cacheDir/backups/` and opens the Android Share Sheet.
     */
    suspend fun shareBackupFile(context: Context, jsonContent: String): Result<String> =
        runCatching {
            val fileName = suggestedFileName()
            val backupFile = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "backups").apply {
                    if (!exists()) mkdirs()
                    // Keep cache clean by removing old temporary exports
                    listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
                }
                val target = File(dir, fileName)
                target.writeText(jsonContent, Charsets.UTF_8)
                target
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                backupFile
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "StockPulse Backup ($fileName)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share Backup JSON").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            fileName
        }

    suspend fun writeBackupToUri(context: Context, uri: Uri, jsonContent: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: error("Could not open selected destination for writing.")
                out.use { stream ->
                    stream.write(jsonContent.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
            }
        }

    suspend fun readJsonFromUri(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Could not open selected backup file.")
                input.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                }
            }
        }

    /**
     * Pure merge helper so restoration logic can be unit-tested cleanly on JVM.
     */
    fun mergePayloads(
        existing: AppBackupPayload,
        incoming: AppBackupPayload
    ): AppBackupPayload {
        val mergedScreenersById = LinkedHashMap<String, SavedScreener>()
        existing.savedScreeners.forEach { mergedScreenersById[it.id] = it }
        incoming.savedScreeners.forEach { inc ->
            val cur = mergedScreenersById[inc.id]
            mergedScreenersById[inc.id] = if (cur == null || inc.updatedAtMillis >= cur.updatedAtMillis) inc else cur
        }
        val mergedScreeners = pinAndNormalizeMasterScreener(mergedScreenersById.values.toList())

        val mergedBuiltIns = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
        existing.builtInConfigs.forEach { mergedBuiltIns[it.screenerTab] = it }
        incoming.builtInConfigs.forEach { mergedBuiltIns[it.screenerTab] = it }

        val mergedPortfolioBySym = LinkedHashMap<String, PortfolioHolding>()
        existing.portfolioHoldings.forEach { mergedPortfolioBySym[it.symbol.uppercase(Locale.US)] = it }
        incoming.portfolioHoldings.forEach { mergedPortfolioBySym[it.symbol.uppercase(Locale.US)] = it }

        val mergedWatchlist = (existing.watchlistSymbols + incoming.watchlistSymbols)
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()

        val mergedNewStocksByKey = LinkedHashMap<String, NewDetectedStockEntry>()
        existing.newDetectedWatchlist.forEach {
            mergedNewStocksByKey["${it.screenerId}|${it.symbol.uppercase(Locale.US)}"] = it
        }
        incoming.newDetectedWatchlist.forEach {
            mergedNewStocksByKey["${it.screenerId}|${it.symbol.uppercase(Locale.US)}"] = it
        }
        val mergedNewStocks = mergedNewStocksByKey.values.sortedByDescending { it.detectedAtMillis }

        val mergedAlertsById = LinkedHashMap<String, StockPriceAlert>()
        existing.priceAlerts.forEach { mergedAlertsById[it.id] = it }
        incoming.priceAlerts.forEach { mergedAlertsById[it.id] = it }

        val mergedDeletedTabs = (existing.deletedBuiltInTabs + incoming.deletedBuiltInTabs).distinct().sorted()
        val mergedScreenerAlerts = (existing.screenerAlertIds + incoming.screenerAlertIds).distinct().sorted()
        val mergedUiPrefs = LinkedHashMap<String, String>(existing.tableAndUiPrefsSnapshot).apply {
            putAll(incoming.tableAndUiPrefsSnapshot)
        }

        return incoming.copy(
            savedScreeners = mergedScreeners,
            builtInConfigs = mergedBuiltIns.values.toList(),
            deletedBuiltInTabs = mergedDeletedTabs,
            portfolioHoldings = mergedPortfolioBySym.values.toList(),
            watchlistSymbols = mergedWatchlist,
            newDetectedWatchlist = mergedNewStocks,
            priceAlerts = mergedAlertsById.values.toList(),
            screenerAlertIds = mergedScreenerAlerts,
            tableAndUiPrefsSnapshot = mergedUiPrefs,
            settings = incoming.settings
        )
    }

    /**
     * Persists the validated [incoming] backup into DataStore + FastLocalStateStore.
     */
    suspend fun restore(
        incoming: AppBackupPayload,
        mode: BackupRestoreMode,
        prefs: UserPreferencesRepository
    ): Result<AppBackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val target = when (mode) {
                BackupRestoreMode.REPLACE_ALL -> incoming
                BackupRestoreMode.MERGE -> mergePayloads(createSnapshot(prefs), incoming)
            }
            val builtInMap = target.builtInConfigs.associateBy { it.screenerTab }
            val deletedTabs = target.deletedBuiltInTabs.mapNotNull { name ->
                runCatching { GrowwScreenerTab.valueOf(name) }.getOrNull()
            }.toSet()

            prefs.applyFullBackupRestore(
                portfolioHoldings = target.portfolioHoldings,
                watchlistSymbols = target.watchlistSymbols.toSet(),
                savedScreeners = target.savedScreeners,
                builtInConfigs = builtInMap,
                deletedBuiltInTabs = deletedTabs,
                isDarkTheme = target.settings.isDarkTheme,
                chartIndicatorSettings = target.settings.chartIndicatorSettings,
                growAutoRefreshEnabled = target.settings.growAutoRefreshEnabled,
                growAutoRefreshIntervalSec = target.settings.growAutoRefreshIntervalSec,
                growAutoRefreshAfterHours = target.settings.growAutoRefreshAfterHours,
                screenerAlertIds = target.screenerAlertIds.toSet(),
                activeScreenerNewStockAlertsEnabled = target.settings.activeScreenerNewStockAlertsEnabled,
                priceAlerts = target.priceAlerts,
                newStocksWatchlist = target.newDetectedWatchlist,
                themeModeKey = target.settings.themeModeKey,
                dataSaverEnabled = target.settings.dataSaverEnabled,
                liveBackgroundSyncEnabled = target.settings.liveBackgroundSyncEnabled,
                tableAndUiPrefsSnapshot = target.tableAndUiPrefsSnapshot,
                replaceTableAndUiPrefs = (mode == BackupRestoreMode.REPLACE_ALL)
            )
            target
        }
    }
}
