package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.network.TechnicalAnalysisEngine
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BearishRedDim
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.BullishGreenDim
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun GrowwChartAnalysisCard(
  analysis: TechnicalAnalysisEngine.GrowwChartAnalysis,
  userHorizontalLevels: List<ChartAnnotation.HorizontalLine>,
  hasCandleData: Boolean,
  modifier: Modifier = Modifier
) {
  val verdictColor = when {
    analysis.verdict.contains("BUY") -> BullishGreen
    analysis.verdict.contains("SELL") -> BearishRed
    else -> AccentGold
  }
  val verdictBg = when {
    analysis.verdict.contains("BUY") -> BullishGreenDim
    analysis.verdict.contains("SELL") -> BearishRedDim
    else -> AccentGold.copy(alpha = 0.16f)
  }

  Card(
    modifier = modifier
      .fillMaxWidth()
      .testTag("groww_technical_analysis_card"),
    shape = RoundedCornerShape(10.dp),
    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
    border = BorderStroke(1.dp, SurfaceBorder)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp, vertical = 7.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp)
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
          Icon(
            imageVector = Icons.Default.Analytics,
            contentDescription = "Technical Chart Analysis",
            tint = AccentCyan,
            modifier = Modifier.size(15.dp)
          )
          Text(
            text = "TECHNICAL CHART ANALYSIS (${analysis.timeframe})",
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold
          )
        }

        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(verdictBg)
            .border(0.8.dp, verdictColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 2.5.dp)
        ) {
          Text(
            text = if (hasCandleData) "${analysis.verdict} • ${analysis.score100}/100" else "AWAITING FEED",
            color = verdictColor,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold
          )
        }
      }

      if (hasCandleData) {
        // Support & Resistance Summary Strip
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          LevelChip(
            label = "PERIOD LOW (SUP)",
            value = "₹${String.format(Locale.US, "%.2f", analysis.supportLevel)}",
            accent = BullishGreen,
            modifier = Modifier.weight(1f)
          )
          LevelChip(
            label = "PERIOD HIGH (RES)",
            value = "₹${String.format(Locale.US, "%.2f", analysis.resistanceLevel)}",
            accent = BearishRed,
            modifier = Modifier.weight(1f)
          )
          if (userHorizontalLevels.isNotEmpty()) {
            LevelChip(
              label = "DRAWN LEVEL",
              value = "₹${String.format(Locale.US, "%.2f", userHorizontalLevels.last().price)}",
              accent = AccentGold,
              modifier = Modifier.weight(1f)
            )
          }
        }

        // Indicator Signals Grid (2 columns)
        analysis.signals.chunked(2).forEach { pair ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            pair.forEach { sig ->
              val sigColor = when (sig.action) {
                "BUY" -> BullishGreen
                "SELL" -> BearishRed
                else -> AccentGold
              }
              Row(
                modifier = Modifier
                  .weight(1f)
                  .clip(RoundedCornerShape(6.dp))
                  .background(SurfaceVariantDark)
                  .padding(horizontal = 7.dp, vertical = 3.5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = sig.name,
                    color = TextMuted,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                  )
                  Text(
                    text = sig.value,
                    color = TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                  )
                }
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(sigColor.copy(alpha = 0.15f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                  Text(
                    text = sig.action,
                    color = sigColor,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold
                  )
                }
              }
            }
            if (pair.size == 1) {
              Spacer(modifier = Modifier.weight(1f))
            }
          }
        }
      } else {
        Text(
          text = "Technical indicators (SMA, EMA, VWAP, RSI, MACD) will compute once live exchange candles finish loading.",
          color = TextSecondary,
          fontSize = 10.5.sp
        )
      }
    }
  }
}

@Composable
private fun LevelChip(
  label: String,
  value: String,
  accent: androidx.compose.ui.graphics.Color,
  modifier: Modifier = Modifier
) {
  Column(
    modifier = modifier
      .clip(RoundedCornerShape(6.dp))
      .background(SurfaceElevated)
      .padding(horizontal = 6.dp, vertical = 3.dp)
  ) {
    Text(
      text = label,
      color = TextMuted,
      fontSize = 7.8.sp,
      fontWeight = FontWeight.Bold,
      maxLines = 1
    )
    Text(
      text = value,
      color = accent,
      fontSize = 10.5.sp,
      fontWeight = FontWeight.ExtraBold,
      maxLines = 1
    )
  }
}
