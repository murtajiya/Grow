package com.example.domain.indicator

import com.example.domain.model.ChartTimeframe
import com.example.domain.model.IntradayStock
import com.example.domain.model.PortfolioHolding
import com.example.ui.viewmodel.PortfolioHoldingUi
import java.util.Locale

data class PortfolioImportResult(
    val importedHoldings: List<PortfolioHolding>,
    val unmatchedEntries: List<String>
)

object PortfolioCsvCodec {

    private val headerLineKeywords = setOf(
        "symbol", "ticker", "nse code", "bse code", "name", "company", "company name",
        "stock", "stock name", "quantity", "qty", "shares", "current price", "cmp", "ltp"
    )

    fun exportPortfolioCsv(items: List<PortfolioHoldingUi>): String {
        val sb = StringBuilder()
        sb.appendLine(
            listOf(
                "Symbol",
                "Ticker",
                "Company Name",
                "Exchange",
                "Sector",
                "Market Cap (Cr)",
                "Quantity",
                "Avg Buy Price",
                "Current Price",
                "Change %",
                "Invested Value",
                "Current Value",
                "P&L",
                "P&L %",
                "Technical Score",
                "TS Rating",
                "TS 1m",
                "TS 5m",
                "TS 15m",
                "TS 30m",
                "TS 1H",
                "TS Daily",
                "TS Weekly",
                "Fundamental Score",
                "FS Rating",
                "P/E",
                "ROE %",
                "Sales TTM %",
                "Profit TTM %",
                "EPS TTM %",
                "EBITDA TTM %"
            ).joinToString(",") { escapeCsv(it) }
        )

        items.forEach { item ->
            val h = item.holding
            val s = item.stock
            val ticker = s?.metadata?.ticker ?: h.symbol.substringBefore('.')
            val exchange = s?.metadata?.exchange ?: if (h.symbol.endsWith(".BO", ignoreCase = true)) "BSE" else "NSE"
            val tsTf = { tf: ChartTimeframe ->
                s?.let { (it.technicalsByTimeframe[tf] ?: it.technicals).technicalScore.toString() } ?: ""
            }
            val fm = s?.fundamentalSummary?.metrics
            val row = listOf(
                h.symbol,
                ticker,
                s?.metadata?.companyName ?: ticker,
                exchange,
                s?.metadata?.sector ?: "",
                s?.metadata?.marketCapCr?.toString() ?: "",
                formatDecimal(h.quantity, 2),
                formatDecimal(if (h.avgBuyPrice > 0.0) h.avgBuyPrice else (s?.lastPrice ?: 0.0), 2),
                s?.lastPrice?.let { formatDecimal(it, 2) } ?: "",
                s?.changePercent?.let { formatDecimal(it, 2) } ?: "",
                formatDecimal(item.investedValue, 2),
                formatDecimal(item.currentValue, 2),
                formatDecimal(item.pnl, 2),
                formatDecimal(item.pnlPercent, 2),
                s?.technicals?.technicalScore?.toString() ?: "",
                s?.technicals?.technicalRating?.label ?: "",
                tsTf(ChartTimeframe.M1),
                tsTf(ChartTimeframe.M5),
                tsTf(ChartTimeframe.M15),
                tsTf(ChartTimeframe.M30),
                tsTf(ChartTimeframe.H1),
                tsTf(ChartTimeframe.D1),
                tsTf(ChartTimeframe.W1),
                s?.fundamentalSummary?.fundamentalScore?.toString() ?: "",
                s?.fundamentalSummary?.fundamentalRating?.label ?: "",
                fm?.peRatio?.let { formatDecimal(it, 2) } ?: "",
                fm?.roePct?.let { formatDecimal(it, 2) } ?: "",
                fm?.salesTtmGrowthPct?.let { formatDecimal(it, 2) } ?: "",
                fm?.profitTtmGrowthPct?.let { formatDecimal(it, 2) } ?: "",
                fm?.epsTtmGrowthPct?.let { formatDecimal(it, 2) } ?: "",
                fm?.ebitdaTtmGrowthPct?.let { formatDecimal(it, 2) } ?: ""
            )
            sb.appendLine(row.joinToString(",") { escapeCsv(it) })
        }
        return sb.toString()
    }

    fun exportTickersCsv(items: List<PortfolioHoldingUi>): String {
        return items.joinToString(", ") { item ->
            item.stock?.metadata?.ticker ?: item.holding.symbol.substringBefore('.')
        }
    }

    fun parseImportContent(
        rawText: String,
        universe: List<IntradayStock>,
        nowMillis: Long = System.currentTimeMillis()
    ): PortfolioImportResult {
        val cleaned = rawText.trim().removePrefix("\uFEFF")
        if (cleaned.isEmpty()) return PortfolioImportResult(emptyList(), emptyList())

        val lookup = StockLookupIndex(universe)
        val rawLines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (rawLines.isEmpty()) return PortfolioImportResult(emptyList(), emptyList())

        val firstCells = parseCsvLine(rawLines.first())
        val isCsvWithHeader = firstCells.size >= 2 &&
            firstCells.any { cell -> cell.trim().lowercase() in headerLineKeywords }

        val importedBySymbol = LinkedHashMap<String, PortfolioHolding>()
        val unmatched = mutableListOf<String>()

        if (isCsvWithHeader) {
            val headers = firstCells.map { it.trim().lowercase() }
            val symIdx = findColumnIndex(headers, listOf("symbol", "stock symbol"))
            val tickerIdx = findColumnIndex(headers, listOf("nse code", "ticker", "nse", "nse symbol", "code"))
            val bseIdx = findColumnIndex(headers, listOf("bse code", "bse", "bse symbol"))
            val nameIdx = findColumnIndex(headers, listOf("company name", "name", "company", "stock name"))
            val qtyIdx = findColumnIndex(headers, listOf("quantity", "qty", "shares", "no. of shares"))
            val buyIdx = findColumnIndex(headers, listOf("avg buy price", "buy price", "avg price", "purchase price", "cost price", "avg cost"))
            val cmpIdx = findColumnIndex(headers, listOf("current price", "cmp", "ltp", "price", "close"))

            for (lineIndex in 1 until rawLines.size) {
                val cells = parseCsvLine(rawLines[lineIndex])
                if (cells.all { it.isBlank() }) continue

                val candidateTokens = listOfNotNull(
                    symIdx?.let { cells.getOrNull(it) },
                    tickerIdx?.let { cells.getOrNull(it) },
                    bseIdx?.let { cells.getOrNull(it) },
                    nameIdx?.let { cells.getOrNull(it) }
                ).map { it.trim() }.filter { it.isNotEmpty() }

                val matchedStock = candidateTokens.firstNotNullOfOrNull { token -> lookup.resolve(token) }
                    ?: cells.firstOrNull { it.isNotBlank() }?.let { lookup.resolve(it.trim()) }

                if (matchedStock == null) {
                    candidateTokens.firstOrNull()?.let { unmatched.add(it) }
                    continue
                }

                val qty = qtyIdx?.let { cells.getOrNull(it)?.toCleanDouble() }?.takeIf { it > 0.0 } ?: 1.0
                val buyPrice = buyIdx?.let { cells.getOrNull(it)?.toCleanDouble() }?.takeIf { it > 0.0 }
                    ?: cmpIdx?.let { cells.getOrNull(it)?.toCleanDouble() }?.takeIf { it > 0.0 }
                    ?: matchedStock.lastPrice.coerceAtLeast(0.01)

                importedBySymbol[matchedStock.metadata.symbol] = PortfolioHolding(
                    symbol = matchedStock.metadata.symbol,
                    quantity = qty,
                    avgBuyPrice = buyPrice,
                    addedAtMillis = nowMillis + lineIndex
                )
            }
        } else {
            // Flexible ticker/CSV list: handles "RELIANCE, TCS, HDFCBANK" or multiline "NSE:RELIANCE, 5, 1350"
            var offset = 0
            for (line in rawLines) {
                val commaParts = parseCsvLine(line)
                // Detect "TICKER, QTY, BUY_PRICE" format on a single line
                val firstToken = commaParts.firstOrNull()?.trim().orEmpty()
                val secondAsNumber = commaParts.getOrNull(1)?.toCleanDouble()
                if (commaParts.size in 2..3 && secondAsNumber != null && secondAsNumber > 0.0) {
                    val matched = lookup.resolve(firstToken)
                    if (matched != null) {
                        val buy = commaParts.getOrNull(2)?.toCleanDouble()?.takeIf { it > 0.0 }
                            ?: matched.lastPrice.coerceAtLeast(0.01)
                        importedBySymbol[matched.metadata.symbol] = PortfolioHolding(
                            symbol = matched.metadata.symbol,
                            quantity = secondAsNumber,
                            avgBuyPrice = buy,
                            addedAtMillis = nowMillis + offset++
                        )
                    } else if (firstToken.isNotBlank()) {
                        unmatched.add(firstToken)
                    }
                } else {
                    val tokens = line.split(',', ';', '\t')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    for (token in tokens) {
                        val matched = lookup.resolve(token)
                        if (matched != null) {
                            importedBySymbol[matched.metadata.symbol] = PortfolioHolding(
                                symbol = matched.metadata.symbol,
                                quantity = 1.0,
                                avgBuyPrice = matched.lastPrice.coerceAtLeast(0.01),
                                addedAtMillis = nowMillis + offset++
                            )
                        } else {
                            unmatched.add(token)
                        }
                    }
                }
            }
        }

        return PortfolioImportResult(
            importedHoldings = importedBySymbol.values.toList(),
            unmatchedEntries = unmatched.distinct()
        )
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result.add(current.toString())
        return result
    }

    private fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        if (!needsQuotes) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    private fun formatDecimal(value: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", value)

    private fun String.toCleanDouble(): Double? {
        val cleaned = trim()
            .replace("₹", "")
            .replace(",", "")
            .replace("%", "")
            .trim()
        return cleaned.toDoubleOrNull()
    }

    private fun findColumnIndex(headers: List<String>, candidates: List<String>): Int? {
        for (c in candidates) {
            val exact = headers.indexOfFirst { it == c }
            if (exact >= 0) return exact
        }
        for (c in candidates) {
            val partial = headers.indexOfFirst { it.contains(c) }
            if (partial >= 0) return partial
        }
        return null
    }

    private class StockLookupIndex(universe: List<IntradayStock>) {
        private val byExactSymbol = HashMap<String, IntradayStock>(universe.size * 2)
        private val byTicker = HashMap<String, IntradayStock>(universe.size * 2)
        private val byNormalizedName = HashMap<String, IntradayStock>(universe.size * 2)

        init {
            // Sort so NSE takes precedence over BSE when resolving plain tickers
            val ordered = universe.sortedBy { if (it.metadata.exchange == "NSE") 0 else 1 }
            for (stock in ordered) {
                val symKey = stock.metadata.symbol.trim().uppercase()
                byExactSymbol.putIfAbsent(symKey, stock)

                val tickerKey = stock.metadata.ticker.trim().uppercase()
                byTicker.putIfAbsent(tickerKey, stock)

                val normName = normalizeCompanyName(stock.metadata.companyName)
                if (normName.isNotEmpty()) {
                    byNormalizedName.putIfAbsent(normName, stock)
                }
            }
        }

        fun resolve(rawToken: String): IntradayStock? {
            val token = rawToken.trim().trim('"').trim()
            if (token.isEmpty()) return null
            val upper = token.uppercase()

            byExactSymbol[upper]?.let { return it }

            val withoutPrefix = when {
                upper.startsWith("NSE:") -> upper.removePrefix("NSE:")
                upper.startsWith("BSE:") -> upper.removePrefix("BSE:")
                else -> upper
            }.trim()

            if (upper.startsWith("NSE:")) {
                byExactSymbol["$withoutPrefix.NS"]?.let { return it }
            } else if (upper.startsWith("BSE:")) {
                byExactSymbol["$withoutPrefix.BO"]?.let { return it }
            }

            val bareTicker = withoutPrefix
                .removeSuffix(".NS")
                .removeSuffix(".BO")
                .trim()
            byTicker[bareTicker]?.let { return it }

            val norm = normalizeCompanyName(token)
            byNormalizedName[norm]?.let { return it }

            return null
        }

        private fun normalizeCompanyName(name: String): String {
            return name.lowercase()
                .replace("&", " and ")
                .replace(Regex("\\b(limited|ltd|india|industries|corp|corporation|inc|plc)\\b"), " ")
                .replace(Regex("[^a-z0-9]"), "")
        }
    }
}
