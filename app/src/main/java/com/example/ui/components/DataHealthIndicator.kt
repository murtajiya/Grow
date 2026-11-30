package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
 * DataHealthIndicator: Reusable composable that accurately compares the current time with
 * exchange-provided data timestamps and displays REAL-TIME, DELAYED, or STALE.
 */
@Composable
fun DataHealthIndicator(
  modifier: Modifier = Modifier,
  dataTimestampMillis: Long = 0L,
  exchangeTimeStr: String = "",
  isProviderFlaggedDelayed: Boolean = false,
  hasFetchFailed: Boolean = false,
  showAgeSuffix: Boolean = false,
  onClick: (() -> Unit)? = null
) {
  var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

  // Re-check freshness every 5 seconds to transition between REAL-TIME -> DELAYED -> STALE dynamically
  LaunchedEffect(dataTimestampMillis, exchangeTimeStr, isProviderFlaggedDelayed, hasFetchFailed) {
    while (true) {
      nowMillis = System.currentTimeMillis()
      delay(5_000L)
    }
  }

  // Calculate effective timestamp from exchangeTimeStr if raw millis not provided
  val effectiveDataTimestampMillis = remember(dataTimestampMillis, exchangeTimeStr, nowMillis) {
    if (dataTimestampMillis > 0L) {
      dataTimestampMillis
    } else if (exchangeTimeStr.isNotBlank()) {
      val delaySec = MarketHoursUtil.calculateDataDelayFromTimeString(exchangeTimeStr, nowMillis) ?: 0L
      (nowMillis - delaySec * 1000L).coerceAtLeast(1L)
    } else {
      nowMillis
    }
  }

  val statusLabel = MarketHoursUtil.evaluateTimestampFreshnessStatus(
    dataTimestampMillis = effectiveDataTimestampMillis,
    nowMillis = nowMillis,
    isProviderFlaggedDelayed = isProviderFlaggedDelayed,
    hasFetchFailed = hasFetchFailed
  )

  val statusColor = when (statusLabel) {
    "REAL-TIME" -> BullishGreen
    "DELAYED" -> AccentGold
    else -> BearishRed // "STALE"
  }

  val ageSeconds = ((nowMillis - effectiveDataTimestampMillis) / 1000L).coerceAtLeast(0L)

  val displayText = buildString {
    append(statusLabel)
    if (showAgeSuffix) {
      if (exchangeTimeStr.isNotBlank() && exchangeTimeStr != "--:--:--") {
        append(" • ")
        append(exchangeTimeStr.replace(" IST", ""))
      } else if (ageSeconds > 0L) {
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

  val boxModifier = modifier
    .clip(RoundedCornerShape(4.dp))
    .background(statusColor.copy(alpha = 0.16f))
    .border(0.5.dp, statusColor.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
    .then(
      if (onClick != null) Modifier.clickable { onClick() } else Modifier
    )
    .padding(horizontal = 5.dp, vertical = 2.dp)
    .testTag("data_health_indicator")

  Box(
    modifier = boxModifier,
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
          .background(statusColor)
      )
      Text(
        text = displayText,
        color = statusColor,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        softWrap = false
      )
    }
  }
}
