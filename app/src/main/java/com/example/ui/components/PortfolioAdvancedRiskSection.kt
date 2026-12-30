package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.indicator.PortfolioAdvancedRiskMetrics
import com.example.domain.indicator.RiskTier
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortfolioAdvancedRiskSection(
    risk: PortfolioAdvancedRiskMetrics,
    onRiskFreeRateChanged: (Double) -> Unit,
    onAnalyzeSymbol: (String) -> Unit
) {
    val marketColors = LocalMarketColors.current
    var expanded by rememberSaveable("portfolio_advanced_risk_expanded") { mutableStateOf(false) }

    val (tierFg, tierBg) = when (risk.riskTier) {
        RiskTier.VERY_LOW -> marketColors.strongGain to marketColors.strongGainContainer
        RiskTier.LOW -> marketColors.gain to marketColors.gainContainer
        RiskTier.MODERATE -> marketColors.signalAmber to marketColors.signalAmberContainer
        RiskTier.HIGH -> marketColors.loss to marketColors.lossContainer.copy(alpha = 0.75f)
        RiskTier.VERY_HIGH -> marketColors.loss to marketColors.lossContainer
        RiskTier.UNAVAILABLE -> marketColors.subtleText to MaterialTheme.colorScheme.surfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(0.7.dp, marketColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_advanced_risk_section")
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(vertical = 2.dp)
                    .testTag("portfolio_advanced_risk_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Advanced Risk & Diversification",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(shape = RoundedCornerShape(5.dp), color = tierBg) {
                        Text(
                            text = risk.riskTier.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                            color = tierFg,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse advanced risk" else "Expand advanced risk",
                    tint = marketColors.subtleText,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Configurable Risk-Free Rate stepper (default 6.5%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Risk-Free Rate (Sharpe / Sortino / Alpha)",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = risk.coverageNote,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = marketColors.subtleText
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable {
                                        onRiskFreeRateChanged((risk.riskFreeRatePct - 0.5).coerceAtLeast(0.0))
                                    }
                                    .testTag("rf_rate_dec_btn")
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease risk-free rate", modifier = Modifier.size(14.dp))
                            }
                            Text(
                                text = String.format(Locale.US, "%.1f%%", risk.riskFreeRatePct),
                                style = TabularPriceStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable {
                                        onRiskFreeRateChanged((risk.riskFreeRatePct + 0.5).coerceAtMost(25.0))
                                    }
                                    .testTag("rf_rate_inc_btn")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase risk-free rate", modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    // Top 1 / Top 3 / Top 5 Concentration
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ConcTile("Top 1 (${risk.topHoldingTicker})", String.format(Locale.US, "%.1f%%", risk.top1Pct), risk.top1Pct >= 30.0, Modifier.weight(1f))
                        ConcTile("Top 3", String.format(Locale.US, "%.1f%%", risk.top3Pct), risk.top3Pct >= 70.0, Modifier.weight(1f))
                        ConcTile("Top 5", String.format(Locale.US, "%.1f%%", risk.top5Pct), risk.top5Pct >= 88.0, Modifier.weight(1f))
                    }

                    // Portfolio Risk Metrics Grid (1Y daily)
                    val miss = "Need ≥30 daily sessions"
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AdvRiskTile("Ann Volatility", risk.annualizedVolatilityPct?.let { String.format(Locale.US, "%.1f%%", it) }, miss)
                        AdvRiskTile("Daily Std Dev", risk.dailyStdDevPct?.let { String.format(Locale.US, "%.2f%%", it) }, miss)
                        AdvRiskTile("Downside Dev", risk.downsideDeviationPct?.let { String.format(Locale.US, "%.1f%%", it) }, miss)
                        AdvRiskTile("Max Drawdown", risk.maxDrawdownPct?.let { String.format(Locale.US, "−%.1f%%", it) }, miss)
                        AdvRiskTile("Sharpe Ratio", risk.sharpeRatio?.let { String.format(Locale.US, "%.2f", it) }, miss)
                        AdvRiskTile("Sortino Ratio", risk.sortinoRatio?.let { String.format(Locale.US, "%.2f", it) }, miss)
                        AdvRiskTile("Alpha (Ann)", risk.alphaAnnualizedPct?.let { String.format(Locale.US, "%+.1f%%", it) }, "Needs β + overlap")
                        AdvRiskTile("Bench Corr", risk.benchmarkCorrelation?.let { String.format(Locale.US, "%.2f", it) }, "Needs N50 overlap")
                        AdvRiskTile("VaR (95% 1D)", risk.var95DailyPct?.let { String.format(Locale.US, "−%.2f%%", it) }, miss)
                    }

                    Text(
                        text = "Assumptions: ${risk.varAssumptions} • ${risk.lookbackLabel} • 252 trading days/yr • Default Rf 6.5%.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 10.sp),
                        color = marketColors.subtleText
                    )

                    // Warnings
                    if (risk.concentrationWarnings.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            risk.concentrationWarnings.forEach { w ->
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = marketColors.signalAmberContainer,
                                    border = BorderStroke(0.5.dp, marketColors.signalAmber.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, contentDescription = "Risk warning", tint = marketColors.signalAmber, modifier = Modifier.size(12.dp))
                                        Text(w, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold), color = marketColors.signalAmber)
                                    }
                                }
                            }
                        }
                    }

                    // Risk Contribution by Holding
                    if (risk.riskContributions.isNotEmpty()) {
                        HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder)
                        Text(
                            text = "Risk Contribution by Holding",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            risk.riskContributions.take(6).forEach { rc ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { onAnalyzeSymbol(rc.symbol) }
                                        .padding(vertical = 1.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${rc.ticker} (${String.format(Locale.US, "%.1f%%", rc.weightPct)} wt)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium)
                                    )
                                    val contribTxt = rc.contributionPct?.let { String.format(Locale.US, "%.1f%% risk", it) } ?: "N/A (short history)"
                                    Text(
                                        text = contribTxt,
                                        style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                        color = if (rc.contributionPct != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText
                                    )
                                }
                            }
                        }
                    }

                    // Industry Exposure
                    if (risk.industryExposure.isNotEmpty()) {
                        HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder)
                        Text(
                            text = "Industry Exposure (Exact Classification)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            risk.industryExposure.take(8).forEach { ind ->
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(0.5.dp, marketColors.cardBorder)
                                ) {
                                    Text(
                                        text = "${ind.industry} ${String.format(Locale.US, "%.1f%%", ind.weightPct)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Pairwise Correlation Matrix
                    HorizontalDivider(thickness = 0.5.dp, color = marketColors.cardBorder)
                    Text(
                        text = "Holding Correlation Matrix (1Y Daily)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    )
                    val cm = risk.correlationMatrix
                    if (cm == null) {
                        Text(
                            text = "N/A — ${risk.correlationUnavailableReason ?: "Insufficient overlapping history"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                            color = marketColors.subtleText
                        )
                    } else {
                        Column(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Spacer(modifier = Modifier.width(46.dp))
                                cm.tickers.forEach { t ->
                                    Text(
                                        text = t.take(5),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        modifier = Modifier.width(38.dp)
                                    )
                                }
                            }
                            cm.tickers.forEachIndexed { i, rowTicker ->
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = rowTicker.take(6),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(46.dp)
                                    )
                                    cm.matrix[i].forEach { corr ->
                                        val bg: Color
                                        val fg: Color
                                        when {
                                            corr == null -> {
                                                bg = MaterialTheme.colorScheme.surface
                                                fg = marketColors.subtleText
                                            }
                                            corr >= 0.75 -> {
                                                bg = marketColors.lossContainer
                                                fg = marketColors.loss
                                            }
                                            corr <= 0.15 -> {
                                                bg = marketColors.gainContainer
                                                fg = marketColors.gain
                                            }
                                            else -> {
                                                bg = MaterialTheme.colorScheme.surface
                                                fg = MaterialTheme.colorScheme.onSurface
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = bg,
                                            modifier = Modifier
                                                .width(38.dp)
                                                .height(20.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = corr?.let { String.format(Locale.US, "%.2f", it) } ?: "N/A",
                                                    style = TabularPriceStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                                                    color = fg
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
    }
}

@Composable
private fun ConcTile(label: String, value: String, warn: Boolean, modifier: Modifier = Modifier) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, if (warn) marketColors.signalAmber.copy(alpha = 0.6f) else marketColors.cardBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = marketColors.subtleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = value,
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = if (warn) marketColors.signalAmber else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun AdvRiskTile(label: String, value: String?, missingReason: String) {
    val marketColors = LocalMarketColors.current
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, marketColors.cardBorder),
        modifier = Modifier.width(102.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp), color = marketColors.subtleText, maxLines = 1)
            Text(
                text = value ?: "N/A",
                style = TabularPriceStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                color = if (value != null) MaterialTheme.colorScheme.onSurface else marketColors.subtleText
            )
            if (value == null) {
                Text(
                    text = missingReason,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp),
                    color = marketColors.subtleText.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
