package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.Scanner
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.ScreenerConditionFilterUtil

/**
 * Dialog allowing users to edit screener conditions, add/remove filter clauses
 * (including Technical, Volume, TS Rating, and 16-Point Fundamental Score FS),
 * save custom screeners, and set them as the default screener.
 */
@Composable
fun EditScreenerDialog(
  scanner: Scanner,
  isCurrentlyDefault: Boolean = false,
  onDismiss: () -> Unit,
  onSave: (updatedScanner: Scanner, setAsDefault: Boolean) -> Unit
) {
  var title by remember { mutableStateOf(scanner.title) }
  var category by remember { mutableStateOf(scanner.category) }
  var timeframe by remember { mutableStateOf(scanner.timeframe) }
  var queryText by remember { mutableStateOf(scanner.chartinkQuery) }
  var isDefaultScreener by remember { mutableStateOf(isCurrentlyDefault || scanner.isDefault) }

  // Extract initial condition clauses from query while preserving inner function parens
  val initialClauses = remember(scanner.chartinkQuery) {
    ScreenerConditionFilterUtil.extractClauses(scanner.chartinkQuery)
  }

  val activeClauses = remember { mutableStateListOf<String>().apply { addAll(initialClauses) } }

  val categories = listOf("Breakout", "Intraday", "Momentum", "Swing", "Custom Pro", "Bearish")
  val timeframes = listOf("5 min", "15 min", "30 min", "Daily", "Weekly")

  val technicalQuickPresets = listOf(
    "latest rsi( 14 ) > 60" to "RSI > 60",
    "latest close > latest ema( close , 20 )" to "Close > EMA20",
    "latest close > latest vwap" to "Close > VWAP",
    "latest volume > latest sma( volume , 20 ) * 2" to "Vol > 2x Avg",
    "latest supertrend( 10 , 3 ) < latest close" to "Supertrend Bull",
    "latest close >= latest high * 0.99" to "Near Day High"
  )

  val scoreQuickPresets = listOf(
    ScreenerConditionFilterUtil.FS_STRONG_CLAUSE to "FS: Strong (≥12/16)",
    ScreenerConditionFilterUtil.FS_GOOD_CLAUSE to "FS: Good+ (≥9/16)",
    ScreenerConditionFilterUtil.FS_AVG_CLAUSE to "FS: Avg+ (≥6/16)",
    ScreenerConditionFilterUtil.TS_STRONG_BUY_CLAUSE to "TS: Strong Buy",
    ScreenerConditionFilterUtil.TS_BUY_OR_STRONG_BUY_CLAUSE to "TS: Buy / Strong Buy",
    ScreenerConditionFilterUtil.TS_SELL_OR_STRONG_SELL_CLAUSE to "TS: Sell / Strong Sell"
  )

  fun toggleQuickClause(syntax: String) {
    val existingIdx = activeClauses.indexOfFirst { it.equals(syntax, ignoreCase = true) }
    if (existingIdx >= 0) {
      activeClauses.removeAt(existingIdx)
    } else {
      activeClauses.add(syntax)
    }
    queryText = if (activeClauses.isEmpty()) "" else "( {cash} ( ${activeClauses.joinToString(" and ")} ) )"
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false)
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth(0.95f)
        .widthIn(max = 560.dp)
        .clip(RoundedCornerShape(16.dp)),
      color = SurfaceDark,
      border = androidx.compose.foundation.BorderStroke(1.dp, SurfaceBorder)
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(16.dp)
      ) {
        // Header
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Box(
              modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AccentCyan.copy(alpha = 0.15f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = null,
                tint = AccentCyan,
                modifier = Modifier.size(18.dp)
              )
            }

            Column {
              Text(
                text = "Edit Screener Conditions",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = "Customize filters (Technical, TS & FS) or set default",
                color = TextSecondary,
                fontSize = 10.5.sp
              )
            }
          }

          IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(18.dp))
          }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = SurfaceBorder, thickness = 0.8.dp)
        Spacer(modifier = Modifier.height(12.dp))

        // 1. Screener Title
        Text(text = "SCREENER TITLE", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("edit_screener_title_input"),
          shape = RoundedCornerShape(8.dp),
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentCyan,
            unfocusedBorderColor = SurfaceBorder,
            focusedContainerColor = SurfaceElevated,
            unfocusedContainerColor = SurfaceElevated,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
          )
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 2. Timeframe Selection
        Text(text = "TIMEFRAME", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          timeframes.forEach { tf ->
            val isSelected = timeframe.equals(tf, ignoreCase = true)
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isSelected) AccentCyan else SurfaceElevated)
                .clickable { timeframe = tf }
                .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
              Text(
                text = tf,
                color = if (isSelected) OnPrimaryGreen else TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 3. Category Selection
        Text(text = "CATEGORY", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          categories.forEach { cat ->
            val isSelected = category.equals(cat, ignoreCase = true)
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isSelected) BullishGreen else SurfaceElevated)
                .clickable { category = cat }
                .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
              Text(
                text = cat,
                color = if (isSelected) OnPrimaryGreen else TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 4. Quick Add Filters Section (Technical + Volume + FS & TS Rating)
        Text(text = "QUICK ADD FILTER CONDITIONS", color = AccentGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(5.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          technicalQuickPresets.forEach { (syntax, label) ->
            val isAdded = activeClauses.any { it.equals(syntax, ignoreCase = true) }
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isAdded) AccentCyan.copy(alpha = 0.16f) else SurfaceElevated)
                .border(0.8.dp, if (isAdded) AccentCyan else AccentCyan.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                .clickable { toggleQuickClause(syntax) }
                .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(
                  imageVector = if (isAdded) Icons.Default.Check else Icons.Default.Add,
                  contentDescription = null,
                  tint = AccentCyan,
                  modifier = Modifier.size(11.dp)
                )
                Text(text = label, color = AccentCyan, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "FS (16-PT FUNDAMENTAL) & TS (TECHNICAL RATING)",
          color = BullishGreen,
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          scoreQuickPresets.forEach { (syntax, label) ->
            val isFs = syntax.startsWith("fs_", ignoreCase = true)
            val isSell = syntax.contains("sell", ignoreCase = true)
            val pillAccent = when {
              isFs -> BullishGreen
              isSell -> BearishRed
              else -> AccentGold
            }
            val isAdded = activeClauses.any { it.equals(syntax, ignoreCase = true) }
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isAdded) pillAccent.copy(alpha = 0.18f) else SurfaceElevated)
                .border(0.8.dp, if (isAdded) pillAccent else pillAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .clickable { toggleQuickClause(syntax) }
                .padding(horizontal = 7.dp, vertical = 4.dp)
                .testTag("quick_add_filter_${syntax.replace(" ", "_")}")
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(
                  imageVector = if (isAdded) Icons.Default.Check else Icons.Default.Add,
                  contentDescription = null,
                  tint = pillAccent,
                  modifier = Modifier.size(11.dp)
                )
                Text(text = label, color = pillAccent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 5. Active Clauses List with Remove button
        Text(text = "ACTIVE FILTER CONDITIONS (${activeClauses.size})", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          activeClauses.forEachIndexed { index, clause ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 8.dp, vertical = 5.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "${index + 1}. $clause",
                color = TextPrimary,
                fontSize = 10.5.sp,
                modifier = Modifier.weight(1f)
              )
              IconButton(
                onClick = {
                  activeClauses.removeAt(index)
                  queryText = if (activeClauses.isEmpty()) "" else "( {cash} ( ${activeClauses.joinToString(" and ")} ) )"
                },
                modifier = Modifier.size(24.dp)
              ) {
                Icon(Icons.Default.Close, contentDescription = "Remove Clause", tint = BearishRed, modifier = Modifier.size(14.dp))
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 6. Raw Chartink Query Text (Editable)
        Text(text = "RAW CHARTINK QUERY", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
          value = queryText,
          onValueChange = { queryText = it },
          maxLines = 3,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("edit_screener_query_input"),
          shape = RoundedCornerShape(8.dp),
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentCyan,
            unfocusedBorderColor = SurfaceBorder,
            focusedContainerColor = SurfaceElevated,
            unfocusedContainerColor = SurfaceElevated,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
          )
        )

        Spacer(modifier = Modifier.height(12.dp))

        // 7. Set as Default Screener Checkbox
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isDefaultScreener) AccentGold.copy(alpha = 0.12f) else SurfaceElevated)
            .border(
              0.8.dp,
              if (isDefaultScreener) AccentGold else Color.Transparent,
              RoundedCornerShape(8.dp)
            )
            .clickable { isDefaultScreener = !isDefaultScreener }
            .padding(horizontal = 10.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Checkbox(
            checked = isDefaultScreener,
            onCheckedChange = { isDefaultScreener = it },
            colors = CheckboxDefaults.colors(
              checkedColor = AccentGold,
              uncheckedColor = TextSecondary,
              checkmarkColor = OnPrimaryGreen
            ),
            modifier = Modifier.size(20.dp)
          )
          Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              Icon(Icons.Default.Bookmark, contentDescription = null, tint = AccentGold, modifier = Modifier.size(14.dp))
              Text(
                text = "Set as Default Screener",
                color = if (isDefaultScreener) AccentGold else TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
              )
            }
            Text(
              text = "This screener will always appear first on Atlas & Screener launch",
              color = TextMuted,
              fontSize = 9.5.sp
            )
          }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 8. Action Buttons
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedButton(
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary)
          ) {
            Text("Cancel", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
          }

          Button(
            onClick = {
              val updated = scanner.copy(
                title = title.ifBlank { scanner.title },
                category = category,
                timeframe = timeframe,
                chartinkQuery = queryText.ifBlank { scanner.chartinkQuery },
                isDefault = isDefaultScreener
              )
              onSave(updated, isDefaultScreener)
            },
            modifier = Modifier
              .weight(1.5f)
              .testTag("save_screener_btn"),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = if (isDefaultScreener) AccentGold else AccentCyan,
              contentColor = OnPrimaryGreen
            )
          ) {
            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = if (isDefaultScreener) "Save as Default" else "Save Screener",
              fontSize = 11.5.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
    }
  }
}
