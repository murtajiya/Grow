package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.IndicatorRating
import com.example.data.model.Stock
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BearishRedDim
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.BullishGreenDim
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TradingViewTechnicalRatingCard(
  stock: Stock,
  modifier: Modifier = Modifier
) {
  var selectedTf by remember { mutableStateOf("15m") }
  var isOscillatorsExpanded by remember { mutableStateOf(false) }
  var isMaExpanded by remember { mutableStateOf(false) }

  val timeframes = listOf("5m", "10m", "15m", "30m", "Daily", "Weekly")
  val rating = remember(stock, selectedTf) {
    stock.getTimeframeTechnicalRating(selectedTf)
  }

  val summaryColor = when (rating.summary) {
    "STRONG BUY" -> Color(0xFF00E676)
    "BUY" -> BullishGreen
    "NEUTRAL" -> AccentGold
    "SELL" -> Color(0xFFFF7043)
    else -> BearishRed // STRONG SELL
  }

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
    border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceBorder)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(8.dp)
    ) {
      // Header: Technical Analysis Score Title & 0-100 Score Pill
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Icon(
            imageVector = Icons.Default.Speed,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.size(16.dp)
          )
          Column {
            Text(
              text = "TECHNICAL ANALYSIS SCORE",
              color = AccentCyan,
              fontSize = 10.5.sp,
              fontWeight = FontWeight.Bold,
              letterSpacing = 0.5.sp
            )
            Text(
              text = "Exchange Oscillator & MA Consensus",
              color = TextSecondary,
              fontSize = 9.5.sp
            )
          }
        }

        // Prominent 0–100 Score Badge
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(summaryColor.copy(alpha = 0.16f))
            .border(1.dp, summaryColor, RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = "SCORE: ",
              color = TextMuted,
              fontSize = 8.5.sp,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = "${rating.score100}",
              color = summaryColor,
              fontSize = 14.sp,
              fontWeight = FontWeight.ExtraBold
            )
            Text(
              text = "/100",
              color = TextMuted,
              fontSize = 8.5.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Timeframe Tab Selector (5m, 10m, 15m, 30m, Daily, Weekly)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(7.dp))
          .background(SurfaceVariantDark)
          .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
      ) {
        timeframes.forEach { tf ->
          val isSel = selectedTf == tf
          Box(
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(5.dp))
              .background(if (isSel) AccentCyan else Color.Transparent)
              .clickable { selectedTf = tf }
              .padding(vertical = 3.5.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(
              text = tf,
              color = if (isSel) OnPrimaryGreen else TextSecondary,
              fontSize = 10.5.sp,
              fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Semicircular Technical Speedometer / Gauge (compact layout utilizing horizontal space)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Box(
          modifier = Modifier
            .weight(1f)
            .height(82.dp),
          contentAlignment = Alignment.Center
        ) {
          TechnicalSpeedometerGauge(score = rating.score)
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 24.dp)
          ) {
            Text(
              text = rating.summary,
              color = summaryColor,
              fontSize = 14.sp,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 0.4.sp
            )
          }
        }

        // Compact breakdown stats utilizing right-hand blank space beside speedometer
        Column(
          modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .padding(horizontal = 10.dp, vertical = 6.dp),
          verticalArrangement = Arrangement.spacedBy(3.dp),
          horizontalAlignment = Alignment.End
        ) {
          Text(
            text = "${rating.buyCount} Bullish",
            color = BullishGreen,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = "${rating.neutralCount} Neutral",
            color = AccentGold,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = "${rating.sellCount} Bearish",
            color = BearishRed,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
          )
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // 5-Level Signal Scale Indicator Bar
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(6.dp))
          .background(SurfaceVariantDark)
          .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
      ) {
        val signals = listOf(
          "STRONG SELL" to BearishRed,
          "SELL" to Color(0xFFFF7043),
          "NEUTRAL" to AccentGold,
          "BUY" to BullishGreen,
          "STRONG BUY" to Color(0xFF00E676)
        )

        signals.forEach { (sig, col) ->
          val isCurrent = rating.summary == sig
          Box(
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(4.dp))
              .background(if (isCurrent) col.copy(alpha = 0.25f) else Color.Transparent)
              .border(if (isCurrent) 1.dp else 0.dp, if (isCurrent) col else Color.Transparent, RoundedCornerShape(4.dp))
              .padding(vertical = 2.5.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(
              text = sig,
              color = if (isCurrent) col else TextMuted,
              fontSize = 8.sp,
              fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Normal,
              textAlign = TextAlign.Center,
              maxLines = 1
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Summary Meters: Oscillators & Moving Averages
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        // Oscillators Summary Box
        SummaryPillarBox(
          title = "OSCILLATORS (9)",
          verdict = rating.oscillatorsSummary,
          buy = rating.oscillatorsBuy,
          neutral = rating.oscillatorsNeutral,
          sell = rating.oscillatorsSell,
          isExpanded = isOscillatorsExpanded,
          onToggle = { isOscillatorsExpanded = !isOscillatorsExpanded },
          modifier = Modifier.weight(1f)
        )

        // Moving Averages Summary Box
        SummaryPillarBox(
          title = "MOVING AVERAGES (12)",
          verdict = rating.movingAveragesSummary,
          buy = rating.movingAveragesBuy,
          neutral = rating.movingAveragesNeutral,
          sell = rating.movingAveragesSell,
          isExpanded = isMaExpanded,
          onToggle = { isMaExpanded = !isMaExpanded },
          modifier = Modifier.weight(1f)
        )
      }

      // Detailed Oscillators Breakdown Table (RSI, Stochastic, Williams %R, CCI, ADX, MACD, etc.)
      AnimatedVisibility(visible = isOscillatorsExpanded) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
            .padding(10.dp)
        ) {
          Text(
            text = "INDIVIDUAL OSCILLATOR SIGNALS (${selectedTf})",
            color = AccentCyan,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
          )
          Spacer(modifier = Modifier.height(6.dp))
          rating.oscillators.forEachIndexed { i, ind ->
            IndicatorRow(ind)
            if (i < rating.oscillators.lastIndex) {
              HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)
            }
          }
        }
      }

      // Detailed Moving Averages Breakdown Table (EMA 10/20/50/100/200, SMA 10/20/50/100/200, VWAP)
      AnimatedVisibility(visible = isMaExpanded) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
            .padding(10.dp)
        ) {
          Text(
            text = "MOVING AVERAGE SIGNALS (${selectedTf})",
            color = AccentCyan,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
          )
          Spacer(modifier = Modifier.height(6.dp))
          rating.movingAverages.forEachIndexed { i, ind ->
            IndicatorRow(ind)
            if (i < rating.movingAverages.lastIndex) {
              HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SummaryPillarBox(
  title: String,
  verdict: String,
  buy: Int,
  neutral: Int,
  sell: Int,
  isExpanded: Boolean,
  onToggle: () -> Unit,
  modifier: Modifier = Modifier
) {
  val verdictColor = when {
    verdict.contains("BUY") -> BullishGreen
    verdict.contains("SELL") -> BearishRed
    else -> AccentGold
  }

  Column(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .background(SurfaceElevated)
      .clickable(onClick = onToggle)
      .padding(horizontal = 7.dp, vertical = 6.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(text = title, color = TextMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
      Icon(
        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
        contentDescription = null,
        tint = TextSecondary,
        modifier = Modifier.size(13.dp)
      )
    }

    Spacer(modifier = Modifier.height(2.dp))

    Text(
      text = verdict,
      color = verdictColor,
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold
    )

    Spacer(modifier = Modifier.height(4.dp))

    // Mini ratio bar: Sell (Red), Neutral (Gold), Buy (Green)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(4.dp)
        .clip(RoundedCornerShape(3.dp))
        .background(SurfaceBorder)
    ) {
      if (sell > 0) {
        Box(
          modifier = Modifier
            .weight(sell.toFloat())
            .height(4.dp)
            .background(BearishRed)
        )
      }
      if (neutral > 0) {
        Box(
          modifier = Modifier
            .weight(neutral.toFloat())
            .height(4.dp)
            .background(AccentGold)
        )
      }
      if (buy > 0) {
        Box(
          modifier = Modifier
            .weight(buy.toFloat())
            .height(4.dp)
            .background(BullishGreen)
        )
      }
    }

    Spacer(modifier = Modifier.height(4.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Text("$sell Sell", color = BearishRed, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
      Text("$neutral Neutral", color = AccentGold, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
      Text("$buy Buy", color = BullishGreen, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
    }
  }
}

@Composable
private fun IndicatorRow(item: IndicatorRating) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 2.5.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(
      text = item.name,
      color = TextPrimary,
      fontSize = 11.sp,
      fontWeight = FontWeight.Medium,
      modifier = Modifier.weight(1.3f)
    )

    Text(
      text = item.value,
      color = TextSecondary,
      fontSize = 11.sp,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.End,
      modifier = Modifier.weight(1f)
    )

    Box(
      modifier = Modifier.width(65.dp),
      contentAlignment = Alignment.CenterEnd
    ) {
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(4.dp))
          .background(
            when (item.action) {
              "BUY" -> BullishGreenDim
              "SELL" -> BearishRedDim
              else -> SurfaceElevated
            }
          )
          .padding(horizontal = 6.dp, vertical = 2.dp)
      ) {
        Text(
          text = item.action,
          color = when (item.action) {
            "BUY" -> BullishGreen
            "SELL" -> BearishRed
            else -> AccentGold
          },
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold
        )
      }
    }
  }
}

@Composable
private fun TechnicalSpeedometerGauge(
  score: Float, // -1.0f (Strong Sell) to +1.0f (Strong Buy)
  modifier: Modifier = Modifier
) {
  val needleColor = TextPrimary
  Canvas(
    modifier = modifier
      .fillMaxWidth()
      .height(82.dp)
  ) {
    val w = size.width
    val h = size.height
    val center = Offset(w / 2f, h * 0.88f)
    val radius = h * 0.78f

    // Draw background 5 arcs: Strong Sell, Sell, Neutral, Buy, Strong Buy
    val strokeWidth = 10f
    val arcRect = Size(radius * 2f, radius * 2f)
    val arcTopLeft = Offset(center.x - radius, center.y - radius)

    // Semicircle from 180° to 360° (span 180°)
    // 5 segments of 36° each
    val colors = listOf(
      Color(0xFFE53935), // Strong Sell
      Color(0xFFFF7043), // Sell
      Color(0xFFFFB300), // Neutral
      Color(0xFF66BB6A), // Buy
      Color(0xFF00E676)  // Strong Buy
    )

    colors.forEachIndexed { i, c ->
      drawArc(
        color = c,
        startAngle = 180f + (i * 36f) + 1f,
        sweepAngle = 34f,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcRect,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
      )
    }

    // Pointer angle: score -1.0 -> 180°, 0.0 -> 270°, +1.0 -> 360°
    val targetAngleDeg = 270f + (score * 85f)
    val targetAngleRad = Math.toRadians(targetAngleDeg.toDouble())
    val pointerLength = radius * 0.85f

    val tipX = (center.x + pointerLength * cos(targetAngleRad)).toFloat()
    val tipY = (center.y + pointerLength * sin(targetAngleRad)).toFloat()

    // Draw pointer needle
    drawLine(
      color = needleColor,
      start = center,
      end = Offset(tipX, tipY),
      strokeWidth = 3f,
      cap = StrokeCap.Round
    )

    // Center pivot circle
    drawCircle(color = AccentCyan, radius = 5f, center = center)
  }
}
