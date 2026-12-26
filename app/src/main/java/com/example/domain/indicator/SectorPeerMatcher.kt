package com.example.domain.indicator

import com.example.domain.model.IntradayStock
import java.util.Locale

/**
 * Normalizes noisy exchange/provider sector strings (e.g. `"Basic Materials"`, `"Specialty Chemicals"`,
 * `"Financial Services"`, `"NBFC"`, `"Housing Finance"`) into canonical parent sector buckets so
 * Peer Comparison reliably finds 5–8 genuine same-sector peers from the full cached NSE universe.
 */
object SectorPeerMatcher {

    private data class SectorFamily(
        val canonicalName: String,
        val keywords: List<String>
    )

    private val sectorFamilies = listOf(
        SectorFamily(
            canonicalName = "MATERIALS",
            keywords = listOf(
                "basic material", "material", "specialty chemical", "chemical", "agrochem",
                "fertiliz", "polymer", "plastic", "paint", "cement", "paper", "glass",
                "packaging", "petrochem", "rubber", "mineral", "graphite", "carbon",
                "dyes", "pigment", "adhesive", "coatings", "pesticide", "soda ash", "alkali"
            )
        ),
        SectorFamily(
            canonicalName = "FINANCE",
            keywords = listOf(
                "financial service", "financial", "finance", "nbfc", "housing finance",
                "lending", "microfinance", "insurance", "broking", "brokerage",
                "capital market", "asset management", "amc", "fintech", "credit",
                "wealth", "depositor", "leasing", "investment", "exchange", "bank"
            )
        ),
        SectorFamily(
            canonicalName = "IT",
            keywords = listOf(
                "information technology", "it services", "software", "computer",
                "tech service", "saas", "bpo", "kpo", "digital", "data center",
                "cybersecurity", "cloud", "internet", "e-commerce", "it -"
            )
        ),
        SectorFamily(
            canonicalName = "PHARMA & HEALTHCARE",
            keywords = listOf(
                "pharma", "healthcare", "health care", "hospital", "diagnostic",
                "drug", "biotech", "medical", "life science", "api", "formulation",
                "pathology", "clinic", "healthcare service"
            )
        ),
        SectorFamily(
            canonicalName = "AUTO",
            keywords = listOf(
                "automobile", "auto component", "auto ancillary", "automotive",
                "auto ", "tyre", "tire", "tractor", "two wheeler", "three wheeler",
                "commercial vehicle", "passenger vehicle", "ev ", "battery", "engine"
            )
        ),
        SectorFamily(
            canonicalName = "METALS & MINING",
            keywords = listOf(
                "metal", "steel", "aluminium", "aluminum", "copper", "zinc",
                "iron", "mining", "alloy", "ferro", "coal", "lead", "nickel", "tin"
            )
        ),
        SectorFamily(
            canonicalName = "ENERGY & POWER",
            keywords = listOf(
                "energy", "power", "oil", "gas", "petroleum", "refiner", "utilit",
                "solar", "wind", "renewable", "grid", "transmission", "thermal",
                "hydro", "fuel", "lng", "cng", "lpg", "electricity"
            )
        ),
        SectorFamily(
            canonicalName = "FMCG & CONSUMER",
            keywords = listOf(
                "fmcg", "consumer staple", "consumer goods", "food", "beverage",
                "personal care", "tobacco", "dairy", "packaged food", "household",
                "retail", "apparel", "textile", "garment", "footwear", "jewell",
                "consumer durable", "appliance", "consumer discretionary",
                "electronics", "qsr", "restaurant", "hotel", "hospitality", "tourism",
                "sugar", "edible oil", "tea", "coffee", "liquor", "spirits", "brewery"
            )
        ),
        SectorFamily(
            canonicalName = "INFRA & INDUSTRIALS",
            keywords = listOf(
                "infrastructure", "infra", "industrial", "engineering", "capital goods",
                "construction", "epc", "machinery", "electrical", "cable", "wire",
                "defence", "defense", "aerospace", "rail", "ship", "port", "logistic",
                "transport", "aviation", "airline", "pipe", "bearing", "pump", "valve",
                "compressor", "automation", "heavy equipment", "fastener", "ceramics",
                "sanitaryware", "plywood", "building material", "conglomerate"
            )
        ),
        SectorFamily(
            canonicalName = "REALTY",
            keywords = listOf(
                "realty", "real estate", "property", "developer", "reit", "housing dev"
            )
        ),
        SectorFamily(
            canonicalName = "TELECOM & MEDIA",
            keywords = listOf(
                "telecom", "communication", "media", "entertainment", "broadcast",
                "publishing", "advertising", "cable tv", "fiber", "tower", "music", "film"
            )
        )
    )

    /** Returns normalized lowercase alphanumeric sector label for case-insensitive matching. */
    fun normalizeSector(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .lowercase(Locale.US)
            .replace(Regex("\\s+"), " ")
            .removeSuffix(" sector")
            .trim()
    }

    /** Maps a sector string to its canonical broad parent sector (e.g. `"Chemicals"` -> `"MATERIALS"`). */
    fun canonicalParentSector(raw: String?): String? {
        val norm = normalizeSector(raw)
        if (norm.isBlank() || norm == "unknown" || norm == "other" || norm == "n/a") return null
        // Pad with spaces slightly for crisp token matching like "auto "
        val padded = "$norm "
        for (family in sectorFamilies) {
            if (family.canonicalName.lowercase(Locale.US) == norm) return family.canonicalName
            if (family.keywords.any { kw -> padded.contains(kw) }) {
                return family.canonicalName
            }
        }
        return norm.uppercase(Locale.US)
    }

    /** True if both sector labels share a close sub-sector keyword alias (e.g., `"Materials"` & `"Basic Materials"`). */
    fun isSectorAliasMatch(targetNorm: String, candidateNorm: String): Boolean {
        if (targetNorm.isBlank() || candidateNorm.isBlank()) return false
        if (targetNorm == candidateNorm) return true
        if (targetNorm.length >= 4 && candidateNorm.contains(targetNorm)) return true
        if (candidateNorm.length >= 4 && targetNorm.contains(candidateNorm)) return true
        val tParent = canonicalParentSector(targetNorm)
        val cParent = canonicalParentSector(candidateNorm)
        return tParent != null && tParent == cParent
    }

    /**
     * Selects up to [maxPeers] genuine peer stocks (plus [target]) from the FULL universe:
     * 1. Exact normalized sector match
     * 2. Alias / sub-industry match if exact matches < [minPreferredPeers]
     * 3. Broader canonical parent sector fallback if still < [maxPeers]
     * Always includes [target] so the card never goes completely blank.
     */
    fun selectPeers(
        target: IntradayStock,
        targetSectorOverride: String? = null,
        fullUniverse: List<IntradayStock>,
        maxPeers: Int = 8,
        minPreferredPeers: Int = 3
    ): List<IntradayStock> {
        val effectiveSector = targetSectorOverride?.takeIf {
            it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) && !it.equals("Other", ignoreCase = true)
        } ?: target.metadata.sector
        val targetNorm = normalizeSector(effectiveSector)
        val targetParent = canonicalParentSector(effectiveSector)

        if (targetNorm.isBlank() || targetParent == null || fullUniverse.isEmpty()) {
            return listOf(target)
        }

        val deduped = ExchangeDeduplicator.deduplicateDomainStocks(fullUniverse)
        val currentTicker = ExchangeDeduplicator.normalizeTicker(target.metadata.ticker, target.metadata.symbol)
        val currentCompany = ExchangeDeduplicator.normalizeCompanyKey(target.metadata.companyName)

        val eligible = deduped.filter { candidate ->
            val sameSymbol = candidate.metadata.symbol.equals(target.metadata.symbol, ignoreCase = true)
            val sameTicker = ExchangeDeduplicator.normalizeTicker(
                candidate.metadata.ticker,
                candidate.metadata.symbol
            ) == currentTicker
            val candCompany = ExchangeDeduplicator.normalizeCompanyKey(candidate.metadata.companyName)
            val sameCompany = currentCompany.isNotBlank() && candCompany == currentCompany
            !sameSymbol && !sameTicker && !sameCompany
        }

        val exactMatches = ArrayList<IntradayStock>()
        val aliasMatches = ArrayList<IntradayStock>()
        val parentMatches = ArrayList<IntradayStock>()

        for (candidate in eligible) {
            val candNorm = normalizeSector(candidate.metadata.sector)
            if (candNorm.isBlank() || candNorm == "unknown" || candNorm == "other") continue
            when {
                candNorm == targetNorm -> exactMatches.add(candidate)
                candNorm.contains(targetNorm) || targetNorm.contains(candNorm) -> aliasMatches.add(candidate)
                canonicalParentSector(candNorm) == targetParent -> parentMatches.add(candidate)
            }
        }

        val byMcapDesc = compareByDescending<IntradayStock> { it.metadata.marketCapCr }
            .thenBy { it.metadata.ticker }

        val picked = LinkedHashMap<String, IntradayStock>(maxPeers)
        fun addUpToLimit(list: List<IntradayStock>) {
            if (picked.size >= maxPeers) return
            for (cand in list.sortedWith(byMcapDesc)) {
                if (picked.size >= maxPeers) break
                val key = ExchangeDeduplicator.normalizeTicker(cand.metadata.ticker, cand.metadata.symbol)
                if (key !in picked) {
                    picked[key] = cand
                }
            }
        }

        // 1. Exact sector matches first
        addUpToLimit(exactMatches)
        // 2. If fewer than minPreferredPeers exact peers, blend in close alias/sub-industry matches
        if (picked.size < minPreferredPeers) {
            addUpToLimit(aliasMatches)
        }
        // 3. Always top up from broader parent sector so card displays 5–8 peers whenever available
        if (picked.size < maxPeers) {
            addUpToLimit(aliasMatches)
            addUpToLimit(parentMatches)
        }

        return listOf(target) + picked.values.toList()
    }
}
