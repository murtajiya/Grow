package com.example.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class TradingViewScanRequest(
    val filter: List<TradingViewFilter>,
    val options: TradingViewOptions = TradingViewOptions(),
    val markets: List<String> = listOf("india"),
    val symbols: TradingViewSymbols = TradingViewSymbols(),
    val columns: List<String> = ScannerColumns.all,
    val sort: TradingViewSort = TradingViewSort(),
    val range: List<Int> = listOf(0, 5000)
)

@JsonClass(generateAdapter = true)
data class TradingViewFilter(
    val left: String,
    val operation: String,
    val right: Any? = null
)

@JsonClass(generateAdapter = true)
data class TradingViewOptions(
    val lang: String = "en"
)

@JsonClass(generateAdapter = true)
data class TradingViewSymbols(
    val query: TradingViewSymbolQuery = TradingViewSymbolQuery(),
    val tickers: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TradingViewSymbolQuery(
    val types: List<String> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TradingViewSort(
    val sortBy: String = "market_cap_basic",
    val sortOrder: String = "desc"
)

@JsonClass(generateAdapter = false)
data class TradingViewScanResponse(
    val totalCount: Int? = null,
    val data: List<TradingViewScanRow>? = null
)

@JsonClass(generateAdapter = false)
data class TradingViewScanRow(
    val s: String? = null,
    val d: List<Any?>? = null
)

object ScannerColumns {
    const val NAME = 0
    const val DESCRIPTION = 1
    const val EXCHANGE = 2
    const val SECTOR = 3
    const val CLOSE = 4
    const val OPEN = 5
    const val HIGH = 6
    const val LOW = 7
    const val CHANGE_PCT = 8
    const val VOLUME = 9
    const val MARKET_CAP_BASIC = 10
    const val PRICE_52W_HIGH = 11
    const val PRICE_52W_LOW = 12
    const val AVG_VOL_10D = 13
    const val AVG_VOL_30D = 14
    const val VOL_1W = 15
    const val REL_VOL_10D = 16
    const val REC_ALL_DAILY = 17
    const val REC_ALL_1M = 18
    const val REC_ALL_5M = 19
    const val REC_ALL_15M = 20
    const val REC_ALL_30M = 21
    const val REC_ALL_1H = 22
    const val REC_ALL_1W = 23
    const val RSI = 24
    const val MACD_LINE = 25
    const val MACD_SIGNAL = 26
    const val VWAP = 27
    const val EMA20 = 28
    const val EMA50 = 29
    const val PE_TTM = 30
    const val ROE = 31
    const val REV_YOY_TTM = 32
    const val EPS_YOY_TTM = 33
    const val EPS_YOY_FQ = 34
    const val EPS_QOQ_FQ = 35

    val baseColumns: List<String> = listOf(
        "name",
        "description",
        "exchange",
        "sector",
        "close",
        "open",
        "high",
        "low",
        "change",
        "volume",
        "market_cap_basic",
        "price_52_week_high",
        "price_52_week_low",
        "average_volume_10d_calc",
        "average_volume_30d_calc",
        "volume|1W",
        "relative_volume_10d_calc",
        "Recommend.All",
        "Recommend.All|1",
        "Recommend.All|5",
        "Recommend.All|15",
        "Recommend.All|30",
        "Recommend.All|60",
        "Recommend.All|1W",
        "RSI",
        "MACD.macd",
        "MACD.signal",
        "VWAP",
        "EMA20",
        "EMA50",
        "price_earnings_ttm",
        "return_on_equity",
        "total_revenue_yoy_growth_ttm",
        "earnings_per_share_diluted_yoy_growth_ttm",
        "earnings_per_share_diluted_yoy_growth_fq",
        "earnings_per_share_diluted_qoq_growth_fq"
    )

    val maPeriods: List<Int> = listOf(5, 10, 20, 30, 50, 100, 200)
    // Order must match maTimeframeIndex mapping: 0=Daily, 1=5m, 2=15m, 3=30m, 4=1H, 5=1W
    val maTimeframeSuffixes: List<String> = listOf("", "|5", "|15", "|30", "|60", "|1W")
    const val MA_BLOCK_SIZE = 14 // 7 EMA + 7 SMA per timeframe

    val maColumns: List<String> = maTimeframeSuffixes.flatMap { suffix ->
        maPeriods.map { p -> "EMA$p$suffix" } + maPeriods.map { p -> "SMA$p$suffix" }
    }

    val coreAll: List<String> = baseColumns + maColumns

    val extendedBaseFundamentalColumns: List<String> = listOf(
        "total_revenue_qoq_growth_fq",
        "total_revenue_yoy_growth_fq",
        "total_revenue_yoy_growth_fy",
        "net_income_qoq_growth_fq",
        "net_income_yoy_growth_fq",
        "net_income_yoy_growth_ttm",
        "net_income_yoy_growth_fy",
        "earnings_per_share_diluted_yoy_growth_fy",
        "ebitda_qoq_growth_fq",
        "ebitda_yoy_growth_fq",
        "ebitda_yoy_growth_ttm",
        "ebitda_yoy_growth_fy",
        "return_on_invested_capital",
        "debt_to_equity",
        "operating_margin_ttm",
        "net_margin_ttm",
        "Perf.W",
        "Perf.1M",
        "Perf.3M",
        "Perf.6M",
        "Perf.Y",
        "Perf.3Y",
        "Perf.5Y",
        "ebitda"
    )

    val extendedFundamentalColumns: List<String> = extendedBaseFundamentalColumns + listOf(
        "total_revenue",
        "beta_1_year",
        "price_earnings_growth_ttm"
    )

    val extendedOpIncomeAndTtmColumns: List<String> = listOf(
        "net_income_ttm_growth",
        "operating_income_qoq_growth_fq",
        "operating_income_yoy_growth_fq",
        "operating_income_yoy_growth_ttm",
        "operating_income_yoy_growth_fy"
    )

    val analystConsensusColumns: List<String> = listOf(
        "recommendation_mark",
        "recommendation_buy",
        "recommendation_over",
        "recommendation_hold",
        "recommendation_under",
        "recommendation_sell",
        "recommendation_total"
    )

    val coreWithBaseExtended: List<String> = coreAll + extendedBaseFundamentalColumns
    val coreWithExtendedNoOpIncome: List<String> = coreAll + extendedFundamentalColumns
    val all: List<String> = coreWithExtendedNoOpIncome + extendedOpIncomeAndTtmColumns + analystConsensusColumns

    private val extBase = coreAll.size
    val SALES_QOQ_FQ = extBase + 0
    val SALES_YOY_FQ = extBase + 1
    val SALES_YOY_FY = extBase + 2
    val PROFIT_QOQ_FQ = extBase + 3
    val PROFIT_YOY_FQ = extBase + 4
    val PROFIT_YOY_TTM = extBase + 5
    val PROFIT_YOY_FY = extBase + 6
    val EPS_YOY_FY = extBase + 7
    val EBITDA_QOQ_FQ = extBase + 8
    val EBITDA_YOY_FQ = extBase + 9
    val EBITDA_YOY_TTM = extBase + 10
    val EBITDA_YOY_FY = extBase + 11
    val ROIC = extBase + 12
    val DEBT_TO_EQUITY = extBase + 13
    val OPERATING_MARGIN_TTM = extBase + 14
    val NET_MARGIN_TTM = extBase + 15
    val PERF_1W = extBase + 16
    val PERF_1M = extBase + 17
    val PERF_3M = extBase + 18
    val PERF_6M = extBase + 19
    val PERF_1Y = extBase + 20
    val PERF_3Y = extBase + 21
    val PERF_5Y = extBase + 22
    val EBITDA = extBase + 23
    val TOTAL_REVENUE = extBase + 24
    val BETA_1Y = extBase + 25
    val PEG_TTM = extBase + 26
    val NET_INCOME_TTM_FALLBACK = extBase + 27
    val OP_INCOME_QOQ_FQ = extBase + 28
    val OP_INCOME_YOY_FQ = extBase + 29
    val OP_INCOME_YOY_TTM = extBase + 30
    val OP_INCOME_YOY_FY = extBase + 31

    fun maBlockStart(tfOrderIndex: Int): Int = baseColumns.size + tfOrderIndex * MA_BLOCK_SIZE

    object LiveFast {
        const val NAME = 0
        const val DESCRIPTION = 1
        const val EXCHANGE = 2
        const val CLOSE = 3
        const val OPEN = 4
        const val HIGH = 5
        const val LOW = 6
        const val CHANGE_PCT = 7
        const val VOLUME = 8
        const val REL_VOL_10D = 9
        const val REC_ALL_DAILY = 10
        const val REC_ALL_1M = 11
        const val REC_ALL_5M = 12
        const val REC_ALL_15M = 13
        const val REC_ALL_30M = 14
        const val REC_ALL_1H = 15
        const val REC_ALL_1W = 16
        const val RSI = 17
        const val MACD_LINE = 18
        const val MACD_SIGNAL = 19
        const val VWAP = 20
        const val EMA20 = 21
        const val EMA50 = 22
        const val PERF_1W = 23
        const val PERF_1M = 24
        const val PERF_3M = 25
        const val PERF_6M = 26
        const val PERF_1Y = 27
        const val PERF_5Y = 28
        const val PERF_3Y = 29

        val minimalColumns: List<String> = listOf(
            "name",
            "description",
            "exchange",
            "close",
            "open",
            "high",
            "low",
            "change",
            "volume",
            "relative_volume_10d_calc"
        )

        val columns: List<String> = listOf(
            "name",
            "description",
            "exchange",
            "close",
            "open",
            "high",
            "low",
            "change",
            "volume",
            "relative_volume_10d_calc",
            "Recommend.All",
            "Recommend.All|1",
            "Recommend.All|5",
            "Recommend.All|15",
            "Recommend.All|30",
            "Recommend.All|60",
            "Recommend.All|1W",
            "RSI",
            "MACD.macd",
            "MACD.signal",
            "VWAP",
            "EMA20",
            "EMA50",
            "Perf.W",
            "Perf.1M",
            "Perf.3M",
            "Perf.6M",
            "Perf.Y",
            "Perf.5Y",
            "Perf.3Y"
        )

        fun resolveIndex(activeColumns: List<String>, columnName: String, fallbackIndex: Int): Int {
            val found = activeColumns.indexOf(columnName)
            return if (found >= 0) found else fallbackIndex
        }
    }

    object DetailMetrics {
        const val NAME = 0
        const val MARKET_CAP_BASIC = 1
        const val PE_TTM = 2
        const val PB_FQ = 3
        const val ROE = 4
        const val ROIC = 5
        const val DEBT_TO_EQUITY = 6
        const val OPM_TTM = 7
        const val NPM_TTM = 8
        const val EBITDA = 9
        const val EV_TO_EBITDA = 10
        const val EPS_DILUTED_TTM = 11
        const val CURRENT_RATIO = 12
        const val DIV_YIELD = 13
        const val REV_QOQ_FQ = 14
        const val REV_YOY_FQ = 15
        const val REV_YOY_TTM = 16
        const val PAT_QOQ_FQ = 17
        const val PAT_YOY_FQ = 18
        const val PAT_YOY_TTM = 19
        const val EPS_QOQ_FQ = 20
        const val EPS_YOY_FQ = 21
        const val EPS_YOY_TTM = 22
        const val EBITDA_QOQ_FQ = 23
        const val EBITDA_YOY_FQ = 24
        const val EBITDA_YOY_TTM = 25
        const val TOTAL_REVENUE = 26
        const val OPM_FY = 27
        const val NPM_FY = 28
        const val EBITDA_MARGIN_TTM = 29
        const val BETA_1Y = 30
        const val REV_YOY_FY = 31
        const val EBITDA_YOY_FY = 32
        const val PAT_YOY_FY = 33
        const val EPS_YOY_FY = 34

        val coreColumns: List<String> = listOf(
            "name",
            "market_cap_basic",
            "price_earnings_ttm",
            "price_book_fq",
            "return_on_equity",
            "return_on_invested_capital",
            "debt_to_equity",
            "operating_margin_ttm",
            "net_margin_ttm",
            "ebitda",
            "enterprise_value_ebitda_ttm",
            "earnings_per_share_diluted_ttm",
            "current_ratio",
            "dividend_yield_recent",
            "total_revenue_qoq_growth_fq",
            "total_revenue_yoy_growth_fq",
            "total_revenue_yoy_growth_ttm",
            "net_income_qoq_growth_fq",
            "net_income_yoy_growth_fq",
            "net_income_yoy_growth_ttm",
            "earnings_per_share_diluted_qoq_growth_fq",
            "earnings_per_share_diluted_yoy_growth_fq",
            "earnings_per_share_diluted_yoy_growth_ttm",
            "ebitda_qoq_growth_fq",
            "ebitda_yoy_growth_fq",
            "ebitda_yoy_growth_ttm"
        )

        val baseExtendedColumns: List<String> = coreColumns + listOf(
            "total_revenue",
            "operating_margin",
            "net_margin",
            "ebitda_margin_ttm",
            "beta_1_year",
            "total_revenue_yoy_growth_fy",
            "ebitda_yoy_growth_fy",
            "net_income_yoy_growth_fy",
            "earnings_per_share_diluted_yoy_growth_fy",
            "price_earnings_growth_ttm"
        )

        val extendedOpIncomeColumns: List<String> = listOf(
            "net_income_ttm_growth",
            "operating_income_qoq_growth_fq",
            "operating_income_yoy_growth_fq",
            "operating_income_yoy_growth_ttm",
            "operating_income_yoy_growth_fy"
        )

        val columns: List<String> = baseExtendedColumns + extendedOpIncomeColumns
    }
}
