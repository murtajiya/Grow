package com.example.domain.model

import java.util.Locale

/**
 * Centralized Layer-B indicator registry bridge shared by [ScreenerMetricCatalog],
 * [AstIndicatorCatalog], [ScreenerAstJson], [ScreenerAstMigration], and UI pickers.
 *
 * Keeps canonical keys, legacy migration mappings (e.g. `vg_1m..vg_1w` -> `vg_mtf`),
 * timeframe-capability rules, and tokenized alias search strictly in one place so
 * duplicate indicator entries cannot drift across screens or editors.
 */
object UnifiedIndicatorRegistry {

    const val CANONICAL_MVG_KEY: String = "mvg"
    const val CANONICAL_MVG_LABEL: String = "MVG (Master Volume Gainer)"
    const val CANONICAL_MVG_SHORT_LABEL: String = "MVG"
    const val CANONICAL_MVG_CATEGORY: String = "Volume Gainer"

    val MVG_ALIASES: List<String> = listOf(
        "mvg",
        "mvg score",
        "master volume gainer",
        "volume gainer",
        "buying pressure",
        "selling pressure",
        "pressure",
        "confidence",
        "vg",
        "vg mtf"
    )

    const val CANONICAL_VG_KEY: String = "vg_mtf"
    const val CANONICAL_VG_LABEL: String = "VG (Volume Gainer MTF)"
    const val CANONICAL_VG_SHORT_LABEL: String = "VG"
    const val CANONICAL_VG_CATEGORY: String = "Volume Gainer"

    val VG_ALIASES: List<String> = listOf(
        "vg",
        "vg score",
        "volume gainer",
        "volume gainer mtf",
        "vg mtf",
        "vg-mtf",
        "vg_1m",
        "vg_5m",
        "vg_10m",
        "vg_15m",
        "vg_30m",
        "vg_1h",
        "vg_1d",
        "vg_1w"
    )

    val LEGACY_VG_KEY_TO_TIMEFRAME: Map<String, PriceIndicatorTimeframe> = mapOf(
        "vg_1m" to PriceIndicatorTimeframe.M1,
        "vg_5m" to PriceIndicatorTimeframe.M5,
        "vg_10m" to PriceIndicatorTimeframe.M10,
        "vg_15m" to PriceIndicatorTimeframe.M15,
        "vg_30m" to PriceIndicatorTimeframe.M30,
        "vg_1h" to PriceIndicatorTimeframe.H1,
        "vg_1d" to PriceIndicatorTimeframe.D1,
        "vg_1w" to PriceIndicatorTimeframe.W1
    )

    val LEGACY_VG_KEY_TO_AST_TIMEFRAME: Map<String, AstTimeframe> = mapOf(
        "vg_1m" to AstTimeframe.M1,
        "vg_5m" to AstTimeframe.M5,
        "vg_10m" to AstTimeframe.M10,
        "vg_15m" to AstTimeframe.M15,
        "vg_30m" to AstTimeframe.M30,
        "vg_1h" to AstTimeframe.H1,
        "vg_1d" to AstTimeframe.DAILY,
        "vg_1w" to AstTimeframe.WEEKLY
    )

    val VG_SELECTABLE_TIMEFRAMES: List<PriceIndicatorTimeframe> = listOf(
        PriceIndicatorTimeframe.M1,
        PriceIndicatorTimeframe.M5,
        PriceIndicatorTimeframe.M10,
        PriceIndicatorTimeframe.M15,
        PriceIndicatorTimeframe.M30,
        PriceIndicatorTimeframe.H1,
        PriceIndicatorTimeframe.D1,
        PriceIndicatorTimeframe.W1
    )

    val VG_SELECTABLE_AST_TIMEFRAMES: List<AstTimeframe> = listOf(
        AstTimeframe.M1,
        AstTimeframe.M5,
        AstTimeframe.M10,
        AstTimeframe.M15,
        AstTimeframe.M30,
        AstTimeframe.H1,
        AstTimeframe.DAILY,
        AstTimeframe.WEEKLY
    )

    fun isVgKey(rawKey: String?): Boolean {
        val norm = rawKey?.trim()?.lowercase(Locale.US) ?: return false
        return norm == CANONICAL_VG_KEY || norm == "vg" || norm in LEGACY_VG_KEY_TO_TIMEFRAME
    }

    fun normalizeKey(rawKey: String): String {
        val norm = rawKey.trim().lowercase(Locale.US)
        return if (norm == "vg" || norm in LEGACY_VG_KEY_TO_TIMEFRAME) CANONICAL_VG_KEY else norm
    }

    fun resolveLegacyVgTimeframe(rawKey: String?): PriceIndicatorTimeframe? {
        val norm = rawKey?.trim()?.lowercase(Locale.US) ?: return null
        return LEGACY_VG_KEY_TO_TIMEFRAME[norm]
    }

    fun resolveLegacyVgAstTimeframe(rawKey: String?): AstTimeframe? {
        val norm = rawKey?.trim()?.lowercase(Locale.US) ?: return null
        return LEGACY_VG_KEY_TO_AST_TIMEFRAME[norm]
    }

    fun supportsTimeframeAndOffset(source: PriceIndicatorSource): Boolean =
        source == PriceIndicatorSource.MVG_SCORE ||
            source == PriceIndicatorSource.MVG_BULLISH ||
            source == PriceIndicatorSource.MVG_BEARISH ||
            source == PriceIndicatorSource.MVG_PRESSURE ||
            source == PriceIndicatorSource.MVG_CONFIDENCE ||
            source == PriceIndicatorSource.VG_MTF ||
            (!source.isScoreOrGlobal && source != PriceIndicatorSource.SINGLE)

    fun matchesSearchTokens(rawQuery: String, vararg fields: String): Boolean {
        val tokens = rawQuery.trim().lowercase(Locale.US)
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true
        val haystack = fields.joinToString(separator = " ") { it.lowercase(Locale.US) }
        return tokens.all { haystack.contains(it) }
    }

    /**
     * Non-destructively migrates legacy timeframe-specific operands (e.g. `vg_15m`)
     * into the single canonical configurable operand (`vg_mtf`, `timeframe = M15`).
     * Unrecognized or already-canonical operands are returned unchanged.
     */
    fun migrateLegacyOperand(operand: Operand): Operand {
        if (operand !is Operand.Indicator) return operand
        val norm = operand.key.trim().lowercase(Locale.US)
        val legacyAstTf = LEGACY_VG_KEY_TO_AST_TIMEFRAME[norm]
        return when {
            legacyAstTf != null -> operand.copy(
                key = CANONICAL_VG_KEY,
                timeframe = legacyAstTf,
                offset = operand.offset.coerceAtLeast(0),
                rangeMode = PriceIndicatorRangeMode.SINGLE
            )
            norm == "vg" -> operand.copy(
                key = CANONICAL_VG_KEY,
                timeframe = if (operand.timeframe == AstTimeframe.LATEST) AstTimeframe.M15 else operand.timeframe,
                offset = operand.offset.coerceAtLeast(0),
                rangeMode = PriceIndicatorRangeMode.SINGLE
            )
            else -> operand
        }
    }

    /**
     * Recursively migrates legacy indicator keys inside a [ScreenerNode] tree while preserving
     * IDs, operators, thresholds, group structure, and `legacyInstance` snapshots intact.
     */
    fun migrateLegacyNode(node: ScreenerNode, depth: Int = 0): ScreenerNode {
        if (depth > 16) return node
        return when (node) {
            is ScreenerNode.Rule -> {
                val nextLeft = migrateLegacyOperand(node.left)
                val nextRight = migrateLegacyOperand(node.right)
                if (nextLeft === node.left && nextRight === node.right) node
                else node.copy(left = nextLeft, right = nextRight)
            }
            is ScreenerNode.Group -> {
                var changed = false
                val nextChildren = node.children.map { child ->
                    val migrated = migrateLegacyNode(child, depth + 1)
                    if (migrated !== child) changed = true
                    migrated
                }
                if (changed) node.copy(children = nextChildren) else node
            }
        }
    }
}
