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
import androidx.compose.runtime.mutableStateOf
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
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.TextMuted
import com.example.util.MarketHoursUtil
import com.example.util.MarketSessionInfo
import kotlinx.coroutines.delay

/**
 * MarketStatusBadge: Reusable composable utilizing existing Indian market-hours logic
 * (from MarketHoursUtil) to display OPEN, CLOSED, or SPECIAL SESSION with appropriate theme colors.
 */
@Composable
fun MarketStatusBadge(
  modifier: Modifier = Modifier,
  nowMillis: Long = System.currentTimeMillis(),
  customSessionInfo: MarketSessionInfo? = null,
  showDot: Boolean = true,
  onClick: (() -> Unit)? = null
) {
  var currentMillis by remember { mutableLongStateOf(nowMillis) }

  // Auto-refresh market session state every 10 seconds if relying on system clock
  LaunchedEffect(nowMillis) {
    if (nowMillis == 0L || customSessionInfo == null) {
      while (true) {
        currentMillis = System.currentTimeMillis()
        delay(10_000L)
      }
    } else {
      currentMillis = nowMillis
    }
  }

  val sessionInfo = customSessionInfo ?: remember(currentMillis) {
    MarketHoursUtil.evaluateMarketSession(currentMillis)
  }

  val (statusText, statusColor) = when {
    sessionInfo.isSpecialSession && sessionInfo.isOpen -> {
      "SPECIAL SESSION" to AccentGold
    }
    sessionInfo.isOpen -> {
      "OPEN" to BullishGreen
    }
    else -> {
      "CLOSED" to Color(0xFF94A3B8)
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
    .testTag("market_status_badge")

  Box(
    modifier = boxModifier,
    contentAlignment = Alignment.Center
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      if (showDot) {
        Box(
          modifier = Modifier
            .size(5.dp)
            .clip(CircleShape)
            .background(statusColor)
        )
      }
      Text(
        text = statusText,
        color = statusColor,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        softWrap = false
      )
    }
  }
}
