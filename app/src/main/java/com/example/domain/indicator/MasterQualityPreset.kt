package com.example.domain.indicator

import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.MarginFilterMetric
import com.example.domain.model.MarginScoreConditionRule
import com.example.domain.model.MarketCapConditionRule
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MovingAverageType
import com.example.domain.model.PdfComparisonOperator
import com.example.domain.model.PriceMaComparisonOperator
import com.example.domain.model.PriceMaOperand
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.ReturnPeriod
import com.example.domain.model.ReturnPeriodConditionRule
import com.example.domain.model.RuleComparisonOperator
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScreenerBasePool
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerConditionType
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.ShareholdingQoqConditionRule
import com.example.domain.model.ShareholdingQoqMetric
import com.example.domain.model.SortOption
import com.example.domain.model.DynamicIndicatorMetric
import com.example.domain.model.DynamicIndicatorRule
import com.example.domain.model.VolumeSmaConditionRule
import com.example.domain.model.defaultUnifiedScoreGateRules
import com.example.domain.model.migrateLegacyFilterGroups

const val MASTER_QUALITY_SCREENER_ID = "system_master_quality_screener"
const val MASTER_QUALITY_SCREENER_NAME = "Master Quality Screener"
const val LEGACY_QUALITY_FUNDAMENTAL_SCREENER_ID = "default_quality_fundamental"
const val DYNAMIC_SETUPS_SCREENER_ID = "default_dynamic_setups"
const val DYNAMIC_SETUPS_SCREENER_NAME = "Dynamic Setups"
const val DYNAMIC_SETUPS_BTST_GROUP_ID = "ds_grp_intraday_btst"

fun isMasterQualityScreenerId(id: String?): Boolean =
    id == MASTER_QUALITY_SCREENER_ID

fun isMasterQualityScreener(screener: SavedScreener?): Boolean =
    screener != null && (screener.id == MASTER_QUALITY_SCREENER_ID || screener.isSystemMaster)

fun isDynamicSetupsScreenerId(id: String?): Boolean =
    id == DYNAMIC_SETUPS_SCREENER_ID

fun isLegacyQualityScreenerId(id: String?): Boolean =
    id == LEGACY_QUALITY_FUNDAMENTAL_SCREENER_ID

fun defaultDynamicSetupsFilterGroups(): List<ScreenerFilterGroup> = migrateLegacyFilterGroups(listOf(
    ScreenerFilterGroup(
        groupId = "ds_grp_pullback",
        title = "Pullback",
        matchMode = ConditionMatchMode.ALL,
        minPassN = 1,
        enabled = true,
        conditions = listOf(
            ScreenerConditionInstance(
                instanceId = "ds_pb_dyn",
                type = ScreenerConditionType.DYNAMIC_INDICATORS,
                enabled = true,
                labelHint = "Daily EMA50, Intraday Trend, RSI, 1D%, VG%",
                dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
                dynamicIndicatorsMinMatchCount = 1,
                dynamicIndicatorRules = listOf(
                    DynamicIndicatorRule(
                        id = "ds_pb_ltp_ema50",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.D1,
                        emaPeriod = 50,
                        enabled = true,
                        label = "LTP > EMA 50 (Daily)"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_pb_ema_cross",
                        metric = DynamicIndicatorMetric.EMA_CROSS,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 10,
                        compareEmaPeriod = 20,
                        enabled = true,
                        label = "EMA 10 > EMA 20"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_pb_close_ema10",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 10,
                        enabled = true,
                        label = "Close > EMA 10"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_pb_close_ema20",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 20,
                        enabled = true,
                        label = "Close > EMA 20"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_pb_rsi",
                        metric = DynamicIndicatorMetric.RSI_14_RANGE,
                        timeframe = ChartTimeframe.M15,
                        minValue = 45.0,
                        maxValue = 60.0,
                        enabled = true,
                        label = "RSI (14) 45–60"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_pb_chg1d",
                        metric = DynamicIndicatorMetric.CHANGE_1D_RANGE,
                        timeframe = ChartTimeframe.D1,
                        minValue = -1.0,
                        maxValue = 2.5,
                        enabled = true,
                        label = "1D % −1.0% to +2.5%"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_pb_vg",
                        metric = DynamicIndicatorMetric.VG_PCT_MIN,
                        timeframe = ChartTimeframe.D1,
                        minValue = 0.0,
                        enabled = true,
                        label = "VG% ≥ 0%"
                    )
                )
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "ds_grp_intraday",
        title = "Intraday",
        matchMode = ConditionMatchMode.ALL,
        minPassN = 1,
        enabled = true,
        conditions = listOf(
            ScreenerConditionInstance(
                instanceId = "ds_id_dyn",
                type = ScreenerConditionType.DYNAMIC_INDICATORS,
                enabled = true,
                labelHint = "VWAP, Trend, TS ≥ 65, 1D%, VG%",
                dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
                dynamicIndicatorsMinMatchCount = 1,
                dynamicIndicatorRules = listOf(
                    DynamicIndicatorRule(
                        id = "ds_id_vwap",
                        metric = DynamicIndicatorMetric.LTP_ABOVE_VWAP,
                        timeframe = ChartTimeframe.M15,
                        enabled = true,
                        label = "LTP > VWAP"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_id_ema_cross",
                        metric = DynamicIndicatorMetric.EMA_CROSS,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 10,
                        compareEmaPeriod = 20,
                        enabled = true,
                        label = "EMA 10 > EMA 20"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_id_close_ema10",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 10,
                        enabled = true,
                        label = "Close > EMA 10"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_id_close_ema20",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 20,
                        enabled = true,
                        label = "Close > EMA 20"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_id_ts",
                        metric = DynamicIndicatorMetric.TS_MIN,
                        timeframe = ChartTimeframe.M15,
                        minValue = 65.0,
                        enabled = true,
                        label = "TS ≥ 65"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_id_chg1d",
                        metric = DynamicIndicatorMetric.CHANGE_1D_RANGE,
                        timeframe = ChartTimeframe.D1,
                        minValue = 0.5,
                        maxValue = 2.5,
                        enabled = true,
                        label = "1D % +0.5% to +2.5%"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_id_vg",
                        metric = DynamicIndicatorMetric.VG_PCT_MIN,
                        timeframe = ChartTimeframe.D1,
                        minValue = 25.0,
                        enabled = true,
                        label = "VG% ≥ +25%"
                    )
                )
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "ds_grp_breakout",
        title = "Breakout",
        matchMode = ConditionMatchMode.ALL,
        minPassN = 1,
        enabled = true,
        conditions = listOf(
            ScreenerConditionInstance(
                instanceId = "ds_bo_dyn",
                type = ScreenerConditionType.DYNAMIC_INDICATORS,
                enabled = true,
                labelHint = "Prev OHLC/4, High(N), Trend, VG%",
                dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
                dynamicIndicatorsMinMatchCount = 1,
                dynamicIndicatorRules = listOf(
                    DynamicIndicatorRule(
                        id = "ds_bo_prev_ohlc4",
                        metric = DynamicIndicatorMetric.PREV_DAY_OHLC4,
                        timeframe = ChartTimeframe.D1,
                        enabled = true,
                        label = "LTP > Prev Day OHLC/4"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_high_n",
                        metric = DynamicIndicatorMetric.BREAKOUT_N_HIGH,
                        timeframe = ChartTimeframe.M15,
                        period = 20,
                        enabled = true,
                        label = "LTP > Highest High (20)"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_ema_cross",
                        metric = DynamicIndicatorMetric.EMA_CROSS,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 10,
                        compareEmaPeriod = 20,
                        enabled = true,
                        label = "EMA 10 > EMA 20"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_close_ema10",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 10,
                        enabled = true,
                        label = "Close > EMA 10"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_close_ema20",
                        metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                        timeframe = ChartTimeframe.M15,
                        emaPeriod = 20,
                        enabled = true,
                        label = "Close > EMA 20"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_vg",
                        metric = DynamicIndicatorMetric.VG_PCT_MIN,
                        timeframe = ChartTimeframe.D1,
                        minValue = 25.0,
                        enabled = true,
                        label = "VG% ≥ +25%"
                    )
                )
            ),
            ScreenerConditionInstance(
                instanceId = "ds_bo_guardrails",
                type = ScreenerConditionType.DYNAMIC_INDICATORS,
                enabled = true,
                labelHint = "Anti-Overextension Guardrails",
                dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
                dynamicIndicatorsMinMatchCount = 1,
                dynamicIndicatorRules = listOf(
                    DynamicIndicatorRule(
                        id = "ds_bo_gr_chg1d",
                        metric = DynamicIndicatorMetric.CHANGE_1D_RANGE,
                        timeframe = ChartTimeframe.D1,
                        minValue = null,
                        maxValue = 4.5,
                        enabled = true,
                        label = "Guardrail: 1D% ≤ +4.5%"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_gr_rsi",
                        metric = DynamicIndicatorMetric.RSI_14_RANGE,
                        timeframe = ChartTimeframe.M15,
                        minValue = null,
                        maxValue = 68.0,
                        enabled = true,
                        label = "Guardrail: RSI (14) ≤ 68"
                    ),
                    DynamicIndicatorRule(
                        id = "ds_bo_gr_dist_ema20",
                        metric = DynamicIndicatorMetric.MAX_DIST_EMA20,
                        timeframe = ChartTimeframe.M15,
                        maxValue = 3.0,
                        enabled = true,
                        label = "Guardrail: Dist EMA20 ≤ +3.0%"
                    )
                )
            )
        )
    ),
    defaultIntradayBtstBuyingGroup()
))

fun defaultIntradayBtstBuyingGroup(): ScreenerFilterGroup = ScreenerFilterGroup(
    groupId = DYNAMIC_SETUPS_BTST_GROUP_ID,
    title = "Intraday / BTST Buying",
    matchMode = ConditionMatchMode.ALL,
    minPassN = 1,
    enabled = true,
    conditions = listOf(
        ScreenerConditionInstance(
            instanceId = "ds_btst_dyn",
            type = ScreenerConditionType.PRICE_INDICATORS,
            enabled = true,
            labelHint = "Green Candle, Top 25% Range, VWAP, EMA 20, VG% ≥ +25%",
            priceIndicatorRules = emptyList(),
            priceIndicatorsIncludeIncomplete = true,
            dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
            dynamicIndicatorsMinMatchCount = 1,
            dynamicIndicatorRules = listOf(
                DynamicIndicatorRule(
                    id = "ds_btst_green",
                    metric = DynamicIndicatorMetric.GREEN_CANDLE,
                    timeframe = ChartTimeframe.M15,
                    enabled = true,
                    label = "Green Candle (Close > Open)"
                ),
                DynamicIndicatorRule(
                    id = "ds_btst_near_high",
                    metric = DynamicIndicatorMetric.CLOSE_NEAR_HIGH,
                    timeframe = ChartTimeframe.M15,
                    minValue = 75.0,
                    enabled = true,
                    label = "Close near High (Top 25%)"
                ),
                DynamicIndicatorRule(
                    id = "ds_btst_vwap",
                    metric = DynamicIndicatorMetric.LTP_ABOVE_VWAP,
                    timeframe = ChartTimeframe.M15,
                    enabled = true,
                    label = "LTP > VWAP (auto-skip Daily)"
                ),
                DynamicIndicatorRule(
                    id = "ds_btst_ema20",
                    metric = DynamicIndicatorMetric.CLOSE_GT_EMA,
                    timeframe = ChartTimeframe.M15,
                    emaPeriod = 20,
                    enabled = true,
                    label = "LTP > EMA 20"
                ),
                DynamicIndicatorRule(
                    id = "ds_btst_vg",
                    metric = DynamicIndicatorMetric.VG_PCT_MIN,
                    timeframe = ChartTimeframe.D1,
                    minValue = 25.0,
                    enabled = true,
                    label = "VG% ≥ +25%"
                )
            )
        ),
        ScreenerConditionInstance(
            instanceId = "ds_btst_guardrails",
            type = ScreenerConditionType.PRICE_INDICATORS,
            enabled = true,
            labelHint = "Anti-Overextension Guardrail (1D% ≤ +6.0%)",
            priceIndicatorRules = emptyList(),
            priceIndicatorsIncludeIncomplete = true,
            dynamicIndicatorsMatchMode = ConditionMatchMode.ALL,
            dynamicIndicatorsMinMatchCount = 1,
            dynamicIndicatorRules = listOf(
                DynamicIndicatorRule(
                    id = "ds_btst_gr_chg1d",
                    metric = DynamicIndicatorMetric.CHANGE_1D_RANGE,
                    timeframe = ChartTimeframe.D1,
                    minValue = null,
                    maxValue = 6.0,
                    enabled = true,
                    label = "Guardrail: 1D% ≤ +6.0%"
                )
            )
        )
    )
)

fun ensureDynamicSetupsBtstGroup(screener: SavedScreener): SavedScreener {
    if (!isDynamicSetupsScreenerId(screener.id)) return screener
    if (screener.updatedAtMillis != 0L) return screener
    val groups = screener.conditionConfig.filterGroups
    if (groups.any { it.groupId == DYNAMIC_SETUPS_BTST_GROUP_ID }) return screener
    val nextGroups = migrateLegacyFilterGroups(groups + defaultIntradayBtstBuyingGroup())
    return screener.copy(
        conditionConfig = screener.conditionConfig.copy(
            isCustomized = true,
            groupJoinMode = ConditionLogic.OR,
            filterGroups = nextGroups
        ),
        basePoolMode = ScreenerBasePool.MASTER_QUALITY,
        alertEnabled = true
    )
}

fun defaultDynamicSetupsScreener(createdAtMillis: Long = 0L): SavedScreener = SavedScreener(
    id = DYNAMIC_SETUPS_SCREENER_ID,
    name = DYNAMIC_SETUPS_SCREENER_NAME,
    screenerTab = GrowwScreenerTab.INTRADAY,
    timeframe = ChartTimeframe.M15,
    conditionLogic = ConditionLogic.OR,
    conditionMatchMode = ConditionMatchMode.ANY,
    minMatchCount = 1,
    marketCapMin = MarketCapMinFilter.ALL,
    sortOption = SortOption.CHANGE_DESC,
    conditionConfig = ScreenerConditionConfig(
        isCustomized = true,
        marketCapEnabled = false,
        groupJoinMode = ConditionLogic.OR,
        filterGroups = defaultDynamicSetupsFilterGroups()
    ),
    createdAtMillis = createdAtMillis,
    updatedAtMillis = 0L,
    sortOrder = 0,
    isDeleted = false,
    isSystemMaster = false,
    canDelete = true,
    basePoolMode = ScreenerBasePool.MASTER_QUALITY,
    alertEnabled = true
)

fun normalizeMasterScreenerFlags(screener: SavedScreener): SavedScreener {
    return if (isMasterQualityScreener(screener)) {
        val currentGroups = screener.conditionConfig.filterGroups
        val nextConfig = if (
            currentGroups.isNotEmpty() &&
            currentGroups.none { g -> g.conditions.any { it.type == ScreenerConditionType.UNIFIED_SCORE_GATE } }
        ) {
            screener.conditionConfig.copy(
                filterGroups = currentGroups + listOf(defaultUnifiedScoresGateGroup())
            )
        } else {
            screener.conditionConfig
        }
        screener.copy(
            id = MASTER_QUALITY_SCREENER_ID,
            name = screener.name.trim().ifBlank { MASTER_QUALITY_SCREENER_NAME },
            conditionConfig = nextConfig,
            isSystemMaster = true,
            canDelete = false,
            isDeleted = false,
            sortOrder = 9999,
            basePoolMode = ScreenerBasePool.FULL_UNIVERSE,
            alertEnabled = false
        )
    } else {
        ensureDynamicSetupsBtstGroup(
            screener.copy(
                isSystemMaster = false,
                canDelete = true,
                sortOrder = screener.sortOrder.coerceIn(0, 9998),
                basePoolMode = ScreenerBasePool.normalize(screener.basePoolMode)
            )
        )
    }
}

/**
 * Ensures there is ALWAYS exactly ONE non-deletable [Master Quality Screener] placed at the
 * VERY END (after all built-in and custom screeners), removes any deprecated
 * `default_quality_fundamental` entry, and deduplicates by unique `id`.
 */
fun pinAndNormalizeMasterScreener(
    screeners: List<SavedScreener>,
    defaultCreatedAtMillis: Long = 0L
): List<SavedScreener> {
    val cleaned = screeners
        .filterNot { isLegacyQualityScreenerId(it.id) || (it.isDeleted && !isMasterQualityScreener(it)) }
        .distinctBy { it.id }
        .map(::normalizeMasterScreenerFlags)

    val master = cleaned.firstOrNull { isMasterQualityScreener(it) }
        ?: defaultMasterQualityScreener(defaultCreatedAtMillis)
    val others = cleaned
        .filterNot { isMasterQualityScreener(it) }
        .sortedWith(compareBy<SavedScreener>({ it.sortOrder }, { it.createdAtMillis }, { it.id }))

    return others + listOf(master)
}

/**
 * Default editable rules for the single non-deletable [Master Quality Screener]:
 *
 * Group 1 — Base Universe (`Match ALL / AND`):
 *   - 1. Market Cap: `MCap > ₹800 Cr` AND `MCap < ₹350000 Cr`
 *   - 13. Volume SMA(n) > n: `Daily Vol SMA(5) > 50000`
 *
 * Group 2 — Fundamental, Margin, Shareholding & Daily Trend (`ANY N` — `2/5`):
 *   - 4. Fundamental Score (FS): `Very Good & Excellent`, `Match Any 3` of:
 *       QoQ > 5%, QOQ (YoY) > 10%, TTM > 10%, YoY > 10%
 *   - 10. Shareholding QoQ (FII, DII, PR, F%): `At least N = 2/4` of:
 *       QoQ FII% >= 0%, QoQ DII% >= 0%, QoQ PR% >= 0%, F% (P+F+D) >= 0%
 *   - 11. Multi-Period Returns (RS): `At least N = 3/6` active of:
 *       1D% > 0% (unchecked), 1W% > 2%, 1M% > 10%, 3M% > 10%, 6M% > 10%, 1Y% > 10%, 5Y% > 250%
 *   - 12. Margin Score (MS): `At least N = 4/5` of:
 *       MS > 60, OPM% > 15%, NPM% > 10%, EBITDA% > 18%, Δ% > 0%
 *   - 7. Price / Moving Average (Daily Trend): `Match Any 6 (6/8)` of:
 *       Daily Close > EMA 5 / 10 / 20 / 30 / 50 / 100 / 150 / 200
 */
fun defaultMasterQualityFilterGroups(): List<ScreenerFilterGroup> = migrateLegacyFilterGroups(listOf(
    ScreenerFilterGroup(
        groupId = "mq_grp_1_base",
        title = "Base Universe",
        matchMode = ConditionMatchMode.ALL,
        minPassN = 1,
        conditions = listOf(
            ScreenerConditionInstance(
                instanceId = "mq_inst_mcap",
                type = ScreenerConditionType.MARKET_CAP,
                enabled = true,
                labelHint = "₹800 Cr – ₹3.5L Cr",
                marketCapMatchMode = ConditionMatchMode.ALL,
                marketCapMinMatchCount = 2,
                marketCapRules = listOf(
                    MarketCapConditionRule(
                        id = "mq_mcap_min",
                        operator = RuleComparisonOperator.GREATER_THAN,
                        minCr = 800.0,
                        maxCr = 350_000.0,
                        joinOperator = ConditionLogic.AND,
                        enabled = true
                    ),
                    MarketCapConditionRule(
                        id = "mq_mcap_max",
                        operator = RuleComparisonOperator.LESS_THAN,
                        minCr = 350_000.0,
                        maxCr = 350_000.0,
                        joinOperator = ConditionLogic.AND,
                        enabled = true
                    )
                )
            ),
            ScreenerConditionInstance(
                instanceId = "mq_inst_vol_sma",
                type = ScreenerConditionType.VOLUME_SMA,
                enabled = true,
                labelHint = "Daily Vol SMA(5) > 50k",
                volumeSmaMatchMode = ConditionMatchMode.ALL,
                volumeSmaMinMatchCount = 1,
                volumeSmaRules = listOf(
                    VolumeSmaConditionRule(
                        id = "mq_vol_sma_5",
                        timeframe = ChartTimeframe.D1,
                        smaPeriod = 5,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdVolume = 50_000.0,
                        joinOperator = ConditionLogic.AND,
                        enabled = true
                    )
                )
            )
        )
    ),
    ScreenerFilterGroup(
        groupId = "mq_grp_2_quality",
        title = "Fundamental, Margin, Shareholding & Daily Trend",
        matchMode = ConditionMatchMode.AT_LEAST_N,
        minPassN = 2,
        conditions = listOf(
            ScreenerConditionInstance(
                instanceId = "mq_inst_fs",
                type = ScreenerConditionType.FUNDAMENTAL_SCORE,
                enabled = true,
                labelHint = "Very Good & Excellent • Any 3",
                fundamentalTiers = listOf(
                    FundamentalQualityTier.VERY_GOOD,
                    FundamentalQualityTier.EXCELLENT
                ),
                fundamentalInnerJoin = ConditionLogic.OR,
                fundamentalMatchMode = ConditionMatchMode.ANY,
                fundamentalMinMatchCount = 1,
                fundamentalGrowthMatchMode = ConditionMatchMode.AT_LEAST_N,
                fundamentalGrowthMinMatchCount = 3,
                fundamentalGrowthRules = listOf(
                    FundamentalGrowthConditionRule(
                        id = "mq_fg_qoq",
                        metric = FundamentalGrowthMetric.QOQ,
                        minGrowthPercent = 5.0,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        joinOperator = ConditionLogic.OR
                    ),
                    FundamentalGrowthConditionRule(
                        id = "mq_fg_qoq_yoy",
                        metric = FundamentalGrowthMetric.QOQ_YOY,
                        minGrowthPercent = 10.0,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        joinOperator = ConditionLogic.OR
                    ),
                    FundamentalGrowthConditionRule(
                        id = "mq_fg_ttm",
                        metric = FundamentalGrowthMetric.TTM,
                        minGrowthPercent = 10.0,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        joinOperator = ConditionLogic.OR
                    ),
                    FundamentalGrowthConditionRule(
                        id = "mq_fg_yoy",
                        metric = FundamentalGrowthMetric.YOY,
                        minGrowthPercent = 10.0,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        joinOperator = ConditionLogic.OR
                    )
                )
            ),
            ScreenerConditionInstance(
                instanceId = "mq_inst_sh",
                type = ScreenerConditionType.SHAREHOLDING_QOQ,
                enabled = true,
                labelHint = "Any 2/4",
                shareholdingQoqMatchMode = ConditionMatchMode.AT_LEAST_N,
                shareholdingQoqMinMatchCount = 2,
                shareholdingPdfOperator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
                shareholdingPdfThresholdPct = 0.0,
                shareholdingQoqRules = listOf(
                    ShareholdingQoqConditionRule(
                        id = "mq_sh_fii",
                        metric = ShareholdingQoqMetric.FII_QOQ,
                        operator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
                        thresholdPct = 0.0,
                        enabled = true
                    ),
                    ShareholdingQoqConditionRule(
                        id = "mq_sh_dii",
                        metric = ShareholdingQoqMetric.DII_QOQ,
                        operator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
                        thresholdPct = 0.0,
                        enabled = true
                    ),
                    ShareholdingQoqConditionRule(
                        id = "mq_sh_pr",
                        metric = ShareholdingQoqMetric.PROMOTER_QOQ,
                        operator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
                        thresholdPct = 0.0,
                        enabled = true
                    ),
                    ShareholdingQoqConditionRule(
                        id = "mq_sh_f_pct",
                        metric = ShareholdingQoqMetric.PDF_F_PCT,
                        operator = PdfComparisonOperator.GREATER_THAN_OR_EQUAL,
                        thresholdPct = 0.0,
                        enabled = true
                    )
                )
            ),
            ScreenerConditionInstance(
                instanceId = "mq_inst_ret",
                type = ScreenerConditionType.RETURN_PERIODS,
                enabled = true,
                labelHint = "Any 3/6 active",
                returnPeriodMatchMode = ConditionMatchMode.AT_LEAST_N,
                returnPeriodMinMatchCount = 3,
                returnPeriodRules = listOf(
                    ReturnPeriodConditionRule(
                        id = "mq_ret_1d",
                        period = ReturnPeriod.D1,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 0.0,
                        enabled = false
                    ),
                    ReturnPeriodConditionRule(
                        id = "mq_ret_1w",
                        period = ReturnPeriod.W1,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 2.0,
                        enabled = true
                    ),
                    ReturnPeriodConditionRule(
                        id = "mq_ret_1m",
                        period = ReturnPeriod.M1,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 10.0,
                        enabled = true
                    ),
                    ReturnPeriodConditionRule(
                        id = "mq_ret_3m",
                        period = ReturnPeriod.M3,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 10.0,
                        enabled = true
                    ),
                    ReturnPeriodConditionRule(
                        id = "mq_ret_6m",
                        period = ReturnPeriod.M6,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 10.0,
                        enabled = true
                    ),
                    ReturnPeriodConditionRule(
                        id = "mq_ret_1y",
                        period = ReturnPeriod.Y1,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 10.0,
                        enabled = true
                    ),
                    ReturnPeriodConditionRule(
                        id = "mq_ret_5y",
                        period = ReturnPeriod.Y5,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        thresholdPercent = 250.0,
                        enabled = true
                    )
                )
            ),
            ScreenerConditionInstance(
                instanceId = "mq_inst_ms",
                type = ScreenerConditionType.MARGIN_SCORE,
                enabled = true,
                labelHint = "Any 4/5",
                marginScoreMatchMode = ConditionMatchMode.AT_LEAST_N,
                marginScoreMinMatchCount = 4,
                marginScoreRules = listOf(
                    MarginScoreConditionRule(
                        id = "mq_ms_score",
                        metric = MarginFilterMetric.MARGIN_SCORE,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        threshold = 60.0,
                        enabled = true
                    ),
                    MarginScoreConditionRule(
                        id = "mq_ms_opm",
                        metric = MarginFilterMetric.OPM_PCT,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        threshold = 15.0,
                        enabled = true
                    ),
                    MarginScoreConditionRule(
                        id = "mq_ms_npm",
                        metric = MarginFilterMetric.NPM_PCT,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        threshold = 10.0,
                        enabled = true
                    ),
                    MarginScoreConditionRule(
                        id = "mq_ms_ebitda",
                        metric = MarginFilterMetric.EBITDA_PCT,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        threshold = 18.0,
                        enabled = true
                    ),
                    MarginScoreConditionRule(
                        id = "mq_ms_delta",
                        metric = MarginFilterMetric.MARGIN_DELTA_PCT,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        threshold = 0.0,
                        enabled = true
                    )
                )
            ),
            ScreenerConditionInstance(
                instanceId = "mq_inst_pma_daily",
                type = ScreenerConditionType.PRICE_VS_MA,
                enabled = true,
                labelHint = "Daily Trend • Any 6/8",
                priceVsMaMatchMode = ConditionMatchMode.AT_LEAST_N,
                priceVsMaMinMatchCount = 6,
                priceVsMaRules = listOf(5, 10, 20, 30, 50, 100, 150, 200).map { period ->
                    PriceVsMaConditionRule(
                        id = "mq_pma_d1_ema_$period",
                        timeframe = ChartTimeframe.D1,
                        maType = MovingAverageType.EMA,
                        period = period,
                        leftOperand = PriceMaOperand.CURRENT_CLOSE,
                        rightOperand = PriceMaOperand.CURRENT_MA,
                        joinOperator = ConditionLogic.OR,
                        enabled = true,
                        operator = RuleComparisonOperator.GREATER_THAN,
                        multiplier = 1.0,
                        comparisonOp = PriceMaComparisonOperator.GT
                    )
                }
            )
        )
    ),
    defaultUnifiedScoresGateGroup()
))

fun defaultUnifiedScoresGateGroup(): ScreenerFilterGroup = ScreenerFilterGroup(
    groupId = "mq_grp_3_unified_scores",
    title = "Unified Scores Gate (Match Any N of 7)",
    matchMode = ConditionMatchMode.ALL,
    minPassN = 1,
    conditions = listOf(
        ScreenerConditionInstance(
            instanceId = "mq_inst_unified_scores_gate",
            type = ScreenerConditionType.UNIFIED_SCORE_GATE,
            enabled = false,
            labelHint = "TOT, TS, FS, RS, SS, MS, MAS",
            unifiedScoreGateMatchMode = ConditionMatchMode.AT_LEAST_N,
            unifiedScoreGateMinMatchCount = 3,
            unifiedScoreGateRules = defaultUnifiedScoreGateRules(idPrefix = "mq_usg")
        )
    )
)

/**
 * Canonical factory/default AST condition tree for Master Quality Screener
 * (2 groups, 10 conditions, all enabled = true by default):
 * - Root Group [all]:
 *   1. Latest Market Cap > 1000 (₹ Crore)
 *   2. Latest SMA(5) Volume > 50000
 *   3. Latest OSS > 55
 *   4. Sub-Group [any 2]:
 *      - Latest TS > 60
 *      - Latest MAS > 60
 *      - Latest FS > 60
 *      - Latest VAL > 60
 *      - Latest MS > 60
 *      - Latest RS > 60
 *      - Latest SS > 60
 */
fun defaultMasterQualityRootNode(): com.example.domain.model.ScreenerNode.Group =
    com.example.domain.model.ScreenerNode.Group(
        id = "mq_ast_root",
        label = "Master Quality Screener",
        matchMode = com.example.domain.model.AstMatchMode.ALL,
        minMatches = 1,
        isActive = true,
        isExpanded = true,
        children = listOf(
            com.example.domain.model.ScreenerNode.Rule(
                id = "mq_ast_mcap",
                isActive = true,
                left = com.example.domain.model.Operand.Indicator(
                    timeframe = com.example.domain.model.AstTimeframe.LATEST,
                    offset = 0,
                    key = "market_cap"
                ),
                operator = com.example.domain.model.CompareOp.GT,
                right = com.example.domain.model.Operand.Constant(1000.0)
            ),
            com.example.domain.model.ScreenerNode.Rule(
                id = "mq_ast_vol_sma5",
                isActive = true,
                left = com.example.domain.model.Operand.Indicator(
                    timeframe = com.example.domain.model.AstTimeframe.LATEST,
                    offset = 0,
                    key = "vol_sma",
                    params = listOf(5.0)
                ),
                operator = com.example.domain.model.CompareOp.GT,
                right = com.example.domain.model.Operand.Constant(50000.0)
            ),
            com.example.domain.model.ScreenerNode.Rule(
                id = "mq_ast_oss",
                isActive = true,
                left = com.example.domain.model.Operand.Indicator(
                    timeframe = com.example.domain.model.AstTimeframe.LATEST,
                    offset = 0,
                    key = "tot"
                ),
                operator = com.example.domain.model.CompareOp.GT,
                right = com.example.domain.model.Operand.Constant(55.0)
            ),
            com.example.domain.model.ScreenerNode.Group(
                id = "mq_ast_scores_any2",
                label = "Scores (Any 2)",
                matchMode = com.example.domain.model.AstMatchMode.AT_LEAST_N,
                minMatches = 2,
                isActive = true,
                isExpanded = true,
                children = listOf(
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_ts",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "ts"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    ),
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_mas",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "mas"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    ),
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_fs",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "fs"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    ),
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_val",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "val_subscore"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    ),
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_ms",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "ms"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    ),
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_rs",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "rs"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    ),
                    com.example.domain.model.ScreenerNode.Rule(
                        id = "mq_ast_score_ss",
                        isActive = true,
                        left = com.example.domain.model.Operand.Indicator(
                            timeframe = com.example.domain.model.AstTimeframe.LATEST,
                            offset = 0,
                            key = "ss"
                        ),
                        operator = com.example.domain.model.CompareOp.GT,
                        right = com.example.domain.model.Operand.Constant(60.0)
                    )
                )
            )
        )
    )

fun defaultMasterQualityConditionConfig(): ScreenerConditionConfig {
    val root = defaultMasterQualityRootNode()
    return ScreenerConditionConfig(
        isCustomized = true,
        groupJoinMode = ConditionLogic.AND,
        filterGroups = com.example.domain.model.ScreenerAstTree.toLegacyFilterGroupsSnapshot(root),
        rootNode = root
    )
}

fun defaultMasterQualityScreener(createdAtMillis: Long = 0L): SavedScreener = SavedScreener(
    id = MASTER_QUALITY_SCREENER_ID,
    name = MASTER_QUALITY_SCREENER_NAME,
    screenerTab = GrowwScreenerTab.INTRADAY,
    timeframe = ChartTimeframe.D1,
    conditionLogic = ConditionLogic.AND,
    marketCapMin = MarketCapMinFilter.ALL,
    sortOption = SortOption.FUND_SCORE_DESC,
    conditionConfig = defaultMasterQualityConditionConfig(),
    createdAtMillis = createdAtMillis,
    conditionMatchMode = ConditionMatchMode.ALL,
    minMatchCount = 1,
    sortOrder = 9999,
    isDeleted = false,
    isSystemMaster = true,
    canDelete = false,
    basePoolMode = ScreenerBasePool.FULL_UNIVERSE,
    alertEnabled = false
)
