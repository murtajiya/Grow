package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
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
import com.example.data.remote.broker.BrokerCredentialStore
import com.example.data.remote.broker.BrokerLiveWebSocketManager
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.PortfolioPdfRepository
import com.example.data.repository.SearchHistoryRepository
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.service.LiveMarketForegroundService
import com.example.util.MarketHoursUtil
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

    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val chartinkHostLock = Any()

    @Volatile
    private var retainedChartinkHost: ChartinkAtlasWebViewHost? = null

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

    val brokerCredentialStore: BrokerCredentialStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BrokerCredentialStore(applicationContext)
    }

    val brokerLiveWebSocketManager: BrokerLiveWebSocketManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BrokerLiveWebSocketManager(
            credentialStore = brokerCredentialStore,
            onTickBatch = { ticks ->
                marketRepository.ingestExternalLiveTicks(ticks)
            }
        )
    }

    override fun onCreate() {
        MarketHoursUtil.ensureIstDefaultTimeZone()
        super.onCreate()
        appInitScope.launch {
            runCatching { PriceAlertNotifier.ensureChannel(applicationContext) }
            runCatching { ScreenerAlertNotifier.ensureChannel(applicationContext) }
            runCatching { LiveMarketForegroundService.ensureChannel(applicationContext) }
            runCatching { AtlasLiveAlertStore.initIfNeeded(applicationContext) }
            runCatching { AiStockCacheStore.initIfNeeded(applicationContext) }
            runCatching { FastLocalStateStore.clearLegacyGitHubGistPrefs(applicationContext) }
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

    companion object {
        private val _isAppInForeground = MutableStateFlow(true)
        val isAppInForegroundFlow: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

        fun isAppInForeground(): Boolean = _isAppInForeground.value

        fun setAppInForeground(inForeground: Boolean) {
            if (_isAppInForeground.value != inForeground) {
                _isAppInForeground.value = inForeground
            }
        }

        fun from(context: Context): GrowApplication? =
            context.applicationContext as? GrowApplication
    }
}
