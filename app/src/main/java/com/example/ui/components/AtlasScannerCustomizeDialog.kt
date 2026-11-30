package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.AtlasOptionalColumns
import com.example.data.model.Scanner
import com.example.data.model.ScannerCustomVersion
import com.example.data.model.ScreenerClause
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BearishRed
import com.example.ui.theme.BullishGreen
import com.example.ui.theme.OnPrimaryGreen
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.ScreenerConditionFilterUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Optional Edit, Customize & Save Dialog for every individual screener in Chartink Atlas (#488230).
 * Preserves the default 7 columns (`Symbol | P% | V% | H% | L% | TS | FS`) while allowing users to:
 * - Customize scan conditions, indicators, timeframe, category, and AND/OR logic
 * - Toggle optional user-controlled extra columns (OFF by default)
 * - Save named custom versions, restore saved versions, or restore the original #488230 default
 */
@Composable
fun AtlasScannerCustomizeDialog(
  scanner: Scanner,
  baselineScanner: Scanner?,
  savedVersions: List<ScannerCustomVersion>,
  isCurrentlyDefault: Boolean = scanner.isDefault,
  onDismiss: () -> Unit,
  onSaveCustomized: (updatedScanner: Scanner, setAsDefault: Boolean) -> Unit,
  onSaveVersion: (scannerSnapshot: Scanner, versionName: String) -> Unit,
  onRestoreVersion: (versionId: String) -> Unit,
  onDeleteVersion: (versionId: String) -> Unit,
  onRestoreDefault: () -> Unit
) {
  var selectedTab by remember(scanner.id) { mutableIntStateOf(0) }
  var title by remember(scanner.id, scanner.title) { mutableStateOf(scanner.title) }
  var category by remember(scanner.id, scanner.category) { mutableStateOf(scanner.category) }
  var timeframe by remember(scanner.id, scanner.timeframe) { mutableStateOf(scanner.timeframe) }
  var matchAll by remember(scanner.id, scanner.matchAll) { mutableStateOf(scanner.matchAll) }
  var queryText by remember(scanner.id, scanner.chartinkQuery) { mutableStateOf(scanner.chartinkQuery) }
  var isDefaultScreener by remember(scanner.id, scanner.isDefault) {
    mutableStateOf(isCurrentlyDefault || scanner.isDefault)
  }

  val activeClauses = remember(scanner.id, scanner.chartinkQuery) {
    mutableStateListOf<String>().apply {
      addAll(ScreenerConditionFilterUtil.extractClauses(scanner.chartinkQuery))
    }
  }

  val selectedOptionalCols = remember(scanner.id, scanner.optionalColumns) {
    mutableStateListOf<String>().apply {
      addAll(scanner.optionalColumns)
    }
  }

  // Inline structured indicator clause builder state
  var showClauseBuilder by remember { mutableStateOf(false) }
  var builderTimeframe by remember { mutableStateOf("5 minute") }
  var builderOffset by remember { mutableStateOf("[0]") }
  var builderIndicator by remember { mutableStateOf("RSI(14)") }
  var builderOperator by remember { mutableStateOf(">") }
  var builderCompareType by remember { mutableStateOf("VALUE") }
  var builderValueText by remember { mutableStateOf("60") }
  var builderCompareIndicator by remember { mutableStateOf("VWAP") }

  var versionNameInput by remember { mutableStateOf("") }
  var versionSavedFeedback by remember { mutableStateOf<String?>(null) }

  val segmentTag = remember(scanner.chartinkQuery) {
    Regex("""\{\s*([^}]+)\s*\}""").find(scanner.chartinkQuery)
      ?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: "cash"
  }

  fun rebuildQueryFromClauses(clauses: List<String>, useMatchAll: Boolean): String {
    if (clauses.isEmpty()) return ""
    val joiner = if (useMatchAll) " and " else " or "
    return "( {$segmentTag} ( ${clauses.joinToString(joiner)} ) )"
  }

  fun toggleQuickClause(syntax: String) {
    val existingIdx = activeClauses.indexOfFirst { it.equals(syntax, ignoreCase = true) }
    if (existingIdx >= 0) {
      activeClauses.removeAt(existingIdx)
    } else {
      activeClauses.add(syntax)
    }
    queryText = rebuildQueryFromClauses(activeClauses, matchAll)
  }

  fun buildScannerSnapshot(): Scanner {
    return scanner.copy(
      title = title.trim().ifBlank { scanner.title },
      category = category,
      timeframe = timeframe,
      chartinkQuery = queryText.trim().ifBlank { scanner.chartinkQuery },
      matchAll = matchAll,
      optionalColumns = selectedOptionalCols.toList(),
      isDefault = isDefaultScreener,
      isCustomized = true
    )
  }

  val timeframes = listOf("1 min", "3 min (Pro)", "5 min", "15 min", "30 min", "Daily", "Weekly")
  val categories = listOf("Intraday", "Breakout", "Momentum", "Swing", "Bearish", "Custom Pro")

  val technicalQuickPresets = listOf(
    "latest rsi( 14 ) > 60" to "RSI > 60",
    "latest close > latest ema( close , 20 )" to "Close > EMA20",
    "latest close > latest vwap" to "Close > VWAP",
    "latest close > ( latest open + latest high + latest low + latest close ) / 4" to "Close > OHLC",
    "latest close > ( latest high + latest low + latest close ) / 3" to "Close > HLC",
    "latest volume > latest sma( volume , 20 ) * 2" to "Vol > 2x Avg",
    "latest supertrend( 10 , 3 ) < latest close" to "Supertrend Bull",
    "latest close >= latest high * 0.99" to "Near Day High"
  )

  val scoreQuickPresets = listOf(
    ScreenerConditionFilterUtil.FS_STRONG_CLAUSE to "FS: Strong (>=12/16)",
    ScreenerConditionFilterUtil.FS_GOOD_CLAUSE to "FS: Good+ (>=9/16)",
    ScreenerConditionFilterUtil.FS_AVG_CLAUSE to "FS: Avg+ (>=6/16)",
    ScreenerConditionFilterUtil.TS_STRONG_BUY_CLAUSE to "TS: Strong Buy",
    ScreenerConditionFilterUtil.TS_BUY_OR_STRONG_BUY_CLAUSE to "TS: Buy+",
    ScreenerConditionFilterUtil.TS_SELL_OR_STRONG_SELL_CLAUSE to "TS: Sell-"
  )

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false)
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth(0.95f)
        .widthIn(max = 580.dp)
        .heightIn(max = 720.dp)
        .clip(RoundedCornerShape(14.dp)),
      color = SurfaceDark,
      border = BorderStroke(1.dp, SurfaceBorder)
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(14.dp)
      ) {
        // Header
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Box(
              modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AccentCyan.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "Customize Atlas screener",
                tint = AccentCyan,
                modifier = Modifier.size(18.dp)
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Customize Atlas Screener",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = if (scanner.isCustomized) {
                  "Custom Version Active • Default columns preserved"
                } else {
                  "Atlas #488230 • Edit conditions, filters, or save version"
                },
                color = if (scanner.isCustomized) AccentGold else TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .size(36.dp)
              .testTag("atlas_customize_close_btn")
          ) {
            Icon(
              imageVector = Icons.Default.Close,
              contentDescription = "Close customize dialog",
              tint = TextSecondary,
              modifier = Modifier.size(18.dp)
            )
          }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3 Compact Section Tabs
        val tabs = listOf(
          "Conditions" to "atlas_tab_conditions",
          "Filters & Cols" to "atlas_tab_filters",
          "Versions (${savedVersions.size})" to "atlas_tab_versions"
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceVariantDark)
            .border(0.8.dp, SurfaceBorder, RoundedCornerShape(8.dp))
            .padding(3.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          tabs.forEachIndexed { idx, (label, tag) ->
            val selected = selectedTab == idx
            Box(
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) AccentCyan else Color.Transparent)
                .clickable { selectedTab = idx }
                .padding(vertical = 7.dp, horizontal = 4.dp)
                .testTag(tag),
              contentAlignment = Alignment.Center
            ) {
              Text(
                text = label,
                color = if (selected) OnPrimaryGreen else TextSecondary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
          }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = SurfaceBorder, thickness = 0.8.dp)

        // Scrollable Body
        Column(
          modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          when (selectedTab) {
            0 -> {
              // Screener Title
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("SCREENER TITLE", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                  value = title,
                  onValueChange = { title = it },
                  singleLine = true,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("atlas_customize_title_input"),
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
              }

              // Timeframe Chips
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("TIMEFRAME", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  timeframes.forEach { tf ->
                    val isSel = timeframe.equals(tf, ignoreCase = true)
                    Box(
                      modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSel) AccentCyan else SurfaceElevated)
                        .border(0.8.dp, if (isSel) AccentCyan else SurfaceBorder, RoundedCornerShape(6.dp))
                        .clickable { timeframe = tf }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                      Text(
                        text = tf,
                        color = if (isSel) OnPrimaryGreen else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  }
                }
              }

              // Category + Match Logic Row
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text("CONDITION LOGIC", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Box(
                    modifier = Modifier
                      .clip(RoundedCornerShape(6.dp))
                      .background(if (matchAll) BullishGreen else SurfaceElevated)
                      .border(0.8.dp, if (matchAll) BullishGreen else SurfaceBorder, RoundedCornerShape(6.dp))
                      .clickable {
                        matchAll = true
                        if (activeClauses.isNotEmpty()) {
                          queryText = rebuildQueryFromClauses(activeClauses, true)
                        }
                      }
                      .padding(horizontal = 10.dp, vertical = 5.dp)
                      .testTag("atlas_match_all_btn")
                  ) {
                    Text(
                      text = "ALL (AND)",
                      color = if (matchAll) OnPrimaryGreen else TextSecondary,
                      fontSize = 9.5.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                  Box(
                    modifier = Modifier
                      .clip(RoundedCornerShape(6.dp))
                      .background(if (!matchAll) AccentGold else SurfaceElevated)
                      .border(0.8.dp, if (!matchAll) AccentGold else SurfaceBorder, RoundedCornerShape(6.dp))
                      .clickable {
                        matchAll = false
                        if (activeClauses.isNotEmpty()) {
                          queryText = rebuildQueryFromClauses(activeClauses, false)
                        }
                      }
                      .padding(horizontal = 10.dp, vertical = 5.dp)
                      .testTag("atlas_match_any_btn")
                  ) {
                    Text(
                      text = "ANY (OR)",
                      color = if (!matchAll) OnPrimaryGreen else TextSecondary,
                      fontSize = 9.5.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                }
              }

              // Category Chips
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                categories.forEach { cat ->
                  val isSel = category.equals(cat, ignoreCase = true)
                  Box(
                    modifier = Modifier
                      .clip(RoundedCornerShape(6.dp))
                      .background(if (isSel) BullishGreen else SurfaceElevated)
                      .border(0.8.dp, if (isSel) BullishGreen else SurfaceBorder, RoundedCornerShape(6.dp))
                      .clickable { category = cat }
                      .padding(horizontal = 8.dp, vertical = 5.dp)
                  ) {
                    Text(
                      text = cat,
                      color = if (isSel) OnPrimaryGreen else TextSecondary,
                      fontSize = 10.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                }
              }

              // Structured Indicator Condition Builder Toggle + Panel
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = "SCAN CONDITIONS (${activeClauses.size})",
                  color = TextMuted,
                  fontSize = 9.5.sp,
                  fontWeight = FontWeight.Bold
                )
                Row(
                  modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentCyan.copy(alpha = 0.16f))
                    .border(0.8.dp, AccentCyan, RoundedCornerShape(6.dp))
                    .clickable { showClauseBuilder = !showClauseBuilder }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .testTag("atlas_add_clause_btn"),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                  Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add scan condition",
                    tint = AccentCyan,
                    modifier = Modifier.size(13.dp)
                  )
                  Text(
                    text = if (showClauseBuilder) "Hide Builder" else "Add Condition",
                    color = AccentCyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
              }

              if (showClauseBuilder) {
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = SurfaceElevated,
                  border = BorderStroke(0.8.dp, AccentCyan.copy(alpha = 0.45f)),
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                  ) {
                    Text(
                      text = "Build Indicator Condition",
                      color = AccentCyan,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold
                    )

                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                      AtlasDropdownSelector(
                        label = "TF",
                        selected = builderTimeframe,
                        options = listOf("Latest", "1 minute", "3 minute", "5 minute", "15 minute", "Daily", "Weekly"),
                        onSelect = { builderTimeframe = it },
                        modifier = Modifier.weight(1f)
                      )
                      AtlasDropdownSelector(
                        label = "Offset",
                        selected = builderOffset,
                        options = listOf("[0]", "[-1]", "[-2]"),
                        onSelect = { builderOffset = it },
                        modifier = Modifier.weight(0.65f)
                      )
                    }

                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                      AtlasDropdownSelector(
                        label = "Indicator / Attribute",
                        selected = builderIndicator,
                        options = listOf(
                          "RSI(14)", "Close", "Open", "High", "Low",
                          "OHLC", "HLC", "HL",
                          "EMA(20)", "EMA(50)", "EMA(200)", "SMA(20)",
                          "VWAP", "Supertrend(10,3)", "ADX(14)", "Upper Bollinger(20,2)",
                          "Volume", "RVol", "Change %", "FS (16-Pt)", "TS (Rating)"
                        ),
                        onSelect = { builderIndicator = it },
                        modifier = Modifier.weight(1.25f)
                      )
                      AtlasDropdownSelector(
                        label = "Op",
                        selected = builderOperator,
                        options = listOf(">", "<", ">=", "<=", "=", "crossed above", "crossed below"),
                        onSelect = { builderOperator = it },
                        modifier = Modifier.weight(0.75f)
                      )
                    }

                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      Row(
                        modifier = Modifier
                          .clip(RoundedCornerShape(6.dp))
                          .background(SurfaceVariantDark)
                          .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                      ) {
                        listOf("VALUE", "INDICATOR").forEach { mode ->
                          val active = builderCompareType == mode
                          Box(
                            modifier = Modifier
                              .clip(RoundedCornerShape(5.dp))
                              .background(if (active) AccentGold else Color.Transparent)
                              .clickable { builderCompareType = mode }
                              .padding(horizontal = 7.dp, vertical = 5.dp)
                          ) {
                            Text(
                              text = if (mode == "VALUE") "Val" else "Ind",
                              color = if (active) OnPrimaryGreen else TextSecondary,
                              fontSize = 9.5.sp,
                              fontWeight = FontWeight.Bold
                            )
                          }
                        }
                      }

                      if (builderCompareType == "VALUE") {
                        OutlinedTextField(
                          value = builderValueText,
                          onValueChange = { builderValueText = it },
                          singleLine = true,
                          placeholder = { Text("e.g. 60", fontSize = 10.sp) },
                          modifier = Modifier
                            .weight(1f)
                            .testTag("atlas_clause_value_input"),
                          shape = RoundedCornerShape(6.dp),
                          colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = SurfaceBorder,
                            focusedContainerColor = SurfaceDark,
                            unfocusedContainerColor = SurfaceDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                          )
                        )
                      } else {
                        AtlasDropdownSelector(
                          label = "Compare To",
                          selected = builderCompareIndicator,
                          options = listOf(
                            "VWAP", "EMA(20)", "EMA(50)", "EMA(200)",
                            "Supertrend(10,3)", "SMA(Volume,20)",
                            "OHLC", "HLC", "HL",
                            "Prev High [-1]", "Prev Low [-1]", "Upper Bollinger(20,2)"
                          ),
                          onSelect = { builderCompareIndicator = it },
                          modifier = Modifier.weight(1f)
                        )
                      }
                    }

                    Button(
                      onClick = {
                        val clauseObj = ScreenerClause(
                          id = "atlas-cl-${System.currentTimeMillis()}",
                          timeframe = builderTimeframe,
                          offset = builderOffset,
                          indicator = builderIndicator,
                          operator = builderOperator,
                          compareToType = builderCompareType,
                          value = builderValueText.toDoubleOrNull() ?: 0.0,
                          compareIndicator = builderCompareIndicator,
                          multiplier = 1.0
                        )
                        val syntax = clauseObj.toChartinkSyntax()
                        if (syntax.isNotBlank() && activeClauses.none { it.equals(syntax, ignoreCase = true) }) {
                          activeClauses.add(syntax)
                          queryText = rebuildQueryFromClauses(activeClauses, matchAll)
                        }
                        showClauseBuilder = false
                      },
                      colors = ButtonDefaults.buttonColors(
                        containerColor = BullishGreen,
                        contentColor = OnPrimaryGreen
                      ),
                      shape = RoundedCornerShape(6.dp),
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                      modifier = Modifier
                        .fillMaxWidth()
                        .testTag("atlas_confirm_clause_btn")
                    ) {
                      Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Insert condition",
                        modifier = Modifier.size(14.dp)
                      )
                      Spacer(modifier = Modifier.width(4.dp))
                      Text("Insert Condition into Scan", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }

              // Active Clauses List
              if (activeClauses.isNotEmpty()) {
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
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f)
                      )
                      IconButton(
                        onClick = {
                          activeClauses.removeAt(index)
                          queryText = rebuildQueryFromClauses(activeClauses, matchAll)
                        },
                        modifier = Modifier
                          .size(26.dp)
                          .testTag("atlas_remove_clause_$index")
                      ) {
                        Icon(
                          imageVector = Icons.Default.Close,
                          contentDescription = "Remove condition $index",
                          tint = BearishRed,
                          modifier = Modifier.size(14.dp)
                        )
                      }
                    }
                  }
                }
              }

              // Raw Chartink Query Editor
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("CHARTINK SCAN QUERY (LIVE)", color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                  value = queryText,
                  onValueChange = { updated ->
                    queryText = updated
                  },
                  minLines = 2,
                  maxLines = 4,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("atlas_customize_query_input"),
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
              }
            }

            1 -> {
              // Quick Technical Presets
              Text("QUICK TECHNICAL & PRICE FILTERS", color = AccentGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
                      .border(0.8.dp, if (isAdded) AccentCyan else AccentCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                      .clickable { toggleQuickClause(syntax) }
                      .padding(horizontal = 8.dp, vertical = 5.dp)
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                      Icon(
                        imageVector = if (isAdded) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = label,
                        tint = AccentCyan,
                        modifier = Modifier.size(11.dp)
                      )
                      Text(text = label, color = AccentCyan, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }

              // Quick TS & FS Filters
              Text("TS (RATING) & FS (16-PT FUNDAMENTAL) FILTERS", color = BullishGreen, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                scoreQuickPresets.forEach { (syntax, label) ->
                  val isFs = syntax.startsWith("fs_", ignoreCase = true)
                  val isSell = syntax.contains("sell", ignoreCase = true)
                  val accent = when {
                    isFs -> BullishGreen
                    isSell -> BearishRed
                    else -> AccentGold
                  }
                  val isAdded = activeClauses.any { it.equals(syntax, ignoreCase = true) }
                  Box(
                    modifier = Modifier
                      .clip(RoundedCornerShape(6.dp))
                      .background(if (isAdded) accent.copy(alpha = 0.18f) else SurfaceElevated)
                      .border(0.8.dp, if (isAdded) accent else accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                      .clickable { toggleQuickClause(syntax) }
                      .padding(horizontal = 8.dp, vertical = 5.dp)
                      .testTag("atlas_quick_filter_${syntax.replace(" ", "_")}")
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                      Icon(
                        imageVector = if (isAdded) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = label,
                        tint = accent,
                        modifier = Modifier.size(11.dp)
                      )
                      Text(text = label, color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }

              HorizontalDivider(color = SurfaceBorder, thickness = 0.6.dp)

              // Optional Columns (Strictly User-Controlled, OFF by default)
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(
                    text = "OPTIONAL EXTRA COLUMNS (PER SCREENER)",
                    color = TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                  )
                  if (selectedOptionalCols.isNotEmpty()) {
                    Text(
                      text = "Clear (${selectedOptionalCols.size})",
                      color = BearishRed,
                      fontSize = 9.5.sp,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.clickable { selectedOptionalCols.clear() }
                    )
                  }
                }
                Text(
                  text = "Default columns (Symbol | P% | V% | H% | L% | TS | FS) are always preserved. Optional columns below are OFF by default.",
                  color = TextSecondary,
                  fontSize = 9.5.sp,
                  lineHeight = 13.sp
                )
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  AtlasOptionalColumns.ALL_OPTIONAL.forEach { (colKey, colLabel) ->
                    val enabled = selectedOptionalCols.contains(colKey)
                    Box(
                      modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (enabled) AccentCyan.copy(alpha = 0.18f) else SurfaceElevated)
                        .border(0.8.dp, if (enabled) AccentCyan else SurfaceBorder, RoundedCornerShape(6.dp))
                        .clickable {
                          if (enabled) selectedOptionalCols.remove(colKey) else selectedOptionalCols.add(colKey)
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("atlas_opt_col_$colKey")
                    ) {
                      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                          imageVector = if (enabled) Icons.Default.Check else Icons.Default.Add,
                          contentDescription = colLabel,
                          tint = if (enabled) AccentCyan else TextSecondary,
                          modifier = Modifier.size(12.dp)
                        )
                        Text(
                          text = colLabel,
                          color = if (enabled) AccentCyan else TextSecondary,
                          fontSize = 10.sp,
                          fontWeight = FontWeight.Bold
                        )
                      }
                    }
                  }
                }
              }

              // Pin as Default Screener Toggle
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(8.dp))
                  .background(if (isDefaultScreener) AccentGold.copy(alpha = 0.12f) else SurfaceElevated)
                  .border(
                    0.8.dp,
                    if (isDefaultScreener) AccentGold else SurfaceBorder,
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
                    Icon(Icons.Default.Bookmark, contentDescription = "Default screener", tint = AccentGold, modifier = Modifier.size(13.dp))
                    Text(
                      text = "Pin Screener First on Atlas #488230",
                      color = if (isDefaultScreener) AccentGold else TextPrimary,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                  Text(
                    text = "Moves this screener to the top of your Atlas dashboard",
                    color = TextMuted,
                    fontSize = 9.5.sp
                  )
                }
              }
            }

            2 -> {
              // Save Named Custom Version
              Text("SAVE CURRENT AS NAMED VERSION", color = AccentCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                OutlinedTextField(
                  value = versionNameInput,
                  onValueChange = {
                    versionNameInput = it
                    versionSavedFeedback = null
                  },
                  singleLine = true,
                  placeholder = { Text("e.g. Aggressive VWAP v2", fontSize = 10.5.sp, color = TextMuted) },
                  modifier = Modifier
                    .weight(1f)
                    .testTag("atlas_version_name_input"),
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
                Button(
                  onClick = {
                    val snapshot = buildScannerSnapshot()
                    onSaveVersion(snapshot, versionNameInput)
                    versionSavedFeedback = "Saved version \"${versionNameInput.trim().ifBlank { "Custom ${snapshot.timeframe}" }}\""
                    versionNameInput = ""
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = BullishGreen, contentColor = OnPrimaryGreen),
                  shape = RoundedCornerShape(8.dp),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                  modifier = Modifier
                    .height(48.dp)
                    .testTag("atlas_save_version_btn")
                ) {
                  Icon(Icons.Default.Save, contentDescription = "Save version", modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
              }

              versionSavedFeedback?.let { msg ->
                Text(
                  text = msg,
                  color = BullishGreen,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold
                )
              }

              HorizontalDivider(color = SurfaceBorder, thickness = 0.6.dp)

              // Saved Versions List
              Text(
                text = "SAVED CUSTOM VERSIONS (${savedVersions.size})",
                color = TextMuted,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
              )
              if (savedVersions.isEmpty()) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated)
                    .padding(12.dp),
                  contentAlignment = Alignment.Center
                ) {
                  Text(
                    text = "No saved custom versions yet. Enter a name above and tap Save.",
                    color = TextSecondary,
                    fontSize = 10.5.sp
                  )
                }
              } else {
                val dateFmt = remember {
                  SimpleDateFormat("dd MMM, hh:mm a", Locale.US).apply {
                    timeZone = com.example.util.MarketHoursUtil.IST_TIME_ZONE
                  }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  savedVersions.forEach { ver ->
                    Surface(
                      shape = RoundedCornerShape(8.dp),
                      color = SurfaceElevated,
                      border = BorderStroke(0.8.dp, SurfaceBorder),
                      modifier = Modifier.fillMaxWidth()
                    ) {
                      Column(
                        modifier = Modifier.padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                      ) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.SpaceBetween,
                          verticalAlignment = Alignment.CenterVertically
                        ) {
                          Column(modifier = Modifier.weight(1f)) {
                            Text(
                              text = ver.versionName,
                              color = TextPrimary,
                              fontSize = 11.5.sp,
                              fontWeight = FontWeight.Bold,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis
                            )
                            Text(
                              text = "${ver.timeframe} • ${if (ver.matchAll) "ALL" else "ANY"} • ${dateFmt.format(Date(ver.savedAtMillis))}",
                              color = TextSecondary,
                              fontSize = 9.5.sp
                            )
                          }
                          Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                          ) {
                            Box(
                              modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(AccentCyan.copy(alpha = 0.16f))
                                .border(0.6.dp, AccentCyan, RoundedCornerShape(5.dp))
                                .clickable {
                                  onRestoreVersion(ver.versionId)
                                  onDismiss()
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("atlas_restore_version_${ver.versionId}")
                            ) {
                              Text(
                                text = "Restore",
                                color = AccentCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                              )
                            }
                            IconButton(
                              onClick = { onDeleteVersion(ver.versionId) },
                              modifier = Modifier
                                .size(28.dp)
                                .testTag("atlas_delete_version_${ver.versionId}")
                            ) {
                              Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete saved version",
                                tint = BearishRed,
                                modifier = Modifier.size(15.dp)
                              )
                            }
                          }
                        }
                        Text(
                          text = ver.chartinkQuery,
                          color = AccentCyan,
                          fontFamily = FontFamily.Monospace,
                          fontSize = 9.sp,
                          maxLines = 2,
                          overflow = TextOverflow.Ellipsis
                        )
                      }
                    }
                  }
                }
              }

              // Restore Original Default #488230 Section
              if (baselineScanner != null) {
                HorizontalDivider(color = SurfaceBorder, thickness = 0.6.dp)
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = AccentGold.copy(alpha = 0.09f),
                  border = BorderStroke(0.8.dp, AccentGold.copy(alpha = 0.45f)),
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                  ) {
                    Text(
                      text = "ORIGINAL #488230 BASELINE",
                      color = AccentGold,
                      fontSize = 9.5.sp,
                      fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                      text = baselineScanner.title,
                      color = TextPrimary,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold
                    )
                    Text(
                      text = baselineScanner.chartinkQuery,
                      color = TextSecondary,
                      fontFamily = FontFamily.Monospace,
                      fontSize = 9.sp,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis
                    )
                    OutlinedButton(
                      onClick = {
                        onRestoreDefault()
                        onDismiss()
                      },
                      shape = RoundedCornerShape(6.dp),
                      border = BorderStroke(1.dp, AccentGold),
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                      modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .testTag("atlas_restore_default_btn")
                    ) {
                      Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = "Restore original default",
                        tint = AccentGold,
                        modifier = Modifier.size(14.dp)
                      )
                      Spacer(modifier = Modifier.width(5.dp))
                      Text(
                        text = "Restore Original #488230 Default",
                        color = AccentGold,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  }
                }
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = SurfaceBorder, thickness = 0.8.dp)
        Spacer(modifier = Modifier.height(10.dp))

        // Footer Action Bar
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          OutlinedButton(
            onClick = onDismiss,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("atlas_customize_cancel_btn"),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary)
          ) {
            Text("Cancel", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
          }

          if (scanner.isCustomized && baselineScanner != null) {
            OutlinedButton(
              onClick = {
                onRestoreDefault()
                onDismiss()
              },
              modifier = Modifier
                .height(48.dp)
                .testTag("atlas_quick_reset_btn"),
              shape = RoundedCornerShape(8.dp),
              border = BorderStroke(1.dp, AccentGold),
              contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
              Icon(
                imageVector = Icons.Default.Restore,
                contentDescription = "Reset screener",
                tint = AccentGold,
                modifier = Modifier.size(14.dp)
              )
            }
          }

          Button(
            onClick = {
              onSaveCustomized(buildScannerSnapshot(), isDefaultScreener)
              onDismiss()
            },
            modifier = Modifier
              .weight(1.5f)
              .height(48.dp)
              .testTag("atlas_apply_save_btn"),
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = if (isDefaultScreener) AccentGold else BullishGreen,
              contentColor = OnPrimaryGreen
            )
          ) {
            Icon(
              imageVector = Icons.Default.Save,
              contentDescription = "Apply and save screener",
              modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = "Apply & Save",
              fontSize = 11.5.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AtlasDropdownSelector(
  label: String,
  selected: String,
  options: List<String>,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier
) {
  var expanded by remember { mutableStateOf(false) }
  Box(modifier = modifier) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(6.dp))
        .background(SurfaceDark)
        .border(0.8.dp, SurfaceBorder, RoundedCornerShape(6.dp))
        .clickable { expanded = true }
        .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
      Text(text = label, color = TextMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
      Text(
        text = selected,
        color = TextPrimary,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.background(SurfaceDark)
    ) {
      options.forEach { opt ->
        DropdownMenuItem(
          text = {
            Text(
              text = opt,
              color = if (opt == selected) AccentCyan else TextPrimary,
              fontSize = 11.sp,
              fontWeight = if (opt == selected) FontWeight.Bold else FontWeight.Normal
            )
          },
          onClick = {
            onSelect(opt)
            expanded = false
          }
        )
      }
    }
  }
}
