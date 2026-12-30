package com.example.domain.indicator

import java.util.Locale

/**
 * Pure local attribute tag & filter engine for Screener, Master Quality Screener,
 * Dynamic Setups, and Peer Comparison tables (0 extra network calls).
 */
enum class ScreenerAttributeFilter(val label: String, val tagLabel: String? = null) {
    ALL("All"),
    TOT_70_PLUS("TOT ≥ 70"),
    SECTOR_LEADER("Sector Leader", "Sector Leader"),
    TOP_GROWTH("Top Growth", "Top Growth"),
    PE_QUALITY("PE Quality", "PE Quality"),
    PB_QUALITY("PB Quality", "PB Quality"),
    MARGIN_UP("Margin↑", "Margin↑"),
    ROE_ROCE_HIGH("ROE/ROCE High"),
    SS_ACCUMULATION("SS Accumulation", "SS Accumulation"),
    MOMENTUM_UP("Momentum↑", "Momentum↑")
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
    val marginDeltaPct: Double?
)

object StockAttributeEngine {

    val ALL_ATTRIBUTE_TAGS: List<String> = listOf(
        "Sector Leader",
        "Top Growth",
        "PE Quality",
        "PB Quality",
        "Margin↑",
        "ROE High",
        "ROCE High",
        "SS Accumulation",
        "Momentum↑"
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

    private fun medianOf(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /**
     * Computes up to 2 crisp verdict/attribute tags per symbol from cached metrics only,
     * comparing each stock against its sector peers where applicable.
     */
    fun computeTagsBySymbol(inputs: List<AttributeInput>): Map<String, List<String>> {
        if (inputs.isEmpty()) return emptyMap()

        val bySector = inputs.groupBy { it.sector.trim().uppercase(Locale.US).ifBlank { "GENERAL" } }
        val result = HashMap<String, List<String>>(inputs.size)

        for ((_, group) in bySector) {
            val leaderSym = group
                .filter { (it.tot ?: 0) >= 50 }
                .maxByOrNull { it.tot ?: -1 }
                ?.symbol
                ?.trim()
                ?.uppercase(Locale.US)

            val medianPe = medianOf(group.mapNotNull { it.peRatio?.takeIf { v -> v.isFinite() && v > 0.0 && v != 22.0 && v < 400.0 } })
            val medianPb = medianOf(group.mapNotNull { it.pbRatio?.takeIf { v -> v.isFinite() && v > 0.0 && v < 80.0 } })
            val medianRoe = medianOf(group.mapNotNull { it.roePct?.takeIf { v -> v.isFinite() && v != 0.0 && v != 14.0 && v > -100.0 && v < 200.0 } })
            val medianRoce = medianOf(group.mapNotNull { it.rocePct?.takeIf { v -> v.isFinite() && v > -100.0 && v < 200.0 } })

            val growthSorted = group.mapNotNull { it.yoyGrowthPct?.takeIf { g -> g.isFinite() } }.sortedDescending()
            val topGrowthThreshold = growthSorted.getOrNull((growthSorted.size / 4).coerceAtMost(growthSorted.lastIndex))
                ?.coerceAtLeast(10.0)

            for (row in group) {
                val normSym = row.symbol.trim().uppercase(Locale.US)
                val tags = ArrayList<String>(4)
                if (leaderSym != null && normSym == leaderSym) {
                    tags.add("Sector Leader")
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
                if (row.ts >= 65 && (row.rs ?: 0) >= 65) {
                    tags.add("Momentum↑")
                }
                result[normSym] = tags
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
