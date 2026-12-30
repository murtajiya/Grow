package com.example.domain.model

import androidx.compose.runtime.Immutable
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class AstMatchMode(val label: String, val shortLabel: String) {
    ALL("all", "ALL"),
    ANY("any", "ANY"),
    AT_LEAST_N("any N", "ANY N"),
    NONE("none", "NONE");

    fun toLegacyMatchMode(): ConditionMatchMode = when (this) {
        ALL -> ConditionMatchMode.ALL
        ANY -> ConditionMatchMode.ANY
        AT_LEAST_N -> ConditionMatchMode.AT_LEAST_N
        NONE -> ConditionMatchMode.ALL
    }

    companion object {
        fun fromLegacy(mode: ConditionMatchMode): AstMatchMode = when (mode) {
            ConditionMatchMode.ALL -> ALL
            ConditionMatchMode.ANY -> ANY
            ConditionMatchMode.AT_LEAST_N -> AT_LEAST_N
        }
    }
}

@Serializable
enum class CompareOp(val symbol: String, val label: String) {
    GT(">", "Greater than"),
    GTE(">=", "Greater than or equal"),
    LT("<", "Less than"),
    LTE("<=", "Less than or equal"),
    EQ("==", "Equals"),
    NEQ("!=", "Not equals"),
    CROSSES_ABOVE("↗", "Crosses above"),
    CROSSES_BELOW("↘", "Crosses below")
}

@Serializable
enum class AstTimeframe(val label: String, val shortLabel: String) {
    M1("1m", "1m"),
    M5("5m", "5m"),
    M10("10m", "10m"),
    M15("15m", "15m"),
    M30("30m", "30m"),
    H1("1h", "1h"),
    DAILY("Daily", "1D"),
    WEEKLY("Weekly", "1W"),
    LATEST("Latest", "Live");

    fun toChartTimeframe(): ChartTimeframe? = when (this) {
        M1 -> ChartTimeframe.M1
        M5 -> ChartTimeframe.M5
        M10 -> ChartTimeframe.M10
        M15 -> ChartTimeframe.M15
        M30 -> ChartTimeframe.M30
        H1 -> ChartTimeframe.H1
        DAILY -> ChartTimeframe.D1
        WEEKLY -> ChartTimeframe.W1
        LATEST -> null
    }

    fun toPriceIndicatorTimeframe(): PriceIndicatorTimeframe = when (this) {
        M1 -> PriceIndicatorTimeframe.M1
        M5 -> PriceIndicatorTimeframe.M5
        M10 -> PriceIndicatorTimeframe.M10
        M15 -> PriceIndicatorTimeframe.M15
        M30 -> PriceIndicatorTimeframe.M30
        H1 -> PriceIndicatorTimeframe.H1
        DAILY -> PriceIndicatorTimeframe.D1
        WEEKLY -> PriceIndicatorTimeframe.W1
        LATEST -> PriceIndicatorTimeframe.D1
    }

    companion object {
        val selectableChartTimeframes: List<AstTimeframe> = listOf(
            M1, M5, M10, M15, M30, H1, DAILY, WEEKLY, LATEST
        )
    }
}

@Immutable
@Serializable
sealed class Operand {
    @Immutable
    @Serializable
    @SerialName("constant")
    data class Constant(val value: Double) : Operand()

    @Immutable
    @Serializable
    @SerialName("indicator")
    data class Indicator(
        val timeframe: AstTimeframe = AstTimeframe.DAILY,
        val offset: Int = 0,
        val key: String,
        val params: List<Double> = emptyList()
    ) : Operand()

    @Immutable
    @Serializable
    @SerialName("custom_formula")
    data class CustomFormula(
        val id: String,
        val displayName: String,
        val timeframe: AstTimeframe = AstTimeframe.DAILY,
        val expression: String
    ) : Operand()

    @Immutable
    @Serializable
    @SerialName("text_value")
    data class TextValue(val value: String) : Operand()

    fun displayText(includeTimeframe: Boolean = true): String = when (this) {
        is Constant -> formatAstNumber(value)
        is TextValue -> value.ifBlank { "Value" }
        is Indicator -> {
            val baseLabel = AstIndicatorCatalog.labelForKey(key, params)
            if (!includeTimeframe) {
                baseLabel
            } else {
                val offsetPrefix = when {
                    timeframe == AstTimeframe.LATEST -> ""
                    offset <= 0 -> "(0) "
                    else -> "(-$offset) "
                }
                val tfPrefix = if (timeframe != AstTimeframe.LATEST) "${timeframe.label} " else ""
                "$offsetPrefix$tfPrefix$baseLabel".trim()
            }
        }
        is CustomFormula -> {
            val tfPrefix = if (includeTimeframe) "${timeframe.label} " else ""
            "$tfPrefix$displayName".trim()
        }
    }
}

@Immutable
@Serializable
sealed class ScreenerNode {
    abstract val id: String
    abstract val isActive: Boolean

    @Immutable
    @Serializable
    @SerialName("group")
    data class Group(
        override val id: String,
        val label: String = "",
        val matchMode: AstMatchMode = AstMatchMode.ALL,
        val minMatches: Int = 1,
        override val isActive: Boolean = true,
        val isExpanded: Boolean = true,
        val children: List<ScreenerNode> = emptyList()
    ) : ScreenerNode()

    @Immutable
    @Serializable
    @SerialName("rule")
    data class Rule(
        override val id: String,
        override val isActive: Boolean = true,
        val left: Operand,
        val operator: CompareOp,
        val right: Operand,
        val legacyInstance: ScreenerConditionInstance? = null
    ) : ScreenerNode()
}

data class AstIndicatorMeta(
    val key: String,
    val label: String,
    val category: String = "Indicators",
    val defaultParams: List<Double> = emptyList(),
    val defaultTimeframe: AstTimeframe = AstTimeframe.DAILY,
    val supportsOffset: Boolean = true,
    val defaultThreshold: Double = 60.0,
    val isText: Boolean = false
)

object AstIndicatorCatalog {
    val items: List<AstIndicatorMeta> = listOf(
        // ── Unified Scores & Metrics ────────────────────────────────────────────────
        AstIndicatorMeta("tot", "TOT (Total Score)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 70.0),
        AstIndicatorMeta("ts", "TS (Technical Score)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("mas", "MAS (Moving Avg Score)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("fs", "FS (Fundamental Score)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("ms", "MS (Margin Score)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("rs", "RS (Relative Strength)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("ss", "SS (Shareholding Score)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("f_pct", "F% (P+F+D QoQ %)", category = "Scores", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),

        // ── Multi-Period Returns (RS) ───────────────────────────────────────────────
        AstIndicatorMeta("return_1d", "RS 1D (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),
        AstIndicatorMeta("return_1w", "RS 1W (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),
        AstIndicatorMeta("return_1m", "RS 1M (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),
        AstIndicatorMeta("return_3m", "RS 3M (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),
        AstIndicatorMeta("return_6m", "RS 6M (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),
        AstIndicatorMeta("return_1y", "RS 1Y (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 10.0),
        AstIndicatorMeta("return_3y", "RS 3Y (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 20.0),
        AstIndicatorMeta("return_5y", "RS 5Y (%)", category = "Returns", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 30.0),

        // ── Volume Gainer Scores (8 Timeframes) ─────────────────────────────────────
        AstIndicatorMeta("vg_1m", "VG Score (1m)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_5m", "VG Score (5m)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_10m", "VG Score (10m)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_15m", "VG Score (15m)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_30m", "VG Score (30m)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_1h", "VG Score (1h)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_1d", "VG Score (1D)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),
        AstIndicatorMeta("vg_1w", "VG Score (1W)", category = "Volume Gainer", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 60.0),

        // ── Price, Volume & Technicals ──────────────────────────────────────────────
        AstIndicatorMeta("open", "Open", category = "Price", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("high", "High", category = "Price", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("low", "Low", category = "Price", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("close", "Close", category = "Price", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("ltp", "LTP", category = "Price", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 100.0),
        AstIndicatorMeta("volume", "Volume", category = "Volume", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100000.0),
        AstIndicatorMeta("vol_sma", "Vol SMA", category = "Volume", defaultParams = listOf(20.0), defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100000.0),
        AstIndicatorMeta("change_pct", "% Change", category = "Price", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 0.0),
        AstIndicatorMeta("down_52w_high", "Down from 52W High (%)", category = "Price", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 10.0),
        AstIndicatorMeta("up_52w_low", "Up from 52W Low (%)", category = "Price", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 20.0),
        AstIndicatorMeta("rsi", "RSI", category = "Technicals", defaultParams = listOf(14.0), defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 55.0),
        AstIndicatorMeta("macd", "MACD", category = "Technicals", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 0.0),
        AstIndicatorMeta("ema", "EMA", category = "Technicals", defaultParams = listOf(20.0), defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("sma", "SMA", category = "Technicals", defaultParams = listOf(20.0), defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("supertrend", "Supertrend", category = "Technicals", defaultTimeframe = AstTimeframe.DAILY, defaultThreshold = 100.0),
        AstIndicatorMeta("vwap", "VWAP", category = "Technicals", defaultTimeframe = AstTimeframe.M15, supportsOffset = false, defaultThreshold = 100.0),

        // ── Fundamentals & Metadata ─────────────────────────────────────────────────
        AstIndicatorMeta("market_cap", "MarketCap", category = "Fundamentals", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 1000.0),
        AstIndicatorMeta("symbol", "Symbol", category = "Metadata", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, isText = true),
        AstIndicatorMeta("sector", "Sector", category = "Metadata", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, isText = true),
        AstIndicatorMeta("pe", "P/E", category = "Fundamentals", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 30.0),
        AstIndicatorMeta("roe", "ROE %", category = "Fundamentals", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 15.0),
        AstIndicatorMeta("opm", "OPM %", category = "Fundamentals", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 15.0),
        AstIndicatorMeta("npm", "NPM %", category = "Fundamentals", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 10.0),
        AstIndicatorMeta("ebitda", "EBITDA %", category = "Fundamentals", defaultTimeframe = AstTimeframe.LATEST, supportsOffset = false, defaultThreshold = 15.0)
    ).distinctBy { it.key }

    fun metaForKey(key: String): AstIndicatorMeta? =
        items.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }

    fun labelForKey(key: String, params: List<Double> = emptyList()): String {
        val norm = key.trim().lowercase()
        val raw = items.firstOrNull { it.key == norm }?.label ?: key
        val short = raw.substringBefore(" (")
        return if (params.isNotEmpty() && norm in setOf("ema", "sma", "rsi", "vol_sma")) {
            "$short(${formatAstNumber(params.first())})"
        } else {
            short
        }
    }
}

object AstCustomFormulaPresets {
    val PRICE_VOLUME_CR = Operand.CustomFormula(
        id = "preset_pv_cr",
        displayName = ">> [PV][₹]",
        timeframe = AstTimeframe.DAILY,
        expression = "(close * volume) / 10000000"
    )
    val CANDLE_RANGE_PCT = Operand.CustomFormula(
        id = "preset_range_pct",
        displayName = ">> [Range%]",
        timeframe = AstTimeframe.DAILY,
        expression = "((high - low) / close) * 100"
    )
    val CLOSE_POS_PCT = Operand.CustomFormula(
        id = "preset_close_pos",
        displayName = ">> [ClosePos%]",
        timeframe = AstTimeframe.DAILY,
        expression = "((close - low) / (high - low)) * 100"
    )
    val INTRADAY_BODY_PCT = Operand.CustomFormula(
        id = "preset_body_pct",
        displayName = ">> [Body%]",
        timeframe = AstTimeframe.DAILY,
        expression = "((close - open) / open) * 100"
    )

    val all: List<Operand.CustomFormula> = listOf(
        PRICE_VOLUME_CR,
        CANDLE_RANGE_PCT,
        CLOSE_POS_PCT,
        INTRADAY_BODY_PCT
    )
}

object ScreenerAstJson {
    val codec: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "nodeType"
    }

    fun encodeNode(node: ScreenerNode): String = codec.encodeToString(ScreenerNode.serializer(), node)

    fun decodeNodeOrNull(raw: String?): ScreenerNode? {
        if (raw.isNullOrBlank()) return null
        return runCatching { codec.decodeFromString(ScreenerNode.serializer(), raw) }.getOrNull()
    }

    fun encodeGroup(group: ScreenerNode.Group): String =
        codec.encodeToString(ScreenerNode.Group.serializer(), group)

    fun decodeGroupOrNull(raw: String?): ScreenerNode.Group? {
        if (raw.isNullOrBlank()) return null
        return runCatching { codec.decodeFromString(ScreenerNode.Group.serializer(), raw) }.getOrNull()
    }
}

object ScreenerAstClipboard {
    private val _serializedNode = MutableStateFlow<String?>(null)
    val serializedNode: StateFlow<String?> = _serializedNode.asStateFlow()

    fun copy(node: ScreenerNode) {
        val encoded = runCatching { ScreenerAstJson.encodeNode(node) }.getOrNull() ?: return
        _serializedNode.value = encoded
    }

    fun hasContent(): Boolean = !_serializedNode.value.isNullOrBlank()

    fun pasteClone(): ScreenerNode? {
        val raw = _serializedNode.value ?: return null
        val decoded = ScreenerAstJson.decodeNodeOrNull(raw) ?: return null
        return ScreenerAstTree.deepCloneWithNewIds(decoded)
    }

    fun clear() {
        _serializedNode.value = null
    }
}

object ScreenerAstTree {
    private const val MAX_TREE_DEPTH = 16
    private val idCounter = AtomicLong(1L)

    fun nextId(prefix: String = "ast"): String =
        "${prefix}_${System.currentTimeMillis()}_${idCounter.getAndIncrement()}_${UUID.randomUUID().toString().take(4)}"

    fun deepCloneWithNewIds(node: ScreenerNode): ScreenerNode = deepCloneWithNewIdsInternal(node, 0)

    private fun deepCloneWithNewIdsInternal(node: ScreenerNode, depth: Int): ScreenerNode = when (node) {
        is ScreenerNode.Group -> node.copy(
            id = nextId("grp"),
            children = if (depth >= MAX_TREE_DEPTH) emptyList() else node.children.map { deepCloneWithNewIdsInternal(it, depth + 1) }
        )
        is ScreenerNode.Rule -> node.copy(
            id = nextId("rule"),
            legacyInstance = node.legacyInstance?.copy(instanceId = nextId("inst"))
        )
    }

    fun updateGroupById(
        root: ScreenerNode.Group,
        targetId: String,
        transform: (ScreenerNode.Group) -> ScreenerNode.Group
    ): ScreenerNode.Group = updateGroupByIdInternal(root, targetId, transform, 0)

    private fun updateGroupByIdInternal(
        root: ScreenerNode.Group,
        targetId: String,
        transform: (ScreenerNode.Group) -> ScreenerNode.Group,
        depth: Int
    ): ScreenerNode.Group {
        if (root.id == targetId) return transform(root)
        if (depth >= MAX_TREE_DEPTH) return root
        val nextChildren = root.children.map { child ->
            if (child is ScreenerNode.Group) {
                updateGroupByIdInternal(child, targetId, transform, depth + 1)
            } else {
                child
            }
        }
        return if (nextChildren == root.children) root else root.copy(children = nextChildren)
    }

    fun updateNodeById(
        root: ScreenerNode.Group,
        targetId: String,
        transform: (ScreenerNode) -> ScreenerNode
    ): ScreenerNode.Group = updateNodeByIdInternal(root, targetId, transform, 0)

    private fun updateNodeByIdInternal(
        root: ScreenerNode.Group,
        targetId: String,
        transform: (ScreenerNode) -> ScreenerNode,
        depth: Int
    ): ScreenerNode.Group {
        if (root.id == targetId) {
            return (transform(root) as? ScreenerNode.Group) ?: root
        }
        if (depth >= MAX_TREE_DEPTH) return root
        var changed = false
        val nextChildren = root.children.map { child ->
            if (child.id == targetId) {
                changed = true
                transform(child)
            } else if (child is ScreenerNode.Group) {
                val updatedSub = updateNodeByIdInternal(child, targetId, transform, depth + 1)
                if (updatedSub !== child) changed = true
                updatedSub
            } else {
                child
            }
        }
        return if (changed) root.copy(children = nextChildren) else root
    }

    fun deleteChildById(root: ScreenerNode.Group, targetId: String): ScreenerNode.Group =
        deleteChildByIdInternal(root, targetId, 0)

    private fun deleteChildByIdInternal(root: ScreenerNode.Group, targetId: String, depth: Int): ScreenerNode.Group {
        if (root.id == targetId || depth >= MAX_TREE_DEPTH) return root
        var changed = false
        val nextChildren = ArrayList<ScreenerNode>(root.children.size)
        for (child in root.children) {
            if (child.id == targetId) {
                changed = true
                continue
            }
            if (child is ScreenerNode.Group) {
                val updatedSub = deleteChildByIdInternal(child, targetId, depth + 1)
                if (updatedSub !== child) changed = true
                nextChildren.add(updatedSub)
            } else {
                nextChildren.add(child)
            }
        }
        return if (changed) root.copy(children = nextChildren) else root
    }

    fun duplicateChildById(root: ScreenerNode.Group, targetId: String): ScreenerNode.Group =
        duplicateChildByIdInternal(root, targetId, 0)

    private fun duplicateChildByIdInternal(root: ScreenerNode.Group, targetId: String, depth: Int): ScreenerNode.Group {
        if (depth >= MAX_TREE_DEPTH) return root
        var changed = false
        val nextChildren = ArrayList<ScreenerNode>(root.children.size + 1)
        for (child in root.children) {
            if (child is ScreenerNode.Group && child.id != targetId) {
                val updatedSub = duplicateChildByIdInternal(child, targetId, depth + 1)
                if (updatedSub !== child) changed = true
                nextChildren.add(updatedSub)
            } else {
                nextChildren.add(child)
                if (child.id == targetId) {
                    nextChildren.add(deepCloneWithNewIdsInternal(child, depth + 1))
                    changed = true
                }
            }
        }
        return if (changed) root.copy(children = nextChildren) else root
    }

    fun insertChildInGroup(
        root: ScreenerNode.Group,
        targetGroupId: String,
        newChild: ScreenerNode
    ): ScreenerNode.Group = updateGroupById(root, targetGroupId) { g ->
        g.copy(isExpanded = true, children = g.children + newChild)
    }

    fun setAllExpanded(root: ScreenerNode.Group, expanded: Boolean): ScreenerNode.Group = root.copy(
        isExpanded = true, // Keep root expanded so the tree stays visible
        children = root.children.map { child ->
            if (child is ScreenerNode.Group) {
                setSubtreeExpanded(child, expanded, 1)
            } else {
                child
            }
        }
    )

    private fun setSubtreeExpanded(group: ScreenerNode.Group, expanded: Boolean, depth: Int): ScreenerNode.Group {
        if (depth >= MAX_TREE_DEPTH) return group.copy(isExpanded = expanded)
        return group.copy(
            isExpanded = expanded,
            children = group.children.map { child ->
                if (child is ScreenerNode.Group) setSubtreeExpanded(child, expanded, depth + 1) else child
            }
        )
    }

    fun countAllGroups(node: ScreenerNode.Group): Int = countAllGroupsInternal(node, 0)

    private fun countAllGroupsInternal(node: ScreenerNode.Group, depth: Int): Int =
        if (depth >= MAX_TREE_DEPTH) 1
        else 1 + node.children.filterIsInstance<ScreenerNode.Group>().sumOf { countAllGroupsInternal(it, depth + 1) }

    fun countAllRules(node: ScreenerNode.Group): Int = countAllRulesInternal(node, 0)

    private fun countAllRulesInternal(node: ScreenerNode.Group, depth: Int): Int {
        if (depth >= MAX_TREE_DEPTH) return 0
        return node.children.sumOf { child ->
            when (child) {
                is ScreenerNode.Rule -> 1
                is ScreenerNode.Group -> countAllRulesInternal(child, depth + 1)
            }
        }
    }

    fun countActiveRules(node: ScreenerNode.Group): Int = countActiveRulesInternal(node, 0)

    private fun countActiveRulesInternal(node: ScreenerNode.Group, depth: Int): Int {
        if (!node.isActive || depth >= MAX_TREE_DEPTH) return 0
        return node.children.sumOf { child ->
            when (child) {
                is ScreenerNode.Rule -> if (child.isActive) 1 else 0
                is ScreenerNode.Group -> countActiveRulesInternal(child, depth + 1)
            }
        }
    }

    fun anyActiveRuleMatching(
        node: ScreenerNode.Group,
        predicate: (ScreenerNode.Rule) -> Boolean
    ): Boolean = anyActiveRuleMatchingInternal(node, 0, predicate)

    private fun anyActiveRuleMatchingInternal(
        node: ScreenerNode.Group,
        depth: Int,
        predicate: (ScreenerNode.Rule) -> Boolean
    ): Boolean {
        if (!node.isActive || depth >= MAX_TREE_DEPTH) return false
        for (child in node.children) {
            val hit = when (child) {
                is ScreenerNode.Rule -> child.isActive && predicate(child)
                is ScreenerNode.Group -> anyActiveRuleMatchingInternal(child, depth + 1, predicate)
            }
            if (hit) return true
        }
        return false
    }

    fun areAllSubGroupsExpanded(root: ScreenerNode.Group): Boolean = areAllSubGroupsExpandedInternal(root, 0)

    private fun areAllSubGroupsExpandedInternal(root: ScreenerNode.Group, depth: Int): Boolean {
        if (depth >= MAX_TREE_DEPTH) return true
        val subs = root.children.filterIsInstance<ScreenerNode.Group>()
        if (subs.isEmpty()) return root.isExpanded
        return subs.all { it.isExpanded && areAllSubGroupsExpandedInternal(it, depth + 1) }
    }

    /**
     * Produces a best-effort flat [ScreenerFilterGroup] projection of top-level legacy children
     * so legacy badge/alert summaries stay synced without breaking existing screens.
     */
    fun toLegacyFilterGroupsSnapshot(root: ScreenerNode.Group): List<ScreenerFilterGroup> {
        val directRules = root.children.filterIsInstance<ScreenerNode.Rule>()
        val directGroups = root.children.filterIsInstance<ScreenerNode.Group>()
        if (directGroups.isEmpty()) {
            val instances = directRules.mapNotNull { it.legacyInstance?.copy(enabled = it.isActive) }
            if (instances.isEmpty()) return emptyList()
            return listOf(
                ScreenerFilterGroup(
                    groupId = root.id,
                    title = root.label.ifBlank { "Root Group" },
                    matchMode = root.matchMode.toLegacyMatchMode(),
                    minPassN = root.minMatches.coerceAtLeast(1),
                    conditions = instances,
                    enabled = root.isActive
                )
            )
        }
        val out = ArrayList<ScreenerFilterGroup>(directGroups.size + if (directRules.isNotEmpty()) 1 else 0)
        if (directRules.isNotEmpty()) {
            val instances = directRules.mapNotNull { it.legacyInstance?.copy(enabled = it.isActive) }
            if (instances.isNotEmpty()) {
                out.add(
                    ScreenerFilterGroup(
                        groupId = "${root.id}_direct",
                        title = root.label.ifBlank { "Base Filters" },
                        matchMode = ConditionMatchMode.ALL,
                        minPassN = 1,
                        conditions = instances,
                        enabled = root.isActive
                    )
                )
            }
        }
        for (g in directGroups) {
            val nestedInstances = collectLegacyInstancesRecursive(g, 1)
            if (nestedInstances.isNotEmpty()) {
                out.add(
                    ScreenerFilterGroup(
                        groupId = g.id,
                        title = g.label,
                        matchMode = g.matchMode.toLegacyMatchMode(),
                        minPassN = g.minMatches.coerceAtLeast(1),
                        conditions = nestedInstances,
                        enabled = g.isActive
                    )
                )
            }
        }
        return out
    }

    private fun collectLegacyInstancesRecursive(group: ScreenerNode.Group, depth: Int): List<ScreenerConditionInstance> {
        if (depth >= MAX_TREE_DEPTH) return emptyList()
        val out = mutableListOf<ScreenerConditionInstance>()
        for (child in group.children) {
            when (child) {
                is ScreenerNode.Rule -> child.legacyInstance?.let {
                    out.add(it.copy(enabled = child.isActive))
                }
                is ScreenerNode.Group -> if (child.isActive) {
                    out.addAll(collectLegacyInstancesRecursive(child, depth + 1))
                }
            }
        }
        return out
    }
}

object ScreenerAstMigration {
    /**
     * Converts a flat [ScreenerConditionConfig] (legacy fields or [ScreenerFilterGroup] list)
     * into a recursive [ScreenerNode.Group] tree with zero loss of conditions or thresholds.
     */
    fun fromConditionConfig(config: ScreenerConditionConfig): ScreenerNode.Group {
        config.rootNode?.let { return ensureUniqueIds(it) }
        val effectiveGroups = config.toEffectiveFilterGroups()
        val rootMatch = if (config.groupJoinMode == ConditionLogic.OR) AstMatchMode.ANY else AstMatchMode.ALL

        val rawRoot = if (effectiveGroups.size == 1) {
            val single = effectiveGroups.first()
            ScreenerNode.Group(
                id = "root_${single.groupId}",
                label = single.title,
                matchMode = AstMatchMode.fromLegacy(single.matchMode),
                minMatches = single.minPassN.coerceAtLeast(1),
                isActive = single.enabled,
                isExpanded = true,
                children = single.conditions.map { instanceToRule(it) }
            )
        } else {
            ScreenerNode.Group(
                id = "root_ast",
                label = "",
                matchMode = rootMatch,
                minMatches = 1,
                isActive = true,
                isExpanded = true,
                children = effectiveGroups.map { grp ->
                    ScreenerNode.Group(
                        id = grp.groupId,
                        label = grp.title,
                        matchMode = AstMatchMode.fromLegacy(grp.matchMode),
                        minMatches = grp.minPassN.coerceAtLeast(1),
                        isActive = grp.enabled,
                        isExpanded = false,
                        children = grp.conditions.map { instanceToRule(it) }
                    )
                }
            )
        }
        return ensureUniqueIds(rawRoot)
    }

    fun ensureUniqueIds(root: ScreenerNode.Group): ScreenerNode.Group {
        val seen = HashSet<String>()
        var changed = false

        fun dedupeGroup(group: ScreenerNode.Group, depth: Int): ScreenerNode.Group {
            val nextId = if (seen.add(group.id)) {
                group.id
            } else {
                changed = true
                ScreenerAstTree.nextId("grp")
            }
            if (depth > 16) return if (nextId == group.id) group else group.copy(id = nextId)
            var childrenChanged = false
            val nextChildren = group.children.map { child ->
                when (child) {
                    is ScreenerNode.Group -> {
                        val updated = dedupeGroup(child, depth + 1)
                        if (updated !== child) childrenChanged = true
                        updated
                    }
                    is ScreenerNode.Rule -> {
                        if (seen.add(child.id)) {
                            child
                        } else {
                            changed = true
                            childrenChanged = true
                            val newRuleId = ScreenerAstTree.nextId("rule")
                            child.copy(
                                id = newRuleId,
                                legacyInstance = child.legacyInstance?.copy(instanceId = newRuleId)
                            )
                        }
                    }
                }
            }
            return if (!childrenChanged && nextId == group.id) group else group.copy(id = nextId, children = nextChildren)
        }

        val result = dedupeGroup(root, 0)
        return if (changed) result else root
    }

    fun instanceToRule(instance: ScreenerConditionInstance): ScreenerNode.Rule {
        val (left, op, right) = deriveOperandsForLegacy(instance)
        return ScreenerNode.Rule(
            id = instance.instanceId,
            isActive = instance.enabled,
            left = left,
            operator = op,
            right = right,
            legacyInstance = instance
        )
    }

    private fun deriveOperandsForLegacy(instance: ScreenerConditionInstance): Triple<Operand, CompareOp, Operand> {
        return when (instance.type) {
            ScreenerConditionType.MARKET_CAP -> {
                val first = instance.marketCapRules?.firstOrNull { it.enabled } ?: instance.marketCapRules?.firstOrNull()
                val op = when (first?.operator) {
                    RuleComparisonOperator.LESS_THAN -> CompareOp.LT
                    else -> CompareOp.GT
                }
                val threshold = first?.minCr ?: 1000.0
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "market_cap"),
                    op,
                    Operand.Constant(threshold)
                )
            }
            ScreenerConditionType.VOLUME -> {
                val first = instance.volumeRules?.firstOrNull { it.enabled }
                val tf = first?.timeframe?.toAstTimeframe() ?: AstTimeframe.DAILY
                Triple(
                    Operand.Indicator(tf, 0, "volume"),
                    if (first?.operator == RuleComparisonOperator.LESS_THAN) CompareOp.LT else CompareOp.GT,
                    Operand.Indicator(tf, 0, "vol_sma", listOf((first?.smaPeriod ?: 20).toDouble()))
                )
            }
            ScreenerConditionType.VOLUME_SMA -> {
                val first = instance.volumeSmaRules?.firstOrNull { it.enabled }
                val tf = first?.timeframe?.toAstTimeframe() ?: AstTimeframe.DAILY
                Triple(
                    Operand.Indicator(tf, 0, "vol_sma", listOf((first?.smaPeriod ?: 20).toDouble())),
                    if (first?.operator == RuleComparisonOperator.LESS_THAN) CompareOp.LT else CompareOp.GT,
                    Operand.Constant(first?.thresholdVolume ?: 50_000.0)
                )
            }
            ScreenerConditionType.TECHNICAL_SCORE -> {
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "ts"),
                    CompareOp.GTE,
                    Operand.Constant(60.0)
                )
            }
            ScreenerConditionType.FUNDAMENTAL_SCORE -> {
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "fs"),
                    CompareOp.GTE,
                    Operand.Constant(60.0)
                )
            }
            ScreenerConditionType.SHAREHOLDING_QOQ -> {
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "f_pct"),
                    CompareOp.GTE,
                    Operand.Constant(0.0)
                )
            }
            ScreenerConditionType.MARGIN_SCORE -> {
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "ms"),
                    CompareOp.GTE,
                    Operand.Constant(55.0)
                )
            }
            ScreenerConditionType.RETURN_PERIODS -> {
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "rs"),
                    CompareOp.GTE,
                    Operand.Constant(50.0)
                )
            }
            ScreenerConditionType.UNIFIED_SCORE_GATE -> {
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "tot"),
                    CompareOp.GTE,
                    Operand.Constant(60.0)
                )
            }
            ScreenerConditionType.DOWN_52W_HIGH -> {
                val first = instance.downFrom52WHighRules?.firstOrNull { it.enabled }
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "down_52w_high"),
                    CompareOp.LTE,
                    Operand.Constant(first?.thresholdPercent ?: 20.0)
                )
            }
            ScreenerConditionType.UP_52W_LOW -> {
                val first = instance.upFrom52WLowRules?.firstOrNull { it.enabled }
                Triple(
                    Operand.Indicator(AstTimeframe.LATEST, 0, "up_52w_low"),
                    CompareOp.GTE,
                    Operand.Constant(first?.thresholdPercent ?: 20.0)
                )
            }
            ScreenerConditionType.PRICE_VS_MA,
            ScreenerConditionType.PRICE_INDICATORS,
            ScreenerConditionType.DYNAMIC_INDICATORS -> {
                Triple(
                    Operand.Indicator(AstTimeframe.DAILY, 0, "close"),
                    CompareOp.GT,
                    Operand.Indicator(AstTimeframe.DAILY, 0, "ema", listOf(20.0))
                )
            }
            ScreenerConditionType.MA_CROSS -> {
                Triple(
                    Operand.Indicator(AstTimeframe.DAILY, 0, "ema", listOf(5.0)),
                    CompareOp.GT,
                    Operand.Indicator(AstTimeframe.DAILY, 0, "ema", listOf(10.0))
                )
            }
        }
    }

    private fun ChartTimeframe.toAstTimeframe(): AstTimeframe = when (this) {
        ChartTimeframe.M5 -> AstTimeframe.M5
        ChartTimeframe.M15 -> AstTimeframe.M15
        ChartTimeframe.M30 -> AstTimeframe.M30
        ChartTimeframe.H1 -> AstTimeframe.H1
        ChartTimeframe.D1 -> AstTimeframe.DAILY
        else -> AstTimeframe.DAILY
    }
}

fun formatAstNumber(value: Double): String {
    if (!value.isFinite()) return "—"
    val rounded = value.toLong()
    return if (value == rounded.toDouble()) {
        rounded.toString()
    } else {
        String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}
