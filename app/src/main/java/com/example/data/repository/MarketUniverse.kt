package com.example.data.repository

import com.example.domain.model.FundamentalMetrics
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.StockMetadata

object MarketUniverse {

    data class IndexSpec(val symbol: String, val displayName: String)

    val indices: List<IndexSpec> = listOf(
        IndexSpec("^NSEI", "NIFTY 50"),
        IndexSpec("^BSESN", "SENSEX"),
        IndexSpec("^NSEBANK", "BANK NIFTY"),
        IndexSpec("^INDIAVIX", "INDIA VIX")
    )

    val stocks: List<StockMetadata> = listOf(
        StockMetadata(
            "RELIANCE.NS", "RELIANCE", "Reliance Industries", "Energy", MarketCapCategory.LARGE, 1785000,
            FundamentalMetrics(qoqGrowthPct = 4.2, qoqYoyGrowthPct = 11.8, ttmGrowthPct = 10.4, yoyGrowthPct = 9.6, peRatio = 25.4, roePct = 10.2),
            isGrowwMostBought = true, mostBoughtRank = 5, mtfLeverage = 5
        ),
        StockMetadata(
            "TCS.NS", "TCS", "Tata Consultancy Services", "IT", MarketCapCategory.LARGE, 1490000,
            FundamentalMetrics(qoqGrowthPct = 2.4, qoqYoyGrowthPct = 8.9, ttmGrowthPct = 8.2, yoyGrowthPct = 7.8, peRatio = 29.8, roePct = 51.4),
            isGrowwMostBought = true, mostBoughtRank = 18, mtfLeverage = 5
        ),
        StockMetadata(
            "HDFCBANK.NS", "HDFCBANK", "HDFC Bank", "Banking", MarketCapCategory.LARGE, 1340000,
            FundamentalMetrics(qoqGrowthPct = 5.1, qoqYoyGrowthPct = 15.2, ttmGrowthPct = 18.6, yoyGrowthPct = 19.4, peRatio = 19.2, roePct = 16.8),
            isGrowwMostBought = true, mostBoughtRank = 6, mtfLeverage = 5
        ),
        StockMetadata(
            "ICICIBANK.NS", "ICICIBANK", "ICICI Bank", "Banking", MarketCapCategory.LARGE, 915000,
            FundamentalMetrics(qoqGrowthPct = 6.8, qoqYoyGrowthPct = 18.4, ttmGrowthPct = 19.2, yoyGrowthPct = 21.5, peRatio = 18.6, roePct = 18.9),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "INFY.NS", "INFY", "Infosys", "IT", MarketCapCategory.LARGE, 780000,
            FundamentalMetrics(qoqGrowthPct = 3.1, qoqYoyGrowthPct = 7.4, ttmGrowthPct = 6.5, yoyGrowthPct = 6.1, peRatio = 27.5, roePct = 31.8),
            isGrowwMostBought = true, mostBoughtRank = 11, mtfLeverage = 5
        ),
        StockMetadata(
            "BHARTIARTL.NS", "BHARTIARTL", "Bharti Airtel", "Telecom", MarketCapCategory.LARGE, 945000,
            FundamentalMetrics(qoqGrowthPct = 9.4, qoqYoyGrowthPct = 24.6, ttmGrowthPct = 22.1, yoyGrowthPct = 20.8, peRatio = 54.0, roePct = 15.6),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "SBIN.NS", "SBIN", "State Bank of India", "Banking", MarketCapCategory.LARGE, 735000,
            FundamentalMetrics(qoqGrowthPct = 5.8, qoqYoyGrowthPct = 16.3, ttmGrowthPct = 17.5, yoyGrowthPct = 18.1, peRatio = 10.8, roePct = 19.4),
            isGrowwMostBought = true, mostBoughtRank = 7, mtfLeverage = 5
        ),
        StockMetadata(
            "LT.NS", "LT", "Larsen & Toubro", "Infra", MarketCapCategory.LARGE, 498000,
            FundamentalMetrics(qoqGrowthPct = 7.2, qoqYoyGrowthPct = 15.9, ttmGrowthPct = 16.4, yoyGrowthPct = 17.2, peRatio = 35.2, roePct = 15.1),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "ITC.NS", "ITC", "ITC Limited", "Consumer", MarketCapCategory.LARGE, 592000,
            FundamentalMetrics(qoqGrowthPct = 3.6, qoqYoyGrowthPct = 7.9, ttmGrowthPct = 8.5, yoyGrowthPct = 9.1, peRatio = 28.4, roePct = 28.6),
            isGrowwMostBought = true, mostBoughtRank = 10, mtfLeverage = 5
        ),
        StockMetadata(
            "AXISBANK.NS", "AXISBANK", "Axis Bank", "Banking", MarketCapCategory.LARGE, 368000,
            FundamentalMetrics(qoqGrowthPct = 4.9, qoqYoyGrowthPct = 14.1, ttmGrowthPct = 15.8, yoyGrowthPct = 16.2, peRatio = 13.7, roePct = 17.8),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "KOTAKBANK.NS", "KOTAKBANK", "Kotak Mahindra Bank", "Banking", MarketCapCategory.LARGE, 355000,
            FundamentalMetrics(qoqGrowthPct = 3.8, qoqYoyGrowthPct = 11.4, ttmGrowthPct = 13.5, yoyGrowthPct = 14.1, peRatio = 19.8, roePct = 14.9),
            isGrowwMostBought = true, mostBoughtRank = 20, mtfLeverage = 5
        ),
        StockMetadata(
            "HINDUNILVR.NS", "HINDUNILVR", "Hindustan Unilever", "Consumer", MarketCapCategory.LARGE, 558000,
            FundamentalMetrics(qoqGrowthPct = 1.9, qoqYoyGrowthPct = 4.2, ttmGrowthPct = 5.1, yoyGrowthPct = 5.8, peRatio = 53.2, roePct = 20.3),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "BAJFINANCE.NS", "BAJFINANCE", "Bajaj Finance", "Finance", MarketCapCategory.LARGE, 442000,
            FundamentalMetrics(qoqGrowthPct = 6.3, qoqYoyGrowthPct = 17.8, ttmGrowthPct = 20.4, yoyGrowthPct = 22.1, peRatio = 29.1, roePct = 21.5),
            isGrowwMostBought = true, mostBoughtRank = 19, mtfLeverage = 5
        ),
        StockMetadata(
            "TATAMOTORS.NS", "TATAMOTORS", "Tata Motors", "Auto", MarketCapCategory.LARGE, 315000,
            FundamentalMetrics(qoqGrowthPct = -2.8, qoqYoyGrowthPct = 6.2, ttmGrowthPct = 14.5, yoyGrowthPct = 18.9, peRatio = 11.4, roePct = 24.2),
            isGrowwMostBought = true, mostBoughtRank = 1, mtfLeverage = 5
        ),
        StockMetadata(
            "M&M.NS", "M&M", "Mahindra & Mahindra", "Auto", MarketCapCategory.LARGE, 362000,
            FundamentalMetrics(qoqGrowthPct = 8.7, qoqYoyGrowthPct = 22.4, ttmGrowthPct = 21.0, yoyGrowthPct = 20.2, peRatio = 29.4, roePct = 18.6),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "MARUTI.NS", "MARUTI", "Maruti Suzuki India", "Auto", MarketCapCategory.LARGE, 378000,
            FundamentalMetrics(qoqGrowthPct = 3.4, qoqYoyGrowthPct = 10.6, ttmGrowthPct = 13.2, yoyGrowthPct = 14.8, peRatio = 26.2, roePct = 16.3),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "BAJAJ-AUTO.NS", "BAJAJ-AUTO", "Bajaj Auto", "Auto", MarketCapCategory.LARGE, 256000,
            FundamentalMetrics(qoqGrowthPct = 5.4, qoqYoyGrowthPct = 16.8, ttmGrowthPct = 18.3, yoyGrowthPct = 19.7, peRatio = 31.8, roePct = 27.4),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "SUNPHARMA.NS", "SUNPHARMA", "Sun Pharmaceutical", "Pharma", MarketCapCategory.LARGE, 430000,
            FundamentalMetrics(qoqGrowthPct = 6.5, qoqYoyGrowthPct = 19.3, ttmGrowthPct = 16.8, yoyGrowthPct = 15.4, peRatio = 38.6, roePct = 17.4),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "DRREDDY.NS", "DRREDDY", "Dr. Reddy's Labs", "Pharma", MarketCapCategory.LARGE, 108000,
            FundamentalMetrics(qoqGrowthPct = 4.1, qoqYoyGrowthPct = 12.6, ttmGrowthPct = 14.1, yoyGrowthPct = 15.0, peRatio = 19.4, roePct = 19.2),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "CIPLA.NS", "CIPLA", "Cipla Limited", "Pharma", MarketCapCategory.LARGE, 122000,
            FundamentalMetrics(qoqGrowthPct = 5.6, qoqYoyGrowthPct = 14.9, ttmGrowthPct = 15.4, yoyGrowthPct = 16.2, peRatio = 26.8, roePct = 16.7),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "TITAN.NS", "TITAN", "Titan Company", "Retail", MarketCapCategory.LARGE, 304000,
            FundamentalMetrics(qoqGrowthPct = 4.4, qoqYoyGrowthPct = 13.8, ttmGrowthPct = 12.1, yoyGrowthPct = 11.4, peRatio = 82.0, roePct = 31.5),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "ASIANPAINT.NS", "ASIANPAINT", "Asian Paints", "Consumer", MarketCapCategory.LARGE, 242000,
            FundamentalMetrics(qoqGrowthPct = -4.5, qoqYoyGrowthPct = -7.2, ttmGrowthPct = -3.8, yoyGrowthPct = 1.4, peRatio = 48.2, roePct = 24.8),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "WIPRO.NS", "WIPRO", "Wipro Limited", "IT", MarketCapCategory.LARGE, 285000,
            FundamentalMetrics(qoqGrowthPct = 2.1, qoqYoyGrowthPct = 6.4, ttmGrowthPct = 5.2, yoyGrowthPct = 4.8, peRatio = 23.6, roePct = 15.4),
            isGrowwMostBought = true, mostBoughtRank = 21, mtfLeverage = 5
        ),
        StockMetadata(
            "HCLTECH.NS", "HCLTECH", "HCL Technologies", "IT", MarketCapCategory.LARGE, 465000,
            FundamentalMetrics(qoqGrowthPct = 4.8, qoqYoyGrowthPct = 11.2, ttmGrowthPct = 10.6, yoyGrowthPct = 9.9, peRatio = 27.4, roePct = 24.3),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "TECHM.NS", "TECHM", "Tech Mahindra", "IT", MarketCapCategory.LARGE, 158000,
            FundamentalMetrics(qoqGrowthPct = 6.2, qoqYoyGrowthPct = 18.4, ttmGrowthPct = 12.2, yoyGrowthPct = 8.4, peRatio = 41.5, roePct = 12.6),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "NTPC.NS", "NTPC", "NTPC Limited", "Energy", MarketCapCategory.LARGE, 365000,
            FundamentalMetrics(qoqGrowthPct = 5.3, qoqYoyGrowthPct = 14.5, ttmGrowthPct = 13.8, yoyGrowthPct = 12.9, peRatio = 17.6, roePct = 13.2),
            isGrowwMostBought = true, mostBoughtRank = 16, mtfLeverage = 5
        ),
        StockMetadata(
            "POWERGRID.NS", "POWERGRID", "Power Grid Corp", "Energy", MarketCapCategory.LARGE, 286000,
            FundamentalMetrics(qoqGrowthPct = 3.2, qoqYoyGrowthPct = 8.6, ttmGrowthPct = 7.9, yoyGrowthPct = 7.4, peRatio = 18.2, roePct = 18.4),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "ONGC.NS", "ONGC", "Oil & Natural Gas Corp", "Energy", MarketCapCategory.LARGE, 322000,
            FundamentalMetrics(qoqGrowthPct = -1.8, qoqYoyGrowthPct = 4.6, ttmGrowthPct = 7.2, yoyGrowthPct = 8.5, peRatio = 7.8, roePct = 14.3),
            isGrowwMostBought = true, mostBoughtRank = 22, mtfLeverage = 5
        ),
        StockMetadata(
            "COALINDIA.NS", "COALINDIA", "Coal India", "Metals", MarketCapCategory.LARGE, 268000,
            FundamentalMetrics(qoqGrowthPct = 2.9, qoqYoyGrowthPct = 11.4, ttmGrowthPct = 13.6, yoyGrowthPct = 15.2, peRatio = 7.6, roePct = 42.5),
            isGrowwMostBought = true, mostBoughtRank = 17, mtfLeverage = 5
        ),
        StockMetadata(
            "TATASTEEL.NS", "TATASTEEL", "Tata Steel", "Metals", MarketCapCategory.LARGE, 192000,
            FundamentalMetrics(qoqGrowthPct = -4.1, qoqYoyGrowthPct = -3.2, ttmGrowthPct = -1.8, yoyGrowthPct = 2.4, peRatio = 36.5, roePct = 5.4),
            isGrowwMostBought = true, mostBoughtRank = 8, mtfLeverage = 5
        ),
        StockMetadata(
            "JSWSTEEL.NS", "JSWSTEEL", "JSW Steel", "Metals", MarketCapCategory.LARGE, 238000,
            FundamentalMetrics(qoqGrowthPct = 1.6, qoqYoyGrowthPct = 6.5, ttmGrowthPct = 8.2, yoyGrowthPct = 9.4, peRatio = 31.2, roePct = 11.8),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "HINDALCO.NS", "HINDALCO", "Hindalco Industries", "Metals", MarketCapCategory.LARGE, 148000,
            FundamentalMetrics(qoqGrowthPct = 7.4, qoqYoyGrowthPct = 21.8, ttmGrowthPct = 18.5, yoyGrowthPct = 16.9, peRatio = 12.8, roePct = 11.4),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "ADANIENT.NS", "ADANIENT", "Adani Enterprises", "Conglomerate", MarketCapCategory.LARGE, 326000,
            FundamentalMetrics(qoqGrowthPct = 8.4, qoqYoyGrowthPct = 21.5, ttmGrowthPct = 18.2, yoyGrowthPct = 16.7, peRatio = 68.4, roePct = 11.8),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "ADANIPORTS.NS", "ADANIPORTS", "Adani Ports & SEZ", "Infra", MarketCapCategory.LARGE, 282000,
            FundamentalMetrics(qoqGrowthPct = 9.1, qoqYoyGrowthPct = 24.2, ttmGrowthPct = 22.8, yoyGrowthPct = 21.4, peRatio = 27.6, roePct = 18.2),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "ULTRACEMCO.NS", "ULTRACEMCO", "UltraTech Cement", "Infra", MarketCapCategory.LARGE, 328000,
            FundamentalMetrics(qoqGrowthPct = 2.8, qoqYoyGrowthPct = 9.4, ttmGrowthPct = 11.2, yoyGrowthPct = 12.6, peRatio = 44.1, roePct = 12.1),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "HAL.NS", "HAL", "Hindustan Aeronautics", "Defence", MarketCapCategory.LARGE, 294000,
            FundamentalMetrics(qoqGrowthPct = 11.2, qoqYoyGrowthPct = 22.8, ttmGrowthPct = 21.4, yoyGrowthPct = 19.6, peRatio = 34.8, roePct = 27.9),
            isGrowwMostBought = true, mostBoughtRank = 4, mtfLeverage = 4
        ),
        StockMetadata(
            "BEL.NS", "BEL", "Bharat Electronics", "Defence", MarketCapCategory.MID, 218000,
            FundamentalMetrics(qoqGrowthPct = 10.4, qoqYoyGrowthPct = 25.1, ttmGrowthPct = 23.8, yoyGrowthPct = 21.9, peRatio = 45.2, roePct = 25.6),
            isGrowwMostBought = true, mostBoughtRank = 3, mtfLeverage = 5
        ),
        StockMetadata(
            "MAZDOCK.NS", "MAZDOCK", "Mazagon Dock Shipbuilders", "Defence", MarketCapCategory.MID, 96000,
            FundamentalMetrics(qoqGrowthPct = 13.8, qoqYoyGrowthPct = 34.5, ttmGrowthPct = 32.1, yoyGrowthPct = 29.8, peRatio = 38.4, roePct = 31.2),
            isGrowwMostBought = true, mostBoughtRank = 14, mtfLeverage = 4
        ),
        StockMetadata(
            "TRENT.NS", "TRENT", "Trent Limited", "Retail", MarketCapCategory.MID, 232000,
            FundamentalMetrics(qoqGrowthPct = 12.6, qoqYoyGrowthPct = 36.4, ttmGrowthPct = 38.9, yoyGrowthPct = 42.1, peRatio = 112.0, roePct = 29.4),
            isGrowwMostBought = true, mostBoughtRank = 12, mtfLeverage = 4
        ),
        StockMetadata(
            "PERSISTENT.NS", "PERSISTENT", "Persistent Systems", "IT", MarketCapCategory.MID, 89000,
            FundamentalMetrics(qoqGrowthPct = 7.9, qoqYoyGrowthPct = 23.4, ttmGrowthPct = 21.6, yoyGrowthPct = 19.8, peRatio = 58.2, roePct = 26.7),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "COFORGE.NS", "COFORGE", "Coforge Limited", "IT", MarketCapCategory.MID, 58000,
            FundamentalMetrics(qoqGrowthPct = 8.2, qoqYoyGrowthPct = 20.6, ttmGrowthPct = 18.9, yoyGrowthPct = 17.5, peRatio = 54.0, roePct = 22.8),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "DIXON.NS", "DIXON", "Dixon Technologies", "Electronics", MarketCapCategory.MID, 95000,
            FundamentalMetrics(qoqGrowthPct = 14.5, qoqYoyGrowthPct = 44.2, ttmGrowthPct = 41.0, yoyGrowthPct = 39.5, peRatio = 94.5, roePct = 28.8),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "POLYCAB.NS", "POLYCAB", "Polycab India", "Electronics", MarketCapCategory.MID, 98000,
            FundamentalMetrics(qoqGrowthPct = 7.1, qoqYoyGrowthPct = 19.2, ttmGrowthPct = 21.4, yoyGrowthPct = 22.8, peRatio = 51.6, roePct = 22.4),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "IRCTC.NS", "IRCTC", "IRCTC Limited", "Railways", MarketCapCategory.MID, 66000,
            FundamentalMetrics(qoqGrowthPct = 2.9, qoqYoyGrowthPct = 9.4, ttmGrowthPct = 10.8, yoyGrowthPct = 11.5, peRatio = 51.4, roePct = 36.2),
            isGrowwMostBought = true, mostBoughtRank = 9, mtfLeverage = 4
        ),
        StockMetadata(
            "IRFC.NS", "IRFC", "Indian Railway Finance", "Railways", MarketCapCategory.MID, 186000,
            FundamentalMetrics(qoqGrowthPct = 3.5, qoqYoyGrowthPct = 10.2, ttmGrowthPct = 9.4, yoyGrowthPct = 8.9, peRatio = 29.2, roePct = 13.4),
            isGrowwMostBought = true, mostBoughtRank = 13, mtfLeverage = 4
        ),
        StockMetadata(
            "RVNL.NS", "RVNL", "Rail Vikas Nigam", "Railways", MarketCapCategory.MID, 92000,
            FundamentalMetrics(qoqGrowthPct = 4.6, qoqYoyGrowthPct = 12.1, ttmGrowthPct = 11.8, yoyGrowthPct = 10.9, peRatio = 62.4, roePct = 17.5),
            isGrowwMostBought = true, mostBoughtRank = 15, mtfLeverage = 4
        ),
        StockMetadata(
            "BHEL.NS", "BHEL", "Bharat Heavy Electricals", "Infra", MarketCapCategory.MID, 84000,
            FundamentalMetrics(qoqGrowthPct = 9.8, qoqYoyGrowthPct = 28.4, ttmGrowthPct = 24.5, yoyGrowthPct = 21.0, peRatio = 98.0, roePct = 4.2),
            isGrowwMostBought = true, mostBoughtRank = 23, mtfLeverage = 4
        ),
        StockMetadata(
            "PFC.NS", "PFC", "Power Finance Corp", "Finance", MarketCapCategory.MID, 148000,
            FundamentalMetrics(qoqGrowthPct = 6.7, qoqYoyGrowthPct = 18.9, ttmGrowthPct = 20.1, yoyGrowthPct = 21.4, peRatio = 6.9, roePct = 20.8),
            isGrowwMostBought = true, mostBoughtRank = 24, mtfLeverage = 5
        ),
        StockMetadata(
            "RECLTD.NS", "RECLTD", "REC Limited", "Finance", MarketCapCategory.MID, 134000,
            FundamentalMetrics(qoqGrowthPct = 6.9, qoqYoyGrowthPct = 19.4, ttmGrowthPct = 21.2, yoyGrowthPct = 22.0, peRatio = 8.4, roePct = 21.6),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "TATAPOWER.NS", "TATAPOWER", "Tata Power", "Energy", MarketCapCategory.MID, 132000,
            FundamentalMetrics(qoqGrowthPct = 5.2, qoqYoyGrowthPct = 14.8, ttmGrowthPct = 15.6, yoyGrowthPct = 16.4, peRatio = 33.8, roePct = 11.9),
            isGrowwMostBought = true, mostBoughtRank = 25, mtfLeverage = 5
        ),
        StockMetadata(
            "NHPC.NS", "NHPC", "NHPC Limited", "Energy", MarketCapCategory.MID, 88000,
            FundamentalMetrics(qoqGrowthPct = 1.8, qoqYoyGrowthPct = 6.2, ttmGrowthPct = 5.4, yoyGrowthPct = 4.9, peRatio = 23.4, roePct = 10.2),
            isGrowwMostBought = true, mostBoughtRank = 26, mtfLeverage = 4
        ),
        StockMetadata(
            "GAIL.NS", "GAIL", "GAIL India", "Energy", MarketCapCategory.MID, 128000,
            FundamentalMetrics(qoqGrowthPct = 4.3, qoqYoyGrowthPct = 15.6, ttmGrowthPct = 17.8, yoyGrowthPct = 19.2, peRatio = 12.9, roePct = 15.4),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "BANKBARODA.NS", "BANKBARODA", "Bank of Baroda", "Banking", MarketCapCategory.MID, 126000,
            FundamentalMetrics(qoqGrowthPct = 4.5, qoqYoyGrowthPct = 13.4, ttmGrowthPct = 15.1, yoyGrowthPct = 16.8, peRatio = 6.8, roePct = 16.9),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "PNB.NS", "PNB", "Punjab National Bank", "Banking", MarketCapCategory.MID, 118000,
            FundamentalMetrics(qoqGrowthPct = 7.8, qoqYoyGrowthPct = 26.2, ttmGrowthPct = 29.4, yoyGrowthPct = 31.8, peRatio = 7.9, roePct = 13.5),
            isGrowwMostBought = true, mostBoughtRank = 27, mtfLeverage = 5
        ),
        StockMetadata(
            "INDUSINDBK.NS", "INDUSINDBK", "IndusInd Bank", "Banking", MarketCapCategory.MID, 76000,
            FundamentalMetrics(qoqGrowthPct = -6.4, qoqYoyGrowthPct = -9.2, ttmGrowthPct = -5.4, yoyGrowthPct = -3.1, peRatio = 11.8, roePct = 11.2),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "CHOLAFIN.NS", "CHOLAFIN", "Cholamandalam Inv", "Finance", MarketCapCategory.MID, 114000,
            FundamentalMetrics(qoqGrowthPct = 7.6, qoqYoyGrowthPct = 21.8, ttmGrowthPct = 23.4, yoyGrowthPct = 24.9, peRatio = 29.6, roePct = 20.2),
            isGrowwMostBought = false, mtfLeverage = 4
        ),
        StockMetadata(
            "DLF.NS", "DLF", "DLF Limited", "Infra", MarketCapCategory.MID, 198000,
            FundamentalMetrics(qoqGrowthPct = 8.1, qoqYoyGrowthPct = 22.4, ttmGrowthPct = 20.8, yoyGrowthPct = 19.5, peRatio = 58.6, roePct = 8.4),
            isGrowwMostBought = false, mtfLeverage = 5
        ),
        StockMetadata(
            "VEDL.NS", "VEDL", "Vedanta Limited", "Metals", MarketCapCategory.MID, 176000,
            FundamentalMetrics(qoqGrowthPct = 6.2, qoqYoyGrowthPct = 18.4, ttmGrowthPct = 15.2, yoyGrowthPct = 14.0, peRatio = 14.6, roePct = 24.5),
            isGrowwMostBought = true, mostBoughtRank = 28, mtfLeverage = 4
        ),
        StockMetadata(
            "JIOFIN.NS", "JIOFIN", "Jio Financial Services", "Finance", MarketCapCategory.LARGE, 196000,
            FundamentalMetrics(qoqGrowthPct = 5.8, qoqYoyGrowthPct = 16.4, ttmGrowthPct = 14.2, yoyGrowthPct = 13.8, peRatio = 98.0, roePct = 2.4),
            isGrowwMostBought = true, mostBoughtRank = 29, mtfLeverage = 4
        ),
        StockMetadata(
            "SUZLON.NS", "SUZLON", "Suzlon Energy", "Energy", MarketCapCategory.SMALL, 79000,
            FundamentalMetrics(qoqGrowthPct = 15.2, qoqYoyGrowthPct = 48.5, ttmGrowthPct = 44.2, yoyGrowthPct = 38.0, peRatio = 69.0, roePct = 22.1),
            isGrowwMostBought = true, mostBoughtRank = 2, mtfLeverage = null
        ),
        StockMetadata(
            "ANGELONE.NS", "ANGELONE", "Angel One", "Finance", MarketCapCategory.SMALL, 26500,
            FundamentalMetrics(qoqGrowthPct = 5.4, qoqYoyGrowthPct = 19.6, ttmGrowthPct = 24.3, yoyGrowthPct = 27.1, peRatio = 19.8, roePct = 33.4),
            isGrowwMostBought = true, mostBoughtRank = 30, mtfLeverage = 4
        ),
        StockMetadata(
            "CDSL.NS", "CDSL", "CDSL India", "Finance", MarketCapCategory.SMALL, 32000,
            FundamentalMetrics(qoqGrowthPct = 9.4, qoqYoyGrowthPct = 31.2, ttmGrowthPct = 29.8, yoyGrowthPct = 28.4, peRatio = 61.5, roePct = 32.1),
            isGrowwMostBought = true, mostBoughtRank = 31, mtfLeverage = 4
        ),
        StockMetadata(
            "BSE.NS", "BSE", "BSE Limited", "Finance", MarketCapCategory.SMALL, 68000,
            FundamentalMetrics(qoqGrowthPct = 16.4, qoqYoyGrowthPct = 52.0, ttmGrowthPct = 48.6, yoyGrowthPct = 44.2, peRatio = 64.0, roePct = 27.8),
            isGrowwMostBought = true, mostBoughtRank = 32, mtfLeverage = null
        ),
        StockMetadata(
            "YESBANK.NS", "YESBANK", "Yes Bank", "Banking", MarketCapCategory.SMALL, 64000,
            FundamentalMetrics(qoqGrowthPct = 3.2, qoqYoyGrowthPct = 14.5, ttmGrowthPct = 16.0, yoyGrowthPct = 17.8, peRatio = 34.2, roePct = 4.6),
            isGrowwMostBought = true, mostBoughtRank = 33, mtfLeverage = null
        )
    )

    private val bySymbol = stocks.associateBy { it.symbol.uppercase() }
    private val byTicker = stocks.associateBy { it.ticker.uppercase() }

    fun findMetadata(symbol: String, ticker: String = ""): StockMetadata? {
        val cleanSymbol = symbol.trim().uppercase()
        bySymbol[cleanSymbol]?.let { return it }
        val cleanTicker = ticker.trim().uppercase().ifEmpty { cleanSymbol.substringBefore('.') }
        if (cleanTicker.isEmpty()) return null
        return bySymbol["$cleanTicker.NS"] ?: byTicker[cleanTicker]
    }

    val sectors: List<String> = listOf("All") + stocks.map { it.sector }.distinct().sorted()
}
