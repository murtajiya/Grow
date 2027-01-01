package com.example.ui.navigation

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.SpaceDashboard
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.GrowApplication
import com.example.R
import com.example.data.local.MarketDataCacheStore
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.MarketRepository
import com.example.data.repository.PortfolioPdfRepository
import com.example.data.repository.QuoteHub
import com.example.data.repository.SearchHistoryRepository
import com.example.data.repository.StockEnrichmentRepository
import com.example.data.repository.SwotAnalysisRepository
import com.example.domain.indicator.FinancialAnalysisCalculator
import com.example.domain.model.IntradayStock
import com.example.domain.model.StockPriceAlert
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.ScreenerAlertNotifier
import com.example.notifications.ScreenerAlertScheduler
import com.example.ui.components.AppSettingsDialog
import com.example.ui.components.OfficialChartinkAtlasView
import com.example.ui.screens.GoogleAuthScreen
import com.example.ui.screens.MarketSectorsScreen
import com.example.ui.screens.NewStocksWatchlistScreen
import com.example.ui.screens.PortfolioScreen
import com.example.ui.screens.ScreenerScreen
import com.example.ui.screens.StockDetailScreen
import com.example.ui.screens.WatchlistScreen
import com.example.ui.screens.attemptAutoSignIn
import com.example.ui.screens.signOutFromGoogle
import com.example.ui.viewmodel.PortfolioViewModel
import com.example.ui.viewmodel.ScreenerViewModel
import com.example.ui.viewmodel.StockDetailViewModel
import com.example.ui.viewmodel.SwotAnalysisViewModel
import com.example.widget.PortfolioWidgetDataStore
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data object ScreenerRoute

@Serializable
data object ChartinkAtlasRoute

@Serializable
data object PortfolioRoute

@Serializable
data object WatchlistRoute

@Serializable
data object MarketSectorsRoute

@Serializable
data object NewStocksWatchlistRoute

@Serializable
data class StockDetailRoute(val symbol: String)

private data class TopLevelDestination(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
)

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun GrowAppRoot(
    marketRepository: MarketRepository,
    prefsRepository: UserPreferencesRepository,
    cloudSyncRepository: CloudSyncRepository,
    isDarkTheme: Boolean,
    themeMode: com.example.ui.theme.AppThemeMode = if (isDarkTheme) com.example.ui.theme.AppThemeMode.DARK else com.example.ui.theme.AppThemeMode.LIGHT,
    onSelectThemeMode: (com.example.ui.theme.AppThemeMode) -> Unit = {},
    onToggleTheme: () -> Unit,
    portfolioPdfRepository: PortfolioPdfRepository? = null,
    searchHistoryRepository: SearchHistoryRepository? = null,
    enrichmentRepository: StockEnrichmentRepository? = null,
    swotRepository: SwotAnalysisRepository? = null,
    pendingAlertSymbol: String? = null,
    onConsumeAlertSymbol: () -> Unit = {}
) {
    val context = LocalContext.current
    val auth = remember(context) {
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            if (FirebaseApp.getApps(context).isNotEmpty()) Firebase.auth else null
        }.getOrNull()
    }
    if (auth == null) {
        IntradayPulseApp(
            marketRepository = marketRepository,
            prefsRepository = prefsRepository,
            cloudSyncRepository = null,
            portfolioPdfRepository = portfolioPdfRepository,
            searchHistoryRepository = searchHistoryRepository,
            enrichmentRepository = enrichmentRepository,
            swotRepository = swotRepository,
            pendingAlertSymbol = pendingAlertSymbol,
            onConsumeAlertSymbol = onConsumeAlertSymbol,
            currentUserId = null,
            userEmail = null,
            isDarkTheme = isDarkTheme,
            themeMode = themeMode,
            onSelectThemeMode = onSelectThemeMode,
            onToggleTheme = onToggleTheme,
            onSignOut = null
        )
        return
    }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isCheckingAutoSignIn by remember { mutableStateOf(auth.currentUser == null) }

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { isCheckingAutoSignIn = false },
                onUnauthenticated = { isCheckingAutoSignIn = false },
                scope = scope
            )
        } else {
            isCheckingAutoSignIn = false
        }
    }

    val user = currentUser
    when {
        user == null && isCheckingAutoSignIn -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
        user == null -> {
            GoogleAuthScreen(
                onAuthSuccess = { isCheckingAutoSignIn = false }
            )
        }
        else -> {
            key(user.uid) {
                IntradayPulseApp(
                    marketRepository = marketRepository,
                    prefsRepository = prefsRepository,
                    cloudSyncRepository = cloudSyncRepository,
                    portfolioPdfRepository = portfolioPdfRepository,
                    searchHistoryRepository = searchHistoryRepository,
                    enrichmentRepository = enrichmentRepository,
                    swotRepository = swotRepository,
                    pendingAlertSymbol = pendingAlertSymbol,
                    onConsumeAlertSymbol = onConsumeAlertSymbol,
                    currentUserId = user.uid,
                    userEmail = user.email,
                    isDarkTheme = isDarkTheme,
                    themeMode = themeMode,
                    onSelectThemeMode = onSelectThemeMode,
                    onToggleTheme = onToggleTheme,
                    onSignOut = {
                        signOutFromGoogle(
                            credentialManager = credentialManager,
                            scope = scope
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun IntradayPulseApp(
    marketRepository: MarketRepository,
    prefsRepository: UserPreferencesRepository,
    cloudSyncRepository: CloudSyncRepository? = null,
    currentUserId: String? = null,
    userEmail: String? = null,
    isDarkTheme: Boolean,
    themeMode: com.example.ui.theme.AppThemeMode = if (isDarkTheme) com.example.ui.theme.AppThemeMode.DARK else com.example.ui.theme.AppThemeMode.LIGHT,
    onSelectThemeMode: (com.example.ui.theme.AppThemeMode) -> Unit = {},
    onToggleTheme: () -> Unit,
    onSignOut: (() -> Unit)? = null,
    portfolioPdfRepository: PortfolioPdfRepository? = null,
    searchHistoryRepository: SearchHistoryRepository? = null,
    enrichmentRepository: StockEnrichmentRepository? = null,
    swotRepository: SwotAnalysisRepository? = null,
    pendingAlertSymbol: String? = null,
    onConsumeAlertSymbol: () -> Unit = {}
) {
    val context = LocalContext.current
    val sharedEnrichmentRepo = remember(enrichmentRepository, context) {
        enrichmentRepository ?: StockEnrichmentRepository(appContext = context.applicationContext)
    }
    val sharedSwotRepo = remember(swotRepository, sharedEnrichmentRepo) {
        swotRepository ?: SwotAnalysisRepository(enrichmentRepository = sharedEnrichmentRepo)
    }
    var showSettingsDialog by remember { mutableStateOf(false) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    LaunchedEffect(pendingAlertSymbol) {
        val targetSym = pendingAlertSymbol?.trim()
        if (!targetSym.isNullOrBlank()) {
            navController.navigate(StockDetailRoute(targetSym)) {
                launchSingleTop = true
            }
            onConsumeAlertSymbol()
        }
    }

    val appInstance = remember(context) { GrowApplication.from(context) }
    val appViewModelStoreOwner = appInstance ?: checkNotNull(LocalViewModelStoreOwner.current)
    val marketDataCacheStore = remember(context, appInstance) {
        appInstance?.marketDataCacheStore ?: MarketDataCacheStore(context.applicationContext)
    }
    val quoteHub = remember(appInstance) { appInstance?.quoteHub }
    val feedStatus by (quoteHub?.feedStatus
        ?: kotlinx.coroutines.flow.flowOf(com.example.data.repository.FeedStatusSnapshot()))
        .collectAsStateWithLifecycle(initialValue = com.example.data.repository.FeedStatusSnapshot())
    val liveBackgroundSyncEnabled by prefsRepository.liveBackgroundSyncEnabled
        .collectAsStateWithLifecycle(initialValue = prefsRepository.getCachedLiveBackgroundSyncEnabledSync())
    val dataSaverEnabled by prefsRepository.dataSaverEnabled
        .collectAsStateWithLifecycle(initialValue = prefsRepository.getCachedDataSaverEnabledSync())
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    var budgetSnackbarShown by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        com.example.data.remote.DataUsageTracker.budgetExceededEvents.collect { bytes ->
            if (!budgetSnackbarShown) {
                budgetSnackbarShown = true
                val mb = String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0))
                snackbarHostState.showSnackbar(
                    message = "Data Saver enabled automatically ($mb MB/hr used)"
                )
            }
        }
    }

    // Observe user price alerts under users/{uid}/alerts/{alertId} when signed in
    LaunchedEffect(currentUserId, cloudSyncRepository) {
        val syncRepo = cloudSyncRepository ?: return@LaunchedEffect
        val uid = currentUserId ?: return@LaunchedEffect
        syncRepo.observePriceAlerts(uid)
            .catch { /* surfaced via screener/portfolio sync status */ }
            .collect { cloudAlerts ->
                if (cloudAlerts.isNotEmpty()) {
                    val localAlerts = prefsRepository.priceAlerts.first()
                    val mergedById = LinkedHashMap<String, StockPriceAlert>()
                    localAlerts.forEach { mergedById[it.id] = it }
                    cloudAlerts.forEach { mergedById[it.id] = it }
                    val merged = mergedById.values.sortedByDescending { it.createdAtMillis }
                    if (merged != localAlerts) {
                        prefsRepository.upsertPriceAlerts(merged)
                    }
                }
            }
    }

    // Monitor live MarketDataHub quotes against active user price alerts with cooldown protection
    val alertCooldownMap = remember { java.util.concurrent.ConcurrentHashMap<String, Long>() }
    LaunchedEffect(currentUserId, prefsRepository, quoteHub, marketRepository) {
        val quotesSource = quoteHub?.quotes
            ?: marketRepository.observeStocks().map { list ->
                list.associateBy { it.metadata.symbol.uppercase() }
            }
        combine(
            quotesSource,
            prefsRepository.priceAlerts
        ) { quotesBySymbol, alerts ->
            val activeAlerts = alerts.filter { it.isEnabled && !it.isTriggered }
            if (activeAlerts.isEmpty() || quotesBySymbol.isEmpty()) {
                emptyList()
            } else {
                val relevantStocks = HashMap<String, IntradayStock>(activeAlerts.size * 2)
                for (alert in activeAlerts) {
                    val stock = quotesBySymbol[alert.symbol.uppercase()] ?: continue
                    relevantStocks[stock.metadata.symbol] = stock
                }
                FinancialAnalysisCalculator.evaluateTriggeredAlerts(
                    alerts = activeAlerts,
                    stocksBySymbol = relevantStocks
                )
            }
        }
            .flowOn(Dispatchers.Default)
            .catch { /* keep app running if alert stream errors */ }
            .collect { triggered ->
                if (triggered.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    val eligible = triggered.filter { (alert, _) ->
                        val lastSent = alertCooldownMap[alert.id] ?: 0L
                        (now - lastSent) >= 60_000L
                    }
                    if (eligible.isNotEmpty()) {
                        eligible.forEach { (alert, _) -> alertCooldownMap[alert.id] = now }
                        runCatching {
                            prefsRepository.markAlertsTriggered(
                                triggered = eligible,
                                triggeredAtMillis = now
                            )
                        }.onFailure { if (it is CancellationException) throw it }
                        eligible.forEach { (alert, livePrice) ->
                            runCatching {
                                PriceAlertNotifier.showAlertTriggeredNotification(
                                    context = context,
                                    alert = alert,
                                    livePrice = livePrice
                                )
                            }
                        }
                    }
                }
            }
    }

    val screenerViewModel: ScreenerViewModel = viewModel(
        viewModelStoreOwner = appViewModelStoreOwner,
        key = "screener_${currentUserId ?: "local"}",
        factory = ScreenerViewModel.Factory(
            marketRepository = marketRepository,
            prefsRepository = prefsRepository,
            cloudSyncRepository = cloudSyncRepository,
            currentUserId = currentUserId,
            marketDataCacheStore = marketDataCacheStore,
            searchHistoryRepository = searchHistoryRepository,
            enrichmentRepository = sharedEnrichmentRepo,
            quoteHub = quoteHub,
            masterQualityRepository = appInstance?.masterQualityRepository
        )
    )
    val screenerState by screenerViewModel.uiState.collectAsStateWithLifecycle()
    val liveScreenerFilters by screenerViewModel.liveFilters.collectAsStateWithLifecycle()
    val allPriceAlerts by prefsRepository.priceAlerts.collectAsStateWithLifecycle(initialValue = emptyList())
    val appScope = rememberCoroutineScope()

    LaunchedEffect(screenerViewModel, context) {
        screenerViewModel.alertToastEvents.collect { message ->
            runCatching {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(screenerViewModel, context) {
        screenerViewModel.newStockAlertEvents.collect { event ->
            runCatching {
                ScreenerAlertNotifier.showNewStockAlerts(
                    context = context.applicationContext,
                    screenerId = event.screenerId,
                    screenerName = event.screenerName,
                    newStocks = event.newStocks,
                    detectedAtMillis = event.detectedAtMillis
                )
            }
        }
    }

    val hasArmedScreenerAlerts = screenerState.activeScreenerAlertCount > 0
    LaunchedEffect(hasArmedScreenerAlerts, context) {
        withContext(Dispatchers.IO) {
            ScreenerAlertScheduler.syncSchedule(
                context = context.applicationContext,
                hasActiveAlerts = hasArmedScreenerAlerts,
                triggerExpeditedIfMarketOpen = hasArmedScreenerAlerts
            )
            com.example.service.LiveMarketServiceController.syncServiceState(
                context = context.applicationContext,
                fromBackgroundReceiver = false,
                hasArmedScreenersOverride = hasArmedScreenerAlerts
            )
        }
    }

    val portfolioViewModel: PortfolioViewModel = viewModel(
        viewModelStoreOwner = appViewModelStoreOwner,
        key = "portfolio_${currentUserId ?: "local"}",
        factory = PortfolioViewModel.Factory(
            marketRepository = marketRepository,
            prefsRepository = prefsRepository,
            cloudSyncRepository = cloudSyncRepository,
            currentUserId = currentUserId,
            pdfRepository = portfolioPdfRepository,
            swotRepository = sharedSwotRepo,
            enrichmentRepository = sharedEnrichmentRepo,
            quoteHub = quoteHub
        )
    )
    val swotViewModel: SwotAnalysisViewModel = viewModel(
        viewModelStoreOwner = appViewModelStoreOwner,
        key = "swot_${currentUserId ?: "local"}",
        factory = SwotAnalysisViewModel.Factory(swotRepository = sharedSwotRepo)
    )
    val swotVmState by swotViewModel.uiState.collectAsStateWithLifecycle()

    val portfolioState by portfolioViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(portfolioState.holdings, portfolioState.totalCurrentValue, context) {
        if (!portfolioState.isMarketLoading || portfolioState.holdings.isNotEmpty()) {
            kotlinx.coroutines.delay(250L)
            withContext(Dispatchers.IO) {
                runCatching {
                    PortfolioWidgetDataStore.saveFromPortfolioState(
                        context = context.applicationContext,
                        state = portfolioState
                    )
                }
            }
        }
    }

    val topDestinations = listOf(
        TopLevelDestination(
            route = ScreenerRoute,
            labelRes = R.string.nav_screener,
            selectedIcon = Icons.Filled.CandlestickChart,
            unselectedIcon = Icons.Outlined.CandlestickChart,
            tag = "nav_screener"
        ),
        TopLevelDestination(
            route = ChartinkAtlasRoute,
            labelRes = R.string.nav_chartink_atlas,
            selectedIcon = Icons.Filled.GridView,
            unselectedIcon = Icons.Outlined.GridView,
            tag = "nav_chartink_atlas"
        ),
        TopLevelDestination(
            route = PortfolioRoute,
            labelRes = R.string.nav_portfolio,
            selectedIcon = Icons.Filled.AccountBalanceWallet,
            unselectedIcon = Icons.Outlined.AccountBalanceWallet,
            tag = "nav_portfolio"
        ),
        TopLevelDestination(
            route = WatchlistRoute,
            labelRes = R.string.nav_watchlist,
            selectedIcon = Icons.Filled.Bookmark,
            unselectedIcon = Icons.Outlined.BookmarkBorder,
            tag = "nav_watchlist"
        ),
        TopLevelDestination(
            route = MarketSectorsRoute,
            labelRes = R.string.nav_market_sectors,
            selectedIcon = Icons.Filled.SpaceDashboard,
            unselectedIcon = Icons.Outlined.SpaceDashboard,
            tag = "nav_market_sectors"
        ),
        TopLevelDestination(
            route = NewStocksWatchlistRoute,
            labelRes = R.string.nav_new_stocks,
            selectedIcon = Icons.Filled.AutoAwesome,
            unselectedIcon = Icons.Outlined.AutoAwesome,
            tag = "nav_new_stocks_watchlist"
        )
    )

    val isSecondaryRoute = currentDestination?.hasRoute<StockDetailRoute>() == true
    val isScreenerTabActive = currentDestination?.hasRoute<ScreenerRoute>() == true
    val isChartinkAtlasActive = currentDestination?.hasRoute<ChartinkAtlasRoute>() == true
    val isPortfolioTabActive = currentDestination?.hasRoute<PortfolioRoute>() == true
    val isWatchlistTabActive = currentDestination?.hasRoute<WatchlistRoute>() == true
    val isMarketSectorsTabActive = currentDestination?.hasRoute<MarketSectorsRoute>() == true
    val isNewStocksTabActive = currentDestination?.hasRoute<NewStocksWatchlistRoute>() == true
    LaunchedEffect(isScreenerTabActive) {
        marketRepository.setScreenerTabVisible(isScreenerTabActive)
    }
    LaunchedEffect(
        quoteHub,
        isScreenerTabActive,
        isChartinkAtlasActive,
        isPortfolioTabActive,
        isWatchlistTabActive,
        isMarketSectorsTabActive,
        isNewStocksTabActive
    ) {
        val hub = quoteHub ?: return@LaunchedEffect
        when {
            isPortfolioTabActive -> {
                hub.setActiveTab(QuoteHub.ActiveTab.PORTFOLIO)
                portfolioViewModel.onTabBecameActive()
            }
            isWatchlistTabActive -> hub.setActiveTab(QuoteHub.ActiveTab.WATCHLIST, screenerState.watchlistSymbols)
            isChartinkAtlasActive -> hub.setActiveTab(QuoteHub.ActiveTab.CHARTINK_ATLAS)
            isMarketSectorsTabActive -> hub.setActiveTab(QuoteHub.ActiveTab.MARKET_SECTORS)
            isNewStocksTabActive -> hub.setActiveTab(
                QuoteHub.ActiveTab.NEW_STOCKS,
                screenerState.newStocksWatchlist.map { it.symbol }
            )
            else -> hub.setActiveTab(QuoteHub.ActiveTab.SCREENER)
        }
    }

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { androidx.compose.material3.SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && !isSecondaryRoute) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("compact_bottom_nav")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .height(34.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                topDestinations.forEach { dest ->
                                    val isSelected = when (dest.route) {
                                        is ScreenerRoute -> currentDestination?.hasRoute<ScreenerRoute>() == true
                                        is ChartinkAtlasRoute -> currentDestination?.hasRoute<ChartinkAtlasRoute>() == true
                                        is PortfolioRoute -> currentDestination?.hasRoute<PortfolioRoute>() == true
                                        is WatchlistRoute -> currentDestination?.hasRoute<WatchlistRoute>() == true
                                        is MarketSectorsRoute -> currentDestination?.hasRoute<MarketSectorsRoute>() == true
                                        is NewStocksWatchlistRoute -> currentDestination?.hasRoute<NewStocksWatchlistRoute>() == true
                                        else -> false
                                    }
                                    val label = stringResource(dest.labelRes)
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clickable(
                                                role = Role.Tab,
                                                onClick = { navigateTopLevel(dest.route) }
                                            )
                                            .semantics { selected = isSelected }
                                            .testTag(dest.tag)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (isSelected) {
                                                        MaterialTheme.colorScheme.secondaryContainer
                                                    } else {
                                                        androidx.compose.ui.graphics.Color.Transparent
                                                    }
                                                )
                                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isSelected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = label,
                                                tint = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !isSecondaryRoute) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        topDestinations.forEach { dest ->
                            val selected = when (dest.route) {
                                is ScreenerRoute -> currentDestination?.hasRoute<ScreenerRoute>() == true
                                is ChartinkAtlasRoute -> currentDestination?.hasRoute<ChartinkAtlasRoute>() == true
                                is PortfolioRoute -> currentDestination?.hasRoute<PortfolioRoute>() == true
                                is WatchlistRoute -> currentDestination?.hasRoute<WatchlistRoute>() == true
                                is MarketSectorsRoute -> currentDestination?.hasRoute<MarketSectorsRoute>() == true
                                is NewStocksWatchlistRoute -> currentDestination?.hasRoute<NewStocksWatchlistRoute>() == true
                                else -> false
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = null,
                                modifier = Modifier.testTag(dest.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = ScreenerRoute,
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(if (isChartinkAtlasActive) 0f else 1f)
                    ) {
                    composable<ScreenerRoute> {
                        ScreenerScreen(
                            uiState = screenerState,
                            isDarkTheme = isDarkTheme,
                            isWideLayout = useRail,
                            onToggleTheme = onToggleTheme,
                            onRefresh = { screenerViewModel.refreshMarket() },
                            onToggleAutoLive = screenerViewModel::toggleAutoLive,
                            onClearActionFeedback = screenerViewModel::clearActionFeedback,
                            onSetViewMode = screenerViewModel::setViewMode,
                            onSelectTimeframe = screenerViewModel::selectTimeframe,
                            onToggleConditionLogic = screenerViewModel::toggleConditionLogic,
                            onSelectConditionLogic = screenerViewModel::setConditionLogic,
                            onToggleMin1000Cr = screenerViewModel::toggleMin1000Cr,
                            onSelectMarketCapMin = screenerViewModel::updateMarketCapMin,
                            onQueryChange = screenerViewModel::updateQuery,
                            onTogglePreset = screenerViewModel::togglePreset,
                            onToggleCap = screenerViewModel::toggleCap,
                            onToggleSector = screenerViewModel::toggleSector,
                            onToggleRsi = screenerViewModel::toggleRsiZone,
                            onToggleMacd = screenerViewModel::toggleMacdFilter,
                            onToggleChange = screenerViewModel::toggleChangeFilter,
                            onToggleVolWeekAvg = screenerViewModel::toggleVolWeekAvgFilter,
                            onToggle52WHigh = screenerViewModel::toggleWeek52HighFilter,
                            onToggle52WLow = screenerViewModel::toggleWeek52LowFilter,
                            onToggleTsRating = screenerViewModel::toggleTsRating,
                            onToggleFsRating = screenerViewModel::toggleFsRating,
                            onSelectSort = screenerViewModel::updateSortOption,
                            onClearFilters = screenerViewModel::clearAdvancedFilters,
                            onResetConditionConfig = screenerViewModel::resetConditionConfig,
                            onUpdateConditionConfig = screenerViewModel::updateConditionConfig,
                            onSelectScreenerTab = screenerViewModel::selectScreenerTab,
                            onSaveActiveScreener = screenerViewModel::saveActiveScreener,
                            onSaveAsNewScreener = screenerViewModel::saveAsNewScreener,
                            onCreateNewScreener = screenerViewModel::createNewScreenerWithDefaultGroups,
                            onApplySavedScreener = screenerViewModel::applySavedScreener,
                            onDeleteSavedScreener = screenerViewModel::deleteSavedScreener,
                            onToggleWatchlist = screenerViewModel::toggleWatchlist,
                            onStockClick = { symbol ->
                                screenerViewModel.recordStockSelection(symbol)
                                navController.navigate(StockDetailRoute(symbol))
                            },
                            userEmail = userEmail,
                            onSignOut = onSignOut,
                            onSelectMatchMode = screenerViewModel::setConditionMatchMode,
                            onSetMinMatchCount = screenerViewModel::setMinMatchCount,
                            onSelectAutoRefreshInterval = screenerViewModel::setAutoRefreshIntervalSec,
                            onToggleAfterHoursAuto = screenerViewModel::setAfterHoursAutoEnabled,
                            onSubmitSearchQuery = screenerViewModel::recordSearchQuery,
                            onSelectRecentSearch = { entry ->
                                screenerViewModel.applyRecentSearch(entry) { symbol ->
                                    navController.navigate(StockDetailRoute(symbol))
                                }
                            },
                            onDeleteRecentSearch = screenerViewModel::deleteRecentSearch,
                            onClearRecentSearches = screenerViewModel::clearRecentSearches,
                            onToggleSavedScreenerAlert = screenerViewModel::toggleSavedScreenerAlert,
                            onSetSavedScreenerAlert = screenerViewModel::setSavedScreenerAlert,
                            onSetActiveScreenerAlertsEnabled = screenerViewModel::setActiveScreenerNewStockAlertsEnabled,
                            onMarkNewStockAlertRead = screenerViewModel::markNewStockAlertRead,
                            onMarkAllNewStockAlertsRead = screenerViewModel::markAllNewStockAlertsRead,
                            onClearNewStockAlertHistory = screenerViewModel::clearNewStockAlertHistory,
                            onRenameBuiltInScreener = screenerViewModel::renameBuiltInScreener,
                            onDeleteBuiltInScreener = screenerViewModel::deleteBuiltInScreener,
                            onRestoreBuiltInScreeners = screenerViewModel::restoreBuiltInScreeners,
                            liveConditionConfig = liveScreenerFilters.conditionConfig,
                            onOpenSettingsSync = { showSettingsDialog = true },
                            onSelectAtlasLive = screenerViewModel::selectAtlasLiveTab,
                            onRefreshPrioritySymbols = { symbols ->
                                screenerViewModel.refreshPrioritySymbols(symbols, forceRefresh = true)
                            },
                            marketRepository = marketRepository,
                            feedStatus = feedStatus,
                            onRetryCloudSync = {
                                screenerViewModel.retryCloudSync()
                                portfolioViewModel.retryCloudSync()
                            },
                            onForceSyncNow = {
                                screenerViewModel.forceSyncNow()
                                portfolioViewModel.retryCloudSync()
                            },
                            onSetScreenerBaseFilter = screenerViewModel::setScreenerBaseFilter,
                            onRefreshQualityList = { screenerViewModel.runAndSaveMasterQualityList(forceRefresh = true) },
                            dataSaverEnabled = dataSaverEnabled,
                            onToggleDataSaver = { enabled ->
                                appScope.launch(Dispatchers.IO) {
                                    prefsRepository.saveDataSaverEnabled(enabled)
                                }
                            },
                            onSelectTableTsTimeframe = screenerViewModel::setTableTsTimeframe,
                            onSelectAllScreeners = screenerViewModel::selectAllScreenersTab,
                            onOpenScreenerFromAllScreeners = screenerViewModel::openScreenerFromAllScreeners,
                            onBackToAllScreeners = screenerViewModel::backToAllScreeners
                        )
                    }

                    composable<ChartinkAtlasRoute> {
                        // Content is hosted persistently in the outer Box layer to preserve WebView session, page, filters & scroll
                        Box(modifier = Modifier.fillMaxSize())
                    }

                    composable<PortfolioRoute> {
                        val portfolioAnalytics by portfolioViewModel.portfolioAnalytics.collectAsStateWithLifecycle()
                        val quickAiStates by portfolioViewModel.quickAiStates.collectAsStateWithLifecycle()
                        PortfolioScreen(
                            uiState = portfolioState,
                            watchlistSymbols = screenerState.watchlistSymbols,
                            onSearchQueryChange = portfolioViewModel::updateSearchQuery,
                            onAddStock = portfolioViewModel::addStockToPortfolio,
                            onUpdateHolding = portfolioViewModel::updateHoldingPosition,
                            onRemoveHolding = portfolioViewModel::removeFromPortfolio,
                            onAnalyzeStockAi = portfolioViewModel::analyzeStockWithAi,
                            onReviewPortfolioAi = portfolioViewModel::reviewPortfolioWithAi,
                            onOpenStockChart = { symbol ->
                                navController.navigate(StockDetailRoute(symbol))
                            },
                            onToggleWatchlist = screenerViewModel::toggleWatchlist,
                            onBrowseScreener = { navigateTopLevel(ScreenerRoute) },
                            onClearActionFeedback = portfolioViewModel::clearActionFeedback,
                            onImportPortfolio = portfolioViewModel::importPortfolioText,
                            onBuildExportCsv = portfolioViewModel::buildExportCsv,
                            onBuildExportTickers = portfolioViewModel::buildExportTickers,
                            onUploadPdf = portfolioViewModel::uploadPortfolioPdf,
                            onDeletePdf = portfolioViewModel::deletePortfolioPdf,
                            onSelectSortField = portfolioViewModel::selectSortField,
                            onExtractPdfStocks = portfolioViewModel::extractStocksFromPdf,
                            onToggleExtractedPdfStock = portfolioViewModel::toggleExtractedPdfStock,
                            onSelectAllExtractedPdfStocks = portfolioViewModel::selectAllExtractedPdfStocks,
                            onAddExtractedPdfStocks = portfolioViewModel::addExtractedPdfStocks,
                            onAssignManualPdfSymbol = portfolioViewModel::assignManualSymbolToUnmatchedRow,
                            onDismissPdfExtractionPreview = portfolioViewModel::dismissPdfExtractionPreview,
                            onAnalyzeStockSwot = portfolioViewModel::analyzeStockSwot,
                            onOpenSettingsSync = { showSettingsDialog = true },
                            marketRepository = marketRepository,
                            portfolioAnalytics = portfolioAnalytics,
                            quickAiStates = quickAiStates,
                            onSelectBenchmark = portfolioViewModel::setSelectedBenchmark,
                            onRunQuickAi = portfolioViewModel::runQuickAiForStock,
                            onRiskFreeRateChanged = portfolioViewModel::setRiskFreeRatePct,
                            dataSaverEnabled = dataSaverEnabled,
                            onToggleDataSaver = { enabled ->
                                appScope.launch(Dispatchers.IO) {
                                    prefsRepository.saveDataSaverEnabled(enabled)
                                }
                            }
                        )
                    }

                    composable<WatchlistRoute> {
                        LaunchedEffect(screenerState.watchlistSymbols) {
                            if (screenerState.watchlistSymbols.isNotEmpty() &&
                                (quoteHub == null || quoteHub.isStaleForRefresh(QuoteHub.TAB_RESUME_REFRESH_THRESHOLD_MS))
                            ) {
                                screenerViewModel.refreshPrioritySymbols(
                                    symbols = screenerState.watchlistSymbols,
                                    forceRefresh = false
                                )
                            }
                        }
                        WatchlistScreen(
                            watchlistStocks = screenerState.watchlistStocks,
                            onStockClick = { symbol ->
                                screenerViewModel.recordStockSelection(symbol)
                                navController.navigate(StockDetailRoute(symbol))
                            },
                            onToggleWatchlist = screenerViewModel::toggleWatchlist,
                            onBrowseScreener = { navigateTopLevel(ScreenerRoute) },
                            isCloudSynced = screenerState.isCloudSynced,
                            isOffline = screenerState.isOffline,
                            lastSyncedMillis = screenerState.lastSyncedMillis,
                            allStocks = screenerState.allStocks,
                            watchlistSymbols = screenerState.watchlistSymbols,
                            priceAlerts = allPriceAlerts,
                            onCreatePriceAlert = { stock, targetPrice, alertType ->
                                if (targetPrice.isFinite() && targetPrice > 0.0) {
                                    appScope.launch {
                                        val alert = StockPriceAlert(
                                            id = UUID.randomUUID().toString(),
                                            symbol = stock.metadata.symbol,
                                            ticker = stock.metadata.ticker.ifBlank { stock.metadata.symbol.substringBefore('.') },
                                            companyName = stock.metadata.companyName.ifBlank { stock.metadata.ticker },
                                            targetPrice = targetPrice,
                                            alertType = alertType,
                                            isEnabled = true,
                                            isTriggered = false,
                                            createdAtMillis = System.currentTimeMillis()
                                        )
                                        prefsRepository.addPriceAlert(alert)
                                        val uid = currentUserId
                                        if (cloudSyncRepository != null && uid != null) {
                                            runCatching { cloudSyncRepository.upsertPriceAlert(uid, alert) }
                                        }
                                    }
                                }
                            },
                            onTogglePriceAlert = { alertId ->
                                appScope.launch {
                                    prefsRepository.togglePriceAlertEnabled(alertId)
                                    val uid = currentUserId
                                    if (cloudSyncRepository != null && uid != null) {
                                        val updated = prefsRepository.priceAlerts.first().firstOrNull { it.id == alertId }
                                        if (updated != null) {
                                            runCatching { cloudSyncRepository.upsertPriceAlert(uid, updated) }
                                        }
                                    }
                                }
                            },
                            onRearmPriceAlert = { alertId ->
                                appScope.launch {
                                    prefsRepository.rearmPriceAlert(alertId)
                                    val uid = currentUserId
                                    if (cloudSyncRepository != null && uid != null) {
                                        val updated = prefsRepository.priceAlerts.first().firstOrNull { it.id == alertId }
                                        if (updated != null) {
                                            runCatching { cloudSyncRepository.upsertPriceAlert(uid, updated) }
                                        }
                                    }
                                }
                            },
                            onDeletePriceAlert = { alertId ->
                                appScope.launch {
                                    prefsRepository.deletePriceAlert(alertId)
                                    val uid = currentUserId
                                    if (cloudSyncRepository != null && uid != null) {
                                        runCatching { cloudSyncRepository.deletePriceAlert(uid, alertId) }
                                    }
                                }
                            },
                            marketRepository = marketRepository,
                            feedStatus = feedStatus
                        )
                    }

                    composable<MarketSectorsRoute> {
                        MarketSectorsScreen(
                            marketRepository = marketRepository,
                            allStocks = screenerState.allStocks,
                            isDarkTheme = isDarkTheme,
                            onStockClick = { symbol ->
                                screenerViewModel.recordStockSelection(symbol)
                                navController.navigate(StockDetailRoute(symbol))
                            },
                            growScreenerStocks = screenerState.growScreenerStocks,
                            activeScreenerName = screenerState.activeScreenerName,
                            atlasWidgetsBySymbol = screenerState.atlasWidgetsBySymbol,
                            isAutoLiveEnabled = screenerState.isAutoLiveEnabled,
                            autoRefreshIntervalSec = screenerState.autoRefreshIntervalSec,
                            isAfterHoursAutoEnabled = screenerState.isAfterHoursAutoEnabled,
                            isOffline = screenerState.isOffline
                        )
                    }

                    composable<NewStocksWatchlistRoute> {
                        LaunchedEffect(screenerState.newStocksWatchlist) {
                            if (screenerState.newStocksWatchlist.isNotEmpty()) {
                                screenerViewModel.refreshPrioritySymbols(
                                    symbols = screenerState.newStocksWatchlist.map { it.symbol },
                                    forceRefresh = false
                                )
                            }
                        }
                        val quickAiStates by portfolioViewModel.quickAiStates.collectAsStateWithLifecycle()
                        NewStocksWatchlistScreen(
                            entries = screenerState.newStocksWatchlist,
                            allStocks = screenerState.allStocks,
                            onStockClick = { symbol ->
                                screenerViewModel.recordStockSelection(symbol)
                                navController.navigate(StockDetailRoute(symbol))
                            },
                            onRemoveStock = screenerViewModel::removeNewDetectedStock,
                            onClearAll = screenerViewModel::clearNewDetectedStocks,
                            onBrowseScreener = { navigateTopLevel(ScreenerRoute) },
                            marketRepository = marketRepository,
                            watchlistSymbols = screenerState.watchlistSymbols,
                            onToggleWatchlist = screenerViewModel::toggleWatchlist,
                            quickAiStates = quickAiStates,
                            onRunQuickAiRow = portfolioViewModel::runQuickAiForExternalRow
                        )
                    }

                    composable<StockDetailRoute> { entry ->
                        val args = entry.toRoute<StockDetailRoute>()
                        DisposableEffect(args.symbol) {
                            marketRepository.setActiveOpenChartSymbol(args.symbol)
                            if (quoteHub != null) {
                                val marketOpenNow = com.example.util.MarketHoursUtil.isIndianMarketOpen()
                                quoteHub.triggerImmediatePoll(
                                    extraSymbols = setOf(args.symbol),
                                    forceRefresh = marketOpenNow
                                )
                            } else {
                                appScope.launch(Dispatchers.IO) {
                                    runCatching {
                                        marketRepository.pollFastLaneQuotes(
                                            visibleSymbols = setOf(args.symbol),
                                            forceRefresh = true
                                        )
                                    }
                                }
                            }
                            onDispose {
                                if (marketRepository.getActiveOpenChartSymbol().equals(args.symbol, ignoreCase = true)) {
                                    marketRepository.setActiveOpenChartSymbol(null)
                                }
                            }
                        }
                        val detailViewModel: StockDetailViewModel = viewModel(
                            key = "${args.symbol}_${currentUserId ?: "local"}",
                            factory = StockDetailViewModel.Factory(
                                symbol = args.symbol,
                                marketRepository = marketRepository,
                                prefsRepository = prefsRepository,
                                cloudSyncRepository = cloudSyncRepository,
                                currentUserId = currentUserId,
                                enrichmentRepository = sharedEnrichmentRepo,
                                swotRepository = sharedSwotRepo,
                                masterQualityRepository = appInstance?.masterQualityRepository
                            )
                        )
                        val detailState by detailViewModel.uiState.collectAsStateWithLifecycle()
                        val detailStock = detailState.stock
                        LaunchedEffect(args.symbol, detailStock?.metadata?.companyName) {
                            swotViewModel.selectStock(args.symbol, detailStock?.metadata?.companyName)
                        }
                        val syncedSwotState = swotVmState.stateFor(
                            symbol = detailStock?.metadata?.symbol ?: args.symbol,
                            companyName = detailStock?.metadata?.companyName
                        )
                        val effectiveDetailState = if (syncedSwotState !is com.example.domain.model.SwotUiState.Idle) {
                            detailState.copy(swotState = syncedSwotState)
                        } else {
                            detailState
                        }
                        val matchingHolding = remember(portfolioState.holdings, args.symbol, detailStock?.metadata?.symbol) {
                            val targetSym = detailStock?.metadata?.symbol ?: args.symbol
                            portfolioState.holdings.firstOrNull {
                                it.holding.symbol.equals(targetSym, ignoreCase = true) ||
                                    it.holding.symbol.substringBefore('.').equals(targetSym.substringBefore('.'), ignoreCase = true)
                            }?.holding
                        }
                        StockDetailScreen(
                            uiState = effectiveDetailState,
                            onBack = { navController.popBackStack() },
                            onSelectPeriod = detailViewModel::selectPeriod,
                            onSelectInterval = detailViewModel::selectCandleInterval,
                            onEnsureVgTimeframe = detailViewModel::ensureVgTimeframeLoaded,
                            onSetChartStyle = detailViewModel::setChartStyle,
                            onToggleVwap = detailViewModel::toggleVwap,
                            onToggleSma20 = detailViewModel::toggleSma20,
                            onToggleSma50 = detailViewModel::toggleSma50,
                            onToggleEma10 = detailViewModel::toggleEma10,
                            onToggleEma20 = detailViewModel::toggleEma20,
                            onToggleEma50 = detailViewModel::toggleEma50,
                            onToggleEma200 = detailViewModel::toggleEma200,
                            onToggleVolume = detailViewModel::toggleVolume,
                            onToggleRsi = detailViewModel::toggleRsi,
                            onToggleMacd = detailViewModel::toggleMacd,
                            onTogglePivots = detailViewModel::togglePivots,
                            onTogglePriceAxis = detailViewModel::togglePriceAxis,
                            onSelectDrawingTool = detailViewModel::selectDrawingTool,
                            onDrawingTap = detailViewModel::onChartDrawingTap,
                            onUndoDrawing = detailViewModel::undoLastDrawing,
                            onClearDrawings = detailViewModel::clearDrawings,
                            onToggleWatchlist = detailViewModel::toggleWatchlist,
                            onCreatePriceAlert = detailViewModel::createPriceAlert,
                            onTogglePriceAlert = detailViewModel::togglePriceAlert,
                            onRearmPriceAlert = detailViewModel::rearmPriceAlert,
                            onDeletePriceAlert = detailViewModel::deletePriceAlert,
                            onClearAlertFeedback = detailViewModel::clearAlertFeedback,
                            onGenerateAiFundamentalAnalysis = detailViewModel::generateAiFundamentalAnalysis,
                            onGenerateSwot = {
                                val target = detailState.stock
                                if (target != null) {
                                    swotViewModel.analyzeStock(
                                        stock = target,
                                        existingDeepData = detailState.deepFinancialData,
                                        existingNews = detailState.newsSummary.takeIf { it.articles.isNotEmpty() },
                                        forceRefresh = false
                                    )
                                } else {
                                    detailViewModel.generateSwotAnalysis(forceRefresh = false)
                                }
                            },
                            onRefreshSwot = {
                                val target = detailState.stock
                                if (target != null) {
                                    swotViewModel.refreshStock(
                                        stock = target,
                                        existingDeepData = detailState.deepFinancialData,
                                        existingNews = detailState.newsSummary.takeIf { it.articles.isNotEmpty() }
                                    )
                                } else {
                                    detailViewModel.generateSwotAnalysis(forceRefresh = true)
                                }
                            },
                            onRefreshResearch = { detailViewModel.loadVerifiedResearchData(forceRefresh = true) },
                            onRefreshNews = detailViewModel::refreshNewsAndFilings,
                            onResetChartDefaults = detailViewModel::resetChartDefaults,
                            onOpenPeerStock = { peerSymbol ->
                                screenerViewModel.recordStockSelection(peerSymbol)
                                navController.navigate(StockDetailRoute(peerSymbol))
                            },
                            existingHolding = matchingHolding,
                            onAddToPortfolio = { stock, qty, avgPrice ->
                                if (matchingHolding != null) {
                                    portfolioViewModel.updateHoldingPosition(matchingHolding.symbol, qty, avgPrice)
                                } else {
                                    portfolioViewModel.addStockToPortfolio(stock, qty, avgPrice)
                                }
                            },
                            watchlistSymbols = screenerState.watchlistSymbols,
                            onToggleWatchlistSymbol = screenerViewModel::toggleWatchlist
                        )
                    }
                }

                if (isChartinkAtlasActive) {
                    OfficialChartinkAtlasView(
                        isVisible = true,
                        dataSaverEnabled = dataSaverEnabled,
                        onOpenStockChart = { rawTicker ->
                            val cleanTicker = rawTicker.trim().uppercase()
                            val nseCandidate = "$cleanTicker.NS"
                            val matched = screenerState.allStocks.firstOrNull { stock ->
                                stock.metadata.symbol.equals(nseCandidate, ignoreCase = true)
                            } ?: screenerState.allStocks.firstOrNull { stock ->
                                stock.metadata.ticker.equals(cleanTicker, ignoreCase = true) ||
                                    stock.metadata.symbol.substringBefore('.').equals(cleanTicker, ignoreCase = true)
                            }
                            val resolvedSymbol = matched?.metadata?.symbol ?: nseCandidate
                            screenerViewModel.recordStockSelection(resolvedSymbol)
                            navController.navigate(StockDetailRoute(resolvedSymbol)) {
                                launchSingleTop = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(1f)
                    )
                }
                }
            }
        }
    }

    if (showSettingsDialog) {
        AppSettingsDialog(
            userEmail = userEmail,
            isCloudSynced = screenerState.isCloudSynced || portfolioState.isCloudSynced,
            cloudSyncError = screenerState.cloudSyncError ?: portfolioState.cloudSyncError,
            isDarkTheme = isDarkTheme,
            themeMode = themeMode,
            onSelectThemeMode = onSelectThemeMode,
            onToggleTheme = onToggleTheme,
            onSignOut = onSignOut,
            onDismiss = { showSettingsDialog = false },
            liveBackgroundSyncEnabled = liveBackgroundSyncEnabled,
            dataSaverEnabled = dataSaverEnabled,
            onToggleDataSaver = { enabled ->
                appScope.launch(Dispatchers.IO) {
                    prefsRepository.saveDataSaverEnabled(enabled)
                }
            },
            onToggleLiveBackgroundSync = { enabled ->
                appScope.launch(Dispatchers.IO) {
                    prefsRepository.setLiveBackgroundSyncEnabled(enabled)
                    if (enabled) {
                        com.example.service.LiveMarketServiceController.syncServiceState(
                            context = context.applicationContext,
                            fromBackgroundReceiver = false
                        )
                    } else {
                        com.example.service.LiveMarketServiceController.stop(context.applicationContext)
                    }
                }
            },
            onRetryCloudSync = {
                screenerViewModel.retryCloudSync()
                portfolioViewModel.retryCloudSync()
            },
            onForceSyncNow = {
                screenerViewModel.forceSyncNow()
                portfolioViewModel.retryCloudSync()
            },
            onForcePullCloud = {
                screenerViewModel.forcePullFromCloud()
            },
            onForcePushCloud = {
                screenerViewModel.forcePushToCloud()
            },
            prefsRepository = prefsRepository,
            onBackupRestored = {
                screenerViewModel.forceSyncNow()
                portfolioViewModel.retryCloudSync()
            }
        )
    }
}
