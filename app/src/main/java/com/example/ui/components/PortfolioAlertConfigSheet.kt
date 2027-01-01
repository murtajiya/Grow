package com.example.ui.components

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PortfolioAlertRuleEntity
import com.example.notifications.PortfolioAlertEngine
import com.example.ui.theme.LocalMarketColors

/**
 * Per-holding Portfolio-only entry/exit alert configuration sheet.
 * Accessible from Portfolio cards and Stock Detail (strictly when the stock is in Portfolio).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PortfolioAlertConfigSheet(
    symbol: String,
    ticker: String,
    companyName: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var rule by remember(symbol) {
        mutableStateOf(PortfolioAlertEngine.getOrDefaultRule(symbol))
    }
    var hasPermission by remember(context) {
        mutableStateOf(PortfolioAlertEngine.hasNotificationPermission(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted || PortfolioAlertEngine.hasNotificationPermission(context)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "$ticker Entry / Exit Alerts",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Portfolio-only • $companyName",
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close alert settings")
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(0.75.dp, marketColors.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Enable Portfolio Alerts for $ticker",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "${rule.activeTriggerCount} triggers active • ${rule.cooldownMinutes}m cooldown",
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText
                        )
                    }
                    Switch(
                        checked = rule.isEnabled,
                        onCheckedChange = { rule = rule.copy(isEnabled = it) },
                        modifier = Modifier.testTag("pf_alert_master_switch_$ticker")
                    )
                }
            }

            Text(
                text = "TECHNICAL & PRICE SIGNALS (LOCAL CACHED)",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                ),
                color = marketColors.subtleText
            )

            AlertToggleRow("TS Signal Flip / Crossover", "Buy / Neutral / Sell flips", rule.tsFlipEnabled) {
                rule = rule.copy(tsFlipEnabled = it)
            }
            AlertToggleRow("VWAP Cross", "Cross above or below intraday VWAP", rule.vwapCrossEnabled) {
                rule = rule.copy(vwapCrossEnabled = it)
            }
            AlertToggleRow("SuperTrend Flip", "Bullish / Bearish SuperTrend switch", rule.superTrendFlipEnabled) {
                rule = rule.copy(superTrendFlipEnabled = it)
            }
            AlertToggleRow("MACD Crossover", "Bullish or bearish signal crossover", rule.macdCrossEnabled) {
                rule = rule.copy(macdCrossEnabled = it)
            }
            AlertToggleRow("Support / Resistance Break", "Breaks S1 / S2 or R1 / R2 pivots", rule.supportResistanceEnabled) {
                rule = rule.copy(supportResistanceEnabled = it)
            }
            AlertToggleRow("Volume Surge (Bullish MVG)", "Pressure-confirmed MVG score threshold", rule.volumeSurgeEnabled) {
                rule = rule.copy(volumeSurgeEnabled = it)
            }
            if (rule.volumeSurgeEnabled) {
                ThresholdChipRow(
                    label = "MVG ≥",
                    options = listOf(60, 70, 80, 90),
                    selected = rule.volumeSurgeThreshold,
                    onSelect = { rule = rule.copy(volumeSurgeThreshold = it) }
                )
            }
            AlertToggleRow("Momentum Gainer", "MS / TS spike with +1.5% day move", rule.momentumGainerEnabled) {
                rule = rule.copy(momentumGainerEnabled = it)
            }
            if (rule.momentumGainerEnabled) {
                ThresholdChipRow(
                    label = "MS/TS ≥",
                    options = listOf(60, 70, 80, 90),
                    selected = rule.momentumThreshold,
                    onSelect = { rule = rule.copy(momentumThreshold = it) }
                )
            }

            HorizontalDivider(thickness = 0.6.dp, color = marketColors.cardBorder)

            Text(
                text = "NEWS SENTIMENT ALERTS (ZERO EXTRA POLLING)",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                ),
                color = marketColors.subtleText
            )
            AlertToggleRow("In News", "Any new cached headline", rule.inNewsEnabled) {
                rule = rule.copy(inNewsEnabled = it)
            }
            AlertToggleRow("Good News", "Positive / bullish sentiment headline", rule.goodNewsEnabled) {
                rule = rule.copy(goodNewsEnabled = it)
            }
            AlertToggleRow("Bad News", "Negative / bearish sentiment headline", rule.badNewsEnabled) {
                rule = rule.copy(badNewsEnabled = it)
            }

            HorizontalDivider(thickness = 0.6.dp, color = marketColors.cardBorder)

            Text(
                text = "DEDUPLICATION COOLDOWN",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                ),
                color = marketColors.subtleText
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(15 to "15m", 30 to "30m", 60 to "60m", 240 to "4h").forEach { (mins, label) ->
                    val selected = rule.cooldownMinutes == mins
                    FilterChip(
                        selected = selected,
                        onClick = { rule = rule.copy(cooldownMinutes = mins) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPermission) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    PortfolioAlertEngine.saveRule(rule)
                    Toast.makeText(
                        context,
                        "Saved Portfolio alert rules for $ticker",
                        Toast.LENGTH_SHORT
                    ).show()
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pf_alert_save_btn_$ticker")
            ) {
                Text("Save Portfolio Alerts")
            }
        }
    }
}

@Composable
private fun AlertToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val marketColors = LocalMarketColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = marketColors.subtleText
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThresholdChipRow(
    label: String,
    options: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(start = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { value ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    label = { Text("$value", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
    }
}
