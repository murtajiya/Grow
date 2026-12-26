package com.example.ui.components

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.FinancialMetricGrowth
import com.example.data.model.FundamentalData
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TabularPriceStyle
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.ThemeState
import com.example.util.FinancialCalculationUtil
import com.example.util.GrowthCellValue
import com.example.util.GrowthValueState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

private val PositiveGrowthGreen = Color(0xFF10B981)
private val NegativeGrowthRed = Color(0xFFEF4444)

@Composable
fun FundamentalScoreCard(
  fundamentals: FundamentalData,
  modifier: Modifier = Modifier
) {
  val fsScore = androidx.compose.runtime.remember(fundamentals.growthBreakdown) {
    FinancialCalculationUtil.calculateSixteenPointGrowthScore(fundamentals.growthBreakdown)
  }

  val classificationColor = when {
    !fsScore.isAllNa -> when (fsScore.rating) {
      "Strong" -> PositiveGrowthGreen
      "Good" -> AccentCyan
      "Average" -> AccentGold
      "Weak" -> NegativeGrowthRed
      else -> TextMuted
    }
    fundamentals.growthClassification == "Strong Growth" || fundamentals.growthClassification == "Turnaround" -> PositiveGrowthGreen
    fundamentals.growthClassification == "Positive Growth" -> AccentCyan
    fundamentals.growthClassification == "Moderate Growth" -> AccentGold
    fundamentals.growthClassification == "Weak Growth" -> Color(0xFFF97316)
    fundamentals.growthClassification == "Negative Growth" || fundamentals.growthClassification == "Loss Making" -> NegativeGrowthRed
    else -> TextMuted
  }

  // Rule 6: OPM calculated dynamically using (TTM Operating Profit / TTM Revenue) * 100
  val dynamicOpm = FinancialCalculationUtil.calculateOpm(
    ttmOperatingProfit = fundamentals.ttmOperatingProfit,
    ttmRevenue = fundamentals.ttmRevenue
  ) ?: fundamentals.operatingMargin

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
      // Header: Fundamental Growth Analysis Title & Score Pill
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f)
        ) {
          Icon(
            imageVector = Icons.Default.AutoGraph,
            contentDescription = null,
            tint = PositiveGrowthGreen,
            modifier = Modifier.size(17.dp)
          )
          Column {
            Text(
              text = "FUNDAMENTAL GROWTH ANALYSIS",
              color = PositiveGrowthGreen,
              fontSize = 10.5.sp,
              fontWeight = FontWeight.Bold,
              letterSpacing = 0.4.sp
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              val ratingLabel = if (!fsScore.isAllNa) fsScore.rating.uppercase(Locale.US) else fundamentals.growthClassification.uppercase(Locale.US)
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(4.dp))
                  .background(classificationColor.copy(alpha = 0.2f))
                  .border(0.8.dp, classificationColor, RoundedCornerShape(4.dp))
                  .padding(horizontal = 5.dp, vertical = 1.dp)
              ) {
                Text(
                  text = ratingLabel,
                  color = classificationColor,
                  fontSize = 9.5.sp,
                  fontWeight = FontWeight.ExtraBold
                )
              }
              val ratingSub = if (!fsScore.isAllNa) "16-Point FS (${fsScore.percentage.toInt()}%)" else fundamentals.ratingCategory
              Text(
                text = ratingSub,
                color = TextSecondary,
                fontSize = 10.sp,
                maxLines = 1
              )
            }
          }
        }

        // Overall Fundamental Growth Score (16-Point FS or N/A)
        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(classificationColor.copy(alpha = 0.16f))
            .border(1.dp, classificationColor, RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = if (!fsScore.isAllNa) "16-PT FS" else "GROWTH SCORE",
              color = TextMuted,
              fontSize = 7.5.sp,
              fontWeight = FontWeight.Bold
            )
            if (!fsScore.isAllNa) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
              ) {
                Text(
                  text = "${fsScore.totalScore}",
                  color = classificationColor,
                  fontSize = 16.sp,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "/${fsScore.maxPossibleScore}",
                  color = TextMuted,
                  fontSize = 9.5.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            } else if (fundamentals.overallScore != null) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
              ) {
                Text(
                  text = "${fundamentals.overallScore}",
                  color = classificationColor,
                  fontSize = 16.sp,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "/100",
                  color = TextMuted,
                  fontSize = 9.5.sp,
                  fontWeight = FontWeight.Bold
                )
              }
            } else {
              Text(
                text = "N/A",
                color = TextMuted,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Reporting Period & Narrative Banner
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(7.dp))
          .background(SurfaceVariantDark)
          .border(1.dp, SurfaceBorder, RoundedCornerShape(7.dp))
          .padding(horizontal = 7.dp, vertical = 5.dp)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Icon(
              imageVector = Icons.Default.CalendarMonth,
              contentDescription = null,
              tint = AccentGold,
              modifier = Modifier.size(12.dp)
            )
            Text(
              text = "REPORTING PERIOD: ${fundamentals.reportingPeriod}",
              color = AccentGold,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold
            )
          }
          Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
          ) {
            Icon(
              imageVector = Icons.Default.Verified,
              contentDescription = null,
              tint = if (fundamentals.isVerified) PositiveGrowthGreen else TextMuted,
              modifier = Modifier.size(13.dp)
            )
            Text(
              text = fundamentals.growthVerdict,
              color = if (ThemeState.isDayMode) Color(0xFF1E40AF) else Color(0xFF93C5FD),
              fontSize = 9.5.sp,
              lineHeight = 12.5.sp
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // =========================================================================
      // DEDICATED GROWTH BREAKDOWN TABLE: QOQ | quarterly YOY | TTM YoY | YOY
      // =========================================================================
      Text(
        text = "FINANCIAL P&L GROWTH (QOQ | quarterly YOY | TTM YoY | YOY)",
        color = TextMuted,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.2.sp,
        maxLines = 1
      )
      Spacer(modifier = Modifier.height(2.dp))

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(SurfaceVariantDark)
          .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
          .padding(horizontal = 7.dp, vertical = 4.dp)
          .testTag("fundamental_growth_table")
      ) {
        // Explicit 4-column standardized growth header: QOQ | quarterly YOY | TTM YoY | YOY
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "P&L METRIC",
            color = TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1.25f)
          )
          Text(
            text = "QOQ",
            color = TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.9f)
          )
          Text(
            text = "quarterly YOY",
            color = TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.1f)
          )
          Text(
            text = "TTM YoY",
            color = TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.95f)
          )
          Text(
            text = "YOY",
            color = TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.9f)
          )
        }

        HorizontalDivider(thickness = 0.8.dp, color = SurfaceBorder)

        // 16-point FS Table Rows for Revenue, Operating Profit, PAT, and Diluted EPS (0/1 pt per cell)
        fsScore.rows.forEachIndexed { idx, fsRow ->
          GrowthMetricScoreTableRow(fsRow = fsRow)
          if (idx < fsScore.rows.lastIndex) {
            HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder.copy(alpha = 0.6f))
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // 16-Point FS Score & Performance Drivers/Weaknesses Breakdown
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(SurfaceVariantDark)
          .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
          .padding(horizontal = 7.dp, vertical = 5.dp)
          .testTag("fs_score_summary_card")
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "16-POINT FS SCORE:",
              color = TextMuted,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
            Text(
              text = if (!fsScore.isAllNa) "${fsScore.totalScore}/${fsScore.maxPossibleScore} (${String.format(Locale.US, "%.1f", fsScore.percentage)}%) • ${fsScore.rating}" else "N/A",
              color = classificationColor,
              fontSize = 9.5.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              softWrap = false
            )
          }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("fs_subscores_row"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
              Text(
                text = "Quarterly: ${fsScore.quarterlyMomentumScore}/${fsScore.quarterlyMaxScore}",
                color = AccentCyan,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
              Text(
                text = "TTM / Annual: ${fsScore.longTermScore}/${fsScore.longTermMaxScore}",
                color = AccentGold,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
          }

          HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)

          // Momentum Analysis
          Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
          ) {
            Text(
              text = "•",
              color = AccentCyan,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = fsScore.momentumExplanation,
              color = if (ThemeState.isDayMode) Color(0xFF1E40AF) else Color(0xFF93C5FD),
              fontSize = 9.5.sp,
              lineHeight = 13.sp
            )
          }

          // Key Drivers
          if (fsScore.keyDrivers.isNotEmpty()) {
            Row(
              verticalAlignment = Alignment.Top,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Text(
                text = "• Drivers:",
                color = PositiveGrowthGreen,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = fsScore.keyDrivers.joinToString("; "),
                color = TextSecondary,
                fontSize = 9.sp,
                lineHeight = 12.5.sp
              )
            }
          }

          // Weaknesses
          if (fsScore.weaknesses.isNotEmpty()) {
            Row(
              verticalAlignment = Alignment.Top,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Text(
                text = "• Weaknesses:",
                color = NegativeGrowthRed,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = fsScore.weaknesses.joinToString("; "),
                color = TextMuted,
                fontSize = 9.sp,
                lineHeight = 12.5.sp
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Deterministic Multi-Year Compounded Growth Strip: 10Y CAGR | 5Y CAGR | 3Y CAGR | TTM YoY
      Text(
        text = "HISTORICAL COMPOUNDED GROWTH (10Y | 5Y | 3Y CAGR | TTM YoY)",
        color = TextMuted,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.2.sp,
        maxLines = 1
      )
      Spacer(modifier = Modifier.height(2.dp))

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(SurfaceVariantDark)
          .border(1.dp, SurfaceBorder, RoundedCornerShape(8.dp))
          .padding(horizontal = 7.dp, vertical = 4.dp)
          .testTag("fundamental_cagr_table")
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 3.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = "P&L METRIC",
            color = TextMuted,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1.25f)
          )
          listOf("10Y CAGR", "5Y CAGR", "3Y CAGR", "TTM YoY").forEach { colLabel ->
            Text(
              text = colLabel,
              color = TextMuted,
              fontSize = 8.5.sp,
              fontWeight = FontWeight.Bold,
              textAlign = TextAlign.End,
              modifier = Modifier.weight(0.95f)
            )
          }
        }
        HorizontalDivider(thickness = 0.8.dp, color = SurfaceBorder)
        val cagrRows = if (fundamentals.growthBreakdown.isNotEmpty()) {
          fundamentals.growthBreakdown
        } else {
          FundamentalData.defaultEmptyBreakdown()
        }
        cagrRows.forEachIndexed { idx, row ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = row.metricName,
              color = TextPrimary,
              fontSize = 10.sp,
              fontWeight = FontWeight.Medium,
              modifier = Modifier.weight(1.25f)
            )
            GrowthValueCell(cell = row.cagr10Y, modifier = Modifier.weight(0.95f))
            GrowthValueCell(cell = row.cagr5Y, modifier = Modifier.weight(0.95f))
            GrowthValueCell(cell = row.cagr3Y, modifier = Modifier.weight(0.95f))
            GrowthValueCell(cell = row.ttmYoY, modifier = Modifier.weight(0.95f))
          }
          if (idx < cagrRows.lastIndex) {
            HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder.copy(alpha = 0.6f))
          }
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Capital Efficiency & Profitability (OPM Margin, ROE, ROCE)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        val opmColor = when {
          dynamicOpm == null -> TextMuted
          dynamicOpm > 0.0 -> PositiveGrowthGreen
          dynamicOpm < 0.0 -> NegativeGrowthRed
          else -> TextPrimary
        }
        MetricBox(
          label = "OPM MARGIN",
          value = FinancialCalculationUtil.formatOpm(dynamicOpm),
          valueColor = opmColor,
          subtitle = "(TTM OP / Rev) × 100",
          modifier = Modifier.weight(1f)
        )

        val roeVal = fundamentals.roe
        MetricBox(
          label = "ROE",
          value = if (roeVal != null) String.format(Locale.US, "%.1f%%", roeVal) else "N/A",
          valueColor = when {
            roeVal == null -> TextMuted
            roeVal > 0.0 -> PositiveGrowthGreen
            roeVal < 0.0 -> NegativeGrowthRed
            else -> TextPrimary
          },
          subtitle = "Return on Equity",
          modifier = Modifier.weight(1f)
        )

        val roceVal = fundamentals.roce
        MetricBox(
          label = "ROCE",
          value = if (roceVal != null) String.format(Locale.US, "%.1f%%", roceVal) else "N/A",
          valueColor = when {
            roceVal == null -> TextMuted
            roceVal > 0.0 -> PositiveGrowthGreen
            roceVal < 0.0 -> NegativeGrowthRed
            else -> TextPrimary
          },
          subtitle = "Capital Employed",
          modifier = Modifier.weight(1f)
        )
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Valuation & Solvency (PE, Debt/Equity, Piotroski)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        val pe = fundamentals.peRatio
        val indPe = fundamentals.industryPe
        MetricBox(
          label = "P/E (TTM)",
          value = if (pe != null) String.format(Locale.US, "%.1f", pe) else "N/A",
          valueColor = if (pe != null) TextPrimary else TextMuted,
          subtitle = if (indPe != null) "Ind PE: ${String.format(Locale.US, "%.1f", indPe)}" else "Ind PE: N/A",
          modifier = Modifier.weight(1f)
        )

        val de = fundamentals.debtToEquity
        MetricBox(
          label = "DEBT-TO-EQUITY",
          value = when {
            de == null -> "N/A"
            de == 0.0 -> "0.0 (Debt-Free)"
            else -> String.format(Locale.US, "%.2f", de)
          },
          valueColor = when {
            de == null -> TextMuted
            de <= 0.3 -> PositiveGrowthGreen
            else -> AccentGold
          },
          subtitle = "Solvency Ratio",
          modifier = Modifier.weight(1f)
        )

        val fScore = fundamentals.piotroskiFScore
        MetricBox(
          label = "PIOTROSKI F-SCORE",
          value = if (fScore != null) "$fScore / 9" else "N/A",
          valueColor = when {
            fScore == null -> TextMuted
            fScore >= 7 -> PositiveGrowthGreen
            else -> AccentCyan
          },
          subtitle = "Financial Quality",
          modifier = Modifier.weight(1f)
        )
      }

      Spacer(modifier = Modifier.height(4.dp))

      // Institutional Shareholding Pattern with Previous Quarter & QoQ Changes (percentage points)
      val prom = fundamentals.promoterHolding
      val promPrev = fundamentals.promoterPrevHolding
      val fii = fundamentals.fiiHolding
      val fiiPrev = fundamentals.fiiPrevHolding
      val dii = fundamentals.diiHolding
      val diiPrev = fundamentals.diiPrevHolding
      val pub = fundamentals.publicHolding
      val pubPrev = fundamentals.publicPrevHolding
      val hasShareholding = prom != null || fii != null || dii != null || pub != null

      val currQtrLabel = fundamentals.shareholdingCurrQuarter
      val prevQtrLabel = fundamentals.shareholdingPrevQuarter
      val quarterRangeBadge = when {
        !prevQtrLabel.isNullOrBlank() && !currQtrLabel.isNullOrBlank() -> "$prevQtrLabel → $currQtrLabel"
        !currQtrLabel.isNullOrBlank() -> currQtrLabel
        else -> null
      }

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(SurfaceElevated)
          .padding(horizontal = 8.dp, vertical = 6.dp)
          .testTag("shareholding_pattern_section")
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
            Text(
              text = "SHAREHOLDING PATTERN",
              color = TextMuted,
              fontSize = 9.5.sp,
              fontWeight = FontWeight.Bold
            )
            if (quarterRangeBadge != null) {
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(4.dp))
                  .background(SurfaceVariantDark)
                  .padding(horizontal = 4.dp, vertical = 1.dp)
              ) {
                Text(
                  text = quarterRangeBadge,
                  color = AccentGold,
                  fontSize = 8.sp,
                  fontWeight = FontWeight.SemiBold
                )
              }
            }
          }
          val fiiDiiText = if (fii != null || dii != null) {
            "FII + DII: ${String.format(Locale.US, "%.2f", (fii ?: 0.0) + (dii ?: 0.0))}%"
          } else {
            "FII + DII: N/A"
          }
          Text(
            text = fiiDiiText,
            color = if (hasShareholding) AccentCyan else TextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
          )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Stacked visual bar
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(SurfaceBorder)
        ) {
          if ((prom ?: 0.0) > 0.0) {
            Box(
              modifier = Modifier
                .weight((prom ?: 0.0).toFloat())
                .height(5.dp)
                .background(AccentCyan)
            )
          }
          if ((fii ?: 0.0) > 0.0) {
            Box(
              modifier = Modifier
                .weight((fii ?: 0.0).toFloat())
                .height(5.dp)
                .background(BullishGreen)
            )
          }
          if ((dii ?: 0.0) > 0.0) {
            Box(
              modifier = Modifier
                .weight((dii ?: 0.0).toFloat())
                .height(5.dp)
                .background(AccentGold)
            )
          }
          if ((pub ?: 0.0) > 0.0) {
            Box(
              modifier = Modifier
                .weight((pub ?: 0.0).toFloat())
                .height(5.dp)
                .background(Color(0xFF8B5CF6))
            )
          }
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Compact 4-column quarterly shareholding table: Holder | Curr % | Prev Qtr % | QoQ (pp)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("shareholding_pattern_table")
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "HOLDER",
              color = TextMuted,
              fontSize = 8.sp,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.weight(1.1f)
            )
            Text(
              text = currQtrLabel ?: "CURRENT",
              color = TextMuted,
              fontSize = 8.sp,
              fontWeight = FontWeight.Bold,
              textAlign = TextAlign.End,
              modifier = Modifier.weight(0.9f)
            )
            Text(
              text = prevQtrLabel ?: "PREV QTR",
              color = TextMuted,
              fontSize = 8.sp,
              fontWeight = FontWeight.Bold,
              textAlign = TextAlign.End,
              modifier = Modifier.weight(0.9f)
            )
            Text(
              text = "QoQ CHG",
              color = TextMuted,
              fontSize = 8.sp,
              fontWeight = FontWeight.Bold,
              textAlign = TextAlign.End,
              modifier = Modifier.weight(1.1f)
            )
          }

          HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)

          ShareholdingQuarterRow(
            label = "Promoter",
            current = prom,
            previous = promPrev,
            dotColor = AccentCyan,
            testTag = "shareholding_row_promoter"
          )
          HorizontalDivider(thickness = 0.4.dp, color = SurfaceBorder.copy(alpha = 0.5f))
          ShareholdingQuarterRow(
            label = "FII",
            current = fii,
            previous = fiiPrev,
            dotColor = BullishGreen,
            testTag = "shareholding_row_fii"
          )
          HorizontalDivider(thickness = 0.4.dp, color = SurfaceBorder.copy(alpha = 0.5f))
          ShareholdingQuarterRow(
            label = "DII",
            current = dii,
            previous = diiPrev,
            dotColor = AccentGold,
            testTag = "shareholding_row_dii"
          )
          HorizontalDivider(thickness = 0.4.dp, color = SurfaceBorder.copy(alpha = 0.5f))
          ShareholdingQuarterRow(
            label = "Public",
            current = pub,
            previous = pubPrev,
            dotColor = Color(0xFF8B5CF6),
            testTag = "shareholding_row_public"
          )
        }
      }
    }
  }
}

@Composable
private fun GrowthMetricScoreTableRow(fsRow: com.example.util.FundamentalMetricScoreRow) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 3.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1.25f)) {
      Text(
        text = fsRow.metricName,
        color = TextPrimary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
      )
      Text(
        text = if (fsRow.maxRowPoints > 0) ">${fsRow.threshold.toInt()}% • ${fsRow.rowPoints}/${fsRow.maxRowPoints} pts" else "N/A • excluded",
        color = TextMuted,
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Medium
      )
    }

    GrowthValueScoreCell(cellScore = fsRow.qoqScore, modifier = Modifier.weight(0.9f))
    GrowthValueScoreCell(cellScore = fsRow.quarterlyYoYScore, modifier = Modifier.weight(1.1f))
    GrowthValueScoreCell(cellScore = fsRow.ttmYoYScore, modifier = Modifier.weight(0.95f))
    GrowthValueScoreCell(cellScore = fsRow.yoyScore, modifier = Modifier.weight(0.9f))
  }
}

@Composable
private fun GrowthValueScoreCell(cellScore: com.example.util.FundamentalCellScore, modifier: Modifier = Modifier) {
  val color = when (cellScore.cell.state) {
    GrowthValueState.POSITIVE, GrowthValueState.TURNAROUND -> PositiveGrowthGreen
    GrowthValueState.NEGATIVE, GrowthValueState.LOSS -> NegativeGrowthRed
    GrowthValueState.ZERO, GrowthValueState.NA -> TextMuted
  }

  Text(
    text = cellScore.cell.displayText,
    color = color,
    fontSize = 10.5.sp,
    fontWeight = FontWeight.Bold,
    textAlign = TextAlign.End,
    maxLines = 1,
    modifier = modifier
  )
}

@Composable
private fun GrowthMetricTableRow(row: FinancialMetricGrowth) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(
      text = row.metricName,
      color = TextPrimary,
      fontSize = 11.sp,
      fontWeight = FontWeight.Medium,
      modifier = Modifier.weight(1.25f)
    )

    GrowthValueCell(cell = row.qoq, modifier = Modifier.weight(0.9f))
    GrowthValueCell(cell = row.quarterlyYoY, modifier = Modifier.weight(1.1f))
    GrowthValueCell(cell = row.ttmYoY, modifier = Modifier.weight(0.95f))
    GrowthValueCell(cell = row.yoy, modifier = Modifier.weight(0.9f))
  }
}

@Composable
private fun GrowthValueCell(cell: GrowthCellValue, modifier: Modifier = Modifier) {
  val color = when (cell.state) {
    GrowthValueState.POSITIVE, GrowthValueState.TURNAROUND -> PositiveGrowthGreen // #10B981
    GrowthValueState.NEGATIVE, GrowthValueState.LOSS -> NegativeGrowthRed // #EF4444
    GrowthValueState.ZERO, GrowthValueState.NA -> TextMuted
  }

  Text(
    text = cell.displayText,
    color = color,
    fontSize = 10.5.sp,
    fontWeight = FontWeight.Bold,
    textAlign = TextAlign.End,
    maxLines = 1,
    modifier = modifier
  )
}

@Composable
private fun MetricBox(
  label: String,
  value: String,
  valueColor: Color,
  subtitle: String,
  modifier: Modifier = Modifier
) {
  Box(
    modifier = modifier
      .clip(RoundedCornerShape(7.dp))
      .background(SurfaceElevated)
      .padding(horizontal = 6.dp, vertical = 4.dp)
  ) {
    Column {
      Text(text = label, color = TextMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
      Spacer(modifier = Modifier.height(1.dp))
      Text(text = value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
      Text(text = subtitle, color = TextSecondary, fontSize = 8.5.sp, maxLines = 1)
    }
  }
}

@Composable
private fun ShareholdingQuarterRow(
  label: String,
  current: Double?,
  previous: Double?,
  dotColor: Color,
  testTag: String
) {
  val diff = if (current != null && previous != null) {
    round((current - previous) * 100.0) / 100.0
  } else {
    null
  }
  val diffColor = when {
    diff == null -> TextMuted
    diff > 0.004 -> PositiveGrowthGreen
    diff < -0.004 -> NegativeGrowthRed
    else -> TextMuted
  }
  val diffText = when {
    diff == null -> "N/A"
    diff > 0.004 -> "▲ +${String.format(Locale.US, "%.2f", diff)} pp"
    diff < -0.004 -> "▼ ${String.format(Locale.US, "%.2f", diff)} pp"
    else -> "0.00 pp"
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 3.dp)
      .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Row(
      modifier = Modifier.weight(1.1f),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
      Box(
        modifier = Modifier
          .size(6.dp)
          .clip(CircleShape)
          .background(dotColor)
      )
      Text(
        text = label,
        color = TextPrimary,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1
      )
    }

    Text(
      text = if (current != null) String.format(Locale.US, "%.2f%%", current) else "N/A",
      style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
      color = if (current != null) TextPrimary else TextMuted,
      textAlign = TextAlign.End,
      maxLines = 1,
      modifier = Modifier.weight(0.9f)
    )

    Text(
      text = if (previous != null) String.format(Locale.US, "%.2f%%", previous) else "N/A",
      style = TabularPriceStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
      color = if (previous != null) TextSecondary else TextMuted,
      textAlign = TextAlign.End,
      maxLines = 1,
      modifier = Modifier.weight(0.9f)
    )

    Box(
      modifier = Modifier.weight(1.1f),
      contentAlignment = Alignment.CenterEnd
    ) {
      val hasColoredBadge = diff != null && abs(diff) > 0.004
      Box(
        modifier = Modifier
          .clip(RoundedCornerShape(4.dp))
          .background(if (hasColoredBadge) diffColor.copy(alpha = 0.14f) else Color.Transparent)
          .padding(horizontal = 4.dp, vertical = 1.dp)
      ) {
        Text(
          text = diffText,
          style = TabularPriceStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
          color = diffColor,
          textAlign = TextAlign.End,
          maxLines = 1
        )
      }
    }
  }
}
