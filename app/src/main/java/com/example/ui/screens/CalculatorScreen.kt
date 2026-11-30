package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.Formatters
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.viewmodel.CalculatorUiState

@Composable
fun CalculatorScreen(
    uiState: CalculatorUiState,
    onQuantityChange: (String) -> Unit,
    onEntryPriceChange: (String) -> Unit,
    onTargetPriceChange: (String) -> Unit,
    onStopLossChange: (String) -> Unit,
    onSetIntraday: (Boolean) -> Unit,
    onSetShortSell: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val b = uiState.breakdown
    val netColor = if (b.netPnl >= 0) marketColors.gain else marketColors.loss

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
            Text(
                text = if (uiState.selectedSymbol != null) {
                    "Margin & Brokerage • ${uiState.selectedSymbol}"
                } else {
                    "Intraday Margin & Brokerage"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "NSE Equity MIS (5x Leverage) & Delivery (CNC) statutory breakdown",
                style = MaterialTheme.typography.bodySmall,
                color = marketColors.subtleText
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Mode Selectors
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = uiState.isIntraday,
                    onClick = { onSetIntraday(true) },
                    label = { Text("Intraday MIS (5x)") },
                    modifier = Modifier.testTag("calc_mode_intraday")
                )
                FilterChip(
                    selected = !uiState.isIntraday,
                    onClick = { onSetIntraday(false) },
                    label = { Text("Delivery CNC (1x)") },
                    modifier = Modifier.testTag("calc_mode_delivery")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !uiState.isShortSell,
                    onClick = { onSetShortSell(false) },
                    label = { Text("Buy (Long)") },
                    modifier = Modifier.testTag("calc_side_long")
                )
                FilterChip(
                    selected = uiState.isShortSell,
                    onClick = { onSetShortSell(true) },
                    label = { Text("Sell (Short)") },
                    modifier = Modifier.testTag("calc_side_short")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Numeric Inputs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = uiState.quantityInput,
                    onValueChange = onQuantityChange,
                    label = { Text("Quantity") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_quantity_input")
                )
                OutlinedTextField(
                    value = uiState.entryPriceInput,
                    onValueChange = onEntryPriceChange,
                    label = { Text("Entry (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_entry_input")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = uiState.targetPriceInput,
                    onValueChange = onTargetPriceChange,
                    label = { Text("Target (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_target_input")
                )
                OutlinedTextField(
                    value = uiState.stopLossInput,
                    onValueChange = onStopLossChange,
                    label = { Text("Stop-Loss (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calc_stoploss_input")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Hero P&L & Margin Summary Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                text = "Required Margin (${b.leverageMultiplier.toInt()}x)",
                                style = MaterialTheme.typography.labelMedium,
                                color = marketColors.subtleText
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = Formatters.formatInr(b.requiredMargin),
                                style = TabularPriceStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Net P&L at Target",
                                style = MaterialTheme.typography.labelMedium,
                                color = marketColors.subtleText
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = Formatters.formatInr(b.netPnl),
                                style = TabularPriceStyle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                                color = netColor
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatPair("Breakeven", Formatters.formatInr(b.breakevenPrice), MaterialTheme.colorScheme.primary)
                        StatPair("Stop-Loss Risk", Formatters.formatInr(b.stopLossPnl), marketColors.loss)
                        StatPair("Risk : Reward", "1 : ${String.format("%.2f", b.riskRewardRatio)}", MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Statutory Taxes & Charges Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calc_charges_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "NSE Charges & Taxes Breakdown",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    ChargeRow("Turnover", Formatters.formatInr(b.turnover))
                    ChargeRow("Brokerage (Buy + Sell)", Formatters.formatInr(b.brokerage))
                    ChargeRow("STT (Securities Transaction Tax)", Formatters.formatInr(b.stt))
                    ChargeRow("NSE Exchange Txn Charge", Formatters.formatInr(b.exchangeTxnCharge))
                    ChargeRow("SEBI Turnover Fee", Formatters.formatInr(b.sebiCharges))
                    ChargeRow("Stamp Duty", Formatters.formatInr(b.stampDuty))
                    ChargeRow("GST (18%)", Formatters.formatInr(b.gst))
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Total Taxes & Charges",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = Formatters.formatInr(b.totalCharges),
                            style = TabularPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                            color = marketColors.signalAmber
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatPair(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = LocalMarketColors.current.subtleText
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = TabularPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = color
        )
    }
}

@Composable
private fun ChargeRow(label: String, amount: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = LocalMarketColors.current.subtleText
        )
        Text(
            text = amount,
            style = TabularPriceStyle.copy(fontSize = 12.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
