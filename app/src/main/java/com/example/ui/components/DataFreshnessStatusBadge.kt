package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
import com.example.util.ActualMarketDataStatus
import com.example.util.MarketHoursUtil
import kotlinx.coroutines.delay

/**
 * Reusable Data-Status Component that displays 'REAL-TIME', 'DELAYED', or 'STALE'
 * strictly based on the actual timestamp of incoming market data.
 */
@Composable
fun DataFreshnessStatusBadge(
  dataTimestampMillis: Long,
  isProviderFlaggedDelayed: Boolean = false,
  hasFetchFailed: Boolean = false,
  exchangeTimeText: String = "",
  showAgeSuffix: Boolean = false,
  modifier: Modifier = Modifier
) {
  var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

  // Re-evaluate freshness every 5 seconds so stale/delayed transitions happen automatically
  LaunchedEffect(dataTimestampMillis, isProviderFlaggedDelayed, hasFetchFailed) {
    while (true) {
      nowMillis = System.currentTimeMillis()
      delay(5_000L)
    }
  }

  val statusLabel = MarketHoursUtil.evaluateTimestampFreshnessStatus(
    dataTimestampMillis = dataTimestampMillis,
    nowMillis = nowMillis,
    isProviderFlaggedDelayed = isProviderFlaggedDelayed,
    hasFetchFailed = hasFetchFailed
  )

  val badgeColor = when (statusLabel) {
    "REAL-TIME" -> BullishGreen
    "DELAYED" -> AccentGold
    else -> BearishRed // "STALE"
  }

  val ageSeconds = if (dataTimestampMillis > 0L) {
    ((nowMillis - dataTimestampMillis) / 1000L).coerceAtLeast(0L)
  } else {
    -1L
  }

  val displayText = buildString {
    append(statusLabel)
    if (showAgeSuffix) {
      if (exchangeTimeText.isNotBlank() && exchangeTimeText != "--:--:--") {
        append(" • ")
        append(exchangeTimeText.replace(" IST", ""))
      } else if (ageSeconds >= 0L) {
        append(" (")
        append(
          when {
            ageSeconds < 60L -> "${ageSeconds}s"
            ageSeconds < 3600L -> "${ageSeconds / 60L}m"
            else -> "${ageSeconds / 3600L}h"
          }
        )
        append(")")
      }
    }
  }

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(4.dp))
      .background(badgeColor.copy(alpha = 0.16f))
      .border(0.5.dp, badgeColor.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
      .padding(horizontal = 5.dp, vertical = 2.dp)
      .testTag("data_freshness_status_badge"),
    contentAlignment = Alignment.Center
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      Box(
        modifier = Modifier
          .size(5.dp)
          .clip(CircleShape)
          .background(badgeColor)
      )
      Text(
        text = displayText,
        color = badgeColor,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        softWrap = false
      )
    }
  }
}

/**
 * Overload that maps [ActualMarketDataStatus] + timestamp directly to 'REAL-TIME', 'DELAYED', or 'STALE'.
 */
@Composable
fun DataFreshnessStatusBadge(
  status: ActualMarketDataStatus,
  exchangeTimeText: String = "",
  modifier: Modifier = Modifier
) {
  val label = when (status) {
    ActualMarketDataStatus.REAL_TIME -> "REAL-TIME"
    ActualMarketDataStatus.DELAYED -> "DELAYED"
    ActualMarketDataStatus.STALE_DATA -> "STALE"
    ActualMarketDataStatus.MARKET_CLOSED -> "STALE"
  }
  val badgeColor = when (label) {
    "REAL-TIME" -> BullishGreen
    "DELAYED" -> AccentGold
    else -> BearishRed
  }
  val displayText = if (exchangeTimeText.isNotBlank() && exchangeTimeText != "--:--:--" && label != "REAL-TIME") {
    "$label (${exchangeTimeText.replace(" IST", "")})"
  } else {
    label
  }

  Box(
    modifier = modifier
      .clip(RoundedCornerShape(4.dp))
      .background(badgeColor.copy(alpha = 0.16f))
      .border(0.5.dp, badgeColor.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
      .padding(horizontal = 5.dp, vertical = 2.dp)
      .testTag("data_freshness_status_badge"),
    contentAlignment = Alignment.Center
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      Box(
        modifier = Modifier
          .size(5.dp)
          .clip(CircleShape)
          .background(badgeColor)
      )
      Text(
        text = displayText,
        color = badgeColor,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        softWrap = false
      )
    }
  }
}
