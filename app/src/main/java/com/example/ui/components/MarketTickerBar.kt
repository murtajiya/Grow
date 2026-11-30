package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

data class MarketIndex(
  val name: String,
  val value: String,
  val change: String,
  val isPositive: Boolean
)

@Composable
fun MarketTickerBar(
  indices: List<MarketIndex> = emptyList(),
  modifier: Modifier = Modifier
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .background(SurfaceDark)
      .horizontalScroll(rememberScrollState())
      .padding(horizontal = 8.dp, vertical = 2.5.dp),
    horizontalArrangement = Arrangement.spacedBy(5.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (indices.isEmpty()) {
      Row(
        modifier = Modifier
          .clip(RoundedCornerShape(5.dp))
          .background(SurfaceElevated)
          .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        Box(
          modifier = Modifier
            .size(5.dp)
            .clip(CircleShape)
            .background(TextMuted)
        )
        Text(
          text = "Syncing live NIFTY 50, BANK NIFTY, SENSEX, INDIA VIX...",
          color = TextSecondary,
          fontSize = 9.5.sp,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          softWrap = false
        )
      }
    } else {
      indices.forEach { item ->
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(SurfaceElevated)
            .padding(horizontal = 7.dp, vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Box(
            modifier = Modifier
              .size(5.dp)
              .clip(CircleShape)
              .background(if (item.isPositive) BullishGreen else BearishRed)
          )
          Text(
            text = item.name,
            color = TextSecondary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
          )
          Text(
            text = item.value,
            color = TextPrimary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
          )
          Text(
            text = item.change,
            color = if (item.isPositive) BullishGreen else BearishRed,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
          )
        }
      }
    }
  }
}
