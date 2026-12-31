package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDropUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.FastLocalStateStore
import com.example.domain.indicator.StockScores
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.MarketColors
import java.util.Locale

enum class FsSubMetric(val menuLabel: String, val shortLabel: String) {
    SCORE("FS Score", "FS"),
    ROE("ROE %", "ROE"),
    ROCE("ROCE %", "ROCE"),
    PE("P/E Ratio", "P/E"),
    PB("P/B Ratio", "P/B"),
    DEBT_EQ("Debt / Equity", "D/E"),
    SALES_GROWTH("Sales Growth %", "Sal%"),
    PROFIT_GROWTH("Profit Growth %", "Prf%"),
    MARKET_CAP("Market Cap (₹Cr)", "MCap"),
    VAL("VAL Subscore", "VAL")
}

enum class MsSubMetric(val menuLabel: String, val shortLabel: String) {
    SCORE("MS Score", "MS"),
    OPM("OPM %", "OPM"),
    NPM("NPM %", "NPM"),
    EBITDA("EBITDA Margin %", "EB%"),
    MARGIN_DELTA("Margin Δ (pp)", "MΔ"),
    OPM_VS_SECTOR("OPM vs Sector", "vsS")
}

enum class RsSubMetric(val menuLabel: String, val shortLabel: String) {
    SCORE("RS Score", "RS"),
    W1("1W", "1W"),
    M1("1M", "1M"),
    M3("3M", "3M"),
    M6("6M", "6M"),
    YTD("YTD", "YTD"),
    Y1("1Y", "1Y"),
    Y3("3Y", "3Y"),
    Y5("5Y", "5Y")
}

enum class SsSubMetric(val menuLabel: String, val shortLabel: String) {
    SCORE("SS Score", "SS"),
    PROMOTER("Promoter %", "Pro%"),
    FII("FII %", "FII%"),
    DII("DII %", "DII%"),
    PUBLIC("Public %", "Pub%"),
    QOQ_CHANGE("QoQ Change (F%)", "QoQ")
}

@Composable
internal fun rememberPersistedFsSubMetric(tabKey: String): Pair<FsSubMetric, (FsSubMetric) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var metric by remember(tabKey) {
        val raw = store.getTableSubMetric("fs", tabKey)
        mutableStateOf(raw?.let { runCatching { FsSubMetric.valueOf(it) }.getOrNull() } ?: FsSubMetric.SCORE)
    }
    val onSelect: (FsSubMetric) -> Unit = remember(tabKey, store) {
        { next ->
            metric = next
            store.saveTableSubMetric("fs", tabKey, next.name)
        }
    }
    return metric to onSelect
}

@Composable
internal fun rememberPersistedMsSubMetric(tabKey: String): Pair<MsSubMetric, (MsSubMetric) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var metric by remember(tabKey) {
        val raw = store.getTableSubMetric("ms", tabKey)
        mutableStateOf(raw?.let { runCatching { MsSubMetric.valueOf(it) }.getOrNull() } ?: MsSubMetric.SCORE)
    }
    val onSelect: (MsSubMetric) -> Unit = remember(tabKey, store) {
        { next ->
            metric = next
            store.saveTableSubMetric("ms", tabKey, next.name)
        }
    }
    return metric to onSelect
}

@Composable
internal fun rememberPersistedRsSubMetric(tabKey: String): Pair<RsSubMetric, (RsSubMetric) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var metric by remember(tabKey) {
        val raw = store.getTableSubMetric("rs", tabKey)
        val parsed = raw?.let { runCatching { RsSubMetric.valueOf(it) }.getOrNull() }
        mutableStateOf(parsed ?: RsSubMetric.SCORE)
    }
    val onSelect: (RsSubMetric) -> Unit = remember(tabKey, store) {
        { next ->
            metric = next
            store.saveTableSubMetric("rs", tabKey, next.name)
        }
    }
    return metric to onSelect
}

@Composable
internal fun rememberPersistedSsSubMetric(tabKey: String): Pair<SsSubMetric, (SsSubMetric) -> Unit> {
    val context = LocalContext.current
    val store = remember(context) { FastLocalStateStore(context.applicationContext) }
    var metric by remember(tabKey) {
        val raw = store.getTableSubMetric("ss", tabKey)
        mutableStateOf(raw?.let { runCatching { SsSubMetric.valueOf(it) }.getOrNull() } ?: SsSubMetric.SCORE)
    }
    val onSelect: (SsSubMetric) -> Unit = remember(tabKey, store) {
        { next ->
            metric = next
            store.saveTableSubMetric("ss", tabKey, next.name)
        }
    }
    return metric to onSelect
}

internal fun resolveFsSubMetricValue(
    metric: FsSubMetric,
    scores: StockScores?,
    fallbackFs: Int? = null,
    fallbackRoe: Double? = null,
    fallbackRoce: Double? = null,
    fallbackPe: Double? = null,
    fallbackPb: Double? = null,
    fallbackDebtEq: Double? = null,
    fallbackSalesGrowth: Double? = null,
    fallbackProfitGrowth: Double? = null,
    fallbackMarketCapCr: Long? = null
): Double? {
    val fm = scores?.fsResult?.metrics
    return when (metric) {
        FsSubMetric.SCORE -> (scores?.fsScore ?: fallbackFs)?.toDouble()
        FsSubMetric.ROE -> (fm?.roePct?.takeIf { it.isFinite() && it != 0.0 && it != 14.0 && it > -100.0 && it < 200.0 })
            ?: fallbackRoe?.takeIf { it.isFinite() }
        FsSubMetric.ROCE -> (fm?.roicPct?.takeIf { it.isFinite() && it > -100.0 && it < 200.0 })
            ?: fallbackRoce?.takeIf { it.isFinite() }
        FsSubMetric.PE -> (fm?.peRatio?.takeIf { it.isFinite() && it > 0.0 && it != 22.0 && it < 400.0 })
            ?: fallbackPe?.takeIf { it.isFinite() && it > 0.0 }
        FsSubMetric.PB -> fallbackPb?.takeIf { it.isFinite() && it > 0.0 }
        FsSubMetric.DEBT_EQ -> fm?.debtToEquity?.takeIf { it.isFinite() }
            ?: fallbackDebtEq?.takeIf { it.isFinite() }
        FsSubMetric.SALES_GROWTH -> (fm?.salesTtmGrowthPct ?: fm?.salesYoyGrowthPct ?: fm?.salesQoqYoyGrowthPct)
            ?.takeIf { it.isFinite() }
            ?: fallbackSalesGrowth?.takeIf { it.isFinite() }
        FsSubMetric.PROFIT_GROWTH -> (fm?.profitTtmGrowthPct ?: fm?.profitYoyGrowthPct ?: fm?.epsTtmGrowthPct ?: fm?.yoyGrowthPct?.takeIf { it != 0.0 })
            ?.takeIf { it.isFinite() }
            ?: fallbackProfitGrowth?.takeIf { it.isFinite() }
        FsSubMetric.MARKET_CAP -> fallbackMarketCapCr?.takeIf { it > 0L }?.toDouble()
        FsSubMetric.VAL -> scores?.valuationSubscore?.toDouble()
    }
}

internal fun resolveMsSubMetricValue(
    metric: MsSubMetric,
    scores: StockScores?,
    fallbackMs: Int? = null,
    fallbackOpm: Double? = null,
    fallbackNpm: Double? = null,
    fallbackEbitda: Double? = null,
    fallbackMarginDelta: Double? = null,
    fallbackOpmVsSector: Double? = null
): Double? {
    val msSum = scores?.msSummary
    val fm = scores?.fsResult?.metrics
    return when (metric) {
        MsSubMetric.SCORE -> (scores?.msScore ?: fallbackMs)?.toDouble()
        MsSubMetric.OPM -> msSum?.opmPct?.takeIf { it.isFinite() }
            ?: fm?.operatingMarginPct?.takeIf { it.isFinite() }
            ?: fallbackOpm?.takeIf { it.isFinite() }
        MsSubMetric.NPM -> msSum?.npmPct?.takeIf { it.isFinite() }
            ?: fm?.netMarginPct?.takeIf { it.isFinite() }
            ?: fallbackNpm?.takeIf { it.isFinite() }
        MsSubMetric.EBITDA -> msSum?.ebitdaMarginPct?.takeIf { it.isFinite() }
            ?: fm?.ebitdaMarginPct?.takeIf { it.isFinite() }
            ?: fallbackEbitda?.takeIf { it.isFinite() }
        MsSubMetric.MARGIN_DELTA -> msSum?.marginDeltaPct?.takeIf { it.isFinite() }
            ?: fallbackMarginDelta?.takeIf { it.isFinite() }
        MsSubMetric.OPM_VS_SECTOR -> msSum?.opmVsSectorPct?.takeIf { it.isFinite() }
            ?: fallbackOpmVsSector?.takeIf { it.isFinite() }
    }
}

internal fun resolveRsSubMetricValue(
    metric: RsSubMetric,
    scores: StockScores?,
    fallbackRs: Int? = null,
    fallbackYtd: Double? = null,
    fallback3Y: Double? = null,
    fallback5Y: Double? = null
): Double? {
    val rsSum = scores?.rsSummary
    return when (metric) {
        RsSubMetric.SCORE -> (scores?.rsScore ?: fallbackRs)?.toDouble()
        RsSubMetric.W1 -> rsSum?.return1W?.takeIf { it.isFinite() }
        RsSubMetric.M1 -> rsSum?.return1M?.takeIf { it.isFinite() }
        RsSubMetric.M3 -> rsSum?.return3M?.takeIf { it.isFinite() }
        RsSubMetric.M6 -> rsSum?.return6M?.takeIf { it.isFinite() }
        RsSubMetric.YTD -> fallbackYtd?.takeIf { it.isFinite() }
        RsSubMetric.Y1 -> rsSum?.return1Y?.takeIf { it.isFinite() }
        RsSubMetric.Y3 -> rsSum?.return3Y?.takeIf { it.isFinite() } ?: fallback3Y?.takeIf { it.isFinite() }
        RsSubMetric.Y5 -> rsSum?.return5Y?.takeIf { it.isFinite() } ?: fallback5Y?.takeIf { it.isFinite() }
    }
}

internal fun resolveSsSubMetricValue(
    metric: SsSubMetric,
    scores: StockScores?,
    fallbackSs: Int? = null,
    fallbackFPct: Double? = null
): Double? {
    val ssSum = scores?.ssSummary
    return when (metric) {
        SsSubMetric.SCORE -> (scores?.ssScore ?: fallbackSs)?.toDouble()
        SsSubMetric.PROMOTER -> ssSum?.promoterLatestPct?.takeIf { it.isFinite() }
        SsSubMetric.FII -> ssSum?.fiiLatestPct?.takeIf { it.isFinite() }
        SsSubMetric.DII -> ssSum?.diiLatestPct?.takeIf { it.isFinite() }
        SsSubMetric.PUBLIC -> ssSum?.publicLatestPct?.takeIf { it.isFinite() }
        SsSubMetric.QOQ_CHANGE -> ssSum?.pdfQoqPct?.takeIf { it.isFinite() }
            ?: fallbackFPct?.takeIf { it.isFinite() }
    }
}

internal fun formatFsSubMetric(metric: FsSubMetric, value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    return when (metric) {
        FsSubMetric.SCORE, FsSubMetric.VAL -> value.toInt().toString()
        FsSubMetric.ROE, FsSubMetric.ROCE -> String.format(Locale.US, "%.1f%%", value)
        FsSubMetric.PE, FsSubMetric.PB, FsSubMetric.DEBT_EQ -> String.format(Locale.US, "%.1f", value)
        FsSubMetric.SALES_GROWTH, FsSubMetric.PROFIT_GROWTH -> Formatters.formatSignedPercent(value)
        FsSubMetric.MARKET_CAP -> formatCompactMarketCapCr(value)
    }
}

internal fun formatCompactMarketCapCr(mcapCr: Double): String = when {
    mcapCr >= 100_000.0 -> String.format(Locale.US, "%.1fL", mcapCr / 100_000.0)
    mcapCr >= 1_000.0 -> String.format(Locale.US, "%.1fk", mcapCr / 1_000.0)
    else -> String.format(Locale.US, "%.0f", mcapCr)
}

internal fun formatMsSubMetric(metric: MsSubMetric, value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    return when (metric) {
        MsSubMetric.SCORE -> value.toInt().toString()
        MsSubMetric.OPM, MsSubMetric.NPM, MsSubMetric.EBITDA -> String.format(Locale.US, "%.1f%%", value)
        MsSubMetric.MARGIN_DELTA, MsSubMetric.OPM_VS_SECTOR -> String.format(Locale.US, "%+.1f", value)
    }
}

internal fun formatRsSubMetric(metric: RsSubMetric, value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    return when (metric) {
        RsSubMetric.SCORE -> value.toInt().toString()
        else -> formatReturnPercent(value)
    }
}

internal fun formatSsSubMetric(metric: SsSubMetric, value: Double?): String {
    if (value == null || !value.isFinite()) return "—"
    return when (metric) {
        SsSubMetric.SCORE -> value.toInt().toString()
        SsSubMetric.PROMOTER, SsSubMetric.FII, SsSubMetric.DII, SsSubMetric.PUBLIC ->
            String.format(Locale.US, "%.1f%%", value)
        SsSubMetric.QOQ_CHANGE -> Formatters.formatSignedPercent(value)
    }
}

internal fun colorForSubMetric(
    value: Double?,
    isScore: Boolean,
    isSigned: Boolean,
    marketColors: MarketColors
): Color {
    if (value == null || !value.isFinite()) return marketColors.subtleText
    return when {
        isScore -> compactScoreColor(value.toInt(), marketColors)
        isSigned -> when {
            value > 0.0 -> marketColors.gain
            value < 0.0 -> marketColors.loss
            else -> marketColors.subtleText
        }
        else -> marketColors.gain.copy(alpha = 0.9f)
    }
}

@Composable
internal fun <T> SubMetricHeaderDropdown(
    headerLabel: String,
    active: Boolean,
    ascending: Boolean,
    accentColor: Color,
    entries: List<T>,
    selectedEntry: T,
    menuLabelOf: (T) -> String,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    onToggleSort: () -> Unit,
    onSelectEntry: (T) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var expanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.CenterEnd
    ) {
        Row(
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .clickable { expanded = true }
                .padding(horizontal = 2.dp, vertical = 4.dp)
                .testTag("${testTagPrefix}_header")
        ) {
            Text(
                text = headerLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold
                ),
                color = accentColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = "Select $headerLabel metric",
                tint = accentColor,
                modifier = Modifier.size(13.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "Sort by ${menuLabelOf(selectedEntry)} ${if (active && ascending) "↑" else "↓"}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = if (active && ascending) Icons.Rounded.ArrowDropUp else Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = if (active) MaterialTheme.colorScheme.primary else marketColors.subtleText
                    )
                },
                onClick = {
                    onToggleSort()
                    expanded = false
                },
                modifier = Modifier.testTag("${testTagPrefix}_sort_action")
            )
            HorizontalDivider()
            entries.forEach { entry ->
                val isSel = entry == selectedEntry
                DropdownMenuItem(
                    text = {
                        Text(
                            text = menuLabelOf(entry),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    trailingIcon = if (isSel) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        onSelectEntry(entry)
                        expanded = false
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_opt_${menuLabelOf(entry).lowercase(Locale.US).replace(" ", "_").replace("/", "_")}")
                )
            }
        }
    }
}
