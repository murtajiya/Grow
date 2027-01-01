package com.example

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.PowerManager
import android.webkit.ValueCallback
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.example.chartink.AtlasLiveAlertStore
import com.example.chartink.ChartinkAtlasWebViewHost
import com.example.data.local.AiStockCacheStore
import com.example.data.local.FastLocalStateStore
import com.example.data.local.MarketDataCacheStore
import com.example.data.local.MarketDatabase
import com.example.data.local.SwotCacheStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.PortfolioPdfRepository
import com.example.data.repository.QuoteHub
import com.example.data.repository.SearchHistoryRepository
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.service.LiveMarketForegroundService
import com.example.util.MarketHoursUtil
import com.example.widget.PortfolioHoldingsWidgetProvider
import com.example.widget.PortfolioWidgetWorkScheduler
import com.example.widget.WidgetAlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-scoped Application container holding singleton repositories, [ViewModelStore],
 * and the retained [ChartinkAtlasWebViewHost] so returning from background or configuration
 * changes restores the exact last live market, screener, portfolio, and Chartink state
 * instantaneously with zero reload.
 */
class GrowApplication : Application(), ViewModelStoreOwner {

    override val viewModelStore: ViewModelStore = ViewModelStore()

    private val appInitScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
            android.util.Log.w("GrowApplication", "Background init error: ${t.message}")
        }
    )
    private val chartinkHostLock = Any()

    @Volatile
    private var retainedChartinkHost: ChartinkAtlasWebViewHost? = null

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    setScreenInteractive(false)
                    retainedChartinkHost?.onScreenInteractiveChanged(false)
                    WidgetAlarmScheduler.cancelTicks(applicationContext)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val interactive = queryPowerManagerInteractive()
                    setScreenInteractive(interactive)
                    retainedChartinkHost?.onScreenInteractiveChanged(interactive)
                    if (interactive &&
                        PortfolioHoldingsWidgetProvider.hasPinnedWidgets(applicationContext) &&
                        MarketHoursUtil.isIndianMarketOpen()
                    ) {
                        PortfolioWidgetWorkScheduler.enqueueImmediateRefresh(
                            context = applicationContext,
                            forceRefresh = true
                        )
                        WidgetAlarmScheduler.scheduleNextTick(applicationContext)
                    }
                }
            }
        }
    }

    val database: MarketDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MarketDatabase.getInstance(applicationContext)
    }

    val marketRepository: MarketRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MarketRepository.getSharedInstance(applicationContext)
    }

    val prefsRepository: UserPreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UserPreferencesRepository(applicationContext)
    }

    val cloudSyncRepository: CloudSyncRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        CloudSyncRepository(applicationContext)
    }

    val portfolioPdfRepository: PortfolioPdfRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        PortfolioPdfRepository(
            context = applicationContext,
            dao = database.portfolioPdfDao()
        )
    }

    val searchHistoryRepository: SearchHistoryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SearchHistoryRepository(dao = database.searchHistoryDao())
    }

    val enrichmentRepository: StockEnrichmentRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        StockEnrichmentRepository(appContext = applicationContext)
    }

    val swotRepository: SwotAnalysisRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SwotAnalysisRepository(
            enrichmentRepository = enrichmentRepository,
            cacheStore = SwotCacheStore(applicationContext)
        )
    }

    val marketDataCacheStore: MarketDataCacheStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MarketDataCacheStore(applicationContext)
    }

    val masterQualityRepository: com.example.data.repository.MasterQualityRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.example.data.repository.MasterQualityRepository(
            dao = database.qualityFundamentalStockDao(),
            prefsRepository = prefsRepository
        )
    }

    /**
     * Single app-wide quote & index hub ([MarketDataHub]) owning ONE foreground-gated 100% free
     * multi-source real-time pipeline for Screener, Portfolio, Watchlist, Sectors/Indices, Charts,
     * active Price Alerts, and the Homescreen Widget.
     */
    val quoteHub: QuoteHub by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        QuoteHub(
            appContext = applicationContext,
            marketRepository = marketRepository,
            prefsRepository = prefsRepository
        )
    }

    /** Alias pointing to the single Application-scoped [QuoteHub] instance. */
    val marketDataHub: com.example.data.repository.MarketDataHub
        get() = quoteHub

    /** Single shared Market Pulse news cache observed across tabs. */
    val newsHub: com.example.data.repository.NewsHub
        get() = com.example.data.repository.NewsHub

    override fun onCreate() {
        MarketHoursUtil.ensureIstDefaultTimeZone()
        super.onCreate()
        com.example.util.CrashLogStore.install(applicationContext)
        com.example.data.remote.NetworkModule.init(applicationContext)
        setScreenInteractive(queryPowerManagerInteractive())
        registerLifecycleAndScreenObservers()
        appInitScope.launch {
            runCatching { com.example.data.remote.DataFreshnessPolicy.attachDao(database.tierFreshnessDao()) }
            runCatching { com.example.data.remote.StockEventsRepository.attachDao(database.marketPulseEventDao()) }
            runCatching { com.example.data.repository.AnalystRatingHub.attachDao(database.analystRatingDao()) }
            runCatching { marketRepository.purgeCorruptedCachedTicksAndCandlesIfNeeded(prefsRepository) }
            runCatching { com.example.data.remote.DataFreshnessPolicy.hydrateFromRoom() }
            runCatching { com.example.data.repository.AnalystRatingHub.hydrateFromRoom() }
            runCatching { quoteHub.start() }
            runCatching { PriceAlertNotifier.ensureChannel(applicationContext) }
            runCatching { ScreenerAlertNotifier.ensureChannel(applicationContext) }
            runCatching { com.example.notifications.BackgroundAlertMonitorStore.ensureVolumeBreakoutChannel(applicationContext) }
            runCatching { com.example.notifications.TechnicalLevelAlertEngine.ensureChannel(applicationContext) }
            runCatching { com.example.notifications.PortfolioAlertEngine.ensureChannel(applicationContext) }
            runCatching {
                com.example.notifications.PortfolioAlertEngine.attachDaos(
                    portfolioAlertRuleDao = database.portfolioAlertRuleDao(),
                    marketPulseEventDao = database.marketPulseEventDao(),
                    notifiedNewsArticleDao = database.notifiedNewsArticleDao()
                )
            }
            runCatching { com.example.notifications.BackgroundAlertMonitorStore.hydrateIfNeeded(applicationContext) }
            runCatching { LiveMarketForegroundService.ensureChannel(applicationContext) }
            runCatching { AtlasLiveAlertStore.initIfNeeded(applicationContext) }
            runCatching { AiStockCacheStore.initIfNeeded(applicationContext) }
            runCatching { com.example.data.repository.VolumeGainerEngine.initIfNeeded(applicationContext) }
            runCatching { com.example.data.repository.UnifiedVolumeGainerEngine.attachRoomDao(database.unifiedVolumeGainerDao()) }
            runCatching { FastLocalStateStore.clearLegacyGitHubGistPrefs(applicationContext) }
            runCatching { com.example.service.DailyMaintenanceScheduler.scheduleDaily(applicationContext) }
            runCatching { clearLegacyBrokerCredentials() }
            kotlinx.coroutines.delay(2_000L)
            runCatching { masterQualityRepository.recalculateAllCachedScores(emptyList()) }
        }
    }

    private fun queryPowerManagerInteractive(): Boolean = runCatching {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isInteractive ?: true
    }.getOrDefault(true)

    private fun registerLifecycleAndScreenObservers() {
        runCatching {
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    setScreenInteractive(queryPowerManagerInteractive())
                    setAppInForeground(true)
                    quoteHub.onAppResumed()
                }

                override fun onStop(owner: LifecycleOwner) {
                    setAppInForeground(false)
                    retainedChartinkHost?.onScreenInteractiveChanged(false)
                }
            })
        }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(
                applicationContext,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    /**
     * One-time cleanup deleting any previously stored DhanHQ encrypted/legacy credentials and
     * cancelling the removed pre-market token renewal WorkManager job.
     */
    private fun clearLegacyBrokerCredentials() {
        runCatching {
            androidx.work.WorkManager.getInstance(applicationContext)
                .cancelUniqueWork("dhan_daily_premarket_token_renewal")
        }
        val legacyPrefNames = listOf(
            "dhan_hq_encrypted_prefs_v1",
            "grow_broker_feed_secure_prefs",
            "dhan_broker_secure_prefs"
        )
        for (name in legacyPrefNames) {
            runCatching {
                applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
                applicationContext.deleteSharedPreferences(name)
            }
        }
    }

    fun getOrCreateChartinkHost(
        activityContext: Context,
        onLaunchFileChooser: (Intent, ValueCallback<Array<Uri>>) -> Boolean,
        onOpenStockChart: (String) -> Unit
    ): ChartinkAtlasWebViewHost = synchronized(chartinkHostLock) {
        val existing = retainedChartinkHost
        if (existing != null && !existing.isDestroyed()) {
            existing.rebindActivityContext(
                activityContext = activityContext,
                onLaunchFileChooser = onLaunchFileChooser,
                onOpenStockChart = onOpenStockChart
            )
            return existing
        }
        ChartinkAtlasWebViewHost(
            initialContext = activityContext,
            onLaunchFileChooser = onLaunchFileChooser,
            onOpenStockChart = onOpenStockChart
        ).also {
            retainedChartinkHost = it
        }
    }

    fun destroyChartinkHost() = synchronized(chartinkHostLock) {
        val existing = retainedChartinkHost
        retainedChartinkHost = null
        existing?.destroy()
    }

    companion object {
        private val _isAppInForeground = MutableStateFlow(true)
        val isAppInForegroundFlow: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

        private val _isScreenInteractive = MutableStateFlow(true)
        val isScreenInteractiveFlow: StateFlow<Boolean> = _isScreenInteractive.asStateFlow()

        private val _isActivePollingAllowed = MutableStateFlow(true)
        val isActivePollingAllowedFlow: StateFlow<Boolean> = _isActivePollingAllowed.asStateFlow()

        fun isAppInForeground(): Boolean = _isAppInForeground.value

        fun isScreenInteractive(): Boolean = _isScreenInteractive.value

        fun isActivePollingAllowed(): Boolean = _isActivePollingAllowed.value

        private fun updateActivePollingAllowed() {
            val allowed = _isAppInForeground.value && _isScreenInteractive.value
            if (_isActivePollingAllowed.value != allowed) {
                _isActivePollingAllowed.value = allowed
            }
        }

        fun setAppInForeground(inForeground: Boolean) {
            if (_isAppInForeground.value != inForeground) {
                _isAppInForeground.value = inForeground
            }
            updateActivePollingAllowed()
        }

        fun setScreenInteractive(interactive: Boolean) {
            if (_isScreenInteractive.value != interactive) {
                _isScreenInteractive.value = interactive
            }
            updateActivePollingAllowed()
        }

        fun from(context: Context): GrowApplication? =
            context.applicationContext as? GrowApplication
    }
}
