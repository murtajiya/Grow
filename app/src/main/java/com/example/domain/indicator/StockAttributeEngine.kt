package com.example.domain.indicator

import java.util.Locale

/**
 * Pure local attribute tag & Sector/Industry leadership engine for Screener, Master Quality
 * Screener, Dynamic Setups, Portfolio, Watchlist, and Peer Comparison (0 extra network calls).
 */
enum class ScreenerAttributeFilter(val label: String, val tagLabel: String? = null) {
    ALL("All"),
    TOT_70_PLUS("OSS ≥ 70"),
    SECTOR_LEADER("Sector Leader", "Sector Leader"),
    INDUSTRY_LEADER("Industry Leader", "Industry Leader"),
    SECTOR_TOP_3("Sector Top 3", "Sector Top 3"),
    INDUSTRY_TOP_3("Industry Top 3", "Industry Top 3"),
    SECTOR_MOMENTUM_LEADER("Sector Mom Leader", "Sector Momentum Leader"),
    INDUSTRY_MOMENTUM_LEADER("Industry Mom Leader", "Industry Momentum Leader"),
    TOP_GROWTH("Top Growth", "Top Growth"),
    PE_QUALITY("PE Quality", "PE Quality"),
    PB_QUALITY("PB Quality", "PB Quality"),
    MARGIN_UP("Margin↑", "Margin↑"),
    ROE_ROCE_HIGH("ROE/ROCE High"),
    SS_ACCUMULATION("SS Accumulation", "SS Accumulation"),
    INSTITUTIONAL_BUYING("Institutional Buying", "Institutional Buying"),
    MOMENTUM_UP("Momentum↑", "Momentum↑"),
    BREAKOUT("Breakout", "Breakout"),
    LIMITED_HISTORY("New Listing", "New Listing / Limited History")
}

data class AttributeInput(
    val symbol: String,
    val sector: String,
    val tot: Int?,
    val fs: Int,
    val ts: Int,
    val rs: Int?,
    val ss: Int?,
    val fPct: Double?,
    val yoyGrowthPct: Double?,
    val peRatio: Double?,
    val pbRatio: Double?,
    val roePct: Double?,
    val rocePct: Double?,
    val marginDeltaPct: Double?,
    val industry: String = sector,
    val mas: Int? = null,
    val coveragePct: Int = 100,
    val isLimitedHistory: Boolean = false
)

object StockAttributeEngine {

    val ALL_ATTRIBUTE_TAGS: List<String> = listOf(
        "Sector Leader",
        "Industry Leader",
        "Sector Top 3",
        "Industry Top 3",
        "Sector Momentum Leader",
        "Industry Momentum Leader",
        "Top Growth",
        "PE Quality",
        "PB Quality",
        "Margin↑",
        "ROE High",
        "ROCE High",
        "SS Accumulation",
        "Institutional Buying",
        "Momentum↑",
        "Breakout",
        "OSS ≥ 70",
        "New Listing / Limited History"
    )

    val LEADERSHIP_ONLY_TAGS: Set<String> = setOf(
        "Sector Leader",
        "Industry Leader",
        "Sector Top 3",
        "Industry Top 3",
        "Sector Momentum Leader",
        "Industry Momentum Leader"
    )

    @Volatile
    private var cachedTagsBySymbol: Map<String, List<String>> = emptyMap()

    fun publishCachedTags(tagsBySymbol: Map<String, List<String>>) {
        if (tagsBySymbol.isNotEmpty()) {
            cachedTagsBySymbol = tagsBySymbol
        }
    }

    fun resolveCachedTags(symbol: String): List<String>? =
        cachedTagsBySymbol[symbol.trim().uppercase(Locale.US)]

    fun matchesAttributeTag(
        tag: String,
        ossScore: Int?,
        cachedTagsLower: Set<String>
    ): Boolean {
        val norm = tag.trim()
        if (norm.isEmpty()) return false
        if (norm.equals("OSS ≥ 70", ignoreCase = true) || norm.equals("OSS >= 70", ignoreCase = true)) {
            return ossScore != null && ossScore >= 70
        }
        return norm.lowercase(Locale.US) in cachedTagsLower
    }

    fun resolveLeadershipLabel(symbol: String, sector: String?): String {
        if (sector.isNullOrBlank() || sector.equals("N/A", ignoreCase = true)) return "N/A"
        val tags = resolveCachedTags(symbol).orEmpty()
        return when {
            tags.contains("Sector Leader") && tags.contains("Industry Leader") -> "Sec/Ind #1"
            tags.contains("Sector Leader") -> "Sec #1"
            tags.contains("Industry Leader") -> "Ind #1"
            tags.contains("Sector Momentum Leader") -> "Sec Mom #1"
            tags.contains("Industry Momentum Leader") -> "Ind Mom #1"
            tags.contains("Sector Top 3") -> "Sec Top 3"
            tags.contains("Industry Top 3") -> "Ind Top 3"
            else -> "N/A"
        }
    }

    private fun medianOf(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /**
     * Composite leadership score combining Relative Strength, overall OSS peer ranking,
     * and Momentum (`TS` / `MAS`). Never ranks strictly on daily price change (`D%`).
     */
    private fun compositeLeadershipScore(row: AttributeInput): Double {
        var sum = 0.0
        var w = 0.0
        row.tot?.let { sum += it * 0.45; w += 0.45 }
        row.rs?.let { sum += it * 0.25; w += 0.25 }
        sum += row.ts * 0.20; w += 0.20
        row.mas?.let { sum += it * 0.10; w += 0.10 }
        return if (w > 0.0) sum / w else 0.0
    }

    /**
     * Composite momentum leadership score using `TS`, `RS`, and `MAS` (never daily `D%`).
     */
    private fun compositeMomentumScore(row: AttributeInput): Double {
        var sum = 0.0
        var w = 0.0
        sum += row.ts * 0.50; w += 0.50
        row.rs?.let { sum += it * 0.30; w += 0.30 }
        row.mas?.let { sum += it * 0.20; w += 0.20 }
        return if (w > 0.0) sum / w else 0.0
    }

    /**
     * Computes crisp verdict, leadership, and attribute tags per symbol from cached metrics only,
     * comparing each stock against its sector & industry peer groups using RS, relative performance,
     * momentum, and OSS ranking (respecting minimum ranking coverage so sparse IPOs are never
     * falsely ranked as #1 or penalized as zero).
     */
    fun computeTagsBySymbol(
        inputs: List<AttributeInput>,
        minRankingCoveragePct: Int = UnifiedScoreEngine.getCoveragePolicy().minCoverageForRankingPct
    ): Map<String, List<String>> {
        if (inputs.isEmpty()) return emptyMap()

        val result = HashMap<String, MutableList<String>>(inputs.size)
        for (row in inputs) {
            result[row.symbol.trim().uppercase(Locale.US)] = ArrayList(6)
        }

        val bySector = inputs.groupBy {
            it.sector.trim().uppercase(Locale.US).takeIf { s -> s.isNotEmpty() && s != "N/A" } ?: "UNCLASSIFIED"
        }

        for ((sectorKey, group) in bySector) {
            if (sectorKey != "UNCLASSIFIED" && group.size >= 2) {
                val eligible = group.filter { it.coveragePct >= minRankingCoveragePct && (it.tot ?: 0) >= 45 }
                val ranked = eligible.sortedByDescending { compositeLeadershipScore(it) }
                ranked.firstOrNull()?.let { leader ->
                    result[leader.symbol.trim().uppercase(Locale.US)]?.add("Sector Leader")
                }
                ranked.take(3).forEach { top3 ->
                    result[top3.symbol.trim().uppercase(Locale.US)]?.add("Sector Top 3")
                }

                val momLeader = group
                    .filter { it.coveragePct >= minRankingCoveragePct && (it.rs != null || it.mas != null) }
                    .maxByOrNull { compositeMomentumScore(it) }
                momLeader?.let {
                    result[it.symbol.trim().uppercase(Locale.US)]?.add("Sector Momentum Leader")
                }
            }

            // Industry peer ranking (falls back to sector group only when sector is classified)
            val byIndustry = group.groupBy {
                it.industry.trim().uppercase(Locale.US).takeIf { s -> s.isNotEmpty() && s != "N/A" } ?: sectorKey
            }
            for ((indKey, indGroup) in byIndustry) {
                if (indKey != "UNCLASSIFIED" && indGroup.size >= 2) {
                    val indEligible = indGroup.filter { it.coveragePct >= minRankingCoveragePct && (it.tot ?: 0) >= 45 }
                    val indRanked = indEligible.sortedByDescending { compositeLeadershipScore(it) }
                    indRanked.firstOrNull()?.let { leader ->
                        result[leader.symbol.trim().uppercase(Locale.US)]?.add("Industry Leader")
                    }
                    indRanked.take(3).forEach { top3 ->
                        result[top3.symbol.trim().uppercase(Locale.US)]?.add("Industry Top 3")
                    }
                    val indMomLeader = indGroup
                        .filter { it.coveragePct >= minRankingCoveragePct && (it.rs != null || it.mas != null) }
                        .maxByOrNull { compositeMomentumScore(it) }
                    indMomLeader?.let {
                        result[it.symbol.trim().uppercase(Locale.US)]?.add("Industry Momentum Leader")
                    }
                }
            }

            val medianPe = medianOf(group.mapNotNull { it.peRatio?.takeIf { v -> v.isFinite() && v > 0.0 && v != 22.0 && v < 400.0 } })
            val medianPb = medianOf(group.mapNotNull { it.pbRatio?.takeIf { v -> v.isFinite() && v > 0.0 && v < 80.0 } })
            val medianRoe = medianOf(group.mapNotNull { it.roePct?.takeIf { v -> v.isFinite() && v != 0.0 && v != 14.0 && v > -100.0 && v < 200.0 } })
            val medianRoce = medianOf(group.mapNotNull { it.rocePct?.takeIf { v -> v.isFinite() && v > -100.0 && v < 200.0 } })

            val growthSorted = group.mapNotNull { it.yoyGrowthPct?.takeIf { g -> g.isFinite() } }.sortedDescending()
            val topGrowthThreshold = growthSorted.getOrNull((growthSorted.size / 4).coerceAtMost(growthSorted.lastIndex))
                ?.coerceAtLeast(10.0)

            for (row in group) {
                val normSym = row.symbol.trim().uppercase(Locale.US)
                val tags = result[normSym] ?: continue
                if (row.isLimitedHistory) {
                    tags.add("New Listing / Limited History")
                }
                if (topGrowthThreshold != null && row.yoyGrowthPct != null && row.yoyGrowthPct >= topGrowthThreshold) {
                    tags.add("Top Growth")
                }
                if (medianPe != null && row.peRatio != null && row.peRatio <= medianPe * 0.90 && row.fs >= 60) {
                    tags.add("PE Quality")
                }
                if (medianPb != null && row.pbRatio != null && row.pbRatio <= medianPb * 0.90 && row.fs >= 60) {
                    tags.add("PB Quality")
                }
                if (row.marginDeltaPct != null && row.marginDeltaPct >= 0.5) {
                    tags.add("Margin↑")
                }
                if (row.rocePct != null && row.rocePct >= 20.0 && (medianRoce == null || row.rocePct >= medianRoce)) {
                    tags.add("ROCE High")
                } else if (row.roePct != null && row.roePct >= 18.0 && (medianRoe == null || row.roePct >= medianRoe)) {
                    tags.add("ROE High")
                }
                if ((row.ss ?: 0) >= 80 && (row.fPct ?: 0.0) > 0.0) {
                    tags.add("SS Accumulation")
                }
                if ((row.ss ?: 0) >= 80 && (row.fPct ?: 0.0) >= 0.25) {
                    tags.add("Institutional Buying")
                }
                if (row.ts >= 65 && (row.rs ?: 0) >= 65) {
                    tags.add("Momentum↑")
                }
                if (row.ts >= 75 && (row.rs ?: 0) >= 70) {
                    tags.add("Breakout")
                }
            }
        }
        return result
    }

    fun matchesFilter(
        filter: ScreenerAttributeFilter,
        tot: Int?,
        tags: List<String>
    ): Boolean = when (filter) {
        ScreenerAttributeFilter.ALL -> true
        ScreenerAttributeFilter.TOT_70_PLUS -> (tot ?: -1) >= 70
        ScreenerAttributeFilter.ROE_ROCE_HIGH -> tags.contains("ROE High") || tags.contains("ROCE High")
        else -> filter.tagLabel != null && tags.contains(filter.tagLabel)
    }
}
