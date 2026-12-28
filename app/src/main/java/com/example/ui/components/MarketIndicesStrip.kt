package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.MarketIndex
import com.example.ui.theme.LocalMarketColors
import com.example.ui.theme.TabularPriceStyle

@Composable
fun MarketIndicesStrip(
    indices: List<MarketIndex>,
    isMarketOpen: Boolean = com.example.util.MarketHoursUtil.isIndianMarketOpen(),
    isOffline: Boolean = false,
    modifier: Modifier = Modifier
) {
    val marketColors = LocalMarketColors.current
    val uniqueIndices = remember(indices) { indices.distinctBy { it.symbol } }

    LazyRow(
        modifier = modifier.testTag("market_indices_strip"),
        contentPadding = PaddingValues(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(uniqueIndices, key = { it.symbol }) { index ->
            val isVix = index.symbol.contains("VIX")
            val isPositive = index.change >= 0
            val trendColor = when {
                isVix -> if (isPositive) marketColors.loss else marketColors.gain
                isPositive -> marketColors.gain
                else -> marketColors.loss
            }
            val trendBg = when {
                isVix -> if (isPositive) marketColors.lossContainer else marketColors.gainContainer
                isPositive -> marketColors.gainContainer
                else -> marketColors.lossContainer
            }
            val statusLabel = when {
                isOffline -> "CACHED"
                !isMarketOpen -> "CLOSED"
                index.isDelayed && index.delayMinutes > 0 -> "DELAYED ${index.delayMinutes}m"
                index.isDelayed -> "DELAYED"
                else -> "LIVE"
            }
            val statusColor = when {
                isOffline || index.isDelayed -> marketColors.signalAmber
                !isMarketOpen -> marketColors.subtleText
                else -> marketColors.gain
            }
            val timestampText = if (index.lastUpdatedMillis > 0L || !isMarketOpen) {
                com.example.util.MarketHoursUtil.formatExchangeQuoteTimestamp(
                    exchangeTimestampMillis = 0L,
                    fallbackUpdatedMillis = index.lastUpdatedMillis,
                    includeDateWhenClosed = true,
                    includeClosedPrefix = false
                )
            } else {
                "—"
            }
            val tagKey = index.displayName.lowercase().replace(" ", "_")

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, marketColors.cardBorder),
                modifier = Modifier
                    .widthIn(min = 132.dp)
                    .testTag("index_card_$tagKey")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = index.displayName,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = marketColors.subtleText,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = trendBg
                        ) {
                            Text(
                                text = Formatters.formatSignedPercent(index.changePercent),
                                style = TabularPriceStyle.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = trendColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = Formatters.formatNumber(index.price),
                        style = TabularPriceStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = statusColor,
                            maxLines = 1,
                            modifier = Modifier.testTag("index_status_$tagKey")
                        )
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                            color = marketColors.subtleText
                        )
                        Text(
                            text = timestampText,
                            style = TabularPriceStyle.copy(fontSize = 8.sp),
                            color = marketColors.subtleText,
                            maxLines = 1,
                            modifier = Modifier.testTag("index_timestamp_$tagKey")
                        )
                    }
                }
            }
        }
    }
}
