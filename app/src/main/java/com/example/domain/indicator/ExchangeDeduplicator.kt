package com.example.domain.indicator

import com.example.data.local.StockSnapshotEntity
import com.example.domain.model.IntradayStock

object ExchangeDeduplicator {

    private val legalSuffixRegex = Regex(
        "\\b(limited|ltd|pvt|private|incorporated|inc|corp|corporation|plc|co|llc)\\b"
    )
    private val nonAlnumRegex = Regex("[^a-z0-9]")

    fun normalizeTicker(rawTicker: String, fallbackSymbol: String = ""): String {
        val base = rawTicker.ifBlank { fallbackSymbol }
            .trim()
            .uppercase()
            .removePrefix("NSE:")
            .removePrefix("BSE:")
            .removeSuffix(".NS")
            .removeSuffix(".BO")
            .trim()
        return base
    }

    fun normalizeCompanyKey(rawCompanyName: String): String {
        val cleaned = rawCompanyName.trim()
            .lowercase()
            .replace("&", " and ")
            .replace(legalSuffixRegex, " ")
            .replace(nonAlnumRegex, "")
        return if (cleaned.length >= 6) cleaned else ""
    }

    fun preferExchangeRank(exchange: String, symbol: String): Int {
        val ex = exchange.trim().uppercase()
        return when {
            ex == "NSE" || symbol.endsWith(".NS", ignoreCase = true) -> 0
            ex == "BSE" || symbol.endsWith(".BO", ignoreCase = true) -> 1
            else -> 2
        }
    }

    fun deduplicateEntities(entities: Iterable<StockSnapshotEntity>): List<StockSnapshotEntity> {
        val list = entities as? List<StockSnapshotEntity> ?: entities.toList()
        if (list.size <= 1) return list
        val ordered = list.sortedWith(
            compareBy<StockSnapshotEntity>(
                { preferExchangeRank(it.exchange, it.symbol) },
                { it.symbol.trim().uppercase() },
                { normalizeTicker(it.ticker, it.symbol) }
            )
        )
        val result = ArrayList<StockSnapshotEntity>(list.size)
        val seenSymbols = HashSet<String>(list.size * 2)
        val seenTickers = HashSet<String>(list.size * 2)
        val seenCompanyToExchange = HashMap<String, StockSnapshotEntity>(list.size * 2)

        for (entity in ordered) {
            val sym = entity.symbol.trim().uppercase()
            if (!seenSymbols.add(sym)) continue

            val ticker = normalizeTicker(entity.ticker, sym)
            if (ticker.isNotEmpty() && !seenTickers.add(ticker)) {
                continue
            }

            val companyKey = normalizeCompanyKey(entity.companyName)
            if (companyKey.isNotEmpty()) {
                val prev = seenCompanyToExchange[companyKey]
                if (prev != null) {
                    val prevIsNse = preferExchangeRank(prev.exchange, prev.symbol) == 0
                    val currIsBse = preferExchangeRank(entity.exchange, entity.symbol) == 1
                    val currIsNumericBse = currIsBse && ticker.all { it.isDigit() }
                    if (prevIsNse && (currIsBse || currIsNumericBse)) {
                        continue
                    }
                    if (prev.exchange.equals(entity.exchange, ignoreCase = true) &&
                        ticker.all { it.isDigit() }
                    ) {
                        continue
                    }
                } else {
                    seenCompanyToExchange[companyKey] = entity
                }
            }
            result.add(entity)
        }
        return result
    }

    fun deduplicateDomainStocks(stocks: Iterable<IntradayStock>): List<IntradayStock> {
        val list = stocks as? List<IntradayStock> ?: stocks.toList()
        if (list.size <= 1) return list
        val ordered = list.sortedWith(
            compareBy<IntradayStock>(
                { preferExchangeRank(it.metadata.exchange, it.metadata.symbol) },
                { it.metadata.symbol.trim().uppercase() },
                { normalizeTicker(it.metadata.ticker, it.metadata.symbol) }
            )
        )
        val result = ArrayList<IntradayStock>(list.size)
        val seenSymbols = HashSet<String>(list.size * 2)
        val seenTickers = HashSet<String>(list.size * 2)
        val seenCompany = HashMap<String, IntradayStock>(list.size * 2)

        for (stock in ordered) {
            val sym = stock.metadata.symbol.trim().uppercase()
            if (!seenSymbols.add(sym)) continue

            val ticker = normalizeTicker(stock.metadata.ticker, sym)
            if (ticker.isNotEmpty() && !seenTickers.add(ticker)) continue

            val companyKey = normalizeCompanyKey(stock.metadata.companyName)
            if (companyKey.isNotEmpty()) {
                val prev = seenCompany[companyKey]
                if (prev != null) {
                    val prevIsNse = preferExchangeRank(prev.metadata.exchange, prev.metadata.symbol) == 0
                    val currIsBse = preferExchangeRank(stock.metadata.exchange, stock.metadata.symbol) == 1
                    if (prevIsNse && currIsBse) continue
                } else {
                    seenCompany[companyKey] = stock
                }
            }
            result.add(stock)
        }
        return result
    }
}
