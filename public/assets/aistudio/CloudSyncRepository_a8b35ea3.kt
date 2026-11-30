package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalQualityTier
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.MaCrossConditionRule
import com.example.domain.model.MacdSignalFilter
import com.example.domain.model.MarketCapCategory
import com.example.domain.model.MarketCapMinFilter
import com.example.domain.model.MovingAverageCrossPair
import com.example.domain.model.MovingAveragePeriod
import com.example.domain.model.MovingAverageType
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.PriceComparisonOperator
import com.example.domain.model.PriceIndicatorConditionRule
import com.example.domain.model.PriceIndicatorLookback
import com.example.domain.model.PriceIndicatorOperand
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.RsiZone
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.SortOption
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.VolumeComparisonMetric
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter
import com.example.domain.model.defaultMaCrossRules
import com.example.domain.model.defaultPriceIndicatorRules
import com.example.domain.model.defaultPriceVsMaRules
import com.example.domain.model.defaultTechnicalScoreConditionRules
import com.example.domain.model.defaultVolumeConditionRules
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

data class SyncedScreenersBundle(
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap()
)

class CloudSyncRepository(
    private val db: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun userDoc(userId: String) = db.collection("users").document(userId)

    private fun syncProfileDoc(userId: String) =
        userDoc(userId).collection("sync_state").document("profile")

    private fun watchlistCollection(userId: String) =
        userDoc(userId).collection("watchlist")

    private fun screenersCollection(userId: String) =
        userDoc(userId).collection("screeners")

    private fun portfolioCollection(userId: String) =
        userDoc(userId).collection("portfolio")

    fun observeWatchlistSymbols(userId: String): Flow<Set<String>> {
        return watchlistCollection(userId)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    doc.getString("symbol")?.takeIf { it.isNotBlank() }
                }.toSet()
            }
    }

    private val portfolioCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val screenerCreatedAtCache = ConcurrentHashMap<String, Timestamp>()

    private fun portfolioCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun screenerCacheKey(userId: String, docId: String): String = "$userId/$docId"

    fun observeScreeners(userId: String): Flow<SyncedScreenersBundle> {
        return screenersCollection(userId)
            .snapshots()
            .map { snapshot ->
                val saved = mutableListOf<SavedScreener>()
                val builtIns = mutableMapOf<GrowwScreenerTab, SavedScreener>()
                for (doc in snapshot.documents) {
                    doc.getTimestamp("createdAt")?.let { ts ->
                        screenerCreatedAtCache[screenerCacheKey(userId, doc.id)] = ts
                    }
                    val screener = doc.toSavedScreenerOrNull() ?: continue
                    val isBuiltIn = doc.getBoolean("isBuiltIn") ?: false
                    if (isBuiltIn) {
                        builtIns[screener.screenerTab] = screener
                    } else {
                        saved.add(screener)
                    }
                }
                SyncedScreenersBundle(
                    savedScreeners = saved.sortedBy { it.createdAtMillis },
                    builtInConfigs = builtIns
                )
            }
    }

    fun observePortfolioHoldings(userId: String): Flow<List<PortfolioHolding>> {
        return portfolioCollection(userId)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    val symbol = doc.getString("symbol")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    doc.getTimestamp("createdAt")?.let { ts ->
                        portfolioCreatedAtCache[portfolioCacheKey(userId, doc.id)] = ts
                    }
                    val qty = doc.getDouble("quantity") ?: (doc.getLong("quantity")?.toDouble() ?: 1.0)
                    val avgBuy = doc.getDouble("avgBuyPrice") ?: (doc.getLong("avgBuyPrice")?.toDouble() ?: 0.0)
                    val addedAt = doc.getLong("addedAtMillis") ?: 0L
                    PortfolioHolding(
                        symbol = symbol,
                        quantity = qty.coerceAtLeast(0.0),
                        avgBuyPrice = avgBuy.coerceAtLeast(0.0),
                        addedAtMillis = addedAt.coerceAtLeast(0L)
                    )
                }.sortedByDescending { it.addedAtMillis }
            }
    }

    suspend fun seedPortfolioFromLocalIfNeeded(
        userId: String,
        localHoldings: List<PortfolioHolding>
    ) {
        if (localHoldings.isEmpty()) return
        val col = portfolioCollection(userId)
        try {
            val existing = col.limit(1).get().await()
            if (!existing.isEmpty) return
            val batch = db.batch()
            for (holding in localHoldings) {
                val cleanSymbol = holding.symbol.trim().take(32)
                if (cleanSymbol.isEmpty()) continue
                val ref = col.document(symbolDocId(cleanSymbol))
                batch.set(
                    ref,
                    mapOf(
                        "userId" to userId,
                        "symbol" to cleanSymbol,
                        "quantity" to holding.quantity.coerceAtLeast(0.0),
                        "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                        "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, col.path)
            throw e
        }
    }

    suspend fun upsertPortfolioHolding(userId: String, holding: PortfolioHolding) {
        val cleanSymbol = holding.symbol.trim().take(32)
        if (cleanSymbol.isEmpty()) return
        val docId = symbolDocId(cleanSymbol)
        val docRef = portfolioCollection(userId).document(docId)
        val cacheKey = portfolioCacheKey(userId, docId)
        try {
            val existingCreatedAt = portfolioCreatedAtCache[cacheKey]
                ?: runCatching { docRef.get().await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { portfolioCreatedAtCache[cacheKey] = it }

            docRef.set(
                mapOf(
                    "userId" to userId,
                    "symbol" to cleanSymbol,
                    "quantity" to holding.quantity.coerceAtLeast(0.0),
                    "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                    "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                    "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun upsertPortfolioHoldings(userId: String, holdings: List<PortfolioHolding>) {
        if (holdings.isEmpty()) return
        val col = portfolioCollection(userId)
        val sanitized = holdings.mapNotNull { h ->
            val sym = h.symbol.trim().take(32)
            if (sym.isEmpty()) null else h.copy(symbol = sym)
        }
        if (sanitized.isEmpty()) return

        // Preload existing doc timestamps via single collection read when online so updates preserve createdAt
        val existingByDocId = runCatching { col.get().await() }
            .getOrNull()
            ?.documents
            ?.associateBy({ it.id }, { it.getTimestamp("createdAt") })
            .orEmpty()

        try {
            for (chunk in sanitized.chunked(400)) {
                val batch = db.batch()
                for (holding in chunk) {
                    val docId = symbolDocId(holding.symbol)
                    val cacheKey = portfolioCacheKey(userId, docId)
                    val existingCreatedAt = portfolioCreatedAtCache[cacheKey]
                        ?: existingByDocId[docId]?.also { portfolioCreatedAtCache[cacheKey] = it }
                    val docRef = col.document(docId)
                    batch.set(
                        docRef,
                        mapOf(
                            "userId" to userId,
                            "symbol" to holding.symbol,
                            "quantity" to holding.quantity.coerceAtLeast(0.0),
                            "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                            "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                            "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, col.path)
            throw e
        }
    }

    suspend fun removePortfolioHolding(userId: String, symbol: String) {
        val cleanSymbol = symbol.trim().take(32)
        if (cleanSymbol.isEmpty()) return
        val docId = symbolDocId(cleanSymbol)
        val docRef = portfolioCollection(userId).document(docId)
        portfolioCreatedAtCache.remove(portfolioCacheKey(userId, docId))
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    suspend fun seedFromLocalIfNeeded(
        userId: String,
        localWatchlist: Set<String>,
        localSaved: List<SavedScreener>,
        localBuiltIns: Map<GrowwScreenerTab, SavedScreener>
    ) {
        val profileRef = syncProfileDoc(userId)
        try {
            val profileSnap = profileRef.get().await()
            if (profileSnap.exists() && profileSnap.getBoolean("seededFromLocal") == true) {
                return
            }

            val existingWatchlist = watchlistCollection(userId).limit(1).get().await()
            val existingScreeners = screenersCollection(userId).limit(1).get().await()

            val batch = db.batch()
            if (existingWatchlist.isEmpty) {
                for (symbol in localWatchlist) {
                    val cleanSymbol = symbol.trim()
                    if (cleanSymbol.isEmpty()) continue
                    val ref = watchlistCollection(userId).document(symbolDocId(cleanSymbol))
                    batch.set(
                        ref,
                        mapOf(
                            "userId" to userId,
                            "symbol" to cleanSymbol,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            if (existingScreeners.isEmpty) {
                for (screener in localSaved) {
                    val ref = screenersCollection(userId).document(sanitizeDocId(screener.id))
                    batch.set(ref, screener.toFirestoreMap(userId = userId, isBuiltIn = false, existingCreatedAt = null))
                }
                for ((tab, config) in localBuiltIns) {
                    val docId = builtInDocId(tab)
                    val ref = screenersCollection(userId).document(docId)
                    batch.set(ref, config.toFirestoreMap(userId = userId, isBuiltIn = true, existingCreatedAt = null))
                }
            }

            val existingProfileCreatedAt = if (profileSnap.exists()) {
                profileSnap.getTimestamp("createdAt")
            } else {
                null
            }
            batch.set(
                profileRef,
                mapOf(
                    "userId" to userId,
                    "seededFromLocal" to true,
                    "createdAt" to (existingProfileCreatedAt ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, profileRef.path)
            throw e
        }
    }

    suspend fun setWatchlistSymbol(userId: String, symbol: String, pinned: Boolean) {
        val cleanSymbol = symbol.trim()
        if (cleanSymbol.isEmpty()) return
        val docRef = watchlistCollection(userId).document(symbolDocId(cleanSymbol))
        try {
            if (pinned) {
                val existing = docRef.get().await()
                val existingCreatedAt = if (existing.exists()) existing.getTimestamp("createdAt") else null
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "symbol" to cleanSymbol,
                        "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.delete().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (pinned) OperationType.WRITE else OperationType.DELETE,
                docRef.path
            )
            throw e
        }
    }

    suspend fun saveScreener(
        userId: String,
        screener: SavedScreener,
        isBuiltIn: Boolean
    ) {
        val docId = if (isBuiltIn) {
            builtInDocId(screener.screenerTab)
        } else {
            sanitizeDocId(screener.id)
        }
        val docRef = screenersCollection(userId).document(docId)
        val cacheKey = screenerCacheKey(userId, docId)
        try {
            val existingCreatedAt = screenerCreatedAtCache[cacheKey]
                ?: runCatching { docRef.get().await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { screenerCreatedAtCache[cacheKey] = it }
            val payload = screener.toFirestoreMap(
                userId = userId,
                isBuiltIn = isBuiltIn,
                existingCreatedAt = existingCreatedAt
            )
            docRef.set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun deleteScreener(userId: String, screenerId: String) {
        val docId = sanitizeDocId(screenerId)
        val docRef = screenersCollection(userId).document(docId)
        screenerCreatedAtCache.remove(screenerCacheKey(userId, docId))
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    suspend fun deleteBuiltInScreener(userId: String, tab: GrowwScreenerTab) {
        val docId = builtInDocId(tab)
        val docRef = screenersCollection(userId).document(docId)
        screenerCreatedAtCache.remove(screenerCacheKey(userId, docId))
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw e
        }
    }

    companion object {
        fun builtInDocId(tab: GrowwScreenerTab): String = "builtin_${tab.name.lowercase()}"

        fun symbolDocId(symbol: String): String {
            return symbol.trim()
                .replace("&", "_AMP_")
                .replace(".", "_DOT_")
                .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .take(128)
                .ifEmpty { "sym_unknown" }
        }

        fun sanitizeDocId(id: String): String {
            return id.trim()
                .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .take(128)
                .ifEmpty { "doc_${System.currentTimeMillis()}" }
        }
    }
}

private fun SavedScreener.toFirestoreMap(
    userId: String,
    isBuiltIn: Boolean,
    existingCreatedAt: Timestamp?
): Map<String, Any> {
    return mapOf(
        "userId" to userId,
        "name" to name.trim().take(80).ifEmpty { screenerTab.label },
        "isBuiltIn" to isBuiltIn,
        "screenerTab" to screenerTab.name,
        "timeframe" to timeframe.name,
        "conditionLogic" to conditionLogic.name,
        "conditionMatchMode" to conditionMatchMode.name,
        "minMatchCount" to minMatchCount.coerceIn(1, 20),
        "marketCapMin" to marketCapMin.name,
        "selectedPresets" to selectedPresets.map { it.name },
        "selectedCaps" to selectedCaps.map { it.name },
        "selectedSectors" to selectedSectors,
        "selectedPriceRanges" to selectedPriceRanges.map { it.name },
        "selectedRsiZones" to selectedRsiZones.map { it.name },
        "selectedMacdFilters" to selectedMacdFilters.map { it.name },
        "selectedChanges" to selectedChanges.map { it.name },
        "selectedVolWeekAvgs" to selectedVolWeekAvgs.map { it.name },
        "selected52WHighs" to selected52WHighs.map { it.name },
        "selected52WLows" to selected52WLows.map { it.name },
        "selectedTsRatings" to selectedTsRatings.map { it.name },
        "selectedFsRatings" to selectedFsRatings.map { it.name },
        "sortOption" to sortOption.name,
        "conditionConfig" to conditionConfig.toFirestoreMap(),
        "createdAtMillis" to createdAtMillis.coerceAtLeast(0L),
        "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

private fun ScreenerConditionConfig.toFirestoreMap(): Map<String, Any> {
    val serializedVolumeRules = volumeRules.take(20).map { rule ->
        mapOf(
            "id" to rule.id,
            "candlesAgo" to rule.candlesAgo.coerceAtLeast(0),
            "smaPeriod" to rule.smaPeriod.coerceIn(1, 500),
            "multiplier" to rule.multiplier.coerceAtLeast(0.01),
            "timeframe" to rule.timeframe.name,
            "joinOperator" to rule.joinOperator.name,
            "enabled" to rule.enabled
        )
    }
    val serializedTsRules = technicalScoreRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put("timeframe", rule.timeframe.name)
            put("ratings", rule.ratings.map { it.name })
            rule.minScore?.let { put("minScore", it) }
            put("joinOperator", rule.joinOperator.name)
        }
    }
    val serializedPriceVsMaRules = priceVsMaRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put("timeframe", rule.timeframe.name)
            put("maType", rule.maType.name)
            put("period", rule.period.coerceIn(1, 500))
            put("leftOperand", rule.leftOperand.name)
            put("rightOperand", rule.rightOperand.name)
            put("joinOperator", rule.joinOperator.name)
            put("enabled", rule.enabled)
        }
    }
    val serializedMaCrossRules = maCrossRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put("timeframe", rule.timeframe.name)
            put("maType", rule.maType.name)
            put("pairs", rule.pairs.map { it.name })
            put("innerJoin", rule.innerJoin.name)
            put("joinOperator", rule.joinOperator.name)
            rule.matchMode?.let { put("matchMode", it.name) }
            put("minMatchCount", rule.minMatchCount.coerceIn(1, 20))
        }
    }
    val serializedPriceIndicatorRules = priceIndicatorRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put(
                "left",
                mapOf(
                    "source" to rule.left.source.name,
                    "timeframe" to rule.left.timeframe.name,
                    "period" to rule.left.period.coerceIn(1, 500),
                    "lookback" to rule.left.lookback.name
                )
            )
            put("operator", rule.operator.name)
            put(
                "right",
                mapOf(
                    "source" to rule.right.source.name,
                    "timeframe" to rule.right.timeframe.name,
                    "period" to rule.right.period.coerceIn(1, 500),
                    "lookback" to rule.right.lookback.name
                )
            )
            rule.useIncompleteCandle?.let { put("useIncompleteCandle", it) }
            put("joinOperator", rule.joinOperator.name)
            put("enabled", rule.enabled)
        }
    }
    return buildMap {
        put("isCustomized", isCustomized)
        put("marketCapEnabled", marketCapEnabled)
        put("marketCapJoin", marketCapJoin.name)
        put("volumeEnabled", volumeEnabled)
        put("volumeJoin", volumeJoin.name)
        put("volumeRules", serializedVolumeRules)
        put("technicalScoreEnabled", technicalScoreEnabled)
        put("technicalScoreJoin", technicalScoreJoin.name)
        put("technicalScoreRules", serializedTsRules)
        put("fundamentalScoreEnabled", fundamentalScoreEnabled)
        put("fundamentalScoreJoin", fundamentalScoreJoin.name)
        put("fundamentalTiers", fundamentalTiers.map { it.name })
        put("fundamentalInnerJoin", fundamentalInnerJoin.name)
        put("downFrom52WHighEnabled", downFrom52WHighEnabled)
        put("downFrom52WHighTimeframe", downFrom52WHighTimeframe.name)
        put("downFrom52WHighJoin", downFrom52WHighJoin.name)
        put("upFrom52WLowEnabled", upFrom52WLowEnabled)
        put("upFrom52WLowTimeframe", upFrom52WLowTimeframe.name)
        put("upFrom52WLowJoin", upFrom52WLowJoin.name)
        put("priceVsMaEnabled", priceVsMaEnabled)
        put("priceVsMaJoin", priceVsMaJoin.name)
        priceVsMaMatchMode?.let { put("priceVsMaMatchMode", it.name) }
        put("priceVsMaMinMatchCount", priceVsMaMinMatchCount.coerceIn(1, 20))
        put("priceVsMaRules", serializedPriceVsMaRules)
        put("maCrossEnabled", maCrossEnabled)
        put("maCrossJoin", maCrossJoin.name)
        maCrossMatchMode?.let { put("maCrossMatchMode", it.name) }
        put("maCrossMinMatchCount", maCrossMinMatchCount.coerceIn(1, 20))
        put("maCrossRules", serializedMaCrossRules)
        put("overallMatchMode", overallMatchMode.name)
        put("overallMinMatchCount", overallMinMatchCount.coerceIn(1, 20))
        put("marketCapMin", marketCapMin.name)
        put("marketCapCategories", marketCapCategories.map { it.name })
        put("volumeSurgeFilters", volumeSurgeFilters.map { it.name })
        put("volumeSurgeMatchMode", volumeSurgeMatchMode.name)
        put("volumeSurgeMinMatchCount", volumeSurgeMinMatchCount.coerceIn(1, 10))
        volumeRulesMatchMode?.let { put("volumeRulesMatchMode", it.name) }
        put("volumeRulesMinMatchCount", volumeRulesMinMatchCount.coerceIn(1, 20))
        technicalScoreMatchMode?.let { put("technicalScoreMatchMode", it.name) }
        put("technicalScoreMinMatchCount", technicalScoreMinMatchCount.coerceIn(1, 20))
        fundamentalMatchMode?.let { put("fundamentalMatchMode", it.name) }
        put("fundamentalMinMatchCount", fundamentalMinMatchCount.coerceIn(1, 10))
        put("priceRangeEnabled", priceRangeEnabled)
        put("priceRangeJoin", priceRangeJoin.name)
        put("priceRanges", priceRanges.map { it.name })
        priceRangeMin?.takeIf { it >= 0.0 }?.let { put("priceRangeMin", it) }
        priceRangeMax?.takeIf { it >= 0.0 }?.let { put("priceRangeMax", it) }
        put("sectorEnabled", sectorEnabled)
        put("sectorJoin", sectorJoin.name)
        put("sectors", sectors.take(30))
        put("rsiEnabled", rsiEnabled)
        put("rsiJoin", rsiJoin.name)
        put("rsiTimeframe", rsiTimeframe.name)
        put("rsiZones", rsiZones.map { it.name })
        put("macdEnabled", macdEnabled)
        put("macdJoin", macdJoin.name)
        put("macdTimeframe", macdTimeframe.name)
        put("macdFilters", macdFilters.map { it.name })
        put("changePercentEnabled", changePercentEnabled)
        put("changePercentJoin", changePercentJoin.name)
        put("changeFilters", changeFilters.map { it.name })
        put("priceIndicatorsEnabled", priceIndicatorsEnabled)
        put("priceIndicatorsJoin", priceIndicatorsJoin.name)
        priceIndicatorsMatchMode?.let { put("priceIndicatorsMatchMode", it.name) }
        put("priceIndicatorsMinMatchCount", priceIndicatorsMinMatchCount.coerceIn(1, 20))
        put("priceIndicatorsIncludeIncomplete", priceIndicatorsIncludeIncomplete)
        put("priceIndicatorRules", serializedPriceIndicatorRules)
    }
}

private fun DocumentSnapshot.toSavedScreenerOrNull(): SavedScreener? {
    val data = data ?: return null
    val tab = enumOrDefault(data["screenerTab"] as? String, GrowwScreenerTab.INTRADAY)
    val name = (data["name"] as? String)?.takeIf { it.isNotBlank() } ?: tab.label
    val conditionMap = data["conditionConfig"] as? Map<*, *>

    return SavedScreener(
        id = id,
        name = name,
        screenerTab = tab,
        timeframe = enumOrDefault(data["timeframe"] as? String, ChartTimeframe.M5),
        conditionLogic = enumOrDefault(data["conditionLogic"] as? String, ConditionLogic.AND),
        marketCapMin = enumOrDefault(data["marketCapMin"] as? String, MarketCapMinFilter.ABOVE_1000_CR),
        selectedPresets = stringList(data["selectedPresets"]).mapNotNull { enumOrNull<ScreenerPreset>(it) },
        selectedCaps = stringList(data["selectedCaps"]).mapNotNull { enumOrNull<MarketCapCategory>(it) },
        selectedSectors = stringList(data["selectedSectors"]),
        selectedRsiZones = stringList(data["selectedRsiZones"]).mapNotNull { enumOrNull<RsiZone>(it) },
        selectedMacdFilters = stringList(data["selectedMacdFilters"]).mapNotNull { enumOrNull<MacdSignalFilter>(it) },
        selectedChanges = stringList(data["selectedChanges"]).mapNotNull { enumOrNull<ChangePercentFilter>(it) },
        selectedVolWeekAvgs = stringList(data["selectedVolWeekAvgs"]).mapNotNull { enumOrNull<VolumeWeekAvgFilter>(it) },
        selected52WHighs = stringList(data["selected52WHighs"]).mapNotNull { enumOrNull<Week52HighFilter>(it) },
        selected52WLows = stringList(data["selected52WLows"]).mapNotNull { enumOrNull<Week52LowFilter>(it) },
        selectedTsRatings = stringList(data["selectedTsRatings"]).mapNotNull { enumOrNull<ScoreRating>(it) },
        selectedFsRatings = stringList(data["selectedFsRatings"]).mapNotNull { enumOrNull<ScoreRating>(it) },
        sortOption = enumOrDefault(data["sortOption"] as? String, SortOption.CHANGE_DESC),
        conditionConfig = conditionMap?.toScreenerConditionConfig() ?: ScreenerConditionConfig(),
        createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
        conditionMatchMode = enumOrDefault(data["conditionMatchMode"] as? String, ConditionMatchMode.ALL),
        minMatchCount = ((data["minMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        selectedPriceRanges = stringList(data["selectedPriceRanges"]).mapNotNull { enumOrNull<PriceRangeFilter>(it) }
    )
}

private fun Map<*, *>.toScreenerConditionConfig(): ScreenerConditionConfig {
    val rawVolumeRules = (this["volumeRules"] as? List<*>)?.mapNotNull { entry ->
        val m = entry as? Map<*, *> ?: return@mapNotNull null
        val candlesAgo = ((m["candlesAgo"] as? Number)?.toInt() ?: 1).coerceAtLeast(0)
        val smaPeriod = ((m["smaPeriod"] as? Number)?.toInt() ?: 20).coerceIn(1, 500)
        val multiplier = ((m["multiplier"] as? Number)?.toDouble() ?: 2.0).coerceAtLeast(0.01)
        VolumeConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "vol_rule" },
            candlesAgo = candlesAgo,
            smaPeriod = smaPeriod,
            multiplier = multiplier,
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true
        )
    }.orEmpty()

    val rawTsRules = (this["technicalScoreRules"] as? List<*>)?.mapNotNull { entry ->
        val m = entry as? Map<*, *> ?: return@mapNotNull null
        val ratings = stringList(m["ratings"]).mapNotNull { enumOrNull<ScoreRating>(it) }
        TechnicalScoreConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "ts_rule" },
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.M15),
            ratings = ratings.ifEmpty { listOf(ScoreRating.BUY, ScoreRating.STRONG_BUY, ScoreRating.NEUTRAL) },
            minScore = (m["minScore"] as? Number)?.toInt(),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.OR)
        )
    }.orEmpty()

    val tiers = stringList(this["fundamentalTiers"]).mapNotNull { enumOrNull<FundamentalQualityTier>(it) }

    val rawPriceVsMaRules = (this["priceVsMaRules"] as? List<*>)?.mapNotNull { entry ->
        val m = entry as? Map<*, *> ?: return@mapNotNull null
        val period = ((m["period"] as? Number)?.toInt() ?: 20).coerceIn(1, 500)
        PriceVsMaConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "pma_rule" },
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            maType = enumOrDefault(m["maType"] as? String, MovingAverageType.EMA),
            period = period,
            leftOperand = enumOrDefault(m["leftOperand"] as? String, com.example.domain.model.PriceMaOperand.CURRENT_CLOSE),
            rightOperand = enumOrDefault(m["rightOperand"] as? String, com.example.domain.model.PriceMaOperand.PREVIOUS_MA),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true
        )
    }.orEmpty()

    val rawMaCrossRules = (this["maCrossRules"] as? List<*>)?.mapNotNull { entry ->
        val m = entry as? Map<*, *> ?: return@mapNotNull null
        val pairs = stringList(m["pairs"]).mapNotNull { enumOrNull<MovingAverageCrossPair>(it) }
        MaCrossConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "mac_rule" },
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            maType = enumOrDefault(m["maType"] as? String, MovingAverageType.EMA),
            pairs = pairs.ifEmpty { listOf(MovingAverageCrossPair.P5_GT_10) },
            innerJoin = enumOrDefault(m["innerJoin"] as? String, ConditionLogic.AND),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            matchMode = enumOrNull<ConditionMatchMode>(m["matchMode"] as? String),
            minMatchCount = ((m["minMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
        )
    }.orEmpty()

    val rawPriceIndicatorRules = (this["priceIndicatorRules"] as? List<*>)?.mapNotNull { entry ->
        val m = entry as? Map<*, *> ?: return@mapNotNull null
        val leftMap = m["left"] as? Map<*, *> ?: return@mapNotNull null
        val rightMap = m["right"] as? Map<*, *> ?: return@mapNotNull null
        PriceIndicatorConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "pi_rule" },
            left = PriceIndicatorOperand(
                source = enumOrDefault(leftMap["source"] as? String, PriceIndicatorSource.CLOSE),
                timeframe = enumOrDefault(leftMap["timeframe"] as? String, PriceIndicatorTimeframe.D1),
                period = ((leftMap["period"] as? Number)?.toInt() ?: 1).coerceIn(1, 500),
                lookback = enumOrDefault(leftMap["lookback"] as? String, PriceIndicatorLookback.CURRENT)
            ),
            operator = enumOrDefault(m["operator"] as? String, PriceComparisonOperator.GREATER_THAN),
            right = PriceIndicatorOperand(
                source = enumOrDefault(rightMap["source"] as? String, PriceIndicatorSource.HL2),
                timeframe = enumOrDefault(rightMap["timeframe"] as? String, PriceIndicatorTimeframe.D1),
                period = ((rightMap["period"] as? Number)?.toInt() ?: 1).coerceIn(1, 500),
                lookback = enumOrDefault(rightMap["lookback"] as? String, PriceIndicatorLookback.CURRENT)
            ),
            useIncompleteCandle = m["useIncompleteCandle"] as? Boolean,
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true
        )
    }.orEmpty()

    return ScreenerConditionConfig(
        isCustomized = (this["isCustomized"] as? Boolean) ?: false,
        marketCapEnabled = (this["marketCapEnabled"] as? Boolean) ?: true,
        marketCapJoin = enumOrDefault(this["marketCapJoin"] as? String, ConditionLogic.AND),
        volumeEnabled = (this["volumeEnabled"] as? Boolean) ?: false,
        volumeJoin = enumOrDefault(this["volumeJoin"] as? String, ConditionLogic.AND),
        volumeRules = rawVolumeRules.ifEmpty { defaultVolumeConditionRules() },
        technicalScoreEnabled = (this["technicalScoreEnabled"] as? Boolean) ?: false,
        technicalScoreJoin = enumOrDefault(this["technicalScoreJoin"] as? String, ConditionLogic.AND),
        technicalScoreRules = rawTsRules.ifEmpty { defaultTechnicalScoreConditionRules() },
        fundamentalScoreEnabled = (this["fundamentalScoreEnabled"] as? Boolean) ?: false,
        fundamentalScoreJoin = enumOrDefault(this["fundamentalScoreJoin"] as? String, ConditionLogic.AND),
        fundamentalTiers = tiers.ifEmpty { FundamentalQualityTier.entries },
        fundamentalInnerJoin = enumOrDefault(this["fundamentalInnerJoin"] as? String, ConditionLogic.OR),
        downFrom52WHighEnabled = (this["downFrom52WHighEnabled"] as? Boolean) ?: false,
        downFrom52WHighTimeframe = enumOrDefault(this["downFrom52WHighTimeframe"] as? String, ChartTimeframe.D1),
        downFrom52WHighJoin = enumOrDefault(this["downFrom52WHighJoin"] as? String, ConditionLogic.AND),
        upFrom52WLowEnabled = (this["upFrom52WLowEnabled"] as? Boolean) ?: false,
        upFrom52WLowTimeframe = enumOrDefault(this["upFrom52WLowTimeframe"] as? String, ChartTimeframe.D1),
        upFrom52WLowJoin = enumOrDefault(this["upFrom52WLowJoin"] as? String, ConditionLogic.AND),
        priceVsMaEnabled = (this["priceVsMaEnabled"] as? Boolean) ?: false,
        priceVsMaJoin = enumOrDefault(this["priceVsMaJoin"] as? String, ConditionLogic.AND),
        priceVsMaMatchMode = enumOrNull<ConditionMatchMode>(this["priceVsMaMatchMode"] as? String),
        priceVsMaMinMatchCount = ((this["priceVsMaMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        priceVsMaRules = rawPriceVsMaRules.ifEmpty { defaultPriceVsMaRules() },
        maCrossEnabled = (this["maCrossEnabled"] as? Boolean) ?: false,
        maCrossJoin = enumOrDefault(this["maCrossJoin"] as? String, ConditionLogic.AND),
        maCrossMatchMode = enumOrNull<ConditionMatchMode>(this["maCrossMatchMode"] as? String),
        maCrossMinMatchCount = ((this["maCrossMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        maCrossRules = rawMaCrossRules.ifEmpty { defaultMaCrossRules() },
        overallMatchMode = enumOrDefault(this["overallMatchMode"] as? String, ConditionMatchMode.ALL),
        overallMinMatchCount = ((this["overallMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        marketCapMin = enumOrDefault(this["marketCapMin"] as? String, MarketCapMinFilter.ABOVE_1000_CR),
        marketCapCategories = stringList(this["marketCapCategories"]).mapNotNull { enumOrNull<MarketCapCategory>(it) },
        volumeSurgeFilters = stringList(this["volumeSurgeFilters"]).mapNotNull { enumOrNull<VolumeWeekAvgFilter>(it) },
        volumeSurgeMatchMode = enumOrDefault(this["volumeSurgeMatchMode"] as? String, ConditionMatchMode.ANY),
        volumeSurgeMinMatchCount = ((this["volumeSurgeMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        volumeRulesMatchMode = enumOrNull<ConditionMatchMode>(this["volumeRulesMatchMode"] as? String),
        volumeRulesMinMatchCount = ((this["volumeRulesMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        technicalScoreMatchMode = enumOrNull<ConditionMatchMode>(this["technicalScoreMatchMode"] as? String),
        technicalScoreMinMatchCount = ((this["technicalScoreMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        fundamentalMatchMode = enumOrNull<ConditionMatchMode>(this["fundamentalMatchMode"] as? String),
        fundamentalMinMatchCount = ((this["fundamentalMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        priceRangeEnabled = (this["priceRangeEnabled"] as? Boolean) ?: false,
        priceRangeJoin = enumOrDefault(this["priceRangeJoin"] as? String, ConditionLogic.AND),
        priceRanges = stringList(this["priceRanges"]).mapNotNull { enumOrNull<PriceRangeFilter>(it) },
        priceRangeMin = (this["priceRangeMin"] as? Number)?.toDouble(),
        priceRangeMax = (this["priceRangeMax"] as? Number)?.toDouble(),
        sectorEnabled = (this["sectorEnabled"] as? Boolean) ?: false,
        sectorJoin = enumOrDefault(this["sectorJoin"] as? String, ConditionLogic.AND),
        sectors = stringList(this["sectors"]),
        rsiEnabled = (this["rsiEnabled"] as? Boolean) ?: false,
        rsiJoin = enumOrDefault(this["rsiJoin"] as? String, ConditionLogic.AND),
        rsiTimeframe = enumOrDefault(this["rsiTimeframe"] as? String, ChartTimeframe.M15),
        rsiZones = stringList(this["rsiZones"]).mapNotNull { enumOrNull<RsiZone>(it) },
        macdEnabled = (this["macdEnabled"] as? Boolean) ?: false,
        macdJoin = enumOrDefault(this["macdJoin"] as? String, ConditionLogic.AND),
        macdTimeframe = enumOrDefault(this["macdTimeframe"] as? String, ChartTimeframe.M15),
        macdFilters = stringList(this["macdFilters"]).mapNotNull { enumOrNull<MacdSignalFilter>(it) },
        changePercentEnabled = (this["changePercentEnabled"] as? Boolean) ?: false,
        changePercentJoin = enumOrDefault(this["changePercentJoin"] as? String, ConditionLogic.AND),
        changeFilters = stringList(this["changeFilters"]).mapNotNull { enumOrNull<ChangePercentFilter>(it) },
        priceIndicatorsEnabled = (this["priceIndicatorsEnabled"] as? Boolean) ?: false,
        priceIndicatorsJoin = enumOrDefault(this["priceIndicatorsJoin"] as? String, ConditionLogic.AND),
        priceIndicatorsMatchMode = enumOrNull<ConditionMatchMode>(this["priceIndicatorsMatchMode"] as? String),
        priceIndicatorsMinMatchCount = ((this["priceIndicatorsMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        priceIndicatorsIncludeIncomplete = (this["priceIndicatorsIncludeIncomplete"] as? Boolean) ?: false,
        priceIndicatorRules = rawPriceIndicatorRules.ifEmpty { defaultPriceIndicatorRules() }
    )
}

private fun stringList(value: Any?): List<String> {
    val raw = value as? List<*> ?: return emptyList()
    return raw.mapNotNull { it as? String }
}

private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? {
    if (name.isNullOrBlank()) return null
    return runCatching { enumValueOf<T>(name) }.getOrNull()
}

private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T {
    return enumOrNull<T>(name) ?: default
}
