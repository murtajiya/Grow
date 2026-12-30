package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.RecentSearchEntity
import com.example.data.local.SearchHistoryEntryType
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.IntradayStock
import com.example.domain.model.MacdSignalFilter
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.RsiZone
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerViewMode
import com.example.domain.model.SortOption
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter
import com.example.notifications.ScreenerAlertNotifier
import com.example.notifications.ScreenerNewStockAlertTracker
import com.example.ui.components.AllScreenersDashboardView
import com.example.ui.components.DashboardMarketSentimentBar
import com.example.ui.components.FilterBottomSheet
import com.example.ui.components.Formatters
import com.example.ui.components.IntradayStockCard
import com.example.ui.components.MarketIndicesStrip
import com.example.ui.components.NewStockNotificationHistoryDialog
import com.example.ui.components.ScreenerTableView
import com.example.ui.components.TradingViewCompactHeatmap
import com.example.ui.components.TradingViewCompactTable
import com.example.ui.components.TradingViewDisplayMode
import com.example.ui.components.TradingViewModeSwitcherBar
import com.example.ui.components.TradingViewWideChartsList
import com.example.ui.components.rememberPersistedTradingViewMode
import com.example.ui.components.toMultiModeStockItem
import com.example.ui.theme.LocalMarketColors
import com.example.ui.viewmodel.AllScreenerCardSummary
import com.example.ui.viewmodel.ScreenerUiState
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ScreenerScreen(
    uiState: ScreenerUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onRefresh: () -> Unit,
    onToggleAutoLive: () -> Unit,
    onClearActionFeedback: () -> Unit,
    onSetViewMode: (ScreenerViewMode) -> Unit,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onToggleConditionLogic: () -> Unit,
    onSelectConditionLogic: (ConditionLogic) -> Unit,
    onToggleMin1000Cr: () -> Unit,
    onSelectMarketCapMin: (MarketCapMinFilter) -> Unit,
    onQueryChange: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") onTogglePreset: (com.example.domain.model.ScreenerPreset) -> Unit = {},
    onToggleCap: (MarketCapCategory?) -> Unit,
    onToggleSector: (String) -> Unit,
    onToggleRsi: (RsiZone) -> Unit,
    onToggleMacd: (MacdSignalFilter) -> Unit,
    onToggleChange: (ChangePercentFilter) -> Unit,
    onToggleVolWeekAvg: (VolumeWeekAvgFilter) -> Unit,
    onToggle52WHigh: (Week52HighFilter) -> Unit,
    onToggle52WLow: (Week52LowFilter) -> Unit,
    onToggleTsRating: (ScoreRating?) -> Unit,
    onToggleFsRating: (ScoreRating?) -> Unit,
    onSelectSort: (SortOption) -> Unit,
    onClearFilters: () -> Unit,
    onResetConditionConfig: () -> Unit,
    onUpdateConditionConfig: ((ScreenerConditionConfig) -> ScreenerConditionConfig) -> Unit,
    onSelectScreenerTab: (GrowwScreenerTab) -> Unit,
    onSaveActiveScreener: (String?) -> Unit,
    onSaveAsNewScreener: (String, Boolean) -> Unit,
    onCreateNewScreener: (String, Boolean) -> Unit = onSaveAsNewScreener,
    onApplySavedScreener: (SavedScreener) -> Unit,
    onDeleteSavedScreener: (String) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onStockClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    isWideLayout: Boolean = false,
    userEmail: String? = null,
    onSignOut: (() -> Unit)? = null,
    onSelectMatchMode: (ConditionMatchMode, Int?) -> Unit = { _, _ -> },
    onSetMinMatchCount: (Int) -> Unit = {},
    onSelectAutoRefreshInterval: (Int) -> Unit = {},
    onToggleAfterHoursAuto: (Boolean) -> Unit = {},
    onSubmitSearchQuery: (String) -> Unit = {},
    onSelectRecentSearch: (RecentSearchEntity) -> Unit = {},
    onDeleteRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    onToggleSavedScreenerAlert: (String) -> Unit = {},
    onSetSavedScreenerAlert: (String, Boolean) -> Unit = { _, _ -> },
    onSetActiveScreenerAlertsEnabled: (Boolean) -> Unit = {},
    onMarkNewStockAlertRead: (String) -> Unit = {},
    onMarkAllNewStockAlertsRead: () -> Unit = {},
    onClearNewStockAlertHistory: () -> Unit = {},
    onRenameBuiltInScreener: (GrowwScreenerTab, String) -> Unit = { _, _ -> },
    onDeleteBuiltInScreener: (GrowwScreenerTab) -> Unit = {},
    onRestoreBuiltInScreeners: () -> Unit = {},
    liveConditionConfig: ScreenerConditionConfig = uiState.filters.conditionConfig,
    onOpenSettingsSync: (() -> Unit)? = null,
    onSelectAtlasLive: () -> Unit = {},
    onRefreshPrioritySymbols: (Collection<String>) -> Unit = {},
    marketRepository: com.example.data.repository.MarketRepository? = null,
    feedStatus: com.example.data.repository.FeedStatusSnapshot? = null,
    onRetryCloudSync: (() -> Unit)? = null,
    onForceSyncNow: (() -> Unit)? = null,
    onSetScreenerBaseFilter: (String, Boolean) -> Unit = { _, _ -> },
    onRefreshQualityList: () -> Unit = {},
    dataSaverEnabled: Boolean = true,
    onToggleDataSaver: ((Boolean) -> Unit)? = null,
    onSelectTableTsTimeframe: ((ChartTimeframe) -> Unit)? = null,
    onSelectAllScreeners: () -> Unit = {},
    onOpenScreenerFromAllScreeners: (AllScreenerCardSummary) -> Unit = {},
    onBackToAllScreeners: () -> Unit = {}
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    var showFilterSheet by remember { mutableStateOf(false) }
    var autoAddSubScreenerOnOpen by remember { mutableStateOf(false) }
    var showSaveNewDialog by remember { mutableStateOf(false) }
    var saveDialogIsFreshDefault by remember { mutableStateOf(false) }
    var saveDialogName by remember { mutableStateOf("") }
    var saveDialogEnableAlert by remember { mutableStateOf(true) }
    var renameBuiltInTab by remember { mutableStateOf<GrowwScreenerTab?>(null) }
    var renameBuiltInInput by remember { mutableStateOf("") }
    var pendingDeleteBuiltInTab by remember { mutableStateOf<GrowwScreenerTab?>(null) }
    var expandedBuiltInMenuTab by remember { mutableStateOf<GrowwScreenerTab?>(null) }
    var showScreenerAlertsDialog by remember { mutableStateOf(false) }
    var showNotificationHistoryDialog by remember { mutableStateOf(false) }
    var showSyncDialog by remember { mutableStateOf(false) }
    var showAutoRefreshMenu by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    var showRecentSearchesStrip by remember { mutableStateOf(false) }
    var hasNotificationPermission by remember {
        mutableStateOf(ScreenerAlertNotifier.hasNotificationPermission(context))
    }
    var hasAskedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted && ScreenerAlertNotifier.hasNotificationPermission(context)
    }

    fun requestNotificationPermissionOrOpenSettings() {
        val currentlyAllowed = ScreenerAlertNotifier.hasNotificationPermission(context)
        hasNotificationPermission = currentlyAllowed
        if (currentlyAllowed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasAskedNotificationPermission) {
            hasAskedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }
    }

    LaunchedEffect(showNotificationHistoryDialog, showScreenerAlertsDialog) {
        hasNotificationPermission = ScreenerAlertNotifier.hasNotificationPermission(context)
        if (showNotificationHistoryDialog && uiState.newStockAlertHistory.isNotEmpty()) {
            onRefreshPrioritySymbols(uiState.newStockAlertHistory.map { it.symbol })
        }
    }

    LaunchedEffect(uiState.activeScreenerAlertCount) {
        val allowed = ScreenerAlertNotifier.hasNotificationPermission(context)
        hasNotificationPermission = allowed
        if (uiState.activeScreenerAlertCount > 0 &&
            !allowed &&
            !hasAskedNotificationPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            hasAskedNotificationPermission = true
            runCatching {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Synchronous local input state prevents async ViewModel filtering of 5,000+ stocks
    // from overwriting keystrokes or resetting IME composition while typing.
    var localSearchQuery by rememberSaveable { mutableStateOf(uiState.filters.query) }
    var lastDispatchedQuery by remember { mutableStateOf(uiState.filters.query) }
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(uiState.filters.query) {
        if (uiState.filters.query != lastDispatchedQuery && localSearchQuery == lastDispatchedQuery) {
            localSearchQuery = uiState.filters.query
            lastDispatchedQuery = uiState.filters.query
        }
    }

    LaunchedEffect(uiState.actionFeedback) {
        val msg = uiState.actionFeedback
        if (msg != null) {
            val timeoutMs = if (msg.startsWith("Scan aborted:")) 5500L else 2500L
            delay(timeoutMs)
            onClearActionFeedback()
        }
    }

    if (showFilterSheet) {
        val activeCustom = uiState.activeCustomScreener
        FilterBottomSheet(
            conditionConfig = liveConditionConfig,
            activeScreenerName = uiState.activeScreenerName,
            isCustomScreener = activeCustom != null,
            availableSectors = uiState.availableSectors,
            onDismiss = {
                showFilterSheet = false
                autoAddSubScreenerOnOpen = false
            },
            onUpdateConditionConfig = onUpdateConditionConfig,
            onResetDefault = onResetConditionConfig,
            onSaveCurrent = onSaveActiveScreener,
            onSaveAsNew = {
                showFilterSheet = false
                autoAddSubScreenerOnOpen = false
                saveDialogIsFreshDefault = false
                saveDialogName = uiState.filters.defaultSaveName()
                saveDialogEnableAlert = true
                showSaveNewDialog = true
            },
            onDeleteCustom = if (activeCustom != null) {
                if (com.example.domain.indicator.isMasterQualityScreener(activeCustom) || !activeCustom.canDelete) {
                    null
                } else {
                    { onDeleteSavedScreener(activeCustom.id) }
                }
            } else {
                { pendingDeleteBuiltInTab = uiState.filters.screenerTab }
            },
            isAlertEnabled = uiState.activeSavedScreenerAlertEnabled,
            onToggleAlert = when {
                com.example.domain.indicator.isMasterQualityScreener(activeCustom) -> null
                activeCustom != null -> { enabled -> onSetSavedScreenerAlert(activeCustom.id, enabled) }
                else -> { enabled ->
                    onSetSavedScreenerAlert(
                        ScreenerNewStockAlertTracker.builtInAlertId(uiState.filters.screenerTab),
                        enabled
                    )
                }
            },
            isQualityFundamental = com.example.domain.indicator.isMasterQualityScreener(activeCustom),
            isSystemMaster = com.example.domain.indicator.isMasterQualityScreener(activeCustom),
            autoAddSubScreenerOnOpen = autoAddSubScreenerOnOpen,
            onConsumedAutoAddSubScreener = { autoAddSubScreenerOnOpen = false }
        )
    }

    renameBuiltInTab?.let { targetTab ->
        AlertDialog(
            onDismissRequest = { renameBuiltInTab = null },
            title = { Text("Rename Screener") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Existing conditions will be preserved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                    OutlinedTextField(
                        value = renameBuiltInInput,
                        onValueChange = { renameBuiltInInput = it },
                        label = { Text("Screener Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rename_prebuilt_screener_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameBuiltInScreener(targetTab, renameBuiltInInput)
                        renameBuiltInTab = null
                    },
                    modifier = Modifier.testTag("confirm_rename_prebuilt_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameBuiltInTab = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingDeleteBuiltInTab?.let { targetTab ->
        val tabName = uiState.displayNameForTab(targetTab)
        AlertDialog(
            onDismissRequest = { pendingDeleteBuiltInTab = null },
            title = { Text("Delete \"$tabName\"?") },
            text = {
                Text(
                    text = "Remove this prebuilt screener from your screener bar? You can restore prebuilt screeners anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteBuiltInScreener(targetTab)
                        pendingDeleteBuiltInTab = null
                    },
                    modifier = Modifier.testTag("confirm_delete_prebuilt_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteBuiltInTab = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSaveNewDialog) {
        AlertDialog(
            onDismissRequest = { showSaveNewDialog = false },
            title = {
                Text(if (saveDialogIsFreshDefault) "Create New Screener" else "Save as New Screener")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (saveDialogIsFreshDefault) {
                            "Starts with 5 Chartink-style Filter Groups: Base MCap (ALL), Fund/Margin/Daily (2/6), Vol SMA/RelVol (1/2), Multi-TF Tech/MA (2/3) & Optional Price Action"
                        } else {
                            "${uiState.displayNameForTab(uiState.filters.screenerTab)} • ${uiState.filters.timeframe.label} • Match ${uiState.filters.matchSummaryBadge} • ${uiState.filters.marketCapMin.label}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                    OutlinedTextField(
                        value = saveDialogName,
                        onValueChange = { saveDialogName = it },
                        label = { Text("Screener name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_screener_name_input")
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (saveDialogEnableAlert) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (saveDialogEnableAlert) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (saveDialogEnableAlert) {
                                        Icons.Rounded.NotificationsActive
                                    } else {
                                        Icons.Rounded.NotificationsNone
                                    },
                                    contentDescription = null,
                                    tint = if (saveDialogEnableAlert) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        marketColors.subtleText
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.screener_set_alert),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = stringResource(R.string.screener_alert_live_hours_hint),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                            Switch(
                                checked = saveDialogEnableAlert,
                                onCheckedChange = { saveDialogEnableAlert = it },
                                modifier = Modifier.testTag("save_screener_alert_switch")
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (saveDialogIsFreshDefault) {
                            onCreateNewScreener(saveDialogName, saveDialogEnableAlert)
                            showSaveNewDialog = false
                            showFilterSheet = true
                        } else {
                            onSaveAsNewScreener(saveDialogName, saveDialogEnableAlert)
                            showSaveNewDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_save_screener_button")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveNewDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showNotificationHistoryDialog) {
        NewStockNotificationHistoryDialog(
            history = uiState.newStockAlertHistory,
            allStocks = uiState.allStocks,
            unreadCount = uiState.unreadNewStockAlertCount,
            hasNotificationPermission = hasNotificationPermission,
            onRequestNotificationPermission = ::requestNotificationPermissionOrOpenSettings,
            onMarkRead = onMarkNewStockAlertRead,
            onMarkAllRead = onMarkAllNewStockAlertsRead,
            onClearHistory = onClearNewStockAlertHistory,
            onStockClick = onStockClick,
            onOpenAlertSettings = { showScreenerAlertsDialog = true },
            onDismiss = { showNotificationHistoryDialog = false }
        )
    }

    if (showScreenerAlertsDialog) {
        val savedList = remember(uiState.savedScreeners) {
            uiState.savedScreeners
                .filterNot { com.example.domain.indicator.isMasterQualityScreener(it) }
                .distinctBy { it.id }
        }
        AlertDialog(
            onDismissRequest = { showScreenerAlertsDialog = false },
            modifier = Modifier.testTag("saved_screener_alerts_dialog"),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = stringResource(R.string.screener_alerts_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (uiState.isMarketOpen) {
                            marketColors.gainContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (uiState.isMarketOpen) marketColors.gain else marketColors.signalAmber
                                    )
                            )
                            Text(
                                text = if (uiState.isMarketOpen) {
                                    "Live Market Hours • Alerts Active"
                                } else {
                                    "Market Closed • Armed for 9:15 AM – 3:30 PM IST"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (uiState.isMarketOpen) marketColors.gain else marketColors.subtleText
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.screener_alerts_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )

                    if (!hasNotificationPermission) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = marketColors.signalAmberContainer,
                            border = BorderStroke(1.dp, marketColors.signalAmber.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.screener_alert_permission_needed),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Button(
                                    onClick = ::requestNotificationPermissionOrOpenSettings,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("alerts_dialog_grant_permission_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.screener_alert_grant_permission),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.screener_alert_bg_note),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = marketColors.subtleText
                    )

                    val dialogBuiltInTabs = GrowwScreenerTab.entries.filterNot { it in uiState.deletedBuiltInTabs }
                    if (dialogBuiltInTabs.isEmpty() && savedList.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.screener_alerts_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            dialogBuiltInTabs.forEach { tab ->
                                val builtInId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
                                val alertOn = builtInId in uiState.screenerAlertIds
                                val displayName = uiState.displayNameForTab(tab)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (alertOn) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (alertOn) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                    ),
                                    onClick = {
                                        onSelectScreenerTab(tab)
                                        showScreenerAlertsDialog = false
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("screener_alert_row_$builtInId")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (alertOn) {
                                                    Icons.Rounded.NotificationsActive
                                                } else {
                                                    Icons.Rounded.NotificationsOff
                                                },
                                                contentDescription = null,
                                                tint = if (alertOn) {
                                                    marketColors.signalAmber
                                                } else {
                                                    marketColors.subtleText
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = displayName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "Prebuilt • Sound alarm & push notification",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = marketColors.subtleText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = alertOn,
                                            onCheckedChange = { enabled ->
                                                if (enabled && !ScreenerAlertNotifier.hasNotificationPermission(context)) {
                                                    requestNotificationPermissionOrOpenSettings()
                                                }
                                                onSetSavedScreenerAlert(builtInId, enabled)
                                            },
                                            modifier = Modifier.testTag("screener_alert_switch_$builtInId")
                                        )
                                    }
                                }
                            }
                            savedList.forEach { saved ->
                                val alertOn = saved.id in uiState.screenerAlertIds
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (alertOn) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (alertOn) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                    ),
                                    onClick = {
                                        onApplySavedScreener(saved)
                                        showScreenerAlertsDialog = false
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("screener_alert_row_${saved.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (alertOn) {
                                                    Icons.Rounded.NotificationsActive
                                                } else {
                                                    Icons.Rounded.NotificationsOff
                                                },
                                                contentDescription = null,
                                                tint = if (alertOn) {
                                                    marketColors.signalAmber
                                                } else {
                                                    marketColors.subtleText
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = saved.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${saved.timeframe.label} • ${saved.marketCapMin.label}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = marketColors.subtleText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = alertOn,
                                            onCheckedChange = { enabled ->
                                                if (enabled && !ScreenerAlertNotifier.hasNotificationPermission(context)) {
                                                    requestNotificationPermissionOrOpenSettings()
                                                }
                                                onSetSavedScreenerAlert(saved.id, enabled)
                                            },
                                            modifier = Modifier.testTag("screener_alert_switch_${saved.id}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showScreenerAlertsDialog = false },
                    modifier = Modifier.testTag("close_screener_alerts_dialog")
                ) {
                    Text("Done")
                }
            }
        )
    }

    if (showSyncDialog) {
        AlertDialog(
            onDismissRequest = { showSyncDialog = false },
            title = { Text("Cloud Sync") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (uiState.isCloudSynced && uiState.cloudSyncError == null) {
                            "Real-time sync active across all devices"
                        } else if (uiState.cloudSyncError != null) {
                            "Sync paused: ${uiState.cloudSyncError}"
                        } else {
                            "Connecting real-time sync…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.cloudSyncError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            marketColors.gain
                        }
                    )
                    if (!userEmail.isNullOrBlank()) {
                        Text(
                            text = "Signed in as $userEmail",
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.subtleText
                        )
                    }
                    if (!uiState.lastForceSyncSummary.isNullOrBlank()) {
                        Text(
                            text = uiState.lastForceSyncSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = marketColors.gain,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "Every built-in tab, custom screener, timeframe, alert, and pinned watchlist stock syncs under your account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (onForceSyncNow != null) {
                        TextButton(
                            onClick = { onForceSyncNow() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("force_sync_now_button")
                        ) {
                            Text("Sync Now")
                        }
                    } else if (uiState.cloudSyncError != null && onRetryCloudSync != null) {
                        TextButton(
                            onClick = { onRetryCloudSync() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("retry_sync_button")
                        ) {
                            Text("Retry Sync")
                        }
                    }
                    TextButton(
                        onClick = { showSyncDialog = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Done")
                    }
                }
            },
            dismissButton = onSignOut?.let { signOutAction ->
                {
                    TextButton(
                        onClick = {
                            showSyncDialog = false
                            signOutAction()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Text("Sign out", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Extreme Compact Header Row (single slim line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val isAutoActive = uiState.isAutoLiveEnabled &&
                    (uiState.isMarketOpen || uiState.isAfterHoursAutoEnabled)
                Box {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isAutoActive) {
                            marketColors.gainContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        onClick = { showAutoRefreshMenu = true },
                        modifier = Modifier.testTag("auto_live_toggle")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            if (isAutoActive) {
                                Box(
                                    modifier = Modifier
                                        .size(4.5.dp)
                                        .clip(CircleShape)
                                        .background(marketColors.gain)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PauseCircleOutline,
                                    contentDescription = null,
                                    tint = marketColors.subtleText,
                                    modifier = Modifier.size(9.dp)
                                )
                            }
                            Text(
                                text = when {
                                    !uiState.isAutoLiveEnabled -> "PAUSED"
                                    isAutoActive && !dataSaverEnabled -> "SCALP 2.5s"
                                    isAutoActive -> "SAVER 10s"
                                    else -> "CLOSED"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = if (isAutoActive) marketColors.gain else marketColors.subtleText
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = showAutoRefreshMenu,
                        onDismissRequest = { showAutoRefreshMenu = false }
                    ) {
                        if (onToggleDataSaver != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (!dataSaverEnabled) "Scalp / Live (2.5s active pool)" else "Switch to Scalp / Live (2.5s)",
                                        fontWeight = if (!dataSaverEnabled) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (!dataSaverEnabled) Icons.Rounded.Check else Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = if (!dataSaverEnabled) marketColors.gain else marketColors.subtleText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                onClick = {
                                    showAutoRefreshMenu = false
                                    onToggleDataSaver(false)
                                },
                                modifier = Modifier.testTag("grow_mode_scalp_live")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (dataSaverEnabled) "Data Saver (10s quotes)" else "Switch to Data Saver (10s)",
                                        fontWeight = if (dataSaverEnabled) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (dataSaverEnabled) Icons.Rounded.Check else Icons.Rounded.CloudDone,
                                        contentDescription = null,
                                        tint = if (dataSaverEnabled) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                onClick = {
                                    showAutoRefreshMenu = false
                                    onToggleDataSaver(true)
                                },
                                modifier = Modifier.testTag("grow_mode_data_saver")
                            )
                            HorizontalDivider()
                        }
                        listOf(2, 3, 5, 10, 15, 30).forEach { sec ->
                            val selected = uiState.isAutoLiveEnabled && uiState.autoRefreshIntervalSec == sec
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = when (sec) {
                                            2 -> "2s (Fastest Live)"
                                            3 -> "3s (Ultra-Fast)"
                                            5 -> "5s (Fast Real-Time)"
                                            else -> "${sec}s"
                                        },
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (selected) Icons.Rounded.Check else Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = if (selected) marketColors.gain else marketColors.subtleText,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                onClick = {
                                    showAutoRefreshMenu = false
                                    onSelectAutoRefreshInterval(sec)
                                },
                                modifier = Modifier.testTag("grow_auto_interval_${sec}s")
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (uiState.isAutoLiveEnabled) "Pause Auto-Refresh" else "Resume Auto-Refresh"
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (uiState.isAutoLiveEnabled) Icons.Rounded.PauseCircleOutline else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showAutoRefreshMenu = false
                                onToggleAutoLive()
                            },
                            modifier = Modifier.testTag("grow_auto_toggle_item")
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (uiState.isAfterHoursAutoEnabled) "24/7 Refresh: ON" else "24/7 Refresh: Market Hours",
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (uiState.isAfterHoursAutoEnabled) Icons.Rounded.Check else Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = if (uiState.isAfterHoursAutoEnabled) marketColors.gain else marketColors.subtleText,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                showAutoRefreshMenu = false
                                onToggleAfterHoursAuto(!uiState.isAfterHoursAutoEnabled)
                            },
                            modifier = Modifier.testTag("grow_auto_after_hours_item")
                        )
                    }
                }
                val resolvedStatus = feedStatus?.status ?: when {
                    !uiState.isMarketOpen -> com.example.data.repository.FeedFreshnessStatus.CLOSED
                    uiState.isOffline || !uiState.isLiveFeed -> com.example.data.repository.FeedFreshnessStatus.DELAYED_STALE
                    uiState.lastSyncedMillis > 0L && (System.currentTimeMillis() - uiState.lastSyncedMillis) < 15_000L ->
                        com.example.data.repository.FeedFreshnessStatus.LIVE
                    else -> com.example.data.repository.FeedFreshnessStatus.DELAYED_STALE
                }
                val isScreenerLive = !uiState.isOffline && resolvedStatus == com.example.data.repository.FeedFreshnessStatus.LIVE
                val isScreenerStale = uiState.isOffline || resolvedStatus == com.example.data.repository.FeedFreshnessStatus.DELAYED_STALE
                val dotColor = when {
                    isScreenerLive -> marketColors.gain
                    isScreenerStale -> marketColors.signalAmber
                    else -> marketColors.subtleText
                }
                val dotAlpha = if (isScreenerLive) {
                    val pulse = rememberInfiniteTransition(label = "screener_live_pulse")
                    val animated by pulse.animateFloat(
                        initialValue = 1f,
                        targetValue = 0.25f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 750),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "screener_live_alpha"
                    )
                    animated
                } else {
                    1f
                }
                val exchangeCloseTs = feedStatus?.exchangeTimestampMillis?.takeIf { it > 0L }
                    ?: uiState.lastSyncedMillis
                val pillAlreadyShowsClosed = uiState.isAutoLiveEnabled && !isAutoActive
                if (isScreenerLive || isScreenerStale) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotColor.copy(alpha = dotAlpha))
                    )
                }
                val timeSuffix = if (exchangeCloseTs > 0L) {
                    " • ${Formatters.formatUpdatedTime(exchangeCloseTs)}"
                } else {
                    ""
                }
                Text(
                    text = when {
                        uiState.isOffline -> "DELAYED • ${uiState.filters.timeframe.label}"
                        resolvedStatus == com.example.data.repository.FeedFreshnessStatus.CLOSED ->
                            if (pillAlreadyShowsClosed) {
                                "• ${uiState.filters.timeframe.label}$timeSuffix"
                            } else {
                                "CLOSED • ${uiState.filters.timeframe.label}$timeSuffix"
                            }
                        resolvedStatus == com.example.data.repository.FeedFreshnessStatus.LIVE ->
                            "LIVE • ${uiState.filters.timeframe.label} • ${Formatters.formatUpdatedTime(feedStatus?.fetchedAtMillis?.takeIf { it > 0L } ?: uiState.lastSyncedMillis)}"
                        else ->
                            "DELAYED • ${uiState.filters.timeframe.label}"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = if (isScreenerStale) marketColors.signalAmber else marketColors.subtleText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            onClick = {
                                if (onForceSyncNow != null) {
                                    onForceSyncNow()
                                } else {
                                    showSyncDialog = true
                                }
                            },
                            onLongClick = { showSyncDialog = true }
                        )
                        .testTag("cloud_sync_status_button")
                ) {
                    val syncIcon = when {
                        uiState.cloudSyncError != null -> Icons.Rounded.CloudOff
                        uiState.isCloudSynced -> Icons.Rounded.CloudDone
                        else -> Icons.Rounded.CloudSync
                    }
                    val syncTint = when {
                        uiState.cloudSyncError != null -> MaterialTheme.colorScheme.error
                        uiState.isCloudSynced -> marketColors.gain
                        else -> marketColors.subtleText
                    }
                    Icon(
                        imageVector = syncIcon,
                        contentDescription = "Cloud sync status",
                        tint = syncTint,
                        modifier = Modifier.size(15.dp)
                    )
                }

                if (onOpenSettingsSync != null) {
                    IconButton(
                        onClick = onOpenSettingsSync,
                        modifier = Modifier
                            .size(26.dp)
                            .testTag("app_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "App Settings",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onToggleTheme,
                    modifier = Modifier
                        .size(26.dp)
                        .testTag("theme_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = if (isDarkTheme) "Switch to light theme" else "Switch to dark theme",
                        modifier = Modifier.size(15.dp)
                    )
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !uiState.isRefreshing,
                    modifier = Modifier
                        .size(26.dp)
                        .testTag("refresh_market_button")
                ) {
                    if (uiState.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh live NSE quotes",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { showNotificationHistoryDialog = true }
                        .testTag("new_stock_alerts_bell_button")
                ) {
                    val unread = uiState.unreadNewStockAlertCount
                    Icon(
                        imageVector = if (unread > 0) {
                            Icons.Rounded.NotificationsActive
                        } else {
                            Icons.Rounded.NotificationsNone
                        },
                        contentDescription = if (unread > 0) {
                            "$unread unread new stock alerts"
                        } else {
                            "New stock alert notifications"
                        },
                        tint = if (unread > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(15.dp)
                    )
                    if (unread > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.error)
                                .padding(horizontal = 3.dp, vertical = 0.5.dp)
                                .testTag("new_stock_alerts_unread_badge")
                        ) {
                            Text(
                                text = if (unread > 99) "99+" else unread.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.sp,
                                    lineHeight = 9.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onError,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        uiState.actionFeedback?.let { feedback ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = marketColors.gainContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 1.dp)
                    .testTag("action_feedback_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = marketColors.gain,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = feedback,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = marketColors.gain
                    )
                }
            }
        }

        if (uiState.indices.isNotEmpty()) {
            MarketIndicesStrip(
                indices = uiState.indices,
                isMarketOpen = uiState.isMarketOpen,
                isOffline = uiState.isOffline
            )
            Spacer(modifier = Modifier.height(2.dp))
        }

        if (uiState.allStocks.isNotEmpty()) {
            DashboardMarketSentimentBar(stocks = uiState.allStocks)
            Spacer(modifier = Modifier.height(2.dp))
        }

        // Unified Single-Row Navigation: Built-in Tabs | Custom Screeners | + New | Preset Scanners (All Active, Top Gainers, Top Losers, Breakouts, Near Day High, Strong Buy (TS), High FS)
        val orderedSavedScreeners = remember(uiState.savedScreeners) {
            val deduped = uiState.savedScreeners.distinctBy { it.id }
            val (masters, customs) = deduped.partition {
                com.example.domain.indicator.isMasterQualityScreener(it)
            }
            customs + masters
        }
        val visibleBuiltInTabs = remember(uiState.deletedBuiltInTabs) {
            GrowwScreenerTab.entries.filterNot { it in uiState.deletedBuiltInTabs }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("unified_screener_tabs_row")
        ) {
            item(key = "all_screeners_tab") {
                val allSelected = uiState.isAllScreenersSelected
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (allSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (allSelected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    onClick = onSelectAllScreeners,
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("screener_tab_all_screeners")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = if (allSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "All Screeners",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = if (allSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (allSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }

            items(visibleBuiltInTabs, key = { it.name }) { tab ->
                val selected = !uiState.isAllScreenersSelected && !uiState.isAtlasLiveSelected && uiState.activeSavedScreenerId == null && uiState.filters.screenerTab == tab
                val tabDisplayName = uiState.displayNameForTab(tab)
                val builtInAlertId = ScreenerNewStockAlertTracker.builtInAlertId(tab)
                val alertActive = builtInAlertId in uiState.screenerAlertIds
                val tabIcon = when (tab) {
                    GrowwScreenerTab.INTRADAY -> Icons.Rounded.Bolt
                    GrowwScreenerTab.MOST_BOUGHT -> Icons.Rounded.TrendingUp
                    GrowwScreenerTab.MTF_MOST_TRADED -> Icons.Rounded.ShowChart
                    GrowwScreenerTab.VOLUME_SHOCKERS -> Icons.Rounded.LocalFireDepartment
                }
                val isCustomized = uiState.builtInConfigs.containsKey(tab) || (selected && uiState.hasUnsavedChanges)
                Box {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                        ),
                        onClick = { onSelectScreenerTab(tab) },
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("screener_tab_${tab.name.lowercase()}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(
                                start = 7.dp,
                                end = if (selected) 2.dp else 7.dp
                            )
                        ) {
                            Icon(
                                imageVector = tabIcon,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (selected && uiState.hasUnsavedChanges) "$tabDisplayName*" else tabDisplayName,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            if (isCustomized && !selected) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                            if (selected) {
                                IconButton(
                                    onClick = { showFilterSheet = true },
                                    modifier = Modifier
                                        .size(20.dp)
                                        .testTag("edit_tab_${tab.name.lowercase()}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit $tabDisplayName screener",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { expandedBuiltInMenuTab = tab },
                                    modifier = Modifier
                                        .size(20.dp)
                                        .testTag("manage_tab_${tab.name.lowercase()}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Manage $tabDisplayName screener",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = expandedBuiltInMenuTab == tab,
                        onDismissRequest = { expandedBuiltInMenuTab = null }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Edit Conditions") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                expandedBuiltInMenuTab = null
                                showFilterSheet = true
                            },
                            modifier = Modifier.testTag("menu_edit_tab_${tab.name.lowercase()}")
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                expandedBuiltInMenuTab = null
                                renameBuiltInInput = tabDisplayName
                                renameBuiltInTab = tab
                            },
                            modifier = Modifier.testTag("menu_rename_tab_${tab.name.lowercase()}")
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            onClick = {
                                expandedBuiltInMenuTab = null
                                pendingDeleteBuiltInTab = tab
                            },
                            modifier = Modifier.testTag("menu_delete_tab_${tab.name.lowercase()}")
                        )
                        if (uiState.deletedBuiltInTabs.isNotEmpty()) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Restore Prebuilt") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                onClick = {
                                    expandedBuiltInMenuTab = null
                                    onRestoreBuiltInScreeners()
                                },
                                modifier = Modifier.testTag("menu_restore_prebuilt_tabs")
                            )
                        }
                    }
                }
            }

            item(key = "atlas_live_tab") {
                val atlasSelected = !uiState.isAllScreenersSelected && uiState.isAtlasLiveSelected
                val atlasCount = uiState.atlasLiveSymbols.size
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (atlasSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (atlasSelected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    onClick = onSelectAtlasLive,
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("screener_tab_atlas_live")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (atlasCount > 0) marketColors.gain else marketColors.subtleText.copy(alpha = 0.5f)
                                )
                        )
                        Text(
                            text = if (atlasCount > 0) "Atlas Live ($atlasCount)" else "Atlas Live",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = if (atlasSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (atlasSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }

            items(orderedSavedScreeners, key = { it.id }) { saved ->
                val selected = !uiState.isAllScreenersSelected && !uiState.isAtlasLiveSelected && saved.id == uiState.activeSavedScreenerId
                val isMasterChip = com.example.domain.indicator.isMasterQualityScreener(saved)
                val alertActive = !isMasterChip && saved.id in uiState.screenerAlertIds
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                    ),
                    onClick = { onApplySavedScreener(saved) },
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("saved_screener_chip_${saved.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(
                            start = 7.dp,
                            end = if (selected) 2.dp else 7.dp
                        )
                    ) {
                        Icon(
                            imageVector = if (isMasterChip) Icons.Rounded.Star else Icons.Rounded.Bookmark,
                            contentDescription = if (isMasterChip) "Pinned Master Screener" else null,
                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = if (selected && uiState.hasUnsavedChanges) "${saved.name}*" else saved.name,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        if (selected) {
                            IconButton(
                                onClick = { showFilterSheet = true },
                                modifier = Modifier
                                    .size(20.dp)
                                    .testTag("edit_saved_screener_${saved.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit ${saved.name}",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    onClick = {
                        saveDialogIsFreshDefault = true
                        saveDialogName = "My Screener ${uiState.savedScreeners.size + 1}"
                        saveDialogEnableAlert = true
                        showSaveNewDialog = true
                    },
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("new_screener_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "New",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (uiState.deletedBuiltInTabs.isNotEmpty()) {
                item(key = "restore_prebuilt_chip") {
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        onClick = onRestoreBuiltInScreeners,
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("restore_prebuilt_screeners_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 7.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Restore,
                                contentDescription = "Restore deleted prebuilt screeners",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Restore",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        if (uiState.isAllScreenersSelected) {
            AllScreenersDashboardView(
                summaries = uiState.allScreenersSummaries,
                confluenceCounts = uiState.screenerConfluenceCounts,
                onStockClick = onStockClick,
                onToggleAlert = { summary, enabled ->
                    if (enabled && !hasNotificationPermission) {
                        requestNotificationPermissionOrOpenSettings()
                    }
                    onSetSavedScreenerAlert(summary.id, enabled)
                },
                onEditScreener = { summary ->
                    summary.savedScreener?.let(onApplySavedScreener)
                        ?: summary.builtInTab?.let(onSelectScreenerTab)
                    autoAddSubScreenerOnOpen = false
                    showFilterSheet = true
                },
                onAddSubScreener = { summary ->
                    summary.savedScreener?.let(onApplySavedScreener)
                        ?: summary.builtInTab?.let(onSelectScreenerTab)
                    autoAddSubScreenerOnOpen = true
                    showFilterSheet = true
                },
                onExpandScreener = onOpenScreenerFromAllScreeners,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
            return@Column
        }

        if (uiState.openedFromAllScreeners && !uiState.isAtlasLiveSelected) {
            BackHandler { onBackToAllScreeners() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    onClick = onBackToAllScreeners,
                    modifier = Modifier
                        .height(28.dp)
                        .testTag("back_to_all_screeners_chip")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to All Screeners",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "All Screeners",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Compact Search + Edit + Save + Filter Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(31.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        searchFocusRequester.requestFocus()
                        keyboardController?.show()
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 9.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(15.dp)
                    )
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (localSearchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_placeholder),
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.subtleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = localSearchQuery,
                            onValueChange = { typed ->
                                localSearchQuery = typed
                                lastDispatchedQuery = typed
                                onQueryChange(typed)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Search,
                                autoCorrectEnabled = false
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    if (localSearchQuery.trim().length >= 2) {
                                        onSubmitSearchQuery(localSearchQuery)
                                    }
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                }
                            ),
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(searchFocusRequester)
                                .onFocusChanged { focusState ->
                                    isSearchFocused = focusState.isFocused
                                }
                                .testTag("screener_search_input")
                        )
                    }
                    if (uiState.recentSearches.isNotEmpty()) {
                        IconButton(
                            onClick = { showRecentSearchesStrip = !showRecentSearchesStrip },
                            modifier = Modifier
                                .size(22.dp)
                                .testTag("recent_searches_toggle")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = "Recent searches",
                                tint = if (showRecentSearchesStrip || isSearchFocused) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    marketColors.subtleText
                                },
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    if (localSearchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                localSearchQuery = ""
                                lastDispatchedQuery = ""
                                onQueryChange("")
                            },
                            modifier = Modifier
                                .size(22.dp)
                                .testTag("screener_search_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(9.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                onClick = { showFilterSheet = true },
                modifier = Modifier
                    .size(31.dp)
                    .testTag("edit_screener_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit active screener",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (uiState.hasUnsavedChanges) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    1.dp,
                    if (uiState.hasUnsavedChanges) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                ),
                onClick = { onSaveActiveScreener(null) },
                modifier = Modifier
                    .size(31.dp)
                    .testTag("save_screener_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = "Save active screener",
                        tint = if (uiState.hasUnsavedChanges) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (uiState.activeScreenerAlertCount > 0) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    1.dp,
                    if (uiState.activeScreenerAlertCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        marketColors.cardBorder
                    }
                ),
                onClick = { showScreenerAlertsDialog = true },
                modifier = Modifier
                    .size(31.dp)
                    .testTag("screener_alerts_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    BadgedBox(
                        badge = {
                            if (uiState.activeScreenerAlertCount > 0) {
                                Badge {
                                    Text(
                                        text = uiState.activeScreenerAlertCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp)
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (uiState.activeScreenerAlertCount > 0) {
                                Icons.Rounded.NotificationsActive
                            } else {
                                Icons.Rounded.NotificationsNone
                            },
                            contentDescription = "Set alerts for saved screeners",
                            tint = if (uiState.activeScreenerAlertCount > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (uiState.filters.activeFilterCount > 0) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    1.dp,
                    if (uiState.filters.activeFilterCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        marketColors.cardBorder
                    }
                ),
                onClick = { showFilterSheet = true },
                modifier = Modifier
                    .size(31.dp)
                    .testTag("open_filters_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    BadgedBox(
                        badge = {
                            if (uiState.filters.activeFilterCount > 0) {
                                Badge {
                                    Text(
                                        text = uiState.filters.activeFilterCount.toString(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp)
                                    )
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Open screener filters",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        if (!uiState.isAtlasLiveSelected) {
            val activeCustomForBase = uiState.activeCustomScreener
            val isMasterSelected =
                com.example.domain.indicator.isMasterQualityScreener(activeCustomForBase)
            Spacer(modifier = Modifier.height(3.dp))
            if (isMasterSelected) {
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .testTag("master_quality_header_strip")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ACTIVE: ${uiState.qualityUniverseActiveCount} • REMOVED: ${uiState.qualityUniverseDroppedCount}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val dateHint = uiState.qualityUniverseLastScanDateIst
                                .ifBlank { "Pending daily scan" }
                            Text(
                                text = "Pinned Master Pool • $dateHint",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = marketColors.subtleText
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = MaterialTheme.colorScheme.primary,
                            onClick = { if (!uiState.isRefreshingQualityList) onRefreshQualityList() },
                            modifier = Modifier
                                .height(26.dp)
                                .testTag("run_and_save_quality_list_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Run & Save Quality List",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (uiState.isRefreshingQualityList) "Saving…" else "Run & Save Quality List",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            } else {
                val targetBasePoolId = activeCustomForBase?.id
                    ?: ScreenerNewStockAlertTracker.builtInAlertId(uiState.filters.screenerTab)
                val resolvedBasePoolMode = activeCustomForBase?.basePoolMode
                    ?: uiState.builtInConfigs[uiState.filters.screenerTab]?.basePoolMode
                    ?: uiState.filters.basePoolMode
                val usingQualityBase =
                    com.example.domain.model.ScreenerBasePool.normalize(resolvedBasePoolMode) ==
                        com.example.domain.model.ScreenerBasePool.MASTER_QUALITY
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, marketColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .testTag("screener_base_filter_strip")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Base Pool:",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = marketColors.subtleText
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (usingQualityBase) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (usingQualityBase) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                onClick = { onSetScreenerBaseFilter(targetBasePoolId, true) },
                                modifier = Modifier
                                    .height(24.dp)
                                    .testTag("base_filter_quality")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = "Master Quality",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = if (usingQualityBase) FontWeight.Bold else FontWeight.Medium,
                                        color = if (usingQualityBase) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (!usingQualityBase) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (!usingQualityBase) MaterialTheme.colorScheme.primary else marketColors.cardBorder
                                ),
                                onClick = { onSetScreenerBaseFilter(targetBasePoolId, false) },
                                modifier = Modifier
                                    .height(24.dp)
                                    .testTag("base_filter_full")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = "Full Universe",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = if (!usingQualityBase) FontWeight.Bold else FontWeight.Medium,
                                        color = if (!usingQualityBase) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (uiState.recentSearches.isNotEmpty() && (isSearchFocused || showRecentSearchesStrip)) {
            val uniqueRecentSearches = remember(uiState.recentSearches) {
                uiState.recentSearches.distinctBy { it.normalizedKey }
            }
            Spacer(modifier = Modifier.height(3.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("recent_searches_strip")
            ) {
                item(key = "recent_label") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = "Recent",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                items(uniqueRecentSearches, key = { it.normalizedKey }) { entry ->
                    val chipIcon = when (entry.resolvedType()) {
                        SearchHistoryEntryType.STOCK -> Icons.Rounded.ShowChart
                        SearchHistoryEntryType.SCREENER -> Icons.Rounded.Bookmark
                        SearchHistoryEntryType.QUERY -> Icons.Rounded.Search
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, marketColors.cardBorder),
                        onClick = {
                            if (entry.resolvedType() == SearchHistoryEntryType.QUERY) {
                                localSearchQuery = entry.queryText
                                lastDispatchedQuery = entry.queryText
                            }
                            showRecentSearchesStrip = false
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            onSelectRecentSearch(entry)
                        },
                        modifier = Modifier
                            .height(24.dp)
                            .testTag("recent_search_chip_${entry.normalizedKey}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(start = 7.dp, end = 4.dp)
                        ) {
                            Icon(
                                imageVector = chipIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = entry.queryText,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { onDeleteRecentSearch(entry.normalizedKey) },
                                modifier = Modifier
                                    .size(16.dp)
                                    .testTag("recent_search_delete_${entry.normalizedKey}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove ${entry.queryText}",
                                    tint = marketColors.subtleText,
                                    modifier = Modifier.size(10.dp)
                                )
                            }
                        }
                    }
                }
                item(key = "recent_clear_all") {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        onClick = {
                            onClearRecentSearches()
                            showRecentSearchesStrip = false
                        },
                        modifier = Modifier
                            .height(24.dp)
                            .testTag("recent_searches_clear_all")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text(
                                text = "Clear",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = marketColors.subtleText
                            )
                        }
                    }
                }
            }
        }

        if (uiState.isOffline) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = marketColors.signalAmberContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp)
                    .testTag("offline_cache_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = buildString {
                            append("Offline • Showing last synced screener")
                            uiState.cachedScreenerSummary?.let { append(" ($it)") }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.signalAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRefresh,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.retry),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        } else {
            uiState.statusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = marketColors.signalAmberContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.signalAmber,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRefresh,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.retry),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        val (tvDisplayMode, onSelectTvDisplayMode) = rememberPersistedTradingViewMode(
            tabKey = "screener",
            defaultMode = if (uiState.viewMode == ScreenerViewMode.CARDS) {
                TradingViewDisplayMode.CARDS
            } else {
                TradingViewDisplayMode.TABLE
            }
        )

        if (uiState.allStocks.isNotEmpty()) {
            val advancing = remember(uiState.allStocks) { uiState.allStocks.count { it.change >= 0 } }
            val declining = uiState.allStocks.size - advancing
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Adv $advancing",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = marketColors.gain,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Dec $declining",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = marketColors.loss,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "• ${uiState.filteredStocks.size}/${if (uiState.universeStockCount > 0) uiState.universeStockCount else uiState.allStocks.size} (${uiState.filters.matchSummaryBadge})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = marketColors.subtleText
                    )
                }
            }

            TradingViewModeSwitcherBar(
                selectedMode = tvDisplayMode,
                onSelectMode = { mode ->
                    onSelectTvDisplayMode(mode)
                    when (mode) {
                        TradingViewDisplayMode.CARDS -> onSetViewMode(ScreenerViewMode.CARDS)
                        TradingViewDisplayMode.TABLE -> onSetViewMode(ScreenerViewMode.TABLE)
                        else -> Unit
                    }
                },
                tabKey = "screener",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }

        val multiModeItems = remember(uiState.filteredStocks, uiState.matchedGroupsBySymbol, tvDisplayMode) {
            if (tvDisplayMode == TradingViewDisplayMode.CARDS) {
                emptyList()
            } else {
                uiState.filteredStocks.map { stock ->
                    stock.toMultiModeStockItem().copy(
                        matchedGroups = uiState.matchedGroupsBySymbol[stock.metadata.symbol].orEmpty()
                    )
                }
            }
        }

        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Scanning NSE & BSE ${uiState.filters.timeframe.label} quotes & scores…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = marketColors.subtleText
                        )
                    }
                }
            }

            uiState.allStocks.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.ShowChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Unable to load NSE & BSE Intraday Feed",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = uiState.statusMessage ?: "Check your internet connection and retry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.subtleText
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("empty_retry_button")
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }

            uiState.filteredStocks.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No stocks match current screener conditions",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onClearFilters) {
                            Text("Reset Screener Filters")
                        }
                    }
                }
            }

            tvDisplayMode == TradingViewDisplayMode.TABLE -> {
                val syncedTsTimeframe = remember(
                    uiState.activeCustomScreener?.tsTimeframe,
                    uiState.builtInConfigs,
                    uiState.filters.screenerTab
                ) {
                    val raw = uiState.activeCustomScreener?.tsTimeframe
                        ?: uiState.builtInConfigs[uiState.filters.screenerTab]?.tsTimeframe
                    raw?.let { runCatching { ChartTimeframe.valueOf(it) }.getOrNull() }
                }
                TradingViewCompactTable(
                    items = multiModeItems,
                    isPortfolio = false,
                    onStockClick = onStockClick,
                    tabKey = "screener",
                    syncedTsTimeframe = syncedTsTimeframe,
                    onTsTimeframeChanged = onSelectTableTsTimeframe,
                    watchlistSymbols = uiState.watchlistSymbols,
                    onToggleWatchlist = onToggleWatchlist,
                    modifier = Modifier.weight(1f)
                )
            }

            tvDisplayMode == TradingViewDisplayMode.CHARTS -> {
                TradingViewWideChartsList(
                    items = multiModeItems,
                    marketRepository = marketRepository,
                    onStockClick = onStockClick,
                    showEma50And200 = true,
                    modifier = Modifier.weight(1f)
                )
            }

            tvDisplayMode == TradingViewDisplayMode.HEATMAP -> {
                TradingViewCompactHeatmap(
                    items = multiModeItems,
                    isPortfolio = false,
                    onStockClick = onStockClick,
                    modifier = Modifier.weight(1f)
                )
            }

            else -> {
                AdaptiveStockList(
                    stocks = uiState.filteredStocks,
                    matchedGroupsBySymbol = uiState.matchedGroupsBySymbol,
                    screenerTab = uiState.filters.screenerTab,
                    watchlistSymbols = uiState.watchlistSymbols,
                    isWideLayout = isWideLayout,
                    onStockClick = onStockClick,
                    onToggleWatchlist = onToggleWatchlist,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AdaptiveStockList(
    stocks: List<IntradayStock>,
    matchedGroupsBySymbol: Map<String, List<String>>,
    screenerTab: GrowwScreenerTab,
    watchlistSymbols: Set<String>,
    isWideLayout: Boolean,
    onStockClick: (String) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val uniqueStocks = remember(stocks) { stocks.distinctBy { it.metadata.symbol } }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    fun badgeFor(stock: IntradayStock): String? {
        val groups = matchedGroupsBySymbol[stock.metadata.symbol].orEmpty()
        if (groups.isNotEmpty()) return groups.joinToString(" • ")
        return when (screenerTab) {
            GrowwScreenerTab.INTRADAY -> null
            GrowwScreenerTab.MOST_BOUGHT -> stock.metadata.mostBoughtRank.takeIf { it != Int.MAX_VALUE }?.let { "#$it Bought" }
            GrowwScreenerTab.MTF_MOST_TRADED -> stock.metadata.mtfLeverage?.let { "MTF ${it}x" }
            GrowwScreenerTab.VOLUME_SHOCKERS -> "Vol ${Formatters.formatSignedPercent(stock.volumeVsWeekAvgPercent)}"
        }
    }

    if (isWideLayout) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = modifier.fillMaxWidth()
        ) {
            items(
                items = uniqueStocks,
                key = { it.metadata.symbol },
                contentType = { "screener_stock_card" }
            ) { stock ->
                IntradayStockCard(
                    stock = stock,
                    isPinned = stock.metadata.symbol in watchlistSymbols,
                    onClick = { onStockClick(stock.metadata.symbol) },
                    onTogglePin = { onToggleWatchlist(stock.metadata.symbol) },
                    badgeText = badgeFor(stock),
                    compact = true
                )
            }
            item(span = { GridItemSpan(2) }) {
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = modifier
                .fillMaxWidth()
                .testTag("screener_stock_list")
        ) {
            items(
                items = uniqueStocks,
                key = { it.metadata.symbol },
                contentType = { "screener_stock_card" }
            ) { stock ->
                IntradayStockCard(
                    stock = stock,
                    isPinned = stock.metadata.symbol in watchlistSymbols,
                    onClick = { onStockClick(stock.metadata.symbol) },
                    onTogglePin = { onToggleWatchlist(stock.metadata.symbol) },
                    badgeText = badgeFor(stock),
                    compact = true
                )
            }
        }
    }
}
