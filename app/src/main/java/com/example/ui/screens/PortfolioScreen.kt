package com.example.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.QuoteHub
import com.example.data.repository.TechnicalScoreHub
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.indicator.ExtractedPdfStock
import com.example.domain.indicator.UnmatchedPdfRow
import com.example.domain.model.HoldingSortField
import com.example.domain.model.IntradayStock
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PortfolioPdfDocument
import com.example.ui.components.EditHoldingDialog
import com.example.ui.components.Formatters
import com.example.ui.components.PortfolioAllocationRiskCard
import com.example.ui.components.PortfolioHoldingCard
import com.example.ui.components.PortfolioMarketPulseCard
import com.example.ui.components.PortfolioMultiPeriodPnlCard
import com.example.ui.components.PortfolioSummaryAndAiReviewCard
import com.example.ui.components.UnifiedStockAnalyzeSheet
import com.example.domain.indicator.PortfolioAnalyticsSnapshot
import com.example.domain.indicator.PortfolioBenchmarkOption
import com.example.ui.viewmodel.QuickAiUiState
import com.example.ui.components.StockSortBar
import com.example.ui.components.TradingViewCompactHeatmap
import com.example.ui.components.TradingViewCompactTable
import com.example.ui.components.TradingViewDisplayMode
import com.example.ui.components.TradingViewModeSwitcherBar
import com.example.ui.components.TradingViewWideChartsList
import com.example.ui.components.rememberPersistedTradingViewMode
import com.example.ui.components.scoreColors
import com.example.ui.components.toMultiModeStockItem
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.PdfExtractionPreviewState
import com.example.ui.viewmodel.PortfolioUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PortfolioScreen(
    uiState: PortfolioUiState,
    watchlistSymbols: Set<String>,
    onSearchQueryChange: (String) -> Unit,
    onAddStock: (IntradayStock) -> Unit,
    onUpdateHolding: (symbol: String, quantity: Double, avgBuyPrice: Double) -> Unit,
    onRemoveHolding: (String) -> Unit,
    onAnalyzeStockAi: (IntradayStock) -> Unit,
    onReviewPortfolioAi: () -> Unit,
    onOpenStockChart: (String) -> Unit,
    onToggleWatchlist: (String) -> Unit,
    onBrowseScreener: () -> Unit,
    onClearActionFeedback: () -> Unit,
    onImportPortfolio: (String) -> Unit = {},
    onBuildExportCsv: () -> String = { "" },
    onBuildExportTickers: () -> String = { "" },
    onUploadPdf: (Uri) -> Unit = {},
    onDeletePdf: (String) -> Unit = {},
    onSelectSortField: (HoldingSortField) -> Unit = {},
    onExtractPdfStocks: (PortfolioPdfDocument) -> Unit = {},
    onToggleExtractedPdfStock: (String) -> Unit = {},
    onSelectAllExtractedPdfStocks: (Boolean) -> Unit = {},
    onAddExtractedPdfStocks: (Boolean) -> Unit = {},
    onAssignManualPdfSymbol: (String, IntradayStock) -> Unit = { _, _ -> },
    onDismissPdfExtractionPreview: () -> Unit = {},
    onAnalyzeStockSwot: (IntradayStock, Boolean) -> Unit = { _, _ -> },
    onOpenSettingsSync: (() -> Unit)? = null,
    marketRepository: com.example.data.repository.MarketRepository? = null,
    portfolioAnalytics: PortfolioAnalyticsSnapshot? = null,
    quickAiStates: Map<String, QuickAiUiState> = emptyMap(),
    onSelectBenchmark: (PortfolioBenchmarkOption) -> Unit = {},
    onRunQuickAi: (String) -> Unit = {},
    onRiskFreeRateChanged: (Double) -> Unit = {},
    dataSaverEnabled: Boolean = false,
    onToggleDataSaver: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var editingHolding by remember { mutableStateOf<PortfolioHolding?>(null) }
    var viewingPdf by remember { mutableStateOf<PortfolioPdfDocument?>(null) }
    var showPdfManagerDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var analyzeSymbol by remember { mutableStateOf<String?>(null) }
    var localTransferFeedback by remember { mutableStateOf<String?>(null) }

    // Synchronous local TextFieldValue prevents async ViewModel filtering of 5,000+ stocks
    // from dropping characters, resetting cursor position, or breaking IME composition.
    var searchFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            TextFieldValue(
                text = uiState.searchQuery,
                selection = TextRange(uiState.searchQuery.length)
            )
        )
    }
    var lastDispatchedQuery by remember { mutableStateOf(uiState.searchQuery) }
    val pendingDispatchedQueries = remember { ArrayDeque<String>() }
    val searchFocusRequester = remember { FocusRequester() }

    fun dispatchSearchQuery(newValue: TextFieldValue) {
        searchFieldValue = newValue
        val newText = newValue.text
        if (newText != lastDispatchedQuery) {
            lastDispatchedQuery = newText
            pendingDispatchedQueries.addLast(newText)
            while (pendingDispatchedQueries.size > 32) {
                pendingDispatchedQueries.removeFirst()
            }
            onSearchQueryChange(newText)
        }
    }

    fun clearSearchInput(hideKeyboard: Boolean = true) {
        searchFieldValue = TextFieldValue(text = "", selection = TextRange.Zero)
        lastDispatchedQuery = ""
        pendingDispatchedQueries.clear()
        if (uiState.searchQuery.isNotEmpty()) {
            pendingDispatchedQueries.addLast("")
        }
        onSearchQueryChange("")
        if (hideKeyboard) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
    }

    LaunchedEffect(uiState.searchQuery) {
        val emitted = uiState.searchQuery
        if (emitted == searchFieldValue.text) {
            pendingDispatchedQueries.clear()
            lastDispatchedQuery = emitted
        } else {
            val matchIndex = pendingDispatchedQueries.indexOf(emitted)
            if (matchIndex >= 0) {
                // Stale in-flight emission from earlier keystroke — discard without overwriting local input
                repeat(matchIndex + 1) {
                    if (pendingDispatchedQueries.isNotEmpty()) {
                        pendingDispatchedQueries.removeFirst()
                    }
                }
            } else if (pendingDispatchedQueries.isEmpty()) {
                // Genuine external update to searchQuery
                searchFieldValue = TextFieldValue(
                    text = emitted,
                    selection = TextRange(emitted.length)
                )
                lastDispatchedQuery = emitted
            }
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onUploadPdf(uri)
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }
            }.fold(
                onSuccess = { text ->
                    if (!text.isNullOrBlank()) {
                        showImportDialog = false
                        onImportPortfolio(text)
                    } else {
                        localTransferFeedback = "Selected file is empty."
                    }
                },
                onFailure = {
                    localTransferFeedback = "Could not read selected file."
                }
            )
        }
    }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val csv = onBuildExportCsv()
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                }
            }.fold(
                onSuccess = {
                    showExportDialog = false
                    localTransferFeedback = "Exported portfolio CSV (${uiState.holdings.size} stocks)"
                },
                onFailure = {
                    localTransferFeedback = "Failed to write CSV file."
                }
            )
        }
    }

    LaunchedEffect(uiState.actionFeedback) {
        if (uiState.actionFeedback != null) {
            delay(2800L)
            onClearActionFeedback()
        }
    }

    LaunchedEffect(localTransferFeedback) {
        if (localTransferFeedback != null) {
            delay(2800L)
            localTransferFeedback = null
        }
    }

    editingHolding?.let { target ->
        EditHoldingDialog(
            holding = target,
            onDismiss = { editingHolding = null },
            onSave = { qty, buyPrice ->
                onUpdateHolding(target.symbol, qty, buyPrice)
                editingHolding = null
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // Ultra-Compact Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.nav_portfolio),
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (uiState.universeCount > 0) {
                        Text(
                            text = "• ${uiState.universeCount} NSE & BSE",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val isMarketOpenNow = com.example.util.MarketHoursUtil.isIndianMarketOpen()
                    val latestPortfolioTs = remember(uiState.holdings) {
                        uiState.holdings.maxOfOrNull { it.stock?.lastUpdatedMillis ?: 0L } ?: 0L
                    }
                    val statusAgeMs = if (latestPortfolioTs > 0L) {
                        (System.currentTimeMillis() - latestPortfolioTs).coerceAtLeast(0L)
                    } else Long.MAX_VALUE
                    val isLiveFresh = isMarketOpenNow && latestPortfolioTs > 0L && statusAgeMs < 30_000L
                    val statusClock = remember(latestPortfolioTs) {
                        if (latestPortfolioTs <= 0L) ""
                        else try {
                            SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                                timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                            }.format(Date(latestPortfolioTs))
                        } catch (_: Throwable) {
                            ""
                        }
                    }
                    val statusLabel = when {
                        !isMarketOpenNow -> if (statusClock.isNotEmpty()) "CLOSED • ${statusClock.take(5)}" else "CLOSED"
                        isLiveFresh -> "LIVE • $statusClock IST"
                        statusClock.isNotEmpty() -> "CACHED • ${statusClock.take(5)}"
                        else -> "CACHED"
                    }
                    val statusFg = when {
                        isLiveFresh -> marketColors.gain
                        !isMarketOpenNow -> marketColors.subtleText
                        else -> marketColors.signalAmber
                    }
                    val statusBg = when {
                        isLiveFresh -> marketColors.gain.copy(alpha = 0.14f)
                        !isMarketOpenNow -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        else -> marketColors.signalAmber.copy(alpha = 0.14f)
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = statusBg,
                        modifier = Modifier.testTag("portfolio_live_status_pill")
                    ) {
                        Text(
                            text = statusLabel,
                            style = TabularPriceStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                            color = statusFg,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (onToggleDataSaver != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (!dataSaverEnabled) marketColors.gain.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                            border = BorderStroke(
                                0.6.dp,
                                if (!dataSaverEnabled) marketColors.gain.copy(alpha = 0.45f)
                                else marketColors.cardBorder
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onToggleDataSaver(!dataSaverEnabled) }
                                .testTag("portfolio_live_saver_toggle")
                        ) {
                            Text(
                                text = if (!dataSaverEnabled) "LIVE" else "SAVER",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = if (!dataSaverEnabled) marketColors.gain else marketColors.subtleText,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (uiState.isCloudSynced) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = marketColors.gainContainer
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDone,
                                    contentDescription = "Cloud synced",
                                    tint = marketColors.gain,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text(
                                    text = "Synced",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = marketColors.gain,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    if (onOpenSettingsSync != null) {
                        IconButton(
                            onClick = onOpenSettingsSync,
                            modifier = Modifier
                                .size(24.dp)
                                .testTag("portfolio_app_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "App Settings",
                                tint = marketColors.subtleText,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .testTag("portfolio_import_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = "Import stocks to portfolio",
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Import CSV",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                    )
                }
                FilledTonalButton(
                    onClick = { showExportDialog = true },
                    enabled = uiState.holdings.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .testTag("portfolio_export_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = "Export portfolio CSV",
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Export CSV",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                    )
                }
                FilledTonalButton(
                    onClick = {
                        if (uiState.attachedPdfs.isEmpty()) {
                            pdfPickerLauncher.launch(arrayOf("application/pdf"))
                        } else {
                            showPdfManagerDialog = true
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .testTag("portfolio_upload_pdf_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureAsPdf,
                        contentDescription = "Upload PDF to portfolio",
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (uiState.attachedPdfs.isEmpty()) {
                            "Upload PDF"
                        } else {
                            "Upload PDF (${uiState.attachedPdfs.size})"
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Compact Search Bar
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search stock universe",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(14.dp)
                    )
                    BasicTextField(
                        value = searchFieldValue,
                        onValueChange = { updated -> dispatchSearchQuery(updated) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }
                        ),
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { innerTextField ->
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (searchFieldValue.text.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.portfolio_search_placeholder),
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .focusRequester(searchFocusRequester)
                            .testTag("portfolio_search_input")
                    )
                    if (searchFieldValue.text.isNotEmpty()) {
                        IconButton(
                            onClick = { clearSearchInput(hideKeyboard = true) },
                            modifier = Modifier
                                .size(22.dp)
                                .testTag("portfolio_search_clear")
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

            uiState.cloudSyncError?.let { syncErr ->
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = syncErr,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = marketColors.loss
                )
            }

            val bannerText = localTransferFeedback ?: uiState.actionFeedback
            bannerText?.let { feedback ->
                Spacer(modifier = Modifier.height(3.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = marketColors.gainContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_feedback_banner")
                ) {
                    Text(
                        text = feedback,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = marketColors.gain,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Universe Search Results Panel when user types a query
        val activeSearchText = searchFieldValue.text
        if (activeSearchText.isNotBlank()) {
            UniverseSearchResultsPanel(
                query = activeSearchText,
                results = uiState.searchResults,
                isMarketLoading = uiState.isMarketLoading,
                isSearching = uiState.searchQuery.trim() != activeSearchText.trim() || uiState.isSearchingRemote,
                portfolioSymbols = uiState.portfolioSymbols,
                onAddStock = { stock ->
                    onAddStock(stock)
                    clearSearchInput(hideKeyboard = true)
                },
                onOpenStockChart = { symbol ->
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    onOpenStockChart(symbol)
                },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (uiState.holdings.isEmpty()) {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize()
            ) {
                item(key = "portfolio_empty_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountBalanceWallet,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.empty_portfolio_title),
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.empty_portfolio_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = marketColors.subtleText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 340.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = { showImportDialog = true },
                                modifier = Modifier.testTag("empty_portfolio_import_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Import CSV / Tickers")
                            }
                            TextButton(
                                onClick = onBrowseScreener,
                                modifier = Modifier.testTag("portfolio_browse_screener_button")
                            ) {
                                Text("Browse Screener")
                            }
                        }
                    }
                }
            }
        } else {
            val (viewMode, onSelectViewMode) = rememberPersistedTradingViewMode(
                tabKey = "portfolio",
                defaultMode = TradingViewDisplayMode.CARDS
            )
            val multiModeItems = remember(uiState.holdings) {
                uiState.holdings.map { it.toMultiModeStockItem() }
            }

            TradingViewModeSwitcherBar(
                selectedMode = viewMode,
                onSelectMode = onSelectViewMode,
                tabKey = "portfolio",
                showPulseMode = true,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )

            when (viewMode) {
                TradingViewDisplayMode.TABLE -> {
                    TradingViewCompactTable(
                        items = multiModeItems,
                        isPortfolio = true,
                        onStockClick = onOpenStockChart,
                        tabKey = "portfolio",
                        onAnalyzeClick = { sym -> analyzeSymbol = sym },
                        onDeleteStock = onRemoveHolding,
                        watchlistSymbols = watchlistSymbols,
                        onToggleWatchlist = onToggleWatchlist,
                        modifier = Modifier.weight(1f)
                    )
                }
                TradingViewDisplayMode.CHARTS -> {
                    TradingViewWideChartsList(
                        items = multiModeItems,
                        marketRepository = marketRepository,
                        onStockClick = onOpenStockChart,
                        showEma50And200 = true,
                        showSupportResistanceToggle = true,
                        isPriorityLive = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                TradingViewDisplayMode.PULSE -> {
                    PortfolioMarketPulseCard(
                        holdings = uiState.holdings,
                        watchlistSymbols = watchlistSymbols,
                        defaultExpanded = true,
                        isFullTab = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                TradingViewDisplayMode.HEATMAP -> {
                    TradingViewCompactHeatmap(
                        items = multiModeItems,
                        isPortfolio = true,
                        collapsibleHeaderTitle = "Portfolio Heatmap",
                        onStockClick = onOpenStockChart,
                        modifier = Modifier.weight(1f)
                    )
                }
                TradingViewDisplayMode.CARDS -> {
                    val localStore = remember(context) { com.example.data.local.FastLocalStateStore(context.applicationContext) }
                    LaunchedEffect(localStore) {
                        val savedRf = localStore.getRiskFreeRatePct()
                        if (kotlin.math.abs(savedRf - (portfolioAnalytics?.riskFreeRatePct ?: 6.5)) > 0.01) {
                            onRiskFreeRateChanged(savedRf)
                        }
                    }
                    com.example.ui.components.TradingViewUnifiedCardsList(
                        items = multiModeItems,
                        isPortfolio = true,
                        onStockClick = onOpenStockChart,
                        tabKey = "portfolio",
                        onAnalyzeClick = { sym -> analyzeSymbol = sym },
                        onDeleteStock = onRemoveHolding,
                        watchlistSymbols = watchlistSymbols,
                        onToggleWatchlist = onToggleWatchlist,
                        headerContent = {
                            item(key = "portfolio_summary_card", contentType = "portfolio_summary") {
                                PortfolioSummaryAndAiReviewCard(
                                    uiState = uiState,
                                    onReviewPortfolioAi = onReviewPortfolioAi
                                )
                            }
                            item(key = "portfolio_period_pnl_card", contentType = "portfolio_period_pnl") {
                                PortfolioMultiPeriodPnlCard(uiState = uiState)
                            }
                            item(key = "portfolio_allocation_risk_card", contentType = "portfolio_allocation_risk") {
                                PortfolioAllocationRiskCard(
                                    holdings = uiState.holdings,
                                    analytics = portfolioAnalytics,
                                    portfolioAiState = uiState.portfolioAiState,
                                    onSelectBenchmark = onSelectBenchmark,
                                    onReviewPortfolioAi = onReviewPortfolioAi,
                                    onAnalyzeSymbol = { sym -> analyzeSymbol = sym },
                                    onRiskFreeRateChanged = { nextRf ->
                                        localStore.saveRiskFreeRatePct(nextRf)
                                        onRiskFreeRateChanged(nextRf)
                                    }
                                )
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("portfolio_holdings_list")
                    )
                }
            }
        }
    }

    if (showImportDialog) {
        ImportPortfolioDialog(
            onDismiss = { showImportDialog = false },
            onChooseFile = {
                openDocumentLauncher.launch(
                    arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "*/*")
                )
            },
            onConfirmImport = { raw ->
                showImportDialog = false
                onImportPortfolio(raw)
            }
        )
    }

    if (showExportDialog) {
        ExportPortfolioDialog(
            stockCount = uiState.holdings.size,
            onDismiss = { showExportDialog = false },
            onSaveCsvFile = {
                val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
                    timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                }.format(Date())
                createCsvLauncher.launch("grow_portfolio_$stamp.csv")
            },
            onShareCsv = {
                val csv = onBuildExportCsv()
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Grow Portfolio Export (${uiState.holdings.size} stocks)")
                    putExtra(Intent.EXTRA_TEXT, csv)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share Portfolio CSV"))
                showExportDialog = false
            },
            onCopyCsv = {
                copyTextToClipboard(context, "Grow Portfolio CSV", onBuildExportCsv())
                showExportDialog = false
                localTransferFeedback = "Copied full portfolio CSV to clipboard"
            },
            onCopyTickers = {
                copyTextToClipboard(context, "Portfolio Tickers", onBuildExportTickers())
                showExportDialog = false
                localTransferFeedback = "Copied Screener.in ticker list to clipboard"
            }
        )
    }

    if (showPdfManagerDialog) {
        PortfolioPdfManagerDialog(
            pdfs = uiState.attachedPdfs,
            onDismiss = { showPdfManagerDialog = false },
            onUploadNew = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
            onViewPdf = { doc ->
                showPdfManagerDialog = false
                viewingPdf = doc
            },
            onExtractStocks = { doc ->
                showPdfManagerDialog = false
                onExtractPdfStocks(doc)
            },
            onDeletePdf = onDeletePdf
        )
    }

    viewingPdf?.let { pdfDoc ->
        PortfolioPdfViewerModal(
            document = pdfDoc,
            onDismiss = { viewingPdf = null }
        )
    }

    uiState.pdfExtractionPreview?.let { previewState ->
        PdfExtractedStocksDialog(
            previewState = previewState,
            onToggleStock = onToggleExtractedPdfStock,
            onSelectAll = onSelectAllExtractedPdfStocks,
            onAddSelected = { onAddExtractedPdfStocks(false) },
            onAddAll = { onAddExtractedPdfStocks(true) },
            onAssignManualSymbol = onAssignManualPdfSymbol,
            onDismiss = onDismissPdfExtractionPreview
        )
    }

    analyzeSymbol?.let { sym ->
        val normKey = com.example.data.local.AiStockCacheStore.normalizeKey(sym)
        val holdingUi = uiState.holdings.firstOrNull {
            it.holding.symbol.equals(sym, ignoreCase = true) ||
                com.example.data.local.AiStockCacheStore.normalizeKey(it.holding.symbol) == normKey
        }
        val row = portfolioAnalytics?.rowsBySymbol?.get(sym.uppercase())
            ?: portfolioAnalytics?.valuationRows?.firstOrNull {
                com.example.data.local.AiStockCacheStore.normalizeKey(it.symbol) == normKey
            }
        if (row != null) {
            val relRow = portfolioAnalytics?.relativePerformanceRows?.firstOrNull {
                com.example.data.local.AiStockCacheStore.normalizeKey(it.symbol) == normKey
            }
            UnifiedStockAnalyzeSheet(
                row = row,
                ltp = holdingUi?.stock?.lastPrice,
                changePct = holdingUi?.stock?.changePercent,
                pnlPct = holdingUi?.pnlPercent,
                quickAiState = quickAiStates[normKey] ?: QuickAiUiState.Idle(),
                onRunQuickAi = { onRunQuickAi(sym) },
                onOpenChart = onOpenStockChart,
                onDismiss = { analyzeSymbol = null },
                relativeRow = relRow,
                lastUpdatedMillis = holdingUi?.stock?.lastUpdatedMillis ?: 0L,
                isFromCache = holdingUi?.stock?.isFromCache ?: true,
                exchangeTimestampMillis = holdingUi?.stock?.exchangeTimestampMillis ?: 0L
            )
        } else {
            analyzeSymbol = null
        }
    }
    }
}

@Composable
private fun ModalCardOverlay(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    BackHandler(onBack = onDismiss)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        Box(
            modifier = Modifier
                .padding(20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectTapGestures { /* Consume taps inside modal card so scrim does not dismiss */ }
                }
        ) {
            content()
        }
    }
}

@Composable
private fun ImportPortfolioDialog(
    onDismiss: () -> Unit,
    onChooseFile: () -> Unit,
    onConfirmImport: (String) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var rawText by remember { mutableStateOf("") }

    ModalCardOverlay(onDismiss = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("portfolio_import_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(20.dp)
            ) {
                Text(
                    text = "Import Portfolio",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Upload a Screener.in / Grow CSV file, or paste tickers (RELIANCE, TCS, HDFCBANK) or SYMBOL, QTY, BUY_PRICE rows.",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText
                )

                OutlinedButton(
                    onClick = onChooseFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_import_file_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Choose .csv / .txt File")
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Paste Screener.in CSV or Tickers") },
                    placeholder = { Text("RELIANCE, TCS, INFY", maxLines = 1) },
                    singleLine = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(116.dp)
                        .testTag("portfolio_import_text_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirmImport(rawText) },
                        enabled = rawText.isNotBlank(),
                        modifier = Modifier.testTag("portfolio_import_confirm_button")
                    ) {
                        Text("Import Stocks")
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportPortfolioDialog(
    stockCount: Int,
    onDismiss: () -> Unit,
    onSaveCsvFile: () -> Unit,
    onShareCsv: () -> Unit,
    onCopyCsv: () -> Unit,
    onCopyTickers: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    ModalCardOverlay(onDismiss = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("portfolio_export_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(20.dp)
            ) {
                Text(
                    text = "Export Portfolio",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$stockCount holding(s) • Includes Qty, Avg Buy, LTP, P&L, Multi-Timeframe TS (1m–Weekly) & FS metrics.",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText
                )

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onSaveCsvFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_export_save_csv_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save CSV File")
                }

                FilledTonalButton(
                    onClick = onShareCsv,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_export_share_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share CSV")
                }

                OutlinedButton(
                    onClick = onCopyCsv,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_export_copy_csv_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy Full CSV")
                }

                OutlinedButton(
                    onClick = onCopyTickers,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_export_copy_tickers_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy Tickers (Screener.in format)")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
private fun UniverseSearchResultsPanel(
    query: String,
    results: List<IntradayStock>,
    isMarketLoading: Boolean,
    isSearching: Boolean = false,
    portfolioSymbols: Set<String>,
    onAddStock: (IntradayStock) -> Unit,
    onOpenStockChart: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_search_results")
    ) {
        when {
            isMarketLoading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Loading NSE & BSE stock universe...",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                }
            }
            isSearching && results.isEmpty() -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Searching \"$query\"...",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                }
            }
            results.isEmpty() -> {
                Text(
                    text = "No matching stock found for \"$query\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = marketColors.subtleText,
                    modifier = Modifier.padding(14.dp)
                )
            }
            else -> {
                val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(
                        items = results,
                        key = { it.metadata.symbol },
                        contentType = { "portfolio_search_row" }
                    ) { stock ->
                        val isAdded = stock.metadata.symbol.uppercase() in portfolioSymbols
                        val isPos = stock.change >= 0
                        val deltaColor = if (isPos) marketColors.gain else marketColors.loss
                        val hubTs = TechnicalScoreHub.resolve(hubScores, stock.metadata.symbol, "15m")
                            ?: TechnicalScoreHub.resolve(hubScores, stock.metadata.symbol, "1D")
                        val effTsScore = hubTs?.score ?: stock.technicals.technicalScore
                        val effTsRating = hubTs?.scoreRating ?: stock.technicals.technicalRating
                        val (tsColor, tsBg) = scoreColors(effTsRating, marketColors)
                        val (fsColor, fsBg) = scoreColors(stock.fundamentalSummary.fundamentalRating, marketColors)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAddStock(stock) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("portfolio_suggestion_${stock.metadata.ticker}")
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = stock.metadata.ticker,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = stock.metadata.exchange,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = marketColors.subtleText,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                    Surface(shape = RoundedCornerShape(4.dp), color = tsBg) {
                                        Text(
                                            text = "TS $effTsScore · ${effTsRating.shortCode}",
                                            style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = tsColor,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                    Surface(shape = RoundedCornerShape(4.dp), color = fsBg) {
                                        Text(
                                            text = "FS ${stock.fundamentalSummary.fundamentalScore}",
                                            style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = fsColor,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${stock.metadata.companyName} • ${stock.metadata.sector}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Text(
                                    text = Formatters.formatInr(stock.lastPrice),
                                    style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = Formatters.formatSignedPercent(stock.changePercent),
                                    style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                    color = deltaColor
                                )
                            }

                            if (isAdded) {
                                FilledTonalButton(
                                    onClick = { onAddStock(stock) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("portfolio_add_${stock.metadata.ticker}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "In portfolio",
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Added", maxLines = 1, fontSize = 11.sp)
                                }
                            } else {
                                Button(
                                    onClick = { onAddStock(stock) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("portfolio_add_${stock.metadata.ticker}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Add ${stock.metadata.ticker} to portfolio",
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Add", maxLines = 1, fontSize = 11.sp)
                                }
                            }
                        }
                        HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PortfolioPdfManagerDialog(
    pdfs: List<PortfolioPdfDocument>,
    onDismiss: () -> Unit,
    onUploadNew: () -> Unit,
    onViewPdf: (PortfolioPdfDocument) -> Unit,
    onExtractStocks: (PortfolioPdfDocument) -> Unit,
    onDeletePdf: (String) -> Unit
) {
    val marketColors = LocalMarketColors.current
    ModalCardOverlay(onDismiss = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("portfolio_pdf_manager_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Portfolio PDFs (${pdfs.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close PDF dialog",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Button(
                    onClick = onUploadNew,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .testTag("portfolio_pdf_upload_new_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Upload New PDF", style = MaterialTheme.typography.labelLarge)
                }

                if (pdfs.isEmpty()) {
                    Text(
                        text = "No PDFs attached yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = marketColors.subtleText
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                    ) {
                        items(pdfs, key = { it.id }) { pdf ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
                                onClick = { onViewPdf(pdf) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("portfolio_pdf_item_${pdf.id}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 4.dp)
                                    ) {
                                        Text(
                                            text = pdf.fileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pdf.pageCount}p • ${formatPdfSize(pdf.fileSizeBytes)} • ${Formatters.formatUpdatedTime(pdf.addedAtMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = marketColors.subtleText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = { onExtractStocks(pdf) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(30.dp)
                                            .testTag("portfolio_pdf_extract_${pdf.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FindInPage,
                                            contentDescription = "Extract stocks from ${pdf.fileName}",
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("Extract", style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(
                                        onClick = { onViewPdf(pdf) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(30.dp)
                                            .testTag("portfolio_pdf_view_${pdf.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Visibility,
                                            contentDescription = "View ${pdf.fileName}",
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("View", style = MaterialTheme.typography.labelSmall)
                                    }
                                    IconButton(
                                        onClick = { onDeletePdf(pdf.id) },
                                        modifier = Modifier
                                            .size(30.dp)
                                            .testTag("portfolio_pdf_delete_${pdf.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete ${pdf.fileName}",
                                            tint = marketColors.loss,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfExtractedStocksDialog(
    previewState: PdfExtractionPreviewState,
    onToggleStock: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onAddSelected: () -> Unit,
    onAddAll: () -> Unit,
    onAssignManualSymbol: (String, IntradayStock) -> Unit,
    onDismiss: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var pickingSymbolForRow by remember { mutableStateOf<UnmatchedPdfRow?>(null) }

    val availableStocks = remember(previewState.extractedStocks) {
        previewState.extractedStocks.filterNot { it.alreadyInPortfolio }
    }
    val selectedAvailableCount = remember(previewState.extractedStocks, previewState.selectedSymbols) {
        previewState.extractedStocks.count {
            !it.alreadyInPortfolio && it.stock.metadata.symbol in previewState.selectedSymbols
        }
    }
    val allAvailableSelected = availableStocks.isNotEmpty() && selectedAvailableCount == availableStocks.size
    val hasAnyRows = previewState.extractedStocks.isNotEmpty() || previewState.unmatchedRows.isNotEmpty()

    ModalCardOverlay(onDismiss = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .testTag("portfolio_pdf_extraction_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FindInPage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PDF Import Preview",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            previewState.document?.fileName?.let { name ->
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = marketColors.subtleText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("portfolio_pdf_extract_close_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close extracted stocks dialog",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                when {
                    previewState.isExtracting -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Scanning PDF & verifying NSE/BSE symbols...",
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.subtleText
                            )
                        }
                    }
                    !hasAnyRows -> {
                        Text(
                            text = previewState.errorMessage
                                ?: "No verified NSE/BSE stocks were found in this PDF.",
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.subtleText
                        )
                        if (previewState.unverifiedSkippedCount > 0) {
                            Text(
                                text = "${previewState.unverifiedSkippedCount} unverified symbol(s) ignored.",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.loss
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("portfolio_pdf_extract_close_button")
                            ) {
                                Text("Close")
                            }
                        }
                    }
                    else -> {
                        val summaryParts = buildList {
                            if (previewState.extractedStocks.isNotEmpty()) {
                                add("${previewState.extractedStocks.size} verified")
                            }
                            if (previewState.unmatchedRows.isNotEmpty()) {
                                add("${previewState.unmatchedRows.size} needs symbol")
                            }
                        }.joinToString(" • ")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = summaryParts,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (previewState.unmatchedRows.isNotEmpty()) marketColors.signalAmber else marketColors.gain
                                )
                                if (previewState.unverifiedSkippedCount > 0) {
                                    Text(
                                        text = "${previewState.unverifiedSkippedCount} unverified symbol(s) ignored",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText
                                    )
                                }
                            }
                            if (availableStocks.isNotEmpty()) {
                                TextButton(
                                    onClick = { onSelectAll(!allAvailableSelected) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("portfolio_pdf_select_all_button")
                                ) {
                                    Text(
                                        text = if (allAvailableSelected) "Clear" else "Select All",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }

                        // Compact Import Preview Table header
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Symbol",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = marketColors.subtleText,
                                    modifier = Modifier.weight(1.35f)
                                )
                                Text(
                                    text = "Qty",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.55f)
                                )
                                Text(
                                    text = "Avg. Rate",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.8f)
                                )
                                Text(
                                    text = "Invested",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.85f)
                                )
                            }
                        }

                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 310.dp)
                                .testTag("portfolio_pdf_extracted_list")
                        ) {
                            items(
                                items = previewState.extractedStocks,
                                key = { it.stock.metadata.symbol }
                            ) { item ->
                                ExtractedPdfStockRow(
                                    item = item,
                                    isSelected = !item.alreadyInPortfolio &&
                                        item.stock.metadata.symbol in previewState.selectedSymbols,
                                    onToggle = { onToggleStock(item.stock.metadata.symbol) }
                                )
                            }

                            if (previewState.unmatchedRows.isNotEmpty()) {
                                item(key = "unmatched_header") {
                                    Text(
                                        text = "Assign Symbol Manually",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = marketColors.signalAmber,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 2.dp)
                                    )
                                }
                                items(
                                    items = previewState.unmatchedRows,
                                    key = { it.id }
                                ) { row ->
                                    UnmatchedPdfStockRow(
                                        row = row,
                                        onPickSymbol = { pickingSymbolForRow = row }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onDismiss,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("portfolio_pdf_extract_close_button")
                            ) {
                                Text("Close")
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            if (availableStocks.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = onAddAll,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("portfolio_pdf_extract_add_all_button")
                                ) {
                                    Text("All (${availableStocks.size})", maxLines = 1, fontSize = 11.sp)
                                }
                            }
                            Button(
                                onClick = onAddSelected,
                                enabled = selectedAvailableCount > 0,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("portfolio_pdf_extract_add_selected_button")
                            ) {
                                Text("Confirm Import ($selectedAvailableCount)", maxLines = 1, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    pickingSymbolForRow?.let { targetRow ->
        PdfSymbolPickerDialog(
            row = targetRow,
            universe = previewState.availableUniverse,
            onSelectStock = { selected ->
                onAssignManualSymbol(targetRow.id, selected)
                pickingSymbolForRow = null
            },
            onDismiss = { pickingSymbolForRow = null }
        )
    }
}

private fun formatPdfQty(qty: Double): String {
    return if (qty % 1.0 == 0.0) {
        qty.toLong().toString()
    } else {
        Formatters.formatNumber(qty, 2)
    }
}

@Composable
private fun ExtractedPdfStockRow(
    item: ExtractedPdfStock,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val ticker = item.stock.metadata.ticker
    val invested = item.investedValue ?: (item.suggestedQuantity * item.suggestedAvgBuyPrice)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (item.alreadyInPortfolio) 0.2f else 0.35f),
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else marketColors.cardBorder.copy(alpha = 0.7f)
        ),
        onClick = { if (!item.alreadyInPortfolio) onToggle() },
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_pdf_extract_row_$ticker")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1.35f)
            ) {
                Checkbox(
                    checked = isSelected || item.alreadyInPortfolio,
                    onCheckedChange = null,
                    enabled = !item.alreadyInPortfolio,
                    modifier = Modifier
                        .size(22.dp)
                        .testTag("portfolio_pdf_extract_checkbox_$ticker")
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = ticker,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.alignmentVerified) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Qty and Avg Rate cross-checked with Invested Value",
                                tint = marketColors.gain,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    val metaText = when {
                        item.alreadyInPortfolio -> "In Portfolio"
                        !item.isin.isNullOrBlank() -> item.isin
                        else -> item.matchedBy
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (item.alreadyInPortfolio) marketColors.gain else marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                text = formatPdfQty(item.suggestedQuantity),
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.weight(0.55f)
            )
            Text(
                text = Formatters.formatInr(item.suggestedAvgBuyPrice),
                style = TabularPriceStyle.copy(fontSize = 10.5.sp),
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.weight(0.8f)
            )
            Text(
                text = Formatters.formatInr(invested),
                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.weight(0.85f)
            )
        }
    }
}

@Composable
private fun UnmatchedPdfStockRow(
    row: UnmatchedPdfRow,
    onPickSymbol: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    val subtitle = buildList {
        row.sectorHint?.takeIf { it.isNotBlank() }?.let { add(it) }
        row.rawScripName?.takeIf { it.isNotBlank() }?.let { add(it) }
        row.isin?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.firstOrNull() ?: row.reason

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = marketColors.signalAmberContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, marketColors.signalAmber.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_pdf_unmatched_row_${row.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1.35f)) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = marketColors.signalAmberContainer
                    ) {
                        Text(
                            text = "Needs Symbol",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.signalAmber,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Text(
                    text = formatPdfQty(row.quantity),
                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.weight(0.55f)
                )
                Text(
                    text = Formatters.formatInr(row.avgBuyPrice),
                    style = TabularPriceStyle.copy(fontSize = 10.5.sp),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.weight(0.8f)
                )
                Text(
                    text = Formatters.formatInr(row.investedValue),
                    style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.weight(0.85f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val ltpNote = row.ltp?.let { "LTP ${Formatters.formatInr(it)}" } ?: row.reason
                Text(
                    text = ltpNote,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = marketColors.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = onPickSymbol,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("portfolio_pdf_pick_symbol_${row.id}")
                ) {
                    Text("Pick Symbol", fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PdfSymbolPickerDialog(
    row: UnmatchedPdfRow,
    universe: List<IntradayStock>,
    onSelectStock: (IntradayStock) -> Unit,
    onDismiss: () -> Unit
) {
    val marketColors = LocalMarketColors.current
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(query, universe) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            universe.take(40)
        } else {
            universe.filter { stock ->
                stock.metadata.ticker.lowercase().contains(q) ||
                    stock.metadata.companyName.lowercase().contains(q) ||
                    stock.metadata.symbol.lowercase().contains(q)
            }.take(40)
        }
    }

    ModalCardOverlay(onDismiss = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("portfolio_pdf_symbol_picker_dialog")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Pick NSE/BSE Symbol",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val rowHint = buildString {
                            append("Qty ${formatPdfQty(row.quantity)} • Avg ${Formatters.formatInr(row.avgBuyPrice)}")
                            row.ltp?.let { append(" • LTP ${Formatters.formatInr(it)}") }
                        }
                        Text(
                            text = rowHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close symbol picker",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                row.sectorHint?.takeIf { it.isNotBlank() }?.let { sector ->
                    Text(
                        text = "Sector: $sector",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search ticker or company...", fontSize = 12.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("portfolio_pdf_symbol_picker_search")
                )

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    items(items = filtered, key = { it.metadata.symbol }) { stock ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            onClick = { onSelectStock(stock) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("portfolio_pdf_symbol_option_${stock.metadata.ticker}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${stock.metadata.ticker} (${stock.metadata.exchange})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = stock.metadata.companyName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = marketColors.subtleText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = Formatters.formatInr(stock.lastPrice),
                                    style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(key = "empty_search") {
                            Text(
                                text = "No matching NSE/BSE symbol found.",
                                style = MaterialTheme.typography.bodySmall,
                                color = marketColors.subtleText,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortfolioPdfViewerModal(
    document: PortfolioPdfDocument,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val marketColors = LocalMarketColors.current

    val holder = remember(document.localFilePath) {
        runCatching {
            val file = File(document.localFilePath)
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            Triple(pfd, renderer, null as String?)
        }.getOrElse { err ->
            Triple(null, null, err.localizedMessage ?: "Unable to open PDF file.")
        }
    }
    val renderMutex = remember(document.localFilePath) { Mutex() }

    DisposableEffect(document.localFilePath, holder) {
        onDispose {
            runCatching { holder.second?.close() }
            runCatching { holder.first?.close() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .pointerInput(Unit) { detectTapGestures { } }
            .testTag("portfolio_pdf_viewer_modal")
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, marketColors.cardBorder),
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = document.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val count = holder.second?.pageCount ?: document.pageCount
                            Text(
                                text = "$count page(s) • ${formatPdfSize(document.fileSizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("pdf_viewer_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close PDF viewer"
                        )
                    }
                }
                HorizontalDivider(color = marketColors.cardBorder)

                val renderer = holder.second
                val openError = holder.third
                if (renderer == null || openError != null) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                            .testTag("pdf_viewer_error")
                    ) {
                        Text(
                            text = openError ?: "Unable to render PDF.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = marketColors.loss,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("pdf_viewer_pages_list")
                    ) {
                        items(renderer.pageCount, key = { idx -> idx }) { pageIndex ->
                            val bitmapState by produceState<Bitmap?>(
                                initialValue = null,
                                key1 = document.localFilePath,
                                key2 = pageIndex
                            ) {
                                value = withContext(Dispatchers.IO) {
                                    renderMutex.withLock {
                                        runCatching {
                                            renderer.openPage(pageIndex).use { page ->
                                                val targetWidth = 1080
                                                val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                                                val targetHeight = (targetWidth * aspect).toInt().coerceAtLeast(1)
                                                val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                                                bmp.eraseColor(android.graphics.Color.WHITE)
                                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                                bmp
                                            }
                                        }.getOrNull()
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, marketColors.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pdf_viewer_page_$pageIndex")
                            ) {
                                val bmp = bitmapState
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Page ${pageIndex + 1} of ${document.fileName}",
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                                    )
                                } else {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(220.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatPdfSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
