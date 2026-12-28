package com.example.ui.components

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.repository.TechnicalScoreHub
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import com.example.domain.indicator.UnifiedScoreEngine
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.FundamentalScoreEngine
import com.example.domain.model.AiFundamentalAnalysis
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DataFreshnessInfo
import com.example.domain.model.DataFreshnessLevel
import com.example.domain.model.IndicatorSignalRow
import com.example.domain.model.IndicatorVote
import com.example.domain.model.IntradayStock
import com.example.domain.model.NewsFeedSourceType
import com.example.domain.model.NewsSentiment
import com.example.domain.model.NewsSentimentSummary
import com.example.domain.model.OtherFinancialMetrics
import com.example.domain.model.PnlGrowthRow
import com.example.domain.model.PriceAlertType
import com.example.domain.model.ReturnScoreSummary
import com.example.domain.model.ScoreRating
import com.example.domain.model.ShareholdingPatternData
import com.example.domain.model.ShareholdingScoreSummary
import com.example.domain.model.StockDeepFinancialData
import com.example.domain.model.StockPriceAlert
import com.example.domain.model.TechnicalIndicatorBreakdown
import com.example.domain.model.TechnicalSummary
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.AiFundamentalUiState
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun DataFreshnessBadge(
    freshness: DataFreshnessInfo,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val (fg, bg) = when (freshness.level) {
        DataFreshnessLevel.REAL_TIME -> marketColors.gain to marketColors.gainContainer
        DataFreshnessLevel.DELAYED -> marketColors.signalAmber to marketColors.signalAmberContainer
        DataFreshnessLevel.STALE -> marketColors.loss to marketColors.lossContainer
    }
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = bg,
        modifier = modifier.testTag("data_freshness_badge")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = "${freshness.label} • ${freshness.detail}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PriceAlertsSectionCard(
    ticker: String,
    currentPrice: Double,
    alerts: List<StockPriceAlert>,
    hasNotificationPermission: Boolean,
    feedbackMessage: String?,
    onOpenCreateDialog: () -> Unit,
    onToggleAlert: (String) -> Unit,
    onRearmAlert: (String) -> Unit,
    onDeleteAlert: (String) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onDismissFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val activeCount = alerts.count { it.isEnabled && !it.isTriggered }
    var expanded by rememberSaveable("price_alerts_expanded_$ticker") { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("price_alerts_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                        .testTag("price_alerts_expand_toggle")
                ) {
                    Icon(
                        imageVector = if (activeCount > 0) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = null,
                        tint = if (activeCount > 0) MaterialTheme.colorScheme.primary else marketColors.subtleText,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Price Alerts ($activeCount active)",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (alerts.isEmpty()) "No alerts set • Tap arrow to expand"
                            else "${alerts.size} configured • Tap arrow to ${if (expanded) "collapse" else "view"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Price Alerts" else "Expand Price Alerts",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = onOpenCreateDialog,
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("add_price_alert_button")
                ) {
                    Text("+ Set Alert", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!hasNotificationPermission) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = marketColors.signalAmberContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onRequestNotificationPermission)
                        .testTag("notification_permission_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Allow notifications to receive instant Buy/Sell alerts",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = marketColors.signalAmber,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Enable",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            color = marketColors.signalAmber
                        )
                    }
                }
            }

            feedbackMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = marketColors.gainContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismissFeedback)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = marketColors.gain,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (alerts.isNotEmpty()) {
                HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.5f))
                alerts.forEach { alert ->
                    val isBuy = alert.alertType == PriceAlertType.BUY
                    val typeColor = if (isBuy) marketColors.gain else marketColors.loss
                    val typeBg = if (isBuy) marketColors.gainContainer else marketColors.lossContainer
                    val cmpText = if (isBuy) "<=" else ">="
                    val distPct = if (currentPrice > 0.0) ((alert.targetPrice - currentPrice) / currentPrice) * 100.0 else 0.0

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(shape = RoundedCornerShape(5.dp), color = typeBg) {
                                Text(
                                    text = if (isBuy) "BUY" else "SELL",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                    color = typeColor,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "$cmpText ${Formatters.formatInr(alert.targetPrice)}",
                                    style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                )
                                val sub = when {
                                    alert.isTriggered -> {
                                        val hit = alert.triggeredPrice ?: alert.targetPrice
                                        "Triggered @ ${Formatters.formatInr(hit)}"
                                    }
                                    else -> "${Formatters.formatSignedPercent(distPct)} from LTP"
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (alert.isTriggered) marketColors.signalAmber else marketColors.subtleText
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (alert.isTriggered) {
                                TextButton(
                                    onClick = { onRearmAlert(alert.id) },
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text("Re-arm", style = MaterialTheme.typography.labelSmall)
                                }
                            } else {
                                Switch(
                                    checked = alert.isEnabled,
                                    onCheckedChange = { onToggleAlert(alert.id) }
                                )
                            }
                            IconButton(
                                onClick = { onDeleteAlert(alert.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete price alert",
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
fun CreatePriceAlertDialog(
    ticker: String,
    currentPrice: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double, PriceAlertType) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var alertType by rememberSaveable { mutableStateOf(PriceAlertType.BUY) }
    var priceText by rememberSaveable(currentPrice) {
        val defaultTarget = if (currentPrice > 0.0) currentPrice * 0.98 else 0.0
        mutableStateOf(
            if (defaultTarget > 0.0) String.format(Locale.US, "%.2f", defaultTarget) else ""
        )
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Set Price Alert • $ticker",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Current LTP: ${Formatters.formatInr(currentPrice)}",
                    style = TabularPriceStyle.copy(fontSize = 12.sp),
                    color = marketColors.subtleText
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PriceAlertType.entries.forEach { type ->
                        val selected = alertType == type
                        FilterChip(
                            selected = selected,
                            onClick = {
                                alertType = type
                                if (currentPrice > 0.0) {
                                    val suggested = if (type == PriceAlertType.BUY) currentPrice * 0.98 else currentPrice * 1.02
                                    priceText = String.format(Locale.US, "%.2f", suggested)
                                }
                            },
                            label = {
                                Text(
                                    text = type.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("alert_type_${type.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = alertType.conditionDescription,
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText
                )

                OutlinedTextField(
                    value = priceText,
                    onValueChange = {
                        priceText = it
                        validationError = null
                    },
                    label = { Text("Target Price (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = validationError != null,
                    supportingText = validationError?.let { err -> { Text(err) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alert_price_input")
                )

                if (currentPrice > 0.0) {
                    val offsets = if (alertType == PriceAlertType.BUY) {
                        listOf(-1.0, -2.0, -5.0, -10.0)
                    } else {
                        listOf(1.0, 2.0, 5.0, 10.0)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        offsets.forEach { pct ->
                            val lbl = if (pct > 0) "+${pct.toInt()}%" else "${pct.toInt()}%"
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                onClick = {
                                    val valTarget = currentPrice * (1.0 + pct / 100.0)
                                    priceText = String.format(Locale.US, "%.2f", valTarget)
                                    validationError = null
                                }
                            ) {
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = priceText.trim().toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
                        validationError = "Enter a valid price greater than 0"
                    } else {
                        onConfirm(parsed, alertType)
                    }
                },
                modifier = Modifier.testTag("confirm_price_alert_button")
            ) {
                Text("Arm Alert")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun TechnicalScoreBreakdownCard(
    stock: IntradayStock?,
    technicals: TechnicalSummary,
    breakdown: TechnicalIndicatorBreakdown?,
    livePrice: Double,
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("ts_expanded_${stock?.metadata?.symbol ?: "ts"}") {
        mutableStateOf(initiallyExpanded)
    }
    var showBreakdown by rememberSaveable("ts_breakdown_${stock?.metadata?.symbol ?: "ts"}") {
        mutableStateOf(false)
    }
    val hubScores by TechnicalScoreHub.scores.collectAsStateWithLifecycle()
    val symId = stock?.metadata?.symbol.orEmpty()
    val hubHeader = if (symId.isNotEmpty()) {
        TechnicalScoreHub.resolve(hubScores, symId, ChartTimeframe.M15)
            ?: TechnicalScoreHub.resolve(hubScores, symId, ChartTimeframe.D1)
    } else null
    val tsScore = hubHeader?.score ?: technicals.technicalScore
    val tsRating = hubHeader?.scoreRating ?: technicals.technicalRating
    val tsRsi = hubHeader?.rsi ?: technicals.rsi14
    val tsMacdBullish = hubHeader?.isMacdBullish ?: technicals.isMacdBullish
    val (tsColor, tsBg) = scoreColors(tsRating, marketColors)
    val briefSubtitle = remember(tsRsi, tsMacdBullish, breakdown, expanded) {
        buildString {
            append("RSI ")
            append(String.format(Locale.US, "%.1f", tsRsi))
            append(" • MACD ")
            append(if (tsMacdBullish) "Bull" else "Bear")
            if (breakdown != null) {
                val totalBuy = breakdown.oscBuyCount + breakdown.maBuyCount
                val totalSell = breakdown.oscSellCount + breakdown.maSellCount
                append(" • B $totalBuy / S $totalSell")
            } else if (!expanded) {
                append(" • Tap to expand")
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("compact_ts_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("ts_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Technical Score (TS)",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = briefSubtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(shape = RoundedCornerShape(6.dp), color = tsBg) {
                        Text(
                            text = "$tsScore/100 • ${tsRating.label}",
                            style = TabularPriceStyle.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = tsColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) {
                            "Collapse Technical Score details"
                        } else {
                            "Expand Technical Score details"
                        },
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp)
                        .testTag("ts_expanded_content")
                ) {
                    if (stock != null && stock.technicalsByTimeframe.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            ChartTimeframe.entries.forEach { tf ->
                                val hubTf = TechnicalScoreHub.resolve(hubScores, symId, tf)
                                val tfTech = stock.technicalsByTimeframe[tf] ?: technicals
                                val cellScore = hubTf?.score ?: tfTech.technicalScore
                                val cellRating = hubTf?.scoreRating ?: tfTech.technicalRating
                                val (c, bg) = scoreColors(cellRating, marketColors)
                                Surface(shape = RoundedCornerShape(6.dp), color = bg) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = tf.label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = marketColors.subtleText,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Text(
                                            text = "$cellScore ${cellRating.shortCode}",
                                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = c,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(7.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val rsiSub = when {
                            technicals.rsi14 >= 70.0 -> "Overbought"
                            technicals.rsi14 >= 55.0 -> "Bullish"
                            technicals.rsi14 <= 35.0 -> "Oversold"
                            else -> "Neutral"
                        }
                        val rsiColor = when {
                            technicals.rsi14 >= 70.0 -> marketColors.loss
                            technicals.rsi14 >= 55.0 || technicals.rsi14 <= 35.0 -> marketColors.gain
                            else -> marketColors.subtleText
                        }
                        CompactCell(
                            label = "RSI (14)",
                            value = String.format(Locale.US, "%.1f", technicals.rsi14),
                            sub = rsiSub,
                            subColor = rsiColor,
                            modifier = Modifier.weight(1f)
                        )
                        CompactCell(
                            label = "VWAP",
                            value = Formatters.formatNumber(technicals.vwap, 1),
                            sub = if (livePrice >= technicals.vwap) "Above" else "Below",
                            subColor = if (livePrice >= technicals.vwap) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        CompactCell(
                            label = "MACD",
                            value = String.format(Locale.US, "%.2f", technicals.macdLine),
                            sub = if (technicals.isMacdBullish) "Bullish" else "Bearish",
                            subColor = if (technicals.isMacdBullish) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                        CompactCell(
                            label = "Vol 1W%",
                            value = Formatters.formatSignedPercent(stock?.volumeVsWeekAvgPercent ?: 0.0),
                            sub = Formatters.formatVolume(stock?.volume ?: 0L),
                            subColor = if ((stock?.volumeVsWeekAvgPercent ?: 0.0) >= 0) marketColors.gain else marketColors.loss,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(
                        color = marketColors.cardBorder.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 6.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PivotValue("S2", technicals.pivots.s2, marketColors.loss)
                        PivotValue("S1", technicals.pivots.s1, marketColors.loss)
                        PivotValue("P", technicals.pivots.pivot, MaterialTheme.colorScheme.primary)
                        PivotValue("R1", technicals.pivots.r1, marketColors.gain)
                        PivotValue("R2", technicals.pivots.r2, marketColors.gain)
                    }

                    if (breakdown != null) {
                        HorizontalDivider(
                            color = marketColors.cardBorder.copy(alpha = 0.5f),
                            modifier = Modifier.padding(vertical = 6.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showBreakdown = !showBreakdown }
                                .testTag("ts_breakdown_toggle"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Osc: B ${breakdown.oscBuyCount} • N ${breakdown.oscNeutralCount} • S ${breakdown.oscSellCount}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "MAs: B ${breakdown.maBuyCount} • N ${breakdown.maNeutralCount} • S ${breakdown.maSellCount}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = if (showBreakdown) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle indicator breakdown",
                                tint = marketColors.subtleText,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(visible = showBreakdown) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                                    .testTag("ts_indicator_breakdown_table"),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IndicatorGroupBlock("Oscillators", breakdown.oscillators)
                                Spacer(modifier = Modifier.height(4.dp))
                                IndicatorGroupBlock("Moving Averages", breakdown.movingAverages)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IndicatorGroupBlock(
    title: String,
    rows: List<IndicatorSignalRow>
) {
    val marketColors = LocalMarketColors.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
        color = marketColors.subtleText
    )
    rows.chunked(2).forEach { pair ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            pair.forEach { row ->
                val (fg, bg) = when (row.vote) {
                    IndicatorVote.BUY -> marketColors.gain to marketColors.gainContainer
                    IndicatorVote.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
                    IndicatorVote.SELL -> marketColors.loss to marketColors.lossContainer
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.name,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = marketColors.subtleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = row.valueText,
                                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                maxLines = 1
                            )
                        }
                        Surface(shape = RoundedCornerShape(4.dp), color = bg) {
                            Text(
                                text = row.vote.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = fg,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
            if (pair.size == 1) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun FundamentalScore16PointCard(
    stock: IntradayStock,
    pnlRows: List<PnlGrowthRow> = emptyList(),
    isLoadingFinancials: Boolean = false,
    sourceNote: String? = null,
    aiFundamentalState: AiFundamentalUiState = AiFundamentalUiState.Idle,
    initiallyExpanded: Boolean = false,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val fm = stock.fundamentalSummary.metrics
    val mergedRows = remember(pnlRows, fm) {
        buildUnifiedFsGrowthRows(pnlRows = pnlRows, fm = fm)
    }
    val unifiedScores by UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
    val fsResult = remember(stock.metadata.symbol, stock.fundamentalSummary, pnlRows, mergedRows, unifiedScores) {
        if (pnlRows.isEmpty()) {
            UnifiedScoreEngine.resolve(unifiedScores, stock.metadata.symbol)?.fsResult
                ?: FundamentalScoreEngine.calculate(fm)
        } else {
            val revRow = mergedRows.getOrNull(0)
            val opRow = mergedRows.getOrNull(1)
            val patRow = mergedRows.getOrNull(2)
            val epsRow = mergedRows.getOrNull(3)
            FundamentalScoreEngine.calculate(
                fm.copy(
                    salesQoqGrowthPct = revRow?.qoqPct,
                    salesQoqYoyGrowthPct = revRow?.qoyPct,
                    salesTtmGrowthPct = revRow?.ttmYoyPct,
                    salesYoyGrowthPct = revRow?.yoyPct,
                    ebitdaQoqGrowthPct = opRow?.qoqPct,
                    ebitdaQoqYoyGrowthPct = opRow?.qoyPct,
                    ebitdaTtmGrowthPct = opRow?.ttmYoyPct,
                    ebitdaYoyGrowthPct = opRow?.yoyPct,
                    profitQoqGrowthPct = patRow?.qoqPct,
                    profitQoqYoyGrowthPct = patRow?.qoyPct,
                    profitTtmGrowthPct = patRow?.ttmYoyPct,
                    profitYoyGrowthPct = patRow?.yoyPct,
                    epsQoqGrowthPct = epsRow?.qoqPct,
                    epsQoqYoyGrowthPct = epsRow?.qoyPct,
                    epsTtmGrowthPct = epsRow?.ttmYoyPct,
                    epsYoyGrowthPct = epsRow?.yoyPct
                )
            )
        }
    }
    val fs = fsResult.summary
    val (targetFsColor, targetFsBg) = scoreColors(fs.fundamentalRating, marketColors)
    var animatedTargetScore by remember { mutableStateOf(0) }
    LaunchedEffect(stock.metadata.symbol, fs.fundamentalScore) {
        animatedTargetScore = fs.fundamentalScore
    }
    val displayedFsScore by animateIntAsState(
        targetValue = animatedTargetScore,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "fs_score_count_up"
    )
    val fsColor by animateColorAsState(
        targetValue = targetFsColor,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "fs_color_transition"
    )
    val fsBg by animateColorAsState(
        targetValue = targetFsBg,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "fs_bg_transition"
    )
    val tierLabel = fsResult.tierLabel
    var expanded by rememberSaveable("fs_expanded_${stock.metadata.symbol}") {
        mutableStateOf(initiallyExpanded)
    }
    val aiVerdict = (aiFundamentalState as? AiFundamentalUiState.Success)
        ?.analysis?.overallVerdict?.takeIf { it.isNotBlank() }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("compact_fs_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            // Brief FS Score + AI Verdict Header with Dropdown Expand Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("fs_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Fundamental Score (FS)",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val briefSub = buildString {
                        append("Tier: $tierLabel")
                        if (aiVerdict != null) {
                            append(" • AI: ")
                            append(aiVerdict)
                        } else if (!expanded) {
                            append(" • Tap to expand")
                        }
                    }
                    AnimatedContent(
                        targetState = briefSub,
                        transitionSpec = {
                            (fadeIn(tween(300)) + scaleIn(tween(300), initialScale = 0.94f)) togetherWith
                                (fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.94f))
                        },
                        label = "fs_tier_label_transition"
                    ) { subText ->
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isLoadingFinancials) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = fsBg) {
                        AnimatedContent(
                            targetState = fs.fundamentalRating.label,
                            transitionSpec = {
                                (fadeIn(tween(260)) + scaleIn(tween(260), initialScale = 0.92f)) togetherWith
                                    (fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.92f))
                            },
                            label = "fs_rating_transition"
                        ) { ratingText ->
                            Text(
                                text = "$displayedFsScore/100 • $ratingText",
                                style = TabularPriceStyle.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = fsColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Fundamental Growth Table" else "Expand Fundamental Growth Table",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp)
                        .testTag("fs_growth_compact_box")
                ) {
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
                        border = BorderStroke(0.6.dp, marketColors.cardBorder.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                            // Exact 4-column growth layout: Metric | QOQ | QOY | TTM | YOY
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 5.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Metric",
                                    style = TableHeaderStyle(),
                                    color = marketColors.subtleText,
                                    modifier = Modifier.weight(1.25f),
                                    maxLines = 1
                                )
                                Text(
                                    text = "QOQ",
                                    style = TableHeaderStyle(),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("fs_col_qoq"),
                                    maxLines = 1
                                )
                                Text(
                                    text = "QOY",
                                    style = TableHeaderStyle(),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("fs_col_qoy"),
                                    maxLines = 1
                                )
                                Text(
                                    text = "TTM",
                                    style = TableHeaderStyle(),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("fs_col_ttm"),
                                    maxLines = 1
                                )
                                Text(
                                    text = "YOY",
                                    style = TableHeaderStyle(),
                                    color = marketColors.subtleText,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("fs_col_yoy"),
                                    maxLines = 1
                                )
                            }

                            mergedRows.forEachIndexed { idx, row ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 5.dp, vertical = 5.dp)
                                        .testTag(row.rowTestTag),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = row.shortLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1.25f)
                                    )
                                    SignedPctCell(value = row.qoqPct, missingText = "—", modifier = Modifier.weight(1f))
                                    SignedPctCell(value = row.qoyPct, missingText = "—", modifier = Modifier.weight(1f))
                                    SignedPctCell(value = row.ttmYoyPct, missingText = "—", modifier = Modifier.weight(1f))
                                    SignedPctCell(value = row.yoyPct, missingText = "—", modifier = Modifier.weight(1f))
                                }
                                if (idx < mergedRows.lastIndex) {
                                    HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.3f))
                                }
                            }
                        }
                    }

                    sourceNote?.takeIf { it.isNotBlank() }?.let { src ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = src,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private data class CompactFsGrowthRow(
    val shortLabel: String,
    val rowTestTag: String,
    val qoqPct: Double?,
    val qoyPct: Double?,
    val ttmYoyPct: Double?,
    val yoyPct: Double?
)

private fun buildUnifiedFsGrowthRows(
    pnlRows: List<PnlGrowthRow>,
    fm: com.example.domain.model.FundamentalMetrics
): List<CompactFsGrowthRow> {
    fun findRow(vararg names: String): PnlGrowthRow? =
        pnlRows.firstOrNull { r -> names.any { r.metricName.equals(it, ignoreCase = true) } }

    val rev = findRow("Revenue", "Sales")
    val op = findRow("Operating Profit", "EBITDA")
    val pat = findRow("PAT", "Net Profit")
    val eps = findRow("Diluted EPS", "Dil. EPS", "EPS")

    return listOf(
        CompactFsGrowthRow(
            shortLabel = "Revenue",
            rowTestTag = "pnl_row_revenue",
            qoqPct = rev?.qoqPct ?: fm.salesQoqGrowthPct,
            qoyPct = rev?.qoyPct ?: fm.salesQoqYoyGrowthPct,
            ttmYoyPct = rev?.ttmYoyPct ?: fm.salesTtmGrowthPct,
            yoyPct = rev?.yoyPct ?: fm.salesYoyGrowthPct
        ),
        CompactFsGrowthRow(
            shortLabel = "Op. Profit",
            rowTestTag = "pnl_row_operating_profit",
            qoqPct = op?.qoqPct ?: fm.ebitdaQoqGrowthPct,
            qoyPct = op?.qoyPct ?: fm.ebitdaQoqYoyGrowthPct,
            ttmYoyPct = op?.ttmYoyPct ?: fm.ebitdaTtmGrowthPct,
            yoyPct = op?.yoyPct ?: fm.ebitdaYoyGrowthPct
        ),
        CompactFsGrowthRow(
            shortLabel = "PAT",
            rowTestTag = "pnl_row_pat",
            qoqPct = pat?.qoqPct ?: fm.profitQoqGrowthPct,
            qoyPct = pat?.qoyPct ?: fm.profitQoqYoyGrowthPct,
            ttmYoyPct = pat?.ttmYoyPct ?: fm.profitTtmGrowthPct,
            yoyPct = pat?.yoyPct ?: fm.profitYoyGrowthPct
        ),
        CompactFsGrowthRow(
            shortLabel = "Dil. EPS",
            rowTestTag = "pnl_row_diluted_eps",
            qoqPct = eps?.qoqPct ?: fm.epsQoqGrowthPct,
            qoyPct = eps?.qoyPct ?: fm.epsQoqYoyGrowthPct,
            ttmYoyPct = eps?.ttmYoyPct ?: fm.epsTtmGrowthPct,
            yoyPct = eps?.yoyPct ?: fm.epsYoyGrowthPct
        )
    )
}

@Composable
fun PnlGrowthTableCard(
    rows: List<PnlGrowthRow>,
    isLoading: Boolean,
    sourceNote: String?,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("pnl_growth_expanded") { mutableStateOf(false) }
    val displayRows = if (rows.isNotEmpty()) {
        rows
    } else {
        listOf("Revenue", "Operating Profit", "PAT", "Diluted EPS").map {
            PnlGrowthRow(it, null, null, null, null, null)
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("pnl_growth_table_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("pnl_growth_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "P&L Growth Table",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = sourceNote ?: "Verified quarterly & annual statements",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse P&L Growth Table" else "Expand P&L Growth Table",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 7.dp)) {
                    // Exact 5 columns order: QOQ | Quarterly YOY (QOY) | TTM YOY | 3Y CAGR | 5Y CAGR
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Metric", style = TableHeaderStyle(), color = marketColors.subtleText, modifier = Modifier.weight(1.35f))
                        Text("QOQ", style = TableHeaderStyle(), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                        Text("Quarterly YOY (QOY)", style = TableHeaderStyle().copy(fontSize = 8.5.sp, lineHeight = 10.sp), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
                        Text("TTM YOY", style = TableHeaderStyle(), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                        Text("3Y CAGR", style = TableHeaderStyle(), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                        Text("5Y CAGR", style = TableHeaderStyle(), color = marketColors.subtleText, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }

                    displayRows.forEachIndexed { idx, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 5.dp)
                                .testTag("pnl_row_${row.metricName.lowercase().replace(" ", "_")}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = row.metricName,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                maxLines = 2,
                                lineHeight = 12.sp,
                                modifier = Modifier.weight(1.35f)
                            )
                            SignedPctCell(value = row.qoqPct, modifier = Modifier.weight(1f))
                            SignedPctCell(value = row.qoyPct, modifier = Modifier.weight(1.1f))
                            SignedPctCell(value = row.ttmYoyPct, modifier = Modifier.weight(1f))
                            SignedPctCell(value = row.cagr3YPct, modifier = Modifier.weight(1f))
                            SignedPctCell(value = row.cagr5YPct, modifier = Modifier.weight(1f))
                        }
                        if (idx < displayRows.lastIndex) {
                            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiFundamentalAnalysisCard(
    aiState: AiFundamentalUiState,
    onGenerateOrRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("ai_fundamental_expanded") { mutableStateOf(true) }
    val statusSummary = when (aiState) {
        AiFundamentalUiState.Idle -> "Drivers, weaknesses & financial risks from verified data"
        AiFundamentalUiState.Loading -> "Evaluating verified financials with Gemini..."
        is AiFundamentalUiState.Error -> aiState.message
        is AiFundamentalUiState.Success -> {
            val verdict = aiState.analysis.overallVerdict.takeIf { it.isNotBlank() }
            val assessment = aiState.analysis.overallAssessment.takeIf { it.isNotBlank() }
            listOfNotNull(verdict, assessment).joinToString(" • ").ifBlank { "AI Fundamental Analysis ready" }
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_fundamental_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                        .testTag("ai_fundamental_expand_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AI Fundamental Analysis",
                            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = statusSummary,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = if (aiState is AiFundamentalUiState.Error) marketColors.loss else marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse AI Fundamental Analysis" else "Expand AI Fundamental Analysis",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                FilledTonalButton(
                    onClick = {
                        expanded = true
                        onGenerateOrRetry()
                    },
                    enabled = aiState !is AiFundamentalUiState.Loading,
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("ai_fundamental_trigger_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (aiState) {
                            AiFundamentalUiState.Loading -> "Analyzing..."
                            is AiFundamentalUiState.Success -> "Refresh"
                            else -> "Analyze"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            if (aiState is AiFundamentalUiState.Loading && !expanded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (aiState) {
                        AiFundamentalUiState.Idle -> {
                            Text(
                                text = "Tap Analyze for Gemini AI synthesis of P&L growth, capital efficiency, leverage, shareholding, and risks.",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = marketColors.subtleText
                            )
                        }
                        AiFundamentalUiState.Loading -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Evaluating verified financials with Gemini...",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText
                            )
                        }
                        is AiFundamentalUiState.Error -> {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = marketColors.lossContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_fundamental_error")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = aiState.message,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                        color = marketColors.loss,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onGenerateOrRetry) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Retry", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        is AiFundamentalUiState.Success -> {
                            AiFundamentalResultContent(analysis = aiState.analysis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiFundamentalResultContent(analysis: AiFundamentalAnalysis) {
    val marketColors = LocalMarketColors.current
    val (vColor, vBg) = when {
        analysis.overallVerdict.contains("Strong", ignoreCase = true) ||
            analysis.overallVerdict.contains("Solid", ignoreCase = true) ->
            marketColors.gain to marketColors.gainContainer
        analysis.overallVerdict.contains("Risk", ignoreCase = true) ||
            analysis.overallVerdict.contains("Weak", ignoreCase = true) ->
            marketColors.loss to marketColors.lossContainer
        else -> marketColors.signalAmber to marketColors.signalAmberContainer
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_fundamental_result")
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Surface(shape = RoundedCornerShape(5.dp), color = vBg) {
                Text(
                    text = analysis.overallVerdict,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                    color = vColor,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            if (analysis.overallAssessment.isNotBlank()) {
                Text(
                    text = analysis.overallAssessment,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (analysis.fundamentalDrivers.isNotEmpty()) {
                BulletSection("Fundamental Drivers", analysis.fundamentalDrivers, marketColors.gain)
            }
            if (analysis.weaknesses.isNotEmpty()) {
                BulletSection("Weaknesses", analysis.weaknesses, marketColors.signalAmber)
            }
            if (analysis.financialRisks.isNotEmpty()) {
                BulletSection("Financial Risks", analysis.financialRisks, marketColors.loss)
            }
        }
    }
}

@Composable
private fun BulletSection(title: String, items: List<String>, titleColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
            color = titleColor
        )
        items.forEach { bullet ->
            Text(
                text = "• $bullet",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun OtherFinancialMetricsCard(
    stock: IntradayStock?,
    metrics: OtherFinancialMetrics?,
    isLoading: Boolean,
    initiallyExpanded: Boolean = true,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("metrics_expanded_${stock?.metadata?.symbol ?: "metrics"}") {
        mutableStateOf(initiallyExpanded)
    }
    val fm = stock?.fundamentalSummary?.metrics
    val opm = metrics?.opmPct ?: fm?.operatingMarginPct
    val ebitdaCr = metrics?.ebitdaCr
    val ebitdaMarginPct = metrics?.ebitdaMarginPct ?: fm?.ebitdaMarginPct
    val pe = metrics?.peRatio ?: fm?.peRatio?.takeIf { it > 0.0 && fm.peRatio != 22.0 }
    val pb = metrics?.pbRatio
    val roe = metrics?.roePct ?: fm?.roePct?.takeIf { fm.roePct != 14.0 }
    val roce = metrics?.rocePct ?: fm?.roicPct
    val de = metrics?.debtToEquity ?: fm?.debtToEquity
    val eps = metrics?.epsTtm
    val mcapCr = metrics?.marketCapCr ?: stock?.metadata?.marketCapCr?.takeIf { it > 0L }
    val npm = metrics?.npmPct ?: fm?.netMarginPct
    val evEbitda = metrics?.evToEbitda
    val divYield = metrics?.dividendYieldPct

    fun fmtPct(v: Double?): String = v?.let { String.format(Locale.US, "%.2f%%", it) } ?: "N/A"
    fun fmtX(v: Double?): String = v?.let { String.format(Locale.US, "%.2fx", it) } ?: "N/A"
    fun fmtNum(v: Double?): String = v?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A"

    val colorScheme = MaterialTheme.colorScheme
    fun healthColors(health: FinancialMetricHealth): Pair<Color, Color> = when (health) {
        FinancialMetricHealth.GOOD -> marketColors.gain to marketColors.gainContainer.copy(alpha = 0.55f)
        FinancialMetricHealth.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer.copy(alpha = 0.6f)
        FinancialMetricHealth.WEAK -> marketColors.loss to marketColors.lossContainer.copy(alpha = 0.55f)
        FinancialMetricHealth.INFO -> colorScheme.onSurface to colorScheme.surfaceVariant.copy(alpha = 0.35f)
        FinancialMetricHealth.MISSING -> marketColors.subtleText to colorScheme.surfaceVariant.copy(alpha = 0.30f)
    }

    val opmHealth = classifyMarginOrReturnHealth(opm, goodMin = 15.0, neutralMin = 8.0)
    val ebitdaHealth = when {
        ebitdaCr != null -> if (ebitdaCr > 0.0) FinancialMetricHealth.GOOD else FinancialMetricHealth.WEAK
        ebitdaMarginPct != null -> classifyMarginOrReturnHealth(ebitdaMarginPct, goodMin = 15.0, neutralMin = 8.0)
        else -> FinancialMetricHealth.MISSING
    }
    val peHealth = classifyLowerIsBetterHealth(pe, goodMax = 25.0, neutralMax = 45.0)
    val pbHealth = classifyLowerIsBetterHealth(pb, goodMax = 3.0, neutralMax = 6.0)
    val roeHealth = classifyMarginOrReturnHealth(roe, goodMin = 15.0, neutralMin = 8.0)
    val roceHealth = classifyMarginOrReturnHealth(roce, goodMin = 15.0, neutralMin = 8.0)
    val deHealth = when {
        de == null -> FinancialMetricHealth.MISSING
        de <= 0.5 -> FinancialMetricHealth.GOOD
        de <= 1.2 -> FinancialMetricHealth.NEUTRAL
        else -> FinancialMetricHealth.WEAK
    }
    val epsHealth = when {
        eps == null -> FinancialMetricHealth.MISSING
        eps > 0.0 -> FinancialMetricHealth.GOOD
        else -> FinancialMetricHealth.WEAK
    }
    val mcapHealth = when {
        mcapCr == null -> FinancialMetricHealth.MISSING
        mcapCr >= 20_000L -> FinancialMetricHealth.GOOD
        mcapCr >= 5_000L -> FinancialMetricHealth.NEUTRAL
        else -> FinancialMetricHealth.INFO
    }
    val npmHealth = classifyMarginOrReturnHealth(npm, goodMin = 10.0, neutralMin = 4.0)
    val evEbitdaHealth = classifyLowerIsBetterHealth(evEbitda, goodMax = 12.0, neutralMax = 22.0)
    val divYieldHealth = when {
        divYield == null -> FinancialMetricHealth.MISSING
        divYield >= 1.5 -> FinancialMetricHealth.GOOD
        divYield > 0.0 -> FinancialMetricHealth.NEUTRAL
        else -> FinancialMetricHealth.INFO
    }

    val ebitdaDisplay = when {
        ebitdaCr != null && ebitdaMarginPct != null ->
            "₹${Formatters.formatNumber(ebitdaCr, 0)} Cr (${String.format(Locale.US, "%.1f%%", ebitdaMarginPct)})"
        ebitdaCr != null -> "₹${Formatters.formatNumber(ebitdaCr, 0)} Cr"
        ebitdaMarginPct != null -> fmtPct(ebitdaMarginPct)
        else -> "N/A"
    }

    val items = listOf(
        Triple("OPM", fmtPct(opm), opmHealth),
        Triple("EBITDA", ebitdaDisplay, ebitdaHealth),
        Triple("P/E", fmtX(pe), peHealth),
        Triple("P/B", fmtX(pb), pbHealth),
        Triple("ROE", fmtPct(roe), roeHealth),
        Triple("ROCE", fmtPct(roce), roceHealth),
        Triple("Debt/Equity", fmtNum(de), deHealth),
        Triple("EPS (TTM)", eps?.let { Formatters.formatInr(it) } ?: "N/A", epsHealth),
        Triple("Market Cap", mcapCr?.let { "₹${Formatters.formatNumber(it.toDouble(), 0)} Cr" } ?: "N/A", mcapHealth),
        Triple("NPM", fmtPct(npm), npmHealth),
        Triple("EV/EBITDA", fmtX(evEbitda), evEbitdaHealth),
        Triple("Div Yield", fmtPct(divYield), divYieldHealth)
    )
    val availableCount = items.count { it.second != "N/A" }
    val summaryParts = buildList {
        pe?.let { add(Triple("P/E ", String.format(Locale.US, "%.1fx", it), peHealth)) }
        roe?.let { add(Triple("ROE ", String.format(Locale.US, "%.1f%%", it), roeHealth)) }
        opm?.let { add(Triple("OPM ", String.format(Locale.US, "%.1f%%", it), opmHealth)) }
    }
    val briefAnnotated = buildAnnotatedString {
        if (summaryParts.isEmpty()) {
            withStyle(SpanStyle(color = marketColors.subtleText)) {
                append("Tap to view ratios & session range")
            }
        } else {
            summaryParts.forEachIndexed { idx, (prefix, valStr, health) ->
                if (idx > 0) {
                    withStyle(SpanStyle(color = marketColors.subtleText)) {
                        append("  •  ")
                    }
                }
                val (fg, _) = healthColors(health)
                withStyle(SpanStyle(color = marketColors.subtleText)) {
                    append(prefix)
                }
                withStyle(SpanStyle(color = fg, fontWeight = FontWeight.Bold)) {
                    append(valStr)
                }
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("other_financial_metrics_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("metrics_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Financial Metrics",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = briefAnnotated,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "$availableCount/${items.size}",
                                style = TabularPriceStyle.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) {
                            "Collapse Financial Metrics"
                        } else {
                            "Expand Financial Metrics"
                        },
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .testTag("metrics_expanded_content")
                ) {
                    items.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEach { (label, valText, health) ->
                                val (fg, bg) = healthColors(health)
                                val borderColor = when (health) {
                                    FinancialMetricHealth.GOOD,
                                    FinancialMetricHealth.NEUTRAL,
                                    FinancialMetricHealth.WEAK -> fg.copy(alpha = 0.25f)
                                    else -> Color.Transparent
                                }
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = bg,
                                    border = if (borderColor != Color.Transparent) BorderStroke(0.6.dp, borderColor) else null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                            color = marketColors.subtleText,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = valText,
                                            style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                            color = fg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (stock != null) {
                        HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.4f), modifier = Modifier.padding(vertical = 5.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            CompactCell(
                                label = "Open / Prev",
                                value = "${Formatters.formatNumber(stock.openPrice, 1)} / ${Formatters.formatNumber(stock.previousClose, 1)}",
                                sub = "Session",
                                subColor = marketColors.subtleText,
                                modifier = Modifier.weight(1.2f)
                            )
                            CompactCell(
                                label = "Day Range",
                                value = "${Formatters.formatNumber(stock.dayLow, 0)}-${Formatters.formatNumber(stock.dayHigh, 0)}",
                                sub = "Intraday",
                                subColor = marketColors.subtleText,
                                modifier = Modifier.weight(1f)
                            )
                            CompactCell(
                                label = "52W High / Low",
                                value = "${Formatters.formatNumber(stock.week52High, 0)} / ${Formatters.formatNumber(stock.week52Low, 0)}",
                                sub = String.format(Locale.US, "%.1f%% from Hi", stock.downFrom52WHighPercent),
                                subColor = marketColors.loss,
                                modifier = Modifier.weight(1.1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class FinancialMetricHealth {
    GOOD,
    NEUTRAL,
    WEAK,
    INFO,
    MISSING
}

private fun classifyMarginOrReturnHealth(
    value: Double?,
    goodMin: Double,
    neutralMin: Double
): FinancialMetricHealth {
    if (value == null || !value.isFinite()) return FinancialMetricHealth.MISSING
    return when {
        value >= goodMin -> FinancialMetricHealth.GOOD
        value >= neutralMin -> FinancialMetricHealth.NEUTRAL
        else -> FinancialMetricHealth.WEAK
    }
}

private fun classifyLowerIsBetterHealth(
    value: Double?,
    goodMax: Double,
    neutralMax: Double
): FinancialMetricHealth {
    if (value == null || !value.isFinite()) return FinancialMetricHealth.MISSING
    return when {
        value <= 0.0 -> FinancialMetricHealth.WEAK
        value <= goodMax -> FinancialMetricHealth.GOOD
        value <= neutralMax -> FinancialMetricHealth.NEUTRAL
        else -> FinancialMetricHealth.WEAK
    }
}

@Composable
fun ShareholdingPatternCard(
    shareholding: ShareholdingPatternData?,
    isLoading: Boolean,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val data = shareholding ?: ShareholdingPatternData()
    var expanded by rememberSaveable("shareholding_expanded") { mutableStateOf(true) }
    val summaryGlance = remember(data) {
        data.rows.mapNotNull { row ->
            row.latestPct?.let { "${row.holderGroup.take(8)} ${String.format(Locale.US, "%.1f%%", it)}" }
        }.take(3).joinToString(" • ").ifBlank {
            data.sourceLabel ?: "Tap to view quarterly ownership"
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("shareholding_pattern_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("shareholding_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shareholding Pattern",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = summaryGlance,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = marketColors.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse Shareholding Pattern" else "Expand Shareholding Pattern",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 7.dp)) {
                    // Exact 3 compact data columns: <Mon> Q (e.g. Sep Q) | PQ | QOQ
                    val latestColHeader = formatShortQuarterColumnLabel(data.latestQuarterLabel)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Category",
                            style = TableHeaderStyle(),
                            color = marketColors.subtleText,
                            modifier = Modifier.weight(1.1f)
                        )
                        Text(
                            text = latestColHeader,
                            style = TableHeaderStyle(),
                            color = marketColors.subtleText,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .weight(0.95f)
                                .testTag("shareholding_header_latest"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "PQ",
                            style = TableHeaderStyle(),
                            color = marketColors.subtleText,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .weight(0.95f)
                                .testTag("shareholding_header_pq"),
                            maxLines = 1
                        )
                        Text(
                            text = "QOQ",
                            style = TableHeaderStyle(),
                            color = marketColors.subtleText,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shareholding_header_qoq"),
                            maxLines = 1
                        )
                    }

                    data.rows.forEachIndexed { idx, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 5.dp)
                                .testTag("shareholding_row_${row.holderGroup.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = row.holderGroup,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.weight(1.1f)
                            )
                            Text(
                                text = row.latestPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "N/A",
                                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = if (row.latestPct != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.95f)
                            )
                            Text(
                                text = row.previousPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "N/A",
                                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                color = if (row.previousPct != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.95f)
                            )
                            val qoqColor = when {
                                row.qoqChangePp == null -> marketColors.subtleText
                                row.qoqChangePp > 0.005 -> marketColors.gain
                                row.qoqChangePp < -0.005 -> marketColors.loss
                                else -> marketColors.subtleText
                            }
                            Text(
                                text = row.qoqChangePp?.let { String.format(Locale.US, "%+.2f pp", it) } ?: "N/A",
                                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                color = qoqColor,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (idx < data.rows.lastIndex) {
                            HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        }
    }
}

internal fun formatShortQuarterColumnLabel(rawLabel: String?): String {
    if (rawLabel.isNullOrBlank()) return "Cur Q"
    val trimmed = rawLabel.trim()
    val monthNames = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )
    // Match named month tokens such as "30-Sep-2026", "Sep 2026", "Sep '26", "September 2026"
    monthNames.firstOrNull { mon ->
        Regex("\\b$mon[a-z]*\\b", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
    }?.let { mon ->
        return "$mon Q"
    }
    // Match ISO yyyy-MM-dd
    Regex("^\\d{4}-(\\d{1,2})-\\d{1,2}$").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { m ->
        if (m in 1..12) return "${monthNames[m - 1]} Q"
    }
    // Match dd-MM-yyyy or dd/MM/yyyy
    Regex("^\\d{1,2}[-/](\\d{1,2})[-/]\\d{2,4}$").find(trimmed)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { m ->
        if (m in 1..12) return "${monthNames[m - 1]} Q"
    }
    return "Cur Q"
}

@Composable
fun NewsSentimentGaugeCard(
    newsSummary: NewsSentimentSummary,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val uriHandler = LocalUriHandler.current
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var expanded by rememberSaveable("news_sentiment_expanded") { mutableStateOf(true) }
    var selectedFilter by rememberSaveable("news_sentiment_source_filter") { mutableStateOf(0) } // 0 = All, 1 = NSE Filings, 2 = News
    val (headerFg, headerBg) = sentimentColors(newsSummary.overallSentiment, marketColors)

    val filingBadgeFg = if (isDarkSurface) Color(0xFFD0BCFF) else Color(0xFF5B3CC4)
    val filingBadgeBg = if (isDarkSurface) Color(0xFF381E72).copy(alpha = 0.72f) else Color(0xFFEDE7F6)
    val newsBadgeFg = if (isDarkSurface) Color(0xFF80CBC4) else Color(0xFF00695C)
    val newsBadgeBg = if (isDarkSurface) Color(0xFF004D40).copy(alpha = 0.65f) else Color(0xFFE0F2F1)

    val filingCount = newsSummary.filingCount.takeIf { it > 0 }
        ?: newsSummary.articles.count { it.sourceType == NewsFeedSourceType.NSE_FILING }
    val newsCount = newsSummary.newsCount.takeIf { it > 0 }
        ?: newsSummary.articles.count { it.sourceType == NewsFeedSourceType.NEWS }

    val subtitleText = when {
        isLoading && newsSummary.articles.isEmpty() -> "Fetching NSE filings & verified news..."
        newsSummary.articles.isEmpty() -> "No recent NSE filings or news • Tap refresh"
        else -> buildList {
            if (filingCount > 0) add("$filingCount NSE ${if (filingCount == 1) "Filing" else "Filings"}")
            if (newsCount > 0) add("$newsCount News")
            add("B ${newsSummary.bullishCount} / N ${newsSummary.neutralCount} / S ${newsSummary.bearishCount}")
        }.joinToString(" • ")
    }

    val filteredArticles = remember(newsSummary.articles, selectedFilter) {
        when (selectedFilter) {
            1 -> newsSummary.articles.filter { it.sourceType == NewsFeedSourceType.NSE_FILING }
            2 -> newsSummary.articles.filter { it.sourceType == NewsFeedSourceType.NEWS }
            else -> newsSummary.articles
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("news_sentiment_gauge_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 2.dp)
                        .testTag("news_sentiment_expand_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "News Sentiment Gauge",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (newsSummary.articles.isNotEmpty()) {
                                Surface(shape = RoundedCornerShape(5.dp), color = headerBg) {
                                    Text(
                                        text = newsSummary.overallSentiment.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                        color = headerFg,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse News Sentiment Gauge" else "Expand News Sentiment Gauge",
                        tint = marketColors.subtleText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("news_sentiment_refresh_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh news and NSE filings",
                            tint = marketColors.subtleText,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Crisp 2-3 line brief summary synthesizing NSE filings & financial news triggers
            if (newsSummary.briefSummary.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                    border = BorderStroke(0.75.dp, marketColors.cardBorder.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }
                        .testTag("news_sentiment_brief_summary")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = headerFg,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Brief Summary",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = if (expanded) "Hide feed" else "View ${newsSummary.articles.size} items",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = newsSummary.briefSummary,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (newsSummary.articles.isEmpty() && !isLoading) {
                        Text(
                            text = "No recent NSE corporate announcements or verified headlines found for this symbol. Tap refresh to retry.",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = marketColors.subtleText
                        )
                    } else if (newsSummary.articles.isNotEmpty()) {
                        // Visual Gauge + Sentiment Breakdown Counts
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SentimentSemiCircleGauge(
                                score = newsSummary.overallScore,
                                sentiment = newsSummary.overallSentiment,
                                modifier = Modifier.size(width = 122.dp, height = 74.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val (overallFg, overallBg) = sentimentColors(newsSummary.overallSentiment, marketColors)
                                val signedScore = if (newsSummary.overallScore > 0) "+${newsSummary.overallScore}" else "${newsSummary.overallScore}"
                                Surface(shape = RoundedCornerShape(6.dp), color = overallBg) {
                                    Text(
                                        text = "Overall: ${newsSummary.overallSentiment.label} ($signedScore)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                        color = overallFg,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    CountPill("Bullish", newsSummary.bullishCount, marketColors.gain, marketColors.gainContainer, Modifier.weight(1f))
                                    CountPill("Neutral", newsSummary.neutralCount, marketColors.signalAmber, marketColors.signalAmberContainer, Modifier.weight(1f))
                                    CountPill("Bearish", newsSummary.bearishCount, marketColors.loss, marketColors.lossContainer, Modifier.weight(1f))
                                }
                            }
                        }

                        // Compact source filter tabs when both NSE filings & News are present
                        if (filingCount > 0 && newsCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val tabs = listOf(
                                    Triple(0, "All (${newsSummary.articles.size})", MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.primaryContainer),
                                    Triple(1, "NSE Filing ($filingCount)", filingBadgeFg to filingBadgeBg),
                                    Triple(2, "News ($newsCount)", newsBadgeFg to newsBadgeBg)
                                )
                                tabs.forEach { (idx, label, colors) ->
                                    val isSelected = selectedFilter == idx
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (isSelected) colors.second else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                        border = BorderStroke(
                                            width = 0.8.dp,
                                            color = if (isSelected) colors.first.copy(alpha = 0.55f) else marketColors.cardBorder.copy(alpha = 0.5f)
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { selectedFilter = idx }
                                            .testTag("news_feed_filter_$idx")
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSelected) colors.first else marketColors.subtleText,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.45f))

                        // Compact scrollable feed of NSE Corporate Filings & Verified Financial News
                        val feedScrollState = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(feedScrollState)
                                .testTag("news_sentiment_scrollable_feed"),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            val displayList = filteredArticles.ifEmpty { newsSummary.articles }
                            displayList.forEachIndexed { idx, article ->
                                val (sColor, sBg) = sentimentColors(article.sentiment, marketColors)
                                val isFiling = article.sourceType == NewsFeedSourceType.NSE_FILING
                                val pillFg = if (isFiling) filingBadgeFg else newsBadgeFg
                                val pillBg = if (isFiling) filingBadgeBg else newsBadgeBg
                                val safeLink = article.link.trim().takeIf {
                                    it.startsWith("https://", ignoreCase = true) ||
                                        it.startsWith("http://", ignoreCase = true)
                                }.orEmpty()
                                val timeStr = when {
                                    article.publishedAtSec > 0L -> Formatters.formatDateTime(article.publishedAtSec)
                                    article.displayDateText.isNotBlank() -> article.displayDateText
                                    else -> ""
                                }
                                val metaLabel = when {
                                    isFiling && article.category.isNotBlank() -> article.category
                                    article.publisher.isNotBlank() -> article.publisher
                                    else -> if (isFiling) "NSE Corporate Filing" else "Financial News"
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .clickable(enabled = safeLink.isNotBlank()) {
                                            runCatching { uriHandler.openUri(safeLink) }
                                        }
                                        .padding(vertical = 5.dp, horizontal = 2.dp)
                                        .testTag("news_feed_item_$idx"),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = pillBg
                                            ) {
                                                Text(
                                                    text = article.sourceType.label,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 8.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = pillFg,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                )
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = sBg
                                            ) {
                                                Text(
                                                    text = article.sentiment.label,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 8.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    ),
                                                    color = sColor,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                )
                                            }
                                        }
                                        if (timeStr.isNotBlank()) {
                                            Text(
                                                text = timeStr,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                color = marketColors.subtleText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Text(
                                        text = article.title,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.5.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = metaLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                            color = marketColors.subtleText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (safeLink.isNotBlank()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = if (safeLink.endsWith(".pdf", ignoreCase = true)) "PDF" else "Open",
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    color = pillFg
                                                )
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                    contentDescription = if (isFiling) "Open NSE filing" else "Open news article",
                                                    tint = pillFg,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                if (idx < displayList.lastIndex) {
                                    HorizontalDivider(color = marketColors.cardBorder.copy(alpha = 0.25f))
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
private fun SentimentSemiCircleGauge(
    score: Int,
    sentiment: NewsSentiment,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val needleColor = MaterialTheme.colorScheme.onSurface
    val gainC = marketColors.gain
    val neutralC = marketColors.signalAmber
    val lossC = marketColors.loss

    Box(modifier = modifier, contentAlignment = Alignment.BottomCenter) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokeW = 10.dp.toPx()
            val arcSize = Size(size.width - strokeW, (size.height - strokeW) * 1.85f)
            val topLeft = Offset(strokeW / 2f, strokeW / 2f)

            drawArc(
                color = lossC.copy(alpha = 0.85f),
                startAngle = 180f,
                sweepAngle = 58f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Butt)
            )
            drawArc(
                color = neutralC.copy(alpha = 0.85f),
                startAngle = 241f,
                sweepAngle = 58f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Butt)
            )
            drawArc(
                color = gainC.copy(alpha = 0.85f),
                startAngle = 302f,
                sweepAngle = 58f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Butt)
            )

            // Needle mapping -100..+100 -> 180°..0°
            val normalized = ((score.coerceIn(-100, 100) + 100) / 200.0)
            val angleDeg = 180.0 - normalized * 180.0
            val rad = Math.toRadians(angleDeg)
            val cx = size.width / 2f
            val cy = topLeft.y + arcSize.height / 2f
            val needleLen = (arcSize.width / 2f) - strokeW * 0.7f
            val tip = Offset(
                x = cx + (cos(rad) * needleLen).toFloat(),
                y = cy - (sin(rad) * needleLen).toFloat()
            )
            drawLine(
                color = needleColor,
                start = Offset(cx, cy),
                end = tip,
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = needleColor, radius = 4.dp.toPx(), center = Offset(cx, cy))
        }
        Text(
            text = sentiment.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = sentimentColors(sentiment, marketColors).first,
            modifier = Modifier.padding(bottom = 2.dp)
        )
    }
}

@Composable
private fun CountPill(
    label: String,
    count: Int,
    fg: Color,
    bg: Color,
    modifier: Modifier = Modifier
) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg, modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Text(
                text = count.toString(),
                style = TabularPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                color = fg
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = fg,
                maxLines = 1
            )
        }
    }
}

private fun sentimentColors(
    sentiment: NewsSentiment,
    marketColors: com.example.ui.theme.MarketColors
): Pair<Color, Color> = when (sentiment) {
    NewsSentiment.BULLISH -> marketColors.gain to marketColors.gainContainer
    NewsSentiment.NEUTRAL -> marketColors.signalAmber to marketColors.signalAmberContainer
    NewsSentiment.BEARISH -> marketColors.loss to marketColors.lossContainer
}

@Composable
private fun TableHeaderStyle() = MaterialTheme.typography.labelSmall.copy(
    fontSize = 9.5.sp,
    fontWeight = FontWeight.Bold
)

@Composable
private fun SignedPctCell(
    value: Double?,
    modifier: Modifier = Modifier,
    missingText: String = "N/A"
) {
    val marketColors = LocalMarketColors.current
    val text = when {
        value == null -> missingText
        kotlin.math.abs(value) >= 100.0 -> String.format(Locale.US, "%+.1f%%", value)
        else -> Formatters.formatSignedPercent(value)
    }
    val color = when {
        value == null -> marketColors.subtleText
        value > 0.0 -> marketColors.gain
        value < 0.0 -> marketColors.loss
        else -> MaterialTheme.colorScheme.onSurface
    }
    Text(
        text = text,
        style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = if (value != null) FontWeight.SemiBold else FontWeight.Normal),
        color = color,
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
    )
}

@Composable
private fun CompactCell(
    label: String,
    value: String,
    sub: String,
    subColor: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(end = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = LocalMarketColors.current.subtleText,
            maxLines = 1
        )
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = subColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PivotValue(
    label: String,
    value: Double,
    labelColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = labelColor
        )
        Text(
            text = Formatters.formatNumber(value, 1),
            style = TabularPriceStyle.copy(fontSize = 10.5.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun ReturnScoreBreakdownCard(
    returnSummary: ReturnScoreSummary,
    symbol: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val unifiedScoresMap by UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
    val liveUnifiedRet3Y = UnifiedScoreEngine.resolve(unifiedScoresMap, symbol)?.rsSummary?.return3Y
    val effectiveSummary = if (returnSummary.return3Y == null && liveUnifiedRet3Y != null) {
        returnSummary.copy(return3Y = liveUnifiedRet3Y)
    } else {
        returnSummary
    }
    var expanded by rememberSaveable("rs_breakdown_expanded_$symbol") { mutableStateOf(true) }
    val (rsColor, rsBg) = returnScoreColors(
        rating = effectiveSummary.rating,
        hasData = effectiveSummary.hasAnyMultiPeriodData,
        marketColors = marketColors,
        neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("return_score_breakdown_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("rs_breakdown_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Return Score (RS)",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = rsBg
                    ) {
                        Text(
                            text = if (returnSummary.hasAnyMultiPeriodData) {
                                "${returnSummary.returnScore}/100 • ${returnSummary.rating.label}"
                            } else {
                                "— • N/A"
                            },
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = rsColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse Return Score" else "Expand Return Score",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReturnPeriodDetailChip("1D%", returnSummary.return1D, Modifier.weight(1f))
                        ReturnPeriodDetailChip("1W%", returnSummary.return1W, Modifier.weight(1f))
                        ReturnPeriodDetailChip("1M%", returnSummary.return1M, Modifier.weight(1f))
                        ReturnPeriodDetailChip("3M%", returnSummary.return3M, Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReturnPeriodDetailChip("6M%", effectiveSummary.return6M, Modifier.weight(1f).fillMaxHeight())
                        ReturnPeriodDetailChip("1Y%", effectiveSummary.return1Y, Modifier.weight(1f).fillMaxHeight())
                        val cagr3YLabel = effectiveSummary.cagr3Y?.let { "CAGR ${formatReturnPercent(it)}" }
                        ReturnPeriodDetailChip(
                            label = "3Y%",
                            value = effectiveSummary.return3Y,
                            subLabel = cagr3YLabel,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        val cagr5YLabel = effectiveSummary.cagr5Y?.let { "CAGR ${formatReturnPercent(it)}" }
                        ReturnPeriodDetailChip(
                            label = "5Y%",
                            value = effectiveSummary.return5Y,
                            subLabel = cagr5YLabel,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReturnPeriodDetailChip(
    label: String,
    value: Double?,
    modifier: Modifier = Modifier,
    subLabel: String? = null
) {
    val marketColors = LocalMarketColors.current
    val validValue = value?.takeIf { it.isFinite() }
    val valueColor = when {
        validValue == null -> marketColors.subtleText
        validValue >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    val bgColor = when {
        validValue == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        validValue >= 0.0 -> marketColors.gainContainer.copy(alpha = 0.55f)
        else -> marketColors.lossContainer.copy(alpha = 0.55f)
    }
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = bgColor,
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = formatReturnPercent(validValue),
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (!subLabel.isNullOrBlank()) {
                Text(
                    text = subLabel,
                    style = TabularPriceStyle.copy(fontSize = 7.5.sp, fontWeight = FontWeight.Medium),
                    color = valueColor.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun ShareholdingScoreBreakdownCard(
    summary: ShareholdingScoreSummary,
    symbol: String,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val unifiedScoresMap by UnifiedScoreEngine.scores.collectAsStateWithLifecycle()
    val liveSs = UnifiedScoreEngine.resolve(unifiedScoresMap, symbol)?.ssSummary
    val effectiveSummary = if (liveSs != null && liveSs.hasData) liveSs else summary
    var expanded by rememberSaveable("ss_breakdown_expanded_$symbol") { mutableStateOf(true) }
    val (ssColor, ssBg) = shareholdingScoreColors(
        rating = effectiveSummary.rating,
        hasData = effectiveSummary.hasData,
        marketColors = marketColors,
        neutralBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, marketColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("shareholding_score_breakdown_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("ss_breakdown_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Shareholding Score (SS)",
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = ssBg
                    ) {
                        Text(
                            text = if (effectiveSummary.hasData) {
                                "SS ${effectiveSummary.score}/100 • ${effectiveSummary.rating.label}"
                            } else {
                                "SS — • N/A"
                            },
                            style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = ssColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse Shareholding Score" else "Expand Shareholding Score",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShareholdingDetailChip(
                        label = "Promoter",
                        latestPct = effectiveSummary.promoterLatestPct,
                        qoqPct = effectiveSummary.promoterQoqPct,
                        modifier = Modifier.weight(1f)
                    )
                    ShareholdingDetailChip(
                        label = "FII",
                        latestPct = effectiveSummary.fiiLatestPct,
                        qoqPct = effectiveSummary.fiiQoqPct,
                        modifier = Modifier.weight(1f)
                    )
                    ShareholdingDetailChip(
                        label = "DII",
                        latestPct = effectiveSummary.diiLatestPct,
                        qoqPct = effectiveSummary.diiQoqPct,
                        modifier = Modifier.weight(1f)
                    )
                    ShareholdingDetailChip(
                        label = "F%",
                        latestPct = effectiveSummary.pdfLatestPct,
                        qoqPct = effectiveSummary.pdfQoqPct,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareholdingDetailChip(
    label: String,
    latestPct: Double?,
    qoqPct: Double?,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val validLatest = latestPct?.takeIf { it.isFinite() }
    val validQoq = qoqPct?.takeIf { it.isFinite() }
    val deltaColor = when {
        validQoq == null -> marketColors.subtleText
        validQoq >= 0.0 -> marketColors.gain
        else -> marketColors.loss
    }
    val bgColor = when {
        validQoq == null -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        validQoq >= 0.0 -> marketColors.gainContainer.copy(alpha = 0.55f)
        else -> marketColors.lossContainer.copy(alpha = 0.55f)
    }
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = bgColor,
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = marketColors.subtleText,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = formatHoldingPercent(validLatest),
                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = if (validLatest != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatShareholdingDelta(validQoq),
                style = TabularPriceStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                color = deltaColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
