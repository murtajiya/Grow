package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.chartink.AtlasLiveAlertStore
import com.example.data.local.FastLocalStateStore
import com.example.data.local.MarketDatabase
import com.example.data.local.SwotCacheStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.NetworkModule
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.PortfolioPdfRepository
import com.example.data.repository.SearchHistoryRepository
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.ui.navigation.GrowAppRoot
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.IntradayPulseTheme
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val APP_CHECK_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val firebaseApp = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        }
        if (firebaseApp == null) {
            Log.w(APP_CHECK_TAG, "FirebaseApp not initialized (google-services.json missing); skipping App Check setup.")
            return
        }
        AppCheckProviderInstaller.install(context, intent)
    } catch (e: Throwable) {
        Log.e(APP_CHECK_TAG, "Failed to initialize Firebase App Check", e)
    }
}

class MainActivity : ComponentActivity() {
    private val pendingAlertSymbolState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        com.example.util.MarketHoursUtil.ensureIstDefaultTimeZone()
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        val app = GrowApplication.from(applicationContext)
        if (app == null) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { PriceAlertNotifier.ensureChannel(applicationContext) }
                runCatching { ScreenerAlertNotifier.ensureChannel(applicationContext) }
                runCatching { com.example.service.LiveMarketForegroundService.ensureChannel(applicationContext) }
                runCatching { AtlasLiveAlertStore.initIfNeeded(applicationContext) }
                runCatching { com.example.data.local.AiStockCacheStore.initIfNeeded(applicationContext) }
                runCatching { FastLocalStateStore.clearLegacyGitHubGistPrefs(applicationContext) }
            }
        }
        pendingAlertSymbolState.value = intent?.getStringExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL)
        enableEdgeToEdge()

        setContent {
            val database = remember { app?.database ?: MarketDatabase.getInstance(applicationContext) }
            val prefsRepository = remember { app?.prefsRepository ?: UserPreferencesRepository(applicationContext) }
            val cloudSyncRepository = remember { app?.cloudSyncRepository ?: CloudSyncRepository(applicationContext) }
            val marketRepository = remember {
                app?.marketRepository ?: MarketRepository.getSharedInstance(applicationContext)
            }
            val portfolioPdfRepository = remember {
                app?.portfolioPdfRepository ?: PortfolioPdfRepository(
                    context = applicationContext,
                    dao = database.portfolioPdfDao()
                )
            }
            val searchHistoryRepository = remember {
                app?.searchHistoryRepository ?: SearchHistoryRepository(dao = database.searchHistoryDao())
            }
            val enrichmentRepository = remember {
                app?.enrichmentRepository ?: StockEnrichmentRepository(appContext = applicationContext)
            }
            val swotRepository = remember {
                app?.swotRepository ?: SwotAnalysisRepository(
                    enrichmentRepository = enrichmentRepository,
                    cacheStore = SwotCacheStore(applicationContext)
                )
            }
            val initialThemeMode = remember(prefsRepository) { prefsRepository.getCachedThemeModeSync() }
            val themeMode by prefsRepository.themeMode.collectAsStateWithLifecycle(initialValue = initialThemeMode)
            val isDarkTheme = themeMode.isDark
            val scope = rememberCoroutineScope()
            var pendingAlertSymbol by remember { pendingAlertSymbolState }
            var lastCrashReport by remember {
                mutableStateOf(com.example.util.CrashLogStore.getLastCrash(applicationContext))
            }
            val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current

            IntradayPulseTheme(themeMode = themeMode) {
                GrowAppRoot(
                    marketRepository = marketRepository,
                    prefsRepository = prefsRepository,
                    cloudSyncRepository = cloudSyncRepository,
                    portfolioPdfRepository = portfolioPdfRepository,
                    searchHistoryRepository = searchHistoryRepository,
                    enrichmentRepository = enrichmentRepository,
                    swotRepository = swotRepository,
                    pendingAlertSymbol = pendingAlertSymbol,
                    onConsumeAlertSymbol = { pendingAlertSymbol = null },
                    isDarkTheme = isDarkTheme,
                    themeMode = themeMode,
                    onSelectThemeMode = { nextMode ->
                        scope.launch {
                            prefsRepository.setThemeMode(nextMode)
                        }
                    },
                    onToggleTheme = {
                        scope.launch {
                            val next = when (themeMode) {
                                AppThemeMode.LIGHT -> AppThemeMode.DARK
                                AppThemeMode.DARK, AppThemeMode.AMOLED -> AppThemeMode.LIGHT
                            }
                            prefsRepository.setThemeMode(next)
                        }
                    }
                )

                val crashText = lastCrashReport
                if (crashText != null) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {
                            com.example.util.CrashLogStore.clearLastCrash(applicationContext)
                            lastCrashReport = null
                        },
                        title = { androidx.compose.material3.Text("Previous Crash Report") },
                        text = {
                            androidx.compose.foundation.layout.Column(
                                modifier = androidx.compose.ui.Modifier
                                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                            ) {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    androidx.compose.material3.Text(
                                        text = crashText,
                                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(crashText))
                                }
                            ) {
                                androidx.compose.material3.Text("Copy")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    com.example.util.CrashLogStore.clearLastCrash(applicationContext)
                                    lastCrashReport = null
                                }
                            ) {
                                androidx.compose.material3.Text("Dismiss")
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        GrowApplication.setAppInForeground(true)
        com.example.service.LiveMarketServiceController.syncServiceState(
            context = applicationContext,
            fromBackgroundReceiver = false
        )
    }

    override fun onStop() {
        GrowApplication.setAppInForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!intent.getStringExtra(DEBUG_TOKEN_EXTRA).isNullOrEmpty()) {
            configureAppCheck(this, intent)
        }
        val sym = intent.getStringExtra(PriceAlertNotifier.EXTRA_ALERT_SYMBOL)
        if (!sym.isNullOrBlank()) {
            pendingAlertSymbolState.value = sym
        }
    }
}
