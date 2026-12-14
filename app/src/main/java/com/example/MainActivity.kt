package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import com.example.ui.theme.IntradayPulseTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val APP_CHECK_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .apply()
                Log.d(APP_CHECK_TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(APP_CHECK_TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(APP_CHECK_TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(APP_CHECK_TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(APP_CHECK_TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(APP_CHECK_TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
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
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching { PriceAlertNotifier.ensureChannel(applicationContext) }
            runCatching { ScreenerAlertNotifier.ensureChannel(applicationContext) }
            runCatching { com.example.service.LiveMarketForegroundService.ensureChannel(applicationContext) }
            runCatching { AtlasLiveAlertStore.initIfNeeded(applicationContext) }
            runCatching { com.example.data.local.AiStockCacheStore.initIfNeeded(applicationContext) }
            runCatching { FastLocalStateStore.clearLegacyGitHubGistPrefs(applicationContext) }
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
            val initialDarkTheme = remember(prefsRepository) { prefsRepository.getCachedDarkThemeSync() }
            val isDarkTheme by prefsRepository.isDarkTheme.collectAsStateWithLifecycle(initialValue = initialDarkTheme)
            val scope = rememberCoroutineScope()
            var pendingAlertSymbol by remember { pendingAlertSymbolState }

            IntradayPulseTheme(darkTheme = isDarkTheme) {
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
                    onToggleTheme = {
                        scope.launch {
                            prefsRepository.setDarkTheme(!isDarkTheme)
                        }
                    }
                )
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
