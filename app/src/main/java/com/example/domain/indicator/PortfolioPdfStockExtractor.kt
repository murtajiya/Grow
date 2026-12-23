package com.example.domain.indicator

import com.example.domain.model.IntradayStock
import kotlin.math.abs

data class ExtractedPdfStock(
    val stock: IntradayStock,
    val matchedBy: String,
    val suggestedQuantity: Double = 1.0,
    val suggestedAvgBuyPrice: Double = stock.lastPrice,
    val alreadyInPortfolio: Boolean = false,
    val isin: String? = null,
    val investedValue: Double? = null,
    val alignmentVerified: Boolean = false,
    val rawScripName: String? = null
)

data class UnmatchedPdfRow(
    val id: String,
    val rawScripName: String? = null,
    val isin: String? = null,
    val quantity: Double,
    val avgBuyPrice: Double,
    val investedValue: Double,
    val currentValue: Double? = null,
    val ltp: Double? = null,
    val sectorHint: String? = null,
    val alignmentVerified: Boolean = false,
    val reason: String = "Missing symbol / ISIN"
)

data class PdfStockExtractionResult(
    val extractedStocks: List<ExtractedPdfStock>,
    val unverifiedTokensSkipped: Int = 0,
    val rawLineCount: Int = 0,
    val unmatchedRows: List<UnmatchedPdfRow> = emptyList()
)

object PortfolioPdfStockExtractor {

    private val isinRegex = Regex("\\bIN[A-Z0-9]{10}\\b")
    private val qualifiedSymbolRegex = Regex("(?<![A-Z0-9])(?:(NSE|BSE)\\s*:\\s*([A-Z0-9&\\-]{2,20})|([A-Z0-9&\\-]{2,20})\\.(NS|BO)|([A-Z0-9&\\-]{2,20})-(EQ|BE))(?![A-Z0-9])")
    private val upperTickerRegex = Regex("(?<![A-Z0-9])[A-Z][A-Z0-9&\\-]{1,19}(?![A-Z0-9])")
    private val segmentSplitRegex = Regex("(?:\\t+|\\s{2,}|[|,()])")
    private val signedNumberRegex = Regex("""(?<![A-Za-z0-9/])([+\-−]?\s*(?:₹|Rs\.?|INR)?\s*(?:\d{1,3}(?:,\d{2,3})*(?:\.\d{1,4})?|\d+(?:\.\d{1,4})?))(?![A-Za-z0-9/])""")
    private val numberRegex = Regex("(?<![A-Z0-9./-])(?:₹|Rs\\.?|INR)?\\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{1,4})?|[0-9]+(?:\\.[0-9]{1,4})?)(?![A-Z0-9./-])")

    /**
     * Known ISIN -> NSE/BSE ticker aliases including common PDF/OCR font quirks
     * (e.g., capital `I` decoded as `1` in `INE763I01026`).
     */
    private val knownIsinToTicker = mapOf(
        "INE242C01024" to "ANANTRAJ",
        "INE00WC01027" to "AFFLE",
        "INE235A01022" to "FINCABLES",
        "INE608A01012" to "PSB",
        "INE763I01026" to "TARIL",
        "INE763101026" to "TARIL",
        "INE04TZ01018" to "ETHOSLTD",
        "INE08U801020" to "SAMHI"
    )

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
        "CASH", "DERIVATIVE", "MARGIN", "AVAILABLE", "USED", "GRAND", "SUBTOTAL", "SUB",
        "SCRIPNAME", "ISINCODE", "TODAY"
    )

    private val ambiguousEnglishTickerWords = setOf(
        "ALL", "AND", "ARE", "AS", "AT", "BE", "BEST", "BLUE", "BY", "CAN", "CARE",
        "CO", "DATA", "END", "FOR", "FROM", "GAS", "GOLD", "GOOD", "HAVE", "HOLD",
        "IN", "IS", "IT", "KEY", "LAST", "LIFE", "LINE", "LINK", "MAX", "NEW", "NO",
        "NOT", "OF", "OIL", "ON", "ONE", "ONLY", "OR", "OUT", "OWN", "POWER", "RED",
        "SAVE", "SEE", "SET", "STAR", "SUN", "TOP", "TWO", "USE", "WAY", "YES", "YOU",
        "ZERO", "AUTO", "BANK", "FIN", "STEEL"
    )

    private val skipRowMarkers = listOf(
        "CLIENT NAME", "CLIENT CODE", "SUMMARY", "EQUITY PORTFOLIO AS ON",
        "SCRIPNAME", "ISINCODE", "INVESTED VALUE", "CURRENT VALUE",
        "OVERALL PNL", "TODAY'S PNL", "REACH US", "PAGE ", "BLINKX", "JM FINANCIAL"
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
        val unmatchedRows = ArrayList<UnmatchedPdfRow>()
        val consumedLineIndices = HashSet<Int>()
        var unverifiedSkipped = 0

        // Pass 1: Column-aware ISIN-anchored extraction (supports BlinkX / JM Financial single-line & multi-line layouts)
        for (i in lines.indices) {
            if (i in consumedLineIndices) continue
            val line = lines[i]
            val lineUpper = line.uppercase()
            if (isHeaderOrFooterLine(lineUpper)) continue

            val isinMatch = isinRegex.find(lineUpper) ?: continue
            val rawIsin = isinMatch.value
            val beforeIsin = line.substring(0, isinMatch.range.first)
                .trim(' ', '|', '\t', '-', ':')
                .ifBlank {
                    // Multi-line fallback: look back 1 line if it's text (company name wrapped above ISIN)
                    lines.getOrNull(i - 1)
                        ?.takeIf { prev ->
                            (i - 1) !in consumedLineIndices &&
                                !isHeaderOrFooterLine(prev.uppercase()) &&
                                !isinRegex.containsMatchIn(prev.uppercase()) &&
                                parseSignedNumbers(prev).size < 2 &&
                                prev.any { it.isLetter() }
                        }
                        ?.trim(' ', '|', '\t')
                        .orEmpty()
                }
            val afterIsin = line.substring(isinMatch.range.last + 1)

            var tailNumbers = parseSignedNumbers(afterIsin)
            var extraSectorText = extractSectorHint(afterIsin)
            var lastConsumed = i

            // If cells were split onto separate lines (single cell per line PDF), pull the next numeric tokens
            if (tailNumbers.size < 3) {
                val collected = ArrayList<Double>(tailNumbers)
                var j = i + 1
                while (j < lines.size && collected.size < 8) {
                    val nextLine = lines[j]
                    val nextUpper = nextLine.uppercase()
                    if (isHeaderOrFooterLine(nextUpper) || isinRegex.containsMatchIn(nextUpper)) break
                    val lineNums = parseSignedNumbers(nextLine)
                    if (lineNums.isEmpty()) {
                        if (collected.size >= 3) {
                            if (extraSectorText.isNullOrBlank()) extraSectorText = nextLine.trim(' ', '|', '\t')
                            consumedLineIndices.add(j)
                            j++
                        }
                        break
                    }
                    collected.addAll(lineNums)
                    consumedLineIndices.add(j)
                    lastConsumed = j
                    j++
                }
                tailNumbers = collected
            }

            consumedLineIndices.add(i)
            for (k in i..lastConsumed) consumedLineIndices.add(k)

            val parsedRow = parsePositionalBlinkXNumbers(tailNumbers)
            val resolved = index.resolveByIsinOrScrip(rawIsin, beforeIsin)

            if (resolved != null) {
                val canonical = index.canonicalKey(resolved)
                if (!foundByCanonicalKey.containsKey(canonical)) {
                    val qty = parsedRow?.qty ?: 1.0
                    val avgRate = parsedRow?.avgRate
                        ?.takeIf { it > 0.0 }
                        ?: resolved.lastPrice.coerceAtLeast(0.01)
                    val matchedLabel = when {
                        knownIsinToTicker.containsKey(rawIsin) || knownIsinToTicker.containsKey(normalizeIsinOcr(rawIsin)) ->
                            "ISIN ($rawIsin)"
                        else -> "ISIN / Name"
                    }
                    foundByCanonicalKey[canonical] = ExtractedPdfStock(
                        stock = resolved,
                        matchedBy = matchedLabel,
                        suggestedQuantity = qty,
                        suggestedAvgBuyPrice = avgRate,
                        alreadyInPortfolio = isAlreadyInPortfolio(resolved, existingCanonicalKeys),
                        isin = rawIsin,
                        investedValue = parsedRow?.investedValue,
                        alignmentVerified = parsedRow?.alignmentVerified ?: false,
                        rawScripName = beforeIsin.ifBlank { null }
                    )
                }
            } else if (parsedRow != null) {
                unmatchedRows.add(
                    UnmatchedPdfRow(
                        id = "isin_${rawIsin}_$i",
                        rawScripName = beforeIsin.ifBlank { null },
                        isin = rawIsin,
                        quantity = parsedRow.qty,
                        avgBuyPrice = parsedRow.avgRate,
                        investedValue = parsedRow.investedValue,
                        currentValue = parsedRow.currentValue,
                        ltp = parsedRow.ltp,
                        sectorHint = extraSectorText,
                        alignmentVerified = parsedRow.alignmentVerified,
                        reason = if (beforeIsin.isBlank()) "Blank ScripName" else "Unmatched ISIN / name"
                    )
                )
            } else {
                unverifiedSkipped++
            }
        }

        // Pass 2: Detect BlinkX rows whose ScripName & ISIN cell are BLANK but numeric columns are valid
        // (e.g., Row 1: `40.00 | 781.80 | 31272.00 | 29400.00 | -1872.00 | -5.99 | 735.00 | -860.00 | Capital Goods - Electrical Equipment`)
        for (i in lines.indices) {
            if (i in consumedLineIndices) continue
            val line = lines[i]
            val lineUpper = line.uppercase()
            if (isHeaderOrFooterLine(lineUpper)) continue

            // Check single-line row with >= 5 numeric tokens (or multi-line numeric block)
            val nums = parseSignedNumbers(line)
            if (nums.size >= 5) {
                val parsed = parsePositionalBlinkXNumbers(nums)
                if (parsed != null && parsed.alignmentVerified) {
                    val sectorHint = extractSectorHint(line)
                    val leadingText = extractLeadingTextBeforeFirstNumber(line)
                    val maybeResolved = if (leadingText.length >= 3) {
                        index.resolveByIsinOrScrip(null, leadingText)
                    } else {
                        null
                    }
                    consumedLineIndices.add(i)
                    if (maybeResolved != null) {
                        val canonical = index.canonicalKey(maybeResolved)
                        if (!foundByCanonicalKey.containsKey(canonical)) {
                            foundByCanonicalKey[canonical] = ExtractedPdfStock(
                                stock = maybeResolved,
                                matchedBy = "Row Match",
                                suggestedQuantity = parsed.qty,
                                suggestedAvgBuyPrice = parsed.avgRate,
                                alreadyInPortfolio = isAlreadyInPortfolio(maybeResolved, existingCanonicalKeys),
                                investedValue = parsed.investedValue,
                                alignmentVerified = true,
                                rawScripName = leadingText.ifBlank { null }
                            )
                        }
                    } else {
                        unmatchedRows.add(
                            UnmatchedPdfRow(
                                id = "blank_row_$i",
                                rawScripName = leadingText.ifBlank { null },
                                isin = null,
                                quantity = parsed.qty,
                                avgBuyPrice = parsed.avgRate,
                                investedValue = parsed.investedValue,
                                currentValue = parsed.currentValue,
                                ltp = parsed.ltp,
                                sectorHint = sectorHint,
                                alignmentVerified = true,
                                reason = if (leadingText.isBlank()) "Blank symbol / ISIN" else "Unmatched symbol"
                            )
                        )
                    }
                }
            }
        }

        // Pass 3: Legacy fallback for non-BlinkX statements without ISINs
        for (i in lines.indices) {
            if (i in consumedLineIndices) continue
            val line = lines[i]
            val lineUpper = line.uppercase()
            if (isHeaderOrFooterLine(lineUpper)) continue

            val hasExchangeMarker =
                lineUpper.contains("NSE") ||
                lineUpper.contains("BSE") ||
                lineUpper.contains(".NS") ||
                lineUpper.contains(".BO") ||
                lineUpper.contains("-EQ") ||
                lineUpper.contains("-BE")

            var matchedThisLine = false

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
                        val inv = qty * buy
                        foundByCanonicalKey[canonical] = ExtractedPdfStock(
                            stock = resolved,
                            matchedBy = "Symbol (${resolved.metadata.exchange})",
                            suggestedQuantity = qty,
                            suggestedAvgBuyPrice = buy,
                            alreadyInPortfolio = isAlreadyInPortfolio(resolved, existingCanonicalKeys),
                            investedValue = inv.takeIf { it > 0.0 },
                            alignmentVerified = false
                        )
                    }
                    matchedThisLine = true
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
                        alreadyInPortfolio = isAlreadyInPortfolio(stock, existingCanonicalKeys),
                        investedValue = (qty * buy).takeIf { it > 0.0 },
                        alignmentVerified = false
                    )
                }
                matchedThisLine = true
            }

            // 3. Uppercase NSE/BSE ticker tokens on the line
            for (match in upperTickerRegex.findAll(line)) {
                val token = match.value.trim()
                if (token.length < 2) continue
                if (token in boilerplateWords) continue
                if (isinRegex.matches(token)) continue
                if (token.all { it.isDigit() }) continue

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
                            alreadyInPortfolio = isAlreadyInPortfolio(resolved, existingCanonicalKeys),
                            investedValue = (qty * buy).takeIf { it > 0.0 },
                            alignmentVerified = false
                        )
                    }
                    matchedThisLine = true
                } else if (
                    !matchedThisLine &&
                    trailingNumbers.size >= 2 &&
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
            rawLineCount = lines.size,
            unmatchedRows = unmatchedRows
        )
    }

    private data class ParsedBlinkXNumbers(
        val qty: Double,
        val avgRate: Double,
        val investedValue: Double,
        val currentValue: Double?,
        val ltp: Double?,
        val alignmentVerified: Boolean
    )

    private fun parsePositionalBlinkXNumbers(nums: List<Double>): ParsedBlinkXNumbers? {
        if (nums.size < 2) return null
        val qty = nums[0]
        val avgRate = nums[1]
        if (!qty.isFinite() || qty <= 0.0 || qty > 10_000_000.0) return null
        if (!avgRate.isFinite() || avgRate <= 0.0 || avgRate > 1_000_000.0) return null

        val invested = nums.getOrNull(2)?.takeIf { it.isFinite() && it > 0.0 } ?: (qty * avgRate)
        val aligned = if (nums.size >= 3 && nums[2] > 0.0) {
            abs((qty * avgRate) - nums[2]) <= 2.0
        } else {
            false
        }
        val currentVal = nums.getOrNull(3)?.takeIf { it.isFinite() && it > 0.0 }
        // In BlinkX layout: Qty(0), Avg(1), Invested(2), Current(3), OverallPNL(4), PNL%(5), LTP(6), TodaysPNL(7)
        val ltp = nums.getOrNull(6)?.takeIf { it.isFinite() && it > 0.0 }
        return ParsedBlinkXNumbers(
            qty = if (abs(qty - qty.toLong().toDouble()) < 1e-6) qty.toLong().toDouble() else qty,
            avgRate = avgRate,
            investedValue = invested,
            currentValue = currentVal,
            ltp = ltp,
            alignmentVerified = aligned
        )
    }

    private fun parseSignedNumbers(text: String): List<Double> {
        return signedNumberRegex.findAll(text)
            .mapNotNull { m ->
                val raw = m.groupValues[1]
                    .replace("−", "-")
                    .replace("₹", "")
                    .replace("Rs.", "", ignoreCase = true)
                    .replace("Rs", "", ignoreCase = true)
                    .replace("INR", "", ignoreCase = true)
                    .replace(",", "")
                    .replace(" ", "")
                    .trim()
                if (raw.isEmpty() || raw == "-" || raw == "+") null else raw.toDoubleOrNull()
            }
            .toList()
    }

    private fun isHeaderOrFooterLine(upper: String): Boolean {
        if (upper.isBlank()) return true
        return skipRowMarkers.any { upper.contains(it) }
    }

    private fun extractLeadingTextBeforeFirstNumber(line: String): String {
        val m = signedNumberRegex.find(line) ?: return line.trim(' ', '|', '\t')
        return line.substring(0, m.range.first).trim(' ', '|', '\t', '-', ':')
    }

    private fun extractSectorHint(tail: String): String? {
        val parts = tail.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        val candidate = parts.lastOrNull { p ->
            p.any { it.isLetter() } && parseSignedNumbers(p).isEmpty() && !isinRegex.containsMatchIn(p.uppercase())
        }
        return candidate?.takeIf { it.length in 3..64 }
    }

    private fun normalizeIsinOcr(raw: String): String {
        if (raw.length != 12) return raw
        val prefix = raw.substring(0, 6)
        val body = raw.substring(6, 7).replace('1', 'I').replace('l', 'I')
        val rest = raw.substring(7)
        return "$prefix$body$rest"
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

        fun resolveByIsinOrScrip(isin: String?, rawScripName: String?): IntradayStock? {
            if (!isin.isNullOrBlank()) {
                val upperIsin = isin.trim().uppercase()
                val mappedTicker = knownIsinToTicker[upperIsin]
                    ?: knownIsinToTicker[normalizeIsinOcr(upperIsin)]
                if (mappedTicker != null) {
                    resolveTicker(mappedTicker)?.let { return it }
                }
            }
            val scrip = rawScripName?.trim().orEmpty()
            if (scrip.isNotEmpty()) {
                // Handle common OCR/naming quirks (e.g., `AFFLE 31 LTD` -> `AFFLE`, `TRANSFORMERS & RECTIFIERS (INDIA) LTD` -> `TARIL`)
                val cleaned = scrip
                    .replace(Regex("""\b31\b"""), "3I")
                    .replace(Regex("""\s*\(INDIA\)\s*""", RegexOption.IGNORE_CASE), " ")
                    .trim()
                resolveCompanyInLine(cleaned)?.first?.let { return it }
                resolveCompanyInLine(scrip)?.first?.let { return it }
                val firstToken = cleaned.split(Regex("\\s+")).firstOrNull()?.uppercase().orEmpty()
                if (firstToken.length >= 4 && firstToken !in boilerplateWords) {
                    resolveTicker(firstToken)?.let { return it }
                }
            }
            return null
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
