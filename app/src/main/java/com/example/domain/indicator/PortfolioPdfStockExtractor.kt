package com.example.domain.indicator

import com.example.domain.model.IntradayStock

data class ExtractedPdfStock(
    val stock: IntradayStock,
    val matchedBy: String,
    val suggestedQuantity: Double = 1.0,
    val suggestedAvgBuyPrice: Double = stock.lastPrice,
    val alreadyInPortfolio: Boolean = false
)

data class PdfStockExtractionResult(
    val extractedStocks: List<ExtractedPdfStock>,
    val unverifiedTokensSkipped: Int = 0,
    val rawLineCount: Int = 0
)

object PortfolioPdfStockExtractor {

    private val isinRegex = Regex("\\bIN[A-Z0-9]{10}\\b")
    private val qualifiedSymbolRegex = Regex("(?<![A-Z0-9])(?:(NSE|BSE)\\s*:\\s*([A-Z0-9&\\-]{2,20})|([A-Z0-9&\\-]{2,20})\\.(NS|BO)|([A-Z0-9&\\-]{2,20})-(EQ|BE))(?![A-Z0-9])")
    private val upperTickerRegex = Regex("(?<![A-Z0-9])[A-Z][A-Z0-9&\\-]{1,19}(?![A-Z0-9])")
    private val segmentSplitRegex = Regex("(?:\\t+|\\s{2,}|[|,()])")
    private val numberRegex = Regex("(?<![A-Z0-9./-])(?:₹|Rs\\.?|INR)?\\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{1,4})?|[0-9]+(?:\\.[0-9]{1,4})?)(?![A-Z0-9./-])")

    private val boilerplateWords = setOf(
        "TOTAL", "VALUE", "HOLDING", "HOLDINGS", "PORTFOLIO", "STATEMENT", "SUMMARY",
        "DATE", "PAGE", "AMOUNT", "PRICE", "AVG", "AVERAGE", "BUY", "SELL", "QTY",
        "QUANTITY", "SHARES", "SHARE", "STOCK", "STOCKS", "NSE", "BSE", "ISIN", "PAN",
        "CDSL", "NSDL", "SEBI", "CGST", "SGST", "IGST", "UGST", "STT", "GST", "STAMP",
        "DUTY", "BROKERAGE", "PROFIT", "LOSS", "PNL", "INR", "RS", "LTD", "LIMITED",
        "PVT", "PRIVATE", "CORP", "CORPORATION", "INDIA", "EQUITY", "EQ", "BE", "TAX",
        "FEE", "FEES", "CHARGES", "CLIENT", "NAME", "SYMBOL", "TICKER", "CODE", "SCRIP",
        "EXCHANGE", "CLOSING", "CLOSE", "OPEN", "HIGH", "LOW", "SECTOR", "MARKET", "CAP",
        "MCAP", "DP", "ID", "BO", "ACCOUNT", "FOLIO", "CONTRACT", "NOTE", "NOTES",
        "ORDER", "TRADE", "TRADES", "TIME", "UNIT", "UNITS", "REPORT", "BROKER",
        "DEMAT", "BALANCE", "NET", "FREE", "LOCKED", "PLEDGE", "PLEDGED", "LTP", "CMP",
        "COST", "INVESTED", "CURRENT", "UNREALIZED", "REALISED", "UNREALISED", "DAY",
        "CHANGE", "PCT", "PERCENT", "RATE", "REMARKS", "STATUS", "VERIFIED", "SEGMENT",
        "CASH", "DERIVATIVE", "MARGIN", "AVAILABLE", "USED", "GRAND", "SUBTOTAL", "SUB"
    )

    private val ambiguousEnglishTickerWords = setOf(
        "ALL", "AND", "ARE", "AS", "AT", "BE", "BEST", "BLUE", "BY", "CAN", "CARE",
        "CO", "DATA", "END", "FOR", "FROM", "GAS", "GOLD", "GOOD", "HAVE", "HOLD",
        "IN", "IS", "IT", "KEY", "LAST", "LIFE", "LINE", "LINK", "MAX", "NEW", "NO",
        "NOT", "OF", "OIL", "ON", "ONE", "ONLY", "OR", "OUT", "OWN", "POWER", "RED",
        "SAVE", "SEE", "SET", "STAR", "SUN", "TOP", "TWO", "USE", "WAY", "YES", "YOU",
        "ZERO", "AUTO", "BANK", "FIN", "STEEL"
    )

    fun extractVerifiedStocks(
        rawPdfText: String,
        universe: List<IntradayStock>,
        existingPortfolioSymbols: Set<String> = emptySet()
    ): PdfStockExtractionResult {
        if (rawPdfText.isBlank() || universe.isEmpty()) {
            return PdfStockExtractionResult(emptyList(), 0, 0)
        }

        val dedupedUniverse = ExchangeDeduplicator.deduplicateDomainStocks(universe)
        val index = VerifiedUniverseIndex(dedupedUniverse)
        val existingCanonicalKeys = buildCanonicalKeySet(existingPortfolioSymbols, index)

        val lines = rawPdfText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val foundByCanonicalKey = LinkedHashMap<String, ExtractedPdfStock>()
        var unverifiedSkipped = 0

        for (line in lines) {
            val lineUpper = line.uppercase()
            val hasIsin = isinRegex.containsMatchIn(lineUpper)
            val hasExchangeMarker = hasIsin ||
                lineUpper.contains("NSE") ||
                lineUpper.contains("BSE") ||
                lineUpper.contains(".NS") ||
                lineUpper.contains(".BO") ||
                lineUpper.contains("-EQ") ||
                lineUpper.contains("-BE")

            var matchedThisLine: Pair<IntradayStock, String>? = null
            var lastMatchCharEnd = 0

            // 1. Explicit exchange-qualified tokens (NSE:X, BSE:X, X.NS, X.BO, X-EQ, X-BE)
            for (match in qualifiedSymbolRegex.findAll(lineUpper)) {
                val exchangePrefix = match.groupValues[1]
                val prefixedTicker = match.groupValues[2]
                val dotTicker = match.groupValues[3]
                val dotEx = match.groupValues[4]
                val seriesTicker = match.groupValues[5]

                val candidateToken = when {
                    prefixedTicker.isNotEmpty() -> "$exchangePrefix:$prefixedTicker"
                    dotTicker.isNotEmpty() -> "$dotTicker.$dotEx"
                    else -> seriesTicker
                }
                val resolved = index.resolveExplicit(candidateToken)
                if (resolved != null) {
                    val canonical = index.canonicalKey(resolved)
                    if (!foundByCanonicalKey.containsKey(canonical)) {
                        val (qty, buy) = extractQtyAndPrice(line, match.range.last + 1, resolved)
                        foundByCanonicalKey[canonical] = ExtractedPdfStock(
                            stock = resolved,
                            matchedBy = "Symbol (${resolved.metadata.exchange})",
                            suggestedQuantity = qty,
                            suggestedAvgBuyPrice = buy,
                            alreadyInPortfolio = isAlreadyInPortfolio(resolved, existingCanonicalKeys)
                        )
                    }
                    matchedThisLine = resolved to "Symbol"
                    lastMatchCharEnd = maxOf(lastMatchCharEnd, match.range.last + 1)
                } else {
                    unverifiedSkipped++
                }
            }

            // 2. Company name matching across segments or full line
            val companyMatch = index.resolveCompanyInLine(line)
            if (companyMatch != null) {
                val (stock, matchEnd) = companyMatch
                val canonical = index.canonicalKey(stock)
                if (!foundByCanonicalKey.containsKey(canonical)) {
                    val (qty, buy) = extractQtyAndPrice(line, matchEnd, stock)
                    foundByCanonicalKey[canonical] = ExtractedPdfStock(
                        stock = stock,
                        matchedBy = "Company Name",
                        suggestedQuantity = qty,
                        suggestedAvgBuyPrice = buy,
                        alreadyInPortfolio = isAlreadyInPortfolio(stock, existingCanonicalKeys)
                    )
                }
                matchedThisLine = stock to "Company Name"
                lastMatchCharEnd = maxOf(lastMatchCharEnd, matchEnd)
            }

            // 3. Uppercase NSE/BSE ticker tokens on the line
            for (match in upperTickerRegex.findAll(line)) {
                val token = match.value.trim()
                if (token.length < 2) continue
                if (token in boilerplateWords) continue
                if (isinRegex.matches(token)) continue
                if (token.all { it.isDigit() }) continue

                // Skip tokens that were already part of a matched company name unless exact ticker differs
                val trailingNumbers = extractTrailingNumbers(line, match.range.last + 1)
                val needsStrongContext = token.length <= 2 || token in ambiguousEnglishTickerWords
                if (needsStrongContext && !hasExchangeMarker && trailingNumbers.isEmpty()) {
                    continue
                }

                val resolved = index.resolveTicker(token)
                if (resolved != null) {
                    val canonical = index.canonicalKey(resolved)
                    if (!foundByCanonicalKey.containsKey(canonical)) {
                        val (qty, buy) = extractQtyAndPrice(line, match.range.last + 1, resolved)
                        foundByCanonicalKey[canonical] = ExtractedPdfStock(
                            stock = resolved,
                            matchedBy = "${resolved.metadata.exchange} Ticker",
                            suggestedQuantity = qty,
                            suggestedAvgBuyPrice = buy,
                            alreadyInPortfolio = isAlreadyInPortfolio(resolved, existingCanonicalKeys)
                        )
                    }
                    matchedThisLine = resolved to "Ticker"
                } else if (
                    matchedThisLine == null &&
                    (hasIsin || trailingNumbers.size >= 2) &&
                    token.length in 3..12 &&
                    !token.contains('-')
                ) {
                    unverifiedSkipped++
                }
            }
        }

        return PdfStockExtractionResult(
            extractedStocks = foundByCanonicalKey.values.toList(),
            unverifiedTokensSkipped = unverifiedSkipped,
            rawLineCount = lines.size
        )
    }

    private fun isAlreadyInPortfolio(
        stock: IntradayStock,
        existingCanonicalKeys: Set<String>
    ): Boolean {
        val sym = stock.metadata.symbol.uppercase()
        val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, sym)
        val companyKey = ExchangeDeduplicator.normalizeCompanyKey(stock.metadata.companyName)
        return sym in existingCanonicalKeys ||
            ticker in existingCanonicalKeys ||
            (companyKey.isNotEmpty() && companyKey in existingCanonicalKeys)
    }

    private fun buildCanonicalKeySet(
        existingSymbols: Set<String>,
        index: VerifiedUniverseIndex
    ): Set<String> {
        val keys = HashSet<String>(existingSymbols.size * 3 + 8)
        for (raw in existingSymbols) {
            val upper = raw.trim().uppercase()
            if (upper.isEmpty()) continue
            keys.add(upper)
            val ticker = ExchangeDeduplicator.normalizeTicker(upper, upper)
            if (ticker.isNotEmpty()) keys.add(ticker)
            val resolved = index.resolveExplicit(upper) ?: index.resolveTicker(ticker)
            if (resolved != null) {
                keys.add(resolved.metadata.symbol.uppercase())
                keys.add(ExchangeDeduplicator.normalizeTicker(resolved.metadata.ticker, resolved.metadata.symbol))
                val compKey = ExchangeDeduplicator.normalizeCompanyKey(resolved.metadata.companyName)
                if (compKey.isNotEmpty()) keys.add(compKey)
            }
        }
        return keys
    }

    private fun extractTrailingNumbers(line: String, startIndex: Int): List<Double> {
        if (startIndex >= line.length) return emptyList()
        val tail = line.substring(startIndex)
        return numberRegex.findAll(tail)
            .mapNotNull { m ->
                val raw = m.groupValues[1].replace(",", "")
                raw.toDoubleOrNull()?.takeIf { it > 0.0 }
            }
            .toList()
    }

    private fun extractQtyAndPrice(
        line: String,
        startIndex: Int,
        stock: IntradayStock
    ): Pair<Double, Double> {
        val nums = extractTrailingNumbers(line, startIndex)
            .filter { it < 1_000_000_000.0 }
        if (nums.isEmpty()) {
            return 1.0 to stock.lastPrice.coerceAtLeast(0.01)
        }
        // Heuristic: first small/integer-ish positive value (<= 500_000 and not matching exact close while another value exists) is Qty; next price-like value near CMP is Avg Price.
        val first = nums.first()
        val qty = if (first in 0.01..500_000.0 && (nums.size >= 2 || first <= 10_000.0)) {
            first
        } else {
            1.0
        }
        val refPrice = stock.lastPrice.coerceAtLeast(0.01)
        val priceCandidate = nums.drop(if (nums.size >= 2) 1 else 0).firstOrNull { candidate ->
            candidate >= 1.0 && candidate in (refPrice * 0.1)..(refPrice * 4.0)
        } ?: refPrice
        return qty to priceCandidate
    }

    private class VerifiedUniverseIndex(universe: List<IntradayStock>) {
        private val byExactSymbol = HashMap<String, IntradayStock>(universe.size * 2)
        private val byTicker = HashMap<String, IntradayStock>(universe.size * 2)
        private val byCompanyKey = HashMap<String, IntradayStock>(universe.size * 2)
        private val sortedCompanyPhrases: List<Pair<String, IntradayStock>>

        init {
            val ordered = universe.sortedBy {
                ExchangeDeduplicator.preferExchangeRank(it.metadata.exchange, it.metadata.symbol)
            }
            val companyMap = LinkedHashMap<String, Pair<String, IntradayStock>>(ordered.size)
            for (stock in ordered) {
                val sym = stock.metadata.symbol.trim().uppercase()
                byExactSymbol.putIfAbsent(sym, stock)

                val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, sym)
                if (ticker.isNotEmpty()) {
                    byTicker.putIfAbsent(ticker, stock)
                }

                val compKey = ExchangeDeduplicator.normalizeCompanyKey(stock.metadata.companyName)
                if (compKey.isNotEmpty()) {
                    byCompanyKey.putIfAbsent(compKey, stock)
                    val phrase = normalizePhrase(stock.metadata.companyName)
                    if (phrase.length >= 6 && !companyMap.containsKey(phrase)) {
                        companyMap[phrase] = compKey to stock
                    }
                }
            }
            sortedCompanyPhrases = companyMap.entries
                .sortedByDescending { it.key.length }
                .map { it.key to it.value.second }
        }

        fun canonicalKey(stock: IntradayStock): String {
            val ticker = ExchangeDeduplicator.normalizeTicker(stock.metadata.ticker, stock.metadata.symbol)
            return ticker.ifEmpty { stock.metadata.symbol.uppercase() }
        }

        fun resolveExplicit(rawToken: String): IntradayStock? {
            val clean = rawToken.trim().uppercase()
            if (clean.isEmpty()) return null
            if (clean.startsWith("NSE:")) {
                val bare = clean.removePrefix("NSE:").trim()
                return byExactSymbol["$bare.NS"] ?: byTicker[bare]
            }
            if (clean.startsWith("BSE:")) {
                val bare = clean.removePrefix("BSE:").trim()
                return byExactSymbol["$bare.BO"] ?: byTicker[bare]
            }
            return byExactSymbol[clean]
                ?: byTicker[ExchangeDeduplicator.normalizeTicker(clean, clean)]
        }

        fun resolveTicker(ticker: String): IntradayStock? {
            val norm = ExchangeDeduplicator.normalizeTicker(ticker, ticker)
            if (norm.isEmpty()) return null
            return byTicker[norm]
        }

        fun resolveCompanyInLine(line: String): Pair<IntradayStock, Int>? {
            // Check segments separated by table delimiters/whitespace first
            val segments = line.split(segmentSplitRegex)
            for (seg in segments) {
                val trimmed = seg.trim()
                if (trimmed.length < 5) continue
                val key = ExchangeDeduplicator.normalizeCompanyKey(trimmed)
                if (key.isNotEmpty()) {
                    val match = byCompanyKey[key]
                    if (match != null) {
                        val idx = line.indexOf(trimmed)
                        val end = if (idx >= 0) idx + trimmed.length else line.length
                        return match to end
                    }
                }
            }

            // Word-boundary phrase match inside longer lines
            val normalizedLine = " " + normalizePhrase(line) + " "
            if (normalizedLine.length < 8) return null
            for ((phrase, stock) in sortedCompanyPhrases) {
                if (normalizedLine.contains(" $phrase ")) {
                    return stock to line.length
                }
            }
            return null
        }

        private fun normalizePhrase(raw: String): String {
            return raw.lowercase()
                .replace("&", " and ")
                .replace(Regex("\\b(limited|ltd|pvt|private|incorporated|inc|corp|corporation|plc)\\b"), " ")
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }
}
