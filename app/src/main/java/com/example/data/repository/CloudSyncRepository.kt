package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.remote.unwrapFirestoreError
import com.example.domain.model.ChangePercentFilter
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ConditionLogic
import com.example.domain.model.ConditionMatchMode
import com.example.domain.model.FundamentalGrowthConditionRule
import com.example.domain.model.FundamentalGrowthMetric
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
import com.example.domain.model.PriceIndicatorRangeMode
import com.example.domain.model.PriceIndicatorSource
import com.example.domain.model.PriceIndicatorTimeframe
import com.example.domain.model.PriceRangeFilter
import com.example.domain.model.PriceVsMaConditionRule
import com.example.domain.model.RsiZone
import com.example.domain.model.SavedScreener
import com.example.domain.model.ScoreRating
import com.example.domain.model.ScreenerConditionConfig
import com.example.domain.model.ScreenerConditionInstance
import com.example.domain.model.ScreenerFilterGroup
import com.example.domain.model.ScreenerPreset
import com.example.domain.model.SortOption
import com.example.domain.model.TechnicalScoreConditionRule
import com.example.domain.model.VolumeComparisonMetric
import com.example.domain.model.VolumeConditionRule
import com.example.domain.model.VolumeSmaConditionRule
import com.example.domain.model.VolumeWeekAvgFilter
import com.example.domain.model.Week52HighFilter
import com.example.domain.model.Week52LowFilter
import com.example.domain.model.defaultFundamentalGrowthRules
import com.example.domain.model.defaultMaCrossRules
import com.example.domain.model.defaultPriceIndicatorRules
import com.example.domain.model.defaultPriceVsMaRules
import com.example.domain.model.defaultTechnicalScoreConditionRules
import com.example.domain.model.defaultVolumeConditionRules
import com.example.domain.model.defaultVolumeSmaConditionRules
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class FirestorePagedResult<T>(
    val items: List<T>,
    val lastSnapshot: DocumentSnapshot? = null,
    val hasMore: Boolean = false
)

data class SyncedScreenersBundle(
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap()
)

data class CloudUserSnapshot(
    val portfolioHoldings: List<PortfolioHolding> = emptyList(),
    val watchlistSymbols: Set<String> = emptySet(),
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap()
)

class CloudSyncRepository private constructor(
    private val appContext: Context?,
    dbProvider: () -> FirebaseFirestore
) {
    private val db: FirebaseFirestore by lazy(dbProvider)

    constructor(db: FirebaseFirestore) : this(appContext = null, dbProvider = { db })

    constructor(context: Context) : this(
        appContext = context.applicationContext,
        dbProvider = {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        }
    )

    private fun isNetworkAvailable(): Boolean {
        val ctx = appContext ?: return true
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun shouldSkipFirestoreNetwork(): Boolean {
        if (!isNetworkAvailable()) return true
        return System.currentTimeMillis() < firestoreBackoffUntilMillis
    }

    private fun isDnsOrConnectivityError(err: Throwable): Boolean {
        var cur: Throwable? = err
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is UnknownHostException) return true
            val msg = cur.message?.lowercase(Locale.US).orEmpty()
            if (msg.contains("unable to resolve host") ||
                msg.contains("unknownhost") ||
                msg.contains("no address associated") ||
                msg.contains("unavailable") ||
                msg.contains("client is offline") ||
                msg.contains("failed to resolve") ||
                msg.contains("dns")
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun tripFirestoreNetworkBackoff(err: Throwable, streamName: String) {
        val idx = consecutiveNetworkErrors.coerceIn(0, FIRESTORE_BACKOFF_SCHEDULE_MS.lastIndex)
        val backoffMs = FIRESTORE_BACKOFF_SCHEDULE_MS[idx]
        consecutiveNetworkErrors = (consecutiveNetworkErrors + 1).coerceAtMost(FIRESTORE_BACKOFF_SCHEDULE_MS.size)
        firestoreBackoffUntilMillis = System.currentTimeMillis() + backoffMs
        Log.w(TAG, "Firestore $streamName paused for ${backoffMs / 1000}s due to offline/DNS error: ${err.message}")
    }

    private fun markFirestoreHealthy() {
        consecutiveNetworkErrors = 0
        firestoreBackoffUntilMillis = 0L
    }

    private fun userDoc(userId: String) = db.collection("users").document(userId)

    private fun syncProfileDoc(userId: String) =
        userDoc(userId).collection("sync_state").document("profile")

    private fun watchlistCollection(userId: String) =
        userDoc(userId).collection("watchlist")

    private fun screenersCollection(userId: String) =
        userDoc(userId).collection("screeners")

    private fun portfolioCollection(userId: String) =
        userDoc(userId).collection("portfolio")

    fun observeWatchlistSymbols(
        userId: String,
        limit: Long = MAX_LIVE_WATCHLIST_DOCS
    ): Flow<Set<String>> = flow {
        if (shouldSkipFirestoreNetwork()) return@flow
        runCatching { db.enableNetwork() }
        emitAll(
            watchlistCollection(userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 500L))
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    snapshot.documents.mapNotNull { doc ->
                        doc.getTimestamp("createdAt")?.let { ts ->
                            watchlistCreatedAtCache[watchlistCacheKey(userId, doc.id)] = ts
                        }
                        doc.getString("symbol")?.takeIf { it.isNotBlank() }
                    }.toSet()
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "watchlist")
                    } else {
                        throw err
                    }
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun fetchWatchlistPage(
        userId: String,
        pageSize: Int = DEFAULT_WATCHLIST_PAGE_SIZE,
        lastSnapshot: DocumentSnapshot? = null
    ): FirestorePagedResult<String> = withContext(Dispatchers.IO) {
        val boundedSize = pageSize.coerceIn(1, 200)
        var query = watchlistCollection(userId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit((boundedSize + 1).toLong())
        if (lastSnapshot != null) {
            query = query.startAfter(lastSnapshot)
        }
        val snapshot = query.get().await()
        markFirestoreHealthy()
        val docs = snapshot.documents
        val hasMore = docs.size > boundedSize
        val pageDocs = if (hasMore) docs.take(boundedSize) else docs
        val items = pageDocs.mapNotNull { doc ->
            doc.getTimestamp("createdAt")?.let { ts ->
                watchlistCreatedAtCache[watchlistCacheKey(userId, doc.id)] = ts
            }
            doc.getString("symbol")?.takeIf { it.isNotBlank() }
        }
        FirestorePagedResult(
            items = items,
            lastSnapshot = pageDocs.lastOrNull(),
            hasMore = hasMore
        )
    }

    private val watchlistCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val portfolioCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val screenerCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val seededUserIdsCache = ConcurrentHashMap.newKeySet<String>()

    private fun watchlistCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun portfolioCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun screenerCacheKey(userId: String, docId: String): String = "$userId/$docId"

    private suspend fun commitBatchOpsInChunks(ops: List<(WriteBatch) -> Unit>) {
        if (ops.isEmpty()) return
        for (chunk in ops.chunked(BATCH_CHUNK_SIZE)) {
            val batch = db.batch()
            for (op in chunk) {
                op(batch)
            }
            batch.commit().await()
        }
    }

    private suspend fun fetchAllDocsPaginated(
        baseQuery: Query,
        pageSize: Int = 200
    ): List<DocumentSnapshot> {
        val allDocs = mutableListOf<DocumentSnapshot>()
        var cursor: DocumentSnapshot? = null
        val boundedSize = pageSize.coerceIn(1, 500).toLong()
        do {
            val pagedQuery = if (cursor != null) {
                baseQuery.limit(boundedSize).startAfter(cursor)
            } else {
                baseQuery.limit(boundedSize)
            }
            val snap = pagedQuery.get().await()
            val docs = snap.documents
            allDocs.addAll(docs)
            cursor = docs.lastOrNull()
        } while (docs.size >= boundedSize)
        return allDocs
    }

    fun observeScreeners(
        userId: String,
        limit: Long = MAX_LIVE_SCREENER_DOCS
    ): Flow<SyncedScreenersBundle> = flow {
        if (shouldSkipFirestoreNetwork()) return@flow
        runCatching { db.enableNetwork() }
        emitAll(
            screenersCollection(userId)
                .orderBy("isBuiltIn", Query.Direction.ASCENDING)
                .orderBy("createdAtMillis", Query.Direction.ASCENDING)
                .limit(limit.coerceIn(1L, 300L))
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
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
                        savedScreeners = saved,
                        builtInConfigs = builtIns
                    )
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "screeners")
                    } else {
                        throw err
                    }
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun fetchCustomScreenersPage(
        userId: String,
        pageSize: Int = DEFAULT_SCREENER_PAGE_SIZE,
        lastSnapshot: DocumentSnapshot? = null
    ): FirestorePagedResult<SavedScreener> = withContext(Dispatchers.IO) {
        val boundedSize = pageSize.coerceIn(1, 200)
        var query = screenersCollection(userId)
            .whereEqualTo("isBuiltIn", false)
            .orderBy("createdAtMillis", Query.Direction.ASCENDING)
            .limit((boundedSize + 1).toLong())
        if (lastSnapshot != null) {
            query = query.startAfter(lastSnapshot)
        }
        val snapshot = query.get().await()
        markFirestoreHealthy()
        val docs = snapshot.documents
        val hasMore = docs.size > boundedSize
        val pageDocs = if (hasMore) docs.take(boundedSize) else docs
        val items = pageDocs.mapNotNull { doc ->
            doc.getTimestamp("createdAt")?.let { ts ->
                screenerCreatedAtCache[screenerCacheKey(userId, doc.id)] = ts
            }
            doc.toSavedScreenerOrNull()
        }
        FirestorePagedResult(
            items = items,
            lastSnapshot = pageDocs.lastOrNull(),
            hasMore = hasMore
        )
    }

    fun observePortfolioHoldings(
        userId: String,
        limit: Long = MAX_LIVE_PORTFOLIO_DOCS
    ): Flow<List<PortfolioHolding>> = flow {
        if (shouldSkipFirestoreNetwork()) return@flow
        runCatching { db.enableNetwork() }
        emitAll(
            portfolioCollection(userId)
                .orderBy("addedAtMillis", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 500L))
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    snapshot.documents.mapNotNull { doc ->
                        doc.toPortfolioHoldingOrNull(userId)
                    }
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "portfolio")
                    } else {
                        throw err
                    }
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun fetchPortfolioPage(
        userId: String,
        pageSize: Int = DEFAULT_PORTFOLIO_PAGE_SIZE,
        lastSnapshot: DocumentSnapshot? = null
    ): FirestorePagedResult<PortfolioHolding> = withContext(Dispatchers.IO) {
        val boundedSize = pageSize.coerceIn(1, 200)
        var query = portfolioCollection(userId)
            .orderBy("addedAtMillis", Query.Direction.DESCENDING)
            .limit((boundedSize + 1).toLong())
        if (lastSnapshot != null) {
            query = query.startAfter(lastSnapshot)
        }
        val snapshot = query.get().await()
        markFirestoreHealthy()
        val docs = snapshot.documents
        val hasMore = docs.size > boundedSize
        val pageDocs = if (hasMore) docs.take(boundedSize) else docs
        val items = pageDocs.mapNotNull { doc -> doc.toPortfolioHoldingOrNull(userId) }
        FirestorePagedResult(
            items = items,
            lastSnapshot = pageDocs.lastOrNull(),
            hasMore = hasMore
        )
    }

    private fun DocumentSnapshot.toPortfolioHoldingOrNull(userId: String): PortfolioHolding? {
        val symbol = getString("symbol")?.takeIf { it.isNotBlank() } ?: return null
        getTimestamp("createdAt")?.let { ts ->
            portfolioCreatedAtCache[portfolioCacheKey(userId, id)] = ts
        }
        val qty = getDouble("quantity") ?: (getLong("quantity")?.toDouble() ?: 1.0)
        val avgBuy = getDouble("avgBuyPrice") ?: (getLong("avgBuyPrice")?.toDouble() ?: 0.0)
        val addedAt = getLong("addedAtMillis") ?: 0L
        return PortfolioHolding(
            symbol = symbol,
            quantity = qty.coerceAtLeast(0.0),
            avgBuyPrice = avgBuy.coerceAtLeast(0.0),
            addedAtMillis = addedAt.coerceAtLeast(0L)
        )
    }

    suspend fun seedPortfolioFromLocalIfNeeded(
        userId: String,
        localHoldings: List<PortfolioHolding>
    ) = withContext(Dispatchers.IO) {
        if (localHoldings.isEmpty() || shouldSkipFirestoreNetwork()) return@withContext
        val col = portfolioCollection(userId)
        try {
            val existing = col.limit(1).get().await()
            markFirestoreHealthy()
            if (!existing.isEmpty) return@withContext
            val ops = localHoldings.mapNotNull { holding ->
                val cleanSymbol = holding.symbol.trim().take(32)
                if (cleanSymbol.isEmpty()) return@mapNotNull null
                val ref = col.document(symbolDocId(cleanSymbol))
                val payload = mapOf(
                    "userId" to userId,
                    "symbol" to cleanSymbol,
                    "quantity" to holding.quantity.coerceAtLeast(0.0),
                    "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                    "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val op: (WriteBatch) -> Unit = { batch -> batch.set(ref, payload) }
                op
            }
            commitBatchOpsInChunks(ops)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDnsOrConnectivityError(e)) {
                tripFirestoreNetworkBackoff(e, "seed_portfolio")
                return@withContext
            }
            handleFirestoreError(e, OperationType.WRITE, col.path)
            throw e
        }
    }

    suspend fun upsertPortfolioHolding(userId: String, holding: PortfolioHolding) = withContext(Dispatchers.IO) {
        val cleanSymbol = holding.symbol.trim().take(32)
        if (cleanSymbol.isEmpty()) return@withContext
        val docId = symbolDocId(cleanSymbol)
        val docRef = portfolioCollection(userId).document(docId)
        val cacheKey = portfolioCacheKey(userId, docId)
        val mutableFields = mapOf<String, Any>(
            "symbol" to cleanSymbol,
            "quantity" to holding.quantity.coerceAtLeast(0.0),
            "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
            "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        try {
            val cachedSnap = if (portfolioCreatedAtCache.containsKey(cacheKey)) {
                null
            } else {
                runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
            }
            cachedSnap?.takeIf { it.exists() }?.getTimestamp("createdAt")?.let {
                portfolioCreatedAtCache[cacheKey] = it
            }
            val knownExists = portfolioCreatedAtCache.containsKey(cacheKey) || cachedSnap?.exists() == true

            if (knownExists) {
                try {
                    docRef.update(mutableFields).await()
                } catch (updateErr: Exception) {
                    if (updateErr is CancellationException) throw updateErr
                    if (unwrapFirestoreError(updateErr)?.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                        portfolioCreatedAtCache.remove(cacheKey)
                        docRef.set(
                            mutableFields + mapOf(
                                "userId" to userId,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    } else {
                        throw updateErr
                    }
                }
            } else {
                try {
                    docRef.set(
                        mutableFields + mapOf(
                            "userId" to userId,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } catch (setErr: Exception) {
                    if (setErr is CancellationException) throw setErr
                    if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
                        if (serverSnap?.exists() == true) {
                            serverSnap.getTimestamp("createdAt")?.let { portfolioCreatedAtCache[cacheKey] = it }
                            docRef.update(mutableFields).await()
                        } else {
                            throw setErr
                        }
                    } else {
                        throw setErr
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun upsertPortfolioHoldings(
        userId: String,
        holdings: List<PortfolioHolding>,
        deleteSymbols: Collection<String> = emptyList()
    ) = withContext(Dispatchers.IO) {
        val sanitized = holdings.mapNotNull { h ->
            val sym = h.symbol.trim().take(32)
            if (sym.isEmpty()) null else h.copy(symbol = sym)
        }
        val sanitizedDeletes = deleteSymbols.mapNotNull { it.trim().take(32).ifEmpty { null } }.distinct()
        if (sanitized.isEmpty() && sanitizedDeletes.isEmpty()) return@withContext
        val col = portfolioCollection(userId)

        val missingCache = sanitized.any { h ->
            !portfolioCreatedAtCache.containsKey(portfolioCacheKey(userId, symbolDocId(h.symbol)))
        }
        val existingByDocId = if (missingCache && sanitized.isNotEmpty()) {
            val cachedDocs = runCatching { col.get(Source.CACHE).await() }.getOrNull()?.documents.orEmpty()
            cachedDocs.forEach { doc ->
                doc.getTimestamp("createdAt")?.let { ts ->
                    portfolioCreatedAtCache[portfolioCacheKey(userId, doc.id)] = ts
                }
            }
            val stillMissing = sanitized.any { h ->
                !portfolioCreatedAtCache.containsKey(portfolioCacheKey(userId, symbolDocId(h.symbol)))
            }
            if (stillMissing) {
                runCatching { fetchAllDocsPaginated(col) }
                    .getOrNull()
                    ?.associateBy({ it.id }, { it.getTimestamp("createdAt") })
                    .orEmpty()
            } else {
                emptyMap()
            }
        } else {
            emptyMap()
        }

        try {
            val ops = mutableListOf<(WriteBatch) -> Unit>()
            for (delSym in sanitizedDeletes) {
                val docId = symbolDocId(delSym)
                portfolioCreatedAtCache.remove(portfolioCacheKey(userId, docId))
                val docRef = col.document(docId)
                ops.add { batch -> batch.delete(docRef) }
            }
            for (holding in sanitized) {
                val docId = symbolDocId(holding.symbol)
                val cacheKey = portfolioCacheKey(userId, docId)
                val existingCreatedAt = portfolioCreatedAtCache[cacheKey]
                    ?: existingByDocId[docId]?.also { portfolioCreatedAtCache[cacheKey] = it }
                val docRef = col.document(docId)
                val payload = mapOf(
                    "userId" to userId,
                    "symbol" to holding.symbol,
                    "quantity" to holding.quantity.coerceAtLeast(0.0),
                    "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                    "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                    "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ops.add { batch -> batch.set(docRef, payload) }
            }
            commitBatchOpsInChunks(ops)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, col.path)
            throw e
        }
    }

    suspend fun removePortfolioHolding(userId: String, symbol: String) = withContext(Dispatchers.IO) {
        val cleanSymbol = symbol.trim().take(32)
        if (cleanSymbol.isEmpty()) return@withContext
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
    ) = withContext(Dispatchers.IO) {
        if (userId in seededUserIdsCache || shouldSkipFirestoreNetwork()) return@withContext
        val profileRef = syncProfileDoc(userId)
        try {
            val cachedProfile = runCatching { profileRef.get(Source.CACHE).await() }.getOrNull()
            if (cachedProfile?.exists() == true && cachedProfile.getBoolean("seededFromLocal") == true) {
                seededUserIdsCache.add(userId)
                return@withContext
            }

            val profileSnap = profileRef.get().await()
            markFirestoreHealthy()
            if (profileSnap.exists() && profileSnap.getBoolean("seededFromLocal") == true) {
                seededUserIdsCache.add(userId)
                return@withContext
            }

            val ops = mutableListOf<(WriteBatch) -> Unit>()
            if (localWatchlist.isNotEmpty()) {
                val existingWatchlist = watchlistCollection(userId).limit(1).get().await()
                if (existingWatchlist.isEmpty) {
                    for (symbol in localWatchlist) {
                        val cleanSymbol = symbol.trim().take(32)
                        if (cleanSymbol.isEmpty()) continue
                        val ref = watchlistCollection(userId).document(symbolDocId(cleanSymbol))
                        val payload = mapOf(
                            "userId" to userId,
                            "symbol" to cleanSymbol,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        ops.add { batch -> batch.set(ref, payload) }
                    }
                }
            }

            if (localSaved.isNotEmpty() || localBuiltIns.isNotEmpty()) {
                val existingScreeners = screenersCollection(userId).limit(1).get().await()
                if (existingScreeners.isEmpty) {
                    for (screener in localSaved) {
                        val ref = screenersCollection(userId).document(sanitizeDocId(screener.id))
                        val payload = screener.toFirestoreMap(userId = userId, isBuiltIn = false, existingCreatedAt = null)
                        ops.add { batch -> batch.set(ref, payload) }
                    }
                    for ((tab, config) in localBuiltIns) {
                        val docId = builtInDocId(tab)
                        val ref = screenersCollection(userId).document(docId)
                        val payload = config.toFirestoreMap(userId = userId, isBuiltIn = true, existingCreatedAt = null)
                        ops.add { batch -> batch.set(ref, payload) }
                    }
                }
            }

            val existingProfileCreatedAt = if (profileSnap.exists()) {
                profileSnap.getTimestamp("createdAt")
            } else {
                null
            }
            val profilePayload = mapOf(
                "userId" to userId,
                "seededFromLocal" to true,
                "createdAt" to (existingProfileCreatedAt ?: FieldValue.serverTimestamp()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ops.add { batch -> batch.set(profileRef, profilePayload) }
            commitBatchOpsInChunks(ops)
            seededUserIdsCache.add(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDnsOrConnectivityError(e)) {
                tripFirestoreNetworkBackoff(e, "seed_local")
                return@withContext
            }
            handleFirestoreError(e, OperationType.WRITE, profileRef.path)
            throw e
        }
    }

    suspend fun setWatchlistSymbol(userId: String, symbol: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext
        val cleanSymbol = symbol.trim().take(32)
        if (cleanSymbol.isEmpty()) return@withContext
        val docId = symbolDocId(cleanSymbol)
        val docRef = watchlistCollection(userId).document(docId)
        val cacheKey = watchlistCacheKey(userId, docId)
        try {
            if (pinned) {
                val createPayload = mapOf<String, Any>(
                    "userId" to userId,
                    "symbol" to cleanSymbol,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val mutableFields = mapOf<String, Any>(
                    "symbol" to cleanSymbol,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val cachedSnap = if (watchlistCreatedAtCache.containsKey(cacheKey)) {
                    null
                } else {
                    runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
                }
                val existingCreatedAt = watchlistCreatedAtCache[cacheKey]
                    ?: cachedSnap?.takeIf { it.exists() }?.getTimestamp("createdAt")?.also {
                        watchlistCreatedAtCache[cacheKey] = it
                    }
                val existingOwner = cachedSnap?.takeIf { it.exists() }?.getString("userId") ?: userId
                val knownExists = existingCreatedAt != null && existingOwner == userId

                suspend fun repairOrCreateFromServer(originalErr: Exception) {
                    val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
                        ?: throw originalErr
                    if (!serverSnap.exists()) {
                        watchlistCreatedAtCache.remove(cacheKey)
                        docRef.set(createPayload).await()
                        return
                    }
                    val serverCreatedAt = serverSnap.getTimestamp("createdAt")
                    val serverOwner = serverSnap.getString("userId")
                    if (serverCreatedAt != null && serverOwner == userId) {
                        watchlistCreatedAtCache[cacheKey] = serverCreatedAt
                        docRef.update(mutableFields).await()
                    } else {
                        watchlistCreatedAtCache.remove(cacheKey)
                        docRef.delete().await()
                        docRef.set(createPayload).await()
                    }
                }

                if (knownExists) {
                    try {
                        docRef.update(mutableFields).await()
                    } catch (updateErr: Exception) {
                        if (updateErr is CancellationException) throw updateErr
                        val code = unwrapFirestoreError(updateErr)?.code
                        if (code == FirebaseFirestoreException.Code.NOT_FOUND ||
                            code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        ) {
                            repairOrCreateFromServer(updateErr)
                        } else {
                            throw updateErr
                        }
                    }
                } else {
                    try {
                        docRef.set(createPayload).await()
                    } catch (setErr: Exception) {
                        if (setErr is CancellationException) throw setErr
                        if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                            repairOrCreateFromServer(setErr)
                        } else {
                            throw setErr
                        }
                    }
                }
            } else {
                watchlistCreatedAtCache.remove(cacheKey)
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
    ) = withContext(Dispatchers.IO) {
        val docId = if (isBuiltIn) {
            builtInDocId(screener.screenerTab)
        } else {
            sanitizeDocId(screener.id)
        }
        val docRef = screenersCollection(userId).document(docId)
        val cacheKey = screenerCacheKey(userId, docId)
        try {
            val cachedCreatedAt = screenerCreatedAtCache[cacheKey]
                ?: runCatching { docRef.get(Source.CACHE).await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { screenerCreatedAtCache[cacheKey] = it }

            val payload = screener.toFirestoreMap(
                userId = userId,
                isBuiltIn = isBuiltIn,
                existingCreatedAt = cachedCreatedAt
            )
            try {
                docRef.set(payload).await()
            } catch (setErr: Exception) {
                if (setErr is CancellationException) throw setErr
                if (cachedCreatedAt == null &&
                    unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                ) {
                    val serverCreatedAt = runCatching { docRef.get(Source.SERVER).await() }
                        .getOrNull()
                        ?.takeIf { it.exists() }
                        ?.getTimestamp("createdAt")
                        ?.also { screenerCreatedAtCache[cacheKey] = it }
                    if (serverCreatedAt != null) {
                        docRef.set(
                            screener.toFirestoreMap(
                                userId = userId,
                                isBuiltIn = isBuiltIn,
                                existingCreatedAt = serverCreatedAt
                            )
                        ).await()
                    } else {
                        throw setErr
                    }
                } else {
                    throw setErr
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw e
        }
    }

    suspend fun deleteScreener(userId: String, screenerId: String) = withContext(Dispatchers.IO) {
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

    suspend fun deleteBuiltInScreener(userId: String, tab: GrowwScreenerTab) = withContext(Dispatchers.IO) {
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

    /**
     * Reads a bounded, paginated snapshot of the signed-in user's Firestore portfolio, watchlist,
     * custom screeners, and customized built-in screeners for export (e.g. GitHub Gist sync).
     */
    suspend fun fetchUserCloudSnapshot(userId: String): CloudUserSnapshot = withContext(Dispatchers.IO) {
        coroutineScope {
            val portfolioDeferred = async { fetchAllDocsPaginated(portfolioCollection(userId), DEFAULT_PORTFOLIO_PAGE_SIZE) }
            val watchlistDeferred = async { fetchAllDocsPaginated(watchlistCollection(userId), DEFAULT_WATCHLIST_PAGE_SIZE) }
            val screenersDeferred = async { fetchAllDocsPaginated(screenersCollection(userId), DEFAULT_SCREENER_PAGE_SIZE) }

            val portfolioDocs = portfolioDeferred.await()
            val watchlistDocs = watchlistDeferred.await()
            val screenerDocs = screenersDeferred.await()

            val holdings = portfolioDocs.mapNotNull { doc ->
                doc.toPortfolioHoldingOrNull(userId)
            }.sortedByDescending { it.addedAtMillis }

            val watchlist = watchlistDocs.mapNotNull { doc ->
                doc.getTimestamp("createdAt")?.let { ts ->
                    watchlistCreatedAtCache[watchlistCacheKey(userId, doc.id)] = ts
                }
                doc.getString("symbol")?.takeIf { it.isNotBlank() }
            }.toSet()

            val saved = mutableListOf<SavedScreener>()
            val builtIns = mutableMapOf<GrowwScreenerTab, SavedScreener>()
            for (doc in screenerDocs) {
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

            CloudUserSnapshot(
                portfolioHoldings = holdings,
                watchlistSymbols = watchlist,
                savedScreeners = saved.sortedBy { it.createdAtMillis },
                builtInConfigs = builtIns
            )
        }
    }

    /**
     * Writes a restored backup snapshot into the active signed-in user's Firestore collections
     * using chunked WriteBatch commits (max 400 ops/batch) while preserving ownership and createdAt.
     */
    suspend fun restoreUserCloudSnapshot(
        userId: String,
        portfolio: List<PortfolioHolding>,
        watchlist: Set<String>,
        savedScreeners: List<SavedScreener>,
        builtInConfigs: Map<GrowwScreenerTab, SavedScreener>
    ) = withContext(Dispatchers.IO) {
        coroutineScope {
            val existingPortfolioDeferred = async {
                runCatching { fetchAllDocsPaginated(portfolioCollection(userId), DEFAULT_PORTFOLIO_PAGE_SIZE) }.getOrNull().orEmpty()
            }
            val existingWatchlistDeferred = async {
                runCatching { fetchAllDocsPaginated(watchlistCollection(userId), DEFAULT_WATCHLIST_PAGE_SIZE) }.getOrNull().orEmpty()
            }
            val existingScreenersDeferred = async {
                runCatching { fetchAllDocsPaginated(screenersCollection(userId), DEFAULT_SCREENER_PAGE_SIZE) }.getOrNull().orEmpty()
            }

            val existingPortfolioDocs = existingPortfolioDeferred.await()
            val existingWatchlistDocs = existingWatchlistDeferred.await()
            val existingScreenerDocs = existingScreenersDeferred.await()

            val existingPortfolioCreatedAt = existingPortfolioDocs.associateBy(
                { it.id },
                { it.getTimestamp("createdAt")?.also { ts -> portfolioCreatedAtCache[portfolioCacheKey(userId, it.id)] = ts } }
            )
            val existingWatchlistCreatedAt = existingWatchlistDocs.associateBy(
                { it.id },
                { it.getTimestamp("createdAt")?.also { ts -> watchlistCreatedAtCache[watchlistCacheKey(userId, it.id)] = ts } }
            )
            val existingScreenerCreatedAt = existingScreenerDocs.associateBy(
                { it.id },
                { it.getTimestamp("createdAt")?.also { ts -> screenerCreatedAtCache[screenerCacheKey(userId, it.id)] = ts } }
            )

            val ops = mutableListOf<(WriteBatch) -> Unit>()

            // 1. Portfolio upserts & stale deletes
            val cleanPortfolio = portfolio.mapNotNull { h ->
                val sym = h.symbol.trim().take(32)
                if (sym.isEmpty()) null else h.copy(symbol = sym)
            }
            val targetPortfolioDocIds = cleanPortfolio.mapTo(HashSet()) { symbolDocId(it.symbol) }
            for (holding in cleanPortfolio) {
                val docId = symbolDocId(holding.symbol)
                val docRef = portfolioCollection(userId).document(docId)
                val existingCreated = portfolioCreatedAtCache[portfolioCacheKey(userId, docId)]
                    ?: existingPortfolioCreatedAt[docId]
                val payload = mapOf(
                    "userId" to userId,
                    "symbol" to holding.symbol,
                    "quantity" to holding.quantity.coerceAtLeast(0.0),
                    "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                    "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                    "createdAt" to (existingCreated ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ops.add { batch -> batch.set(docRef, payload) }
            }
            for (doc in existingPortfolioDocs) {
                if (doc.id !in targetPortfolioDocIds) {
                    portfolioCreatedAtCache.remove(portfolioCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            // 2. Watchlist upserts & stale deletes
            val cleanWatchlist = watchlist.mapNotNull { sym -> sym.trim().take(32).ifEmpty { null } }.toSet()
            val targetWatchlistDocIds = cleanWatchlist.mapTo(HashSet()) { symbolDocId(it) }
            for (symbol in cleanWatchlist) {
                val docId = symbolDocId(symbol)
                val docRef = watchlistCollection(userId).document(docId)
                val existingCreated = watchlistCreatedAtCache[watchlistCacheKey(userId, docId)]
                    ?: existingWatchlistCreatedAt[docId]
                val payload = mapOf(
                    "userId" to userId,
                    "symbol" to symbol,
                    "createdAt" to (existingCreated ?: FieldValue.serverTimestamp()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ops.add { batch -> batch.set(docRef, payload) }
            }
            for (doc in existingWatchlistDocs) {
                if (doc.id !in targetWatchlistDocIds) {
                    watchlistCreatedAtCache.remove(watchlistCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            // 3. Saved & built-in screener upserts & stale deletes
            val targetScreenerDocIds = buildSet {
                savedScreeners.forEach { add(sanitizeDocId(it.id)) }
                builtInConfigs.keys.forEach { add(builtInDocId(it)) }
            }
            for (screener in savedScreeners) {
                val docId = sanitizeDocId(screener.id)
                val docRef = screenersCollection(userId).document(docId)
                val existingCreated = screenerCreatedAtCache[screenerCacheKey(userId, docId)]
                    ?: existingScreenerCreatedAt[docId]
                val payload = screener.toFirestoreMap(
                    userId = userId,
                    isBuiltIn = false,
                    existingCreatedAt = existingCreated
                )
                ops.add { batch -> batch.set(docRef, payload) }
            }
            for ((tab, config) in builtInConfigs) {
                val docId = builtInDocId(tab)
                val docRef = screenersCollection(userId).document(docId)
                val existingCreated = screenerCreatedAtCache[screenerCacheKey(userId, docId)]
                    ?: existingScreenerCreatedAt[docId]
                val payload = config.toFirestoreMap(
                    userId = userId,
                    isBuiltIn = true,
                    existingCreatedAt = existingCreated
                )
                ops.add { batch -> batch.set(docRef, payload) }
            }
            for (doc in existingScreenerDocs) {
                if (doc.id !in targetScreenerDocIds) {
                    screenerCreatedAtCache.remove(screenerCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            commitBatchOpsInChunks(ops)
        }
    }

    companion object {
        private const val TAG = "CloudSyncRepo"
        const val DEFAULT_WATCHLIST_PAGE_SIZE = 100
        const val DEFAULT_PORTFOLIO_PAGE_SIZE = 100
        const val DEFAULT_SCREENER_PAGE_SIZE = 50
        private const val MAX_LIVE_WATCHLIST_DOCS = 250L
        private const val MAX_LIVE_PORTFOLIO_DOCS = 250L
        private const val MAX_LIVE_SCREENER_DOCS = 100L
        private const val BATCH_CHUNK_SIZE = 400
        private val FIRESTORE_BACKOFF_SCHEDULE_MS = longArrayOf(
            60_000L,
            5L * 60_000L,
            15L * 60_000L
        )

        @Volatile
        private var firestoreBackoffUntilMillis: Long = 0L

        @Volatile
        private var consecutiveNetworkErrors: Int = 0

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
        "selectedPresets" to selectedPresets.take(30).map { it.name },
        "selectedCaps" to selectedCaps.take(10).map { it.name },
        "selectedSectors" to selectedSectors.take(50),
        "selectedPriceRanges" to selectedPriceRanges.take(15).map { it.name },
        "selectedRsiZones" to selectedRsiZones.take(15).map { it.name },
        "selectedMacdFilters" to selectedMacdFilters.take(15).map { it.name },
        "selectedChanges" to selectedChanges.take(20).map { it.name },
        "selectedVolWeekAvgs" to selectedVolWeekAvgs.take(20).map { it.name },
        "selected52WHighs" to selected52WHighs.take(20).map { it.name },
        "selected52WLows" to selected52WLows.take(20).map { it.name },
        "selectedTsRatings" to selectedTsRatings.take(10).map { it.name },
        "selectedFsRatings" to selectedFsRatings.take(10).map { it.name },
        "sortOption" to sortOption.name,
        "conditionConfig" to conditionConfig.toFirestoreMap(),
        "createdAtMillis" to createdAtMillis.coerceAtLeast(0L),
        "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp()),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

private val cloudScreenerJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    coerceInputValues = true
}

private fun Double.safeFirestoreDouble(fallback: Double): Double =
    if (this.isFinite()) this else fallback

private fun ScreenerConditionConfig.toFirestoreMap(): Map<String, Any> {
    val serializedVolumeRules = volumeRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put("candlesAgo", rule.candlesAgo.coerceAtLeast(0))
            put("smaPeriod", rule.smaPeriod.coerceIn(1, 500))
            put("multiplier", rule.multiplier.safeFirestoreDouble(2.0).coerceAtLeast(0.01))
            put("timeframe", rule.timeframe.name)
            put("joinOperator", rule.joinOperator.name)
            put("enabled", rule.enabled)
            rule.metric?.let { put("metric", it.name) }
            put("operator", rule.operator.name)
        }
    }
    val serializedTsRules = technicalScoreRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put("timeframe", rule.timeframe.name)
            put("ratings", rule.ratings.map { it.name })
            rule.minScore?.let { put("minScore", it) }
            put("joinOperator", rule.joinOperator.name)
            put("operator", rule.operator.name)
            put("enabled", rule.enabled)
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
            put("operator", rule.operator.name)
            put("multiplier", rule.multiplier.safeFirestoreDouble(1.0).coerceAtLeast(0.01))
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
            put("leftMaType", rule.leftMaType.name)
            rule.leftPeriod?.let { put("leftPeriod", it.coerceIn(1, 500)) }
            put("operator", rule.operator.name)
            put("rightMaType", rule.rightMaType.name)
            rule.rightPeriod?.let { put("rightPeriod", it.coerceIn(1, 500)) }
            put("enabled", rule.enabled)
        }
    }
    val serializedPriceIndicatorRules = priceIndicatorRules.take(20).map { rule ->
        buildMap<String, Any> {
            put("id", rule.id)
            put(
                "left",
                buildMap<String, Any> {
                    put("source", rule.left.source.name)
                    put("timeframe", rule.left.timeframe.name)
                    put("period", rule.left.period.coerceIn(1, 500))
                    put("lookback", rule.left.lookback.name)
                    rule.left.candleOffset?.let { put("candleOffset", it.coerceIn(0, 500)) }
                    put("rangeMode", rule.left.rangeMode.name)
                    put("rangeLength", rule.left.rangeLength.coerceIn(1, 500))
                }
            )
            put("operator", rule.operator.name)
            put(
                "right",
                buildMap<String, Any> {
                    put("source", rule.right.source.name)
                    put("timeframe", rule.right.timeframe.name)
                    put("period", rule.right.period.coerceIn(1, 500))
                    put("lookback", rule.right.lookback.name)
                    rule.right.candleOffset?.let { put("candleOffset", it.coerceIn(0, 500)) }
                    put("rangeMode", rule.right.rangeMode.name)
                    put("rangeLength", rule.right.rangeLength.coerceIn(1, 500))
                }
            )
            rule.useIncompleteCandle?.let { put("useIncompleteCandle", it) }
            put("joinOperator", rule.joinOperator.name)
            put("enabled", rule.enabled)
        }
    }
    val serializedFundamentalGrowthRules = fundamentalGrowthRules.take(20).map { rule ->
        mapOf(
            "id" to rule.id,
            "metric" to rule.metric.name,
            "minGrowthPercent" to rule.minGrowthPercent.safeFirestoreDouble(10.0),
            "maxGrowthPercent" to rule.maxGrowthPercent.safeFirestoreDouble(100.0),
            "operator" to rule.operator.name,
            "joinOperator" to rule.joinOperator.name,
            "enabled" to rule.enabled
        )
    }
    val serializedMarketCapRules = marketCapRules.take(20).map { rule ->
        mapOf(
            "id" to rule.id,
            "operator" to rule.operator.name,
            "minCr" to rule.minCr.safeFirestoreDouble(1000.0).coerceAtLeast(0.0),
            "maxCr" to rule.maxCr.safeFirestoreDouble(50000.0).coerceAtLeast(0.0),
            "joinOperator" to rule.joinOperator.name,
            "enabled" to rule.enabled
        )
    }
    val serializedDown52WHighRules = downFrom52WHighRules.take(20).map { rule ->
        mapOf(
            "id" to rule.id,
            "timeframe" to rule.timeframe.name,
            "operator" to rule.operator.name,
            "thresholdPercent" to rule.thresholdPercent.safeFirestoreDouble(5.0).coerceAtLeast(0.0),
            "maxThresholdPercent" to rule.maxThresholdPercent.safeFirestoreDouble(20.0).coerceAtLeast(0.0),
            "joinOperator" to rule.joinOperator.name,
            "enabled" to rule.enabled
        )
    }
    val serializedUp52WLowRules = upFrom52WLowRules.take(20).map { rule ->
        mapOf(
            "id" to rule.id,
            "timeframe" to rule.timeframe.name,
            "operator" to rule.operator.name,
            "thresholdPercent" to rule.thresholdPercent.safeFirestoreDouble(15.0).coerceAtLeast(0.0),
            "maxThresholdPercent" to rule.maxThresholdPercent.safeFirestoreDouble(60.0).coerceAtLeast(0.0),
            "joinOperator" to rule.joinOperator.name,
            "enabled" to rule.enabled
        )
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
        put("fundamentalGrowthRules", serializedFundamentalGrowthRules)
        put("fundamentalGrowthMatchMode", fundamentalGrowthMatchMode.name)
        put("fundamentalGrowthMinMatchCount", fundamentalGrowthMinMatchCount.coerceIn(1, 20))
        put("marketCapRules", serializedMarketCapRules)
        marketCapMatchMode?.let { put("marketCapMatchMode", it.name) }
        put("marketCapMinMatchCount", marketCapMinMatchCount.coerceIn(1, 20))
        put("downFrom52WHighRules", serializedDown52WHighRules)
        downFrom52WHighMatchMode?.let { put("downFrom52WHighMatchMode", it.name) }
        put("downFrom52WHighMinMatchCount", downFrom52WHighMinMatchCount.coerceIn(1, 20))
        put("upFrom52WLowRules", serializedUp52WLowRules)
        upFrom52WLowMatchMode?.let { put("upFrom52WLowMatchMode", it.name) }
        put("upFrom52WLowMinMatchCount", upFrom52WLowMinMatchCount.coerceIn(1, 20))
        put("shareholdingPdfEnabled", shareholdingPdfEnabled)
        put("shareholdingPdfJoin", shareholdingPdfJoin.name)
        put("shareholdingPdfOperator", shareholdingPdfOperator.name)
        put("shareholdingPdfThresholdPct", shareholdingPdfThresholdPct.safeFirestoreDouble(0.0).coerceIn(-100.0, 100.0))
        put("shareholdingQoqMatchMode", shareholdingQoqMatchMode.name)
        put("shareholdingQoqMinMatchCount", shareholdingQoqMinMatchCount.coerceIn(1, 20))
        put(
            "shareholdingQoqRules",
            shareholdingQoqRules.take(20).map { rule ->
                mapOf(
                    "id" to rule.id,
                    "metric" to rule.metric.name,
                    "operator" to rule.operator.name,
                    "thresholdPct" to rule.thresholdPct.safeFirestoreDouble(0.0).coerceIn(-100.0, 100.0),
                    "enabled" to rule.enabled
                )
            }
        )
        put("returnPeriodEnabled", returnPeriodEnabled)
        put("returnPeriodJoin", returnPeriodJoin.name)
        put("returnPeriodMatchMode", returnPeriodMatchMode.name)
        put("returnPeriodMinMatchCount", returnPeriodMinMatchCount.coerceIn(1, 20))
        put(
            "returnPeriodRules",
            returnPeriodRules.take(20).map { rule ->
                mapOf(
                    "id" to rule.id,
                    "period" to rule.period.name,
                    "operator" to rule.operator.name,
                    "thresholdPercent" to rule.thresholdPercent.safeFirestoreDouble(0.0).coerceIn(-1000.0, 100000.0),
                    "enabled" to rule.enabled
                )
            }
        )
        put("marginScoreEnabled", marginScoreEnabled)
        put("marginScoreJoin", marginScoreJoin.name)
        put("marginScoreMatchMode", marginScoreMatchMode.name)
        put("marginScoreMinMatchCount", marginScoreMinMatchCount.coerceIn(1, 20))
        put("marginScoreRules",
            marginScoreRules.take(20).map { rule ->
                mapOf(
                    "id" to rule.id,
                    "metric" to rule.metric.name,
                    "operator" to rule.operator.name,
                    "threshold" to rule.threshold.safeFirestoreDouble(0.0).coerceIn(-200.0, 200.0),
                    "enabled" to rule.enabled
                )
            }
        )
        put("volumeSmaEnabled", volumeSmaEnabled)
        put("volumeSmaJoin", volumeSmaJoin.name)
        volumeSmaMatchMode?.let { put("volumeSmaMatchMode", it.name) }
        put("volumeSmaMinMatchCount", volumeSmaMinMatchCount.coerceIn(1, 20))
        put(
            "volumeSmaRules",
            volumeSmaRules.take(20).map { rule ->
                mapOf(
                    "id" to rule.id,
                    "timeframe" to rule.timeframe.name,
                    "smaPeriod" to rule.smaPeriod.coerceIn(1, 500),
                    "operator" to rule.operator.name,
                    "thresholdVolume" to rule.thresholdVolume.safeFirestoreDouble(50_000.0).coerceAtLeast(0.0),
                    "joinOperator" to rule.joinOperator.name,
                    "enabled" to rule.enabled
                )
            }
        )
        put(
            "filterGroups",
            filterGroups.take(25).map { group ->
                val encodedConditions = runCatching {
                    cloudScreenerJson.encodeToString(
                        ListSerializer(ScreenerConditionInstance.serializer()),
                        group.conditions.take(40)
                    )
                }.getOrDefault("[]")
                mapOf(
                    "groupId" to group.groupId,
                    "title" to group.title.take(120),
                    "matchMode" to group.matchMode.name,
                    "minPassN" to group.minPassN.coerceIn(1, 50),
                    "conditionsJson" to encodedConditions
                )
            }
        )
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
        val multiplier = ((m["multiplier"] as? Number)?.toDouble() ?: 2.0).safeFirestoreDouble(2.0).coerceAtLeast(0.01)
        VolumeConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "vol_rule" },
            candlesAgo = candlesAgo,
            smaPeriod = smaPeriod,
            multiplier = multiplier,
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true,
            metric = enumOrNull<VolumeComparisonMetric>(m["metric"] as? String),
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN)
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
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.OR),
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            enabled = (m["enabled"] as? Boolean) ?: true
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
            enabled = (m["enabled"] as? Boolean) ?: true,
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            multiplier = ((m["multiplier"] as? Number)?.toDouble() ?: 1.0).safeFirestoreDouble(1.0).coerceAtLeast(0.01)
        )
    }.orEmpty()

    val rawMaCrossRules = (this["maCrossRules"] as? List<*>)?.mapNotNull { entry ->
        val m = entry as? Map<*, *> ?: return@mapNotNull null
        val pairs = stringList(m["pairs"]).mapNotNull { enumOrNull<MovingAverageCrossPair>(it) }
        val baseMaType = enumOrDefault(m["maType"] as? String, MovingAverageType.EMA)
        MaCrossConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "mac_rule" },
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            maType = baseMaType,
            pairs = pairs.ifEmpty { listOf(MovingAverageCrossPair.P5_GT_10) },
            innerJoin = enumOrDefault(m["innerJoin"] as? String, ConditionLogic.AND),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            matchMode = enumOrNull<ConditionMatchMode>(m["matchMode"] as? String),
            minMatchCount = ((m["minMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
            leftMaType = enumOrDefault(m["leftMaType"] as? String, baseMaType),
            leftPeriod = (m["leftPeriod"] as? Number)?.toInt()?.coerceIn(1, 500),
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            rightMaType = enumOrDefault(m["rightMaType"] as? String, baseMaType),
            rightPeriod = (m["rightPeriod"] as? Number)?.toInt()?.coerceIn(1, 500),
            enabled = (m["enabled"] as? Boolean) ?: true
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
                lookback = enumOrDefault(leftMap["lookback"] as? String, PriceIndicatorLookback.CURRENT),
                candleOffset = (leftMap["candleOffset"] as? Number)?.toInt()?.coerceIn(0, 500),
                rangeMode = enumOrDefault(leftMap["rangeMode"] as? String, PriceIndicatorRangeMode.SINGLE),
                rangeLength = ((leftMap["rangeLength"] as? Number)?.toInt() ?: 20).coerceIn(1, 500)
            ),
            operator = enumOrDefault(m["operator"] as? String, PriceComparisonOperator.GREATER_THAN),
            right = PriceIndicatorOperand(
                source = enumOrDefault(rightMap["source"] as? String, PriceIndicatorSource.HL2),
                timeframe = enumOrDefault(rightMap["timeframe"] as? String, PriceIndicatorTimeframe.D1),
                period = ((rightMap["period"] as? Number)?.toInt() ?: 1).coerceIn(1, 500),
                lookback = enumOrDefault(rightMap["lookback"] as? String, PriceIndicatorLookback.CURRENT),
                candleOffset = (rightMap["candleOffset"] as? Number)?.toInt()?.coerceIn(0, 500),
                rangeMode = enumOrDefault(rightMap["rangeMode"] as? String, PriceIndicatorRangeMode.SINGLE),
                rangeLength = ((rightMap["rangeLength"] as? Number)?.toInt() ?: 20).coerceIn(1, 500)
            ),
            useIncompleteCandle = m["useIncompleteCandle"] as? Boolean,
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true
        )
    }.orEmpty()
    val rawFundamentalGrowthRules = (this["fundamentalGrowthRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
        val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
        val metric = enumOrNull<FundamentalGrowthMetric>(m["metric"] as? String) ?: return@mapIndexedNotNull null
        FundamentalGrowthConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "fg_${idx + 1}" },
            metric = metric,
            minGrowthPercent = ((m["minGrowthPercent"] as? Number)?.toDouble() ?: 10.0).safeFirestoreDouble(10.0),
            maxGrowthPercent = ((m["maxGrowthPercent"] as? Number)?.toDouble() ?: 100.0).safeFirestoreDouble(100.0),
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: false
        )
    }.orEmpty()
    val rawMarketCapRules = (this["marketCapRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
        val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
        com.example.domain.model.MarketCapConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "mcap_${idx + 1}" },
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            minCr = (m["minCr"] as? Number)?.toDouble() ?: 1000.0,
            maxCr = (m["maxCr"] as? Number)?.toDouble() ?: 50000.0,
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true
        )
    }.orEmpty()
    val rawDown52WHighRules = (this["downFrom52WHighRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
        val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
        com.example.domain.model.Week52ConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "h52_${idx + 1}" },
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            thresholdPercent = (m["thresholdPercent"] as? Number)?.toDouble() ?: 5.0,
            maxThresholdPercent = (m["maxThresholdPercent"] as? Number)?.toDouble() ?: 20.0,
            joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
            enabled = (m["enabled"] as? Boolean) ?: true
        )
    }.orEmpty()
    val rawUp52WLowRules = (this["upFrom52WLowRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
        val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
        com.example.domain.model.Week52ConditionRule(
            id = (m["id"] as? String).orEmpty().ifBlank { "l52_${idx + 1}" },
            timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
            operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
            thresholdPercent = (m["thresholdPercent"] as? Number)?.toDouble() ?: 15.0,
            maxThresholdPercent = (m["maxThresholdPercent"] as? Number)?.toDouble() ?: 60.0,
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
        priceIndicatorRules = rawPriceIndicatorRules.ifEmpty { defaultPriceIndicatorRules() },
        fundamentalGrowthRules = rawFundamentalGrowthRules.ifEmpty { defaultFundamentalGrowthRules() },
        fundamentalGrowthMatchMode = enumOrDefault(this["fundamentalGrowthMatchMode"] as? String, ConditionMatchMode.ALL),
        fundamentalGrowthMinMatchCount = ((this["fundamentalGrowthMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        marketCapRules = rawMarketCapRules.ifEmpty { com.example.domain.model.defaultMarketCapRules() },
        marketCapMatchMode = enumOrNull<ConditionMatchMode>(this["marketCapMatchMode"] as? String),
        marketCapMinMatchCount = ((this["marketCapMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        downFrom52WHighRules = rawDown52WHighRules.ifEmpty { com.example.domain.model.defaultDown52WHighRules() },
        downFrom52WHighMatchMode = enumOrNull<ConditionMatchMode>(this["downFrom52WHighMatchMode"] as? String),
        downFrom52WHighMinMatchCount = ((this["downFrom52WHighMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        upFrom52WLowRules = rawUp52WLowRules.ifEmpty { com.example.domain.model.defaultUp52WLowRules() },
        upFrom52WLowMatchMode = enumOrNull<ConditionMatchMode>(this["upFrom52WLowMatchMode"] as? String),
        upFrom52WLowMinMatchCount = ((this["upFrom52WLowMinMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        shareholdingPdfEnabled = (this["shareholdingPdfEnabled"] as? Boolean) ?: false,
        shareholdingPdfJoin = enumOrDefault(this["shareholdingPdfJoin"] as? String, ConditionLogic.AND),
        shareholdingPdfOperator = enumOrDefault(
            this["shareholdingPdfOperator"] as? String,
            com.example.domain.model.PdfComparisonOperator.GREATER_THAN_OR_EQUAL
        ),
        shareholdingPdfThresholdPct = ((this["shareholdingPdfThresholdPct"] as? Number)?.toDouble() ?: 0.0)
            .coerceIn(-100.0, 100.0),
        shareholdingQoqMatchMode = enumOrDefault(this["shareholdingQoqMatchMode"] as? String, ConditionMatchMode.ALL),
        shareholdingQoqMinMatchCount = ((this["shareholdingQoqMinMatchCount"] as? Number)?.toInt() ?: 1).coerceIn(1, 20),
        shareholdingQoqRules = (this["shareholdingQoqRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val metric = enumOrNull<com.example.domain.model.ShareholdingQoqMetric>(m["metric"] as? String)
                ?: return@mapIndexedNotNull null
            com.example.domain.model.ShareholdingQoqConditionRule(
                id = (m["id"] as? String).orEmpty().ifBlank { "sh_${idx + 1}" },
                metric = metric,
                operator = enumOrDefault(
                    m["operator"] as? String,
                    com.example.domain.model.PdfComparisonOperator.GREATER_THAN_OR_EQUAL
                ),
                thresholdPct = ((m["thresholdPct"] as? Number)?.toDouble() ?: 0.0).safeFirestoreDouble(0.0).coerceIn(-100.0, 100.0),
                enabled = (m["enabled"] as? Boolean) ?: false
            )
        }?.takeIf { it.isNotEmpty() } ?: com.example.domain.model.defaultShareholdingQoqRules(),
        returnPeriodEnabled = (this["returnPeriodEnabled"] as? Boolean) ?: false,
        returnPeriodJoin = enumOrDefault(this["returnPeriodJoin"] as? String, ConditionLogic.AND),
        returnPeriodMatchMode = enumOrDefault(this["returnPeriodMatchMode"] as? String, ConditionMatchMode.ALL),
        returnPeriodMinMatchCount = ((this["returnPeriodMinMatchCount"] as? Number)?.toInt() ?: 1).coerceIn(1, 20),
        returnPeriodRules = (this["returnPeriodRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val period = enumOrNull<com.example.domain.model.ReturnPeriod>(m["period"] as? String)
                ?: return@mapIndexedNotNull null
            com.example.domain.model.ReturnPeriodConditionRule(
                id = (m["id"] as? String).orEmpty().ifBlank { "ret_${idx + 1}" },
                period = period,
                operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
                thresholdPercent = ((m["thresholdPercent"] as? Number)?.toDouble() ?: 0.0).safeFirestoreDouble(0.0).coerceIn(-1000.0, 100000.0),
                enabled = (m["enabled"] as? Boolean) ?: false
            )
        }?.takeIf { it.isNotEmpty() } ?: com.example.domain.model.defaultReturnPeriodRules(),
        marginScoreEnabled = (this["marginScoreEnabled"] as? Boolean) ?: false,
        marginScoreJoin = enumOrDefault(this["marginScoreJoin"] as? String, ConditionLogic.AND),
        marginScoreMatchMode = enumOrDefault(this["marginScoreMatchMode"] as? String, ConditionMatchMode.ALL),
        marginScoreMinMatchCount = ((this["marginScoreMinMatchCount"] as? Number)?.toInt() ?: 1).coerceIn(1, 20),
        marginScoreRules = (this["marginScoreRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val metric = enumOrNull<com.example.domain.model.MarginFilterMetric>(m["metric"] as? String)
                ?: return@mapIndexedNotNull null
            com.example.domain.model.MarginScoreConditionRule(
                id = (m["id"] as? String).orEmpty().ifBlank { "ms_${idx + 1}" },
                metric = metric,
                operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
                threshold = ((m["threshold"] as? Number)?.toDouble() ?: 0.0).safeFirestoreDouble(0.0).coerceIn(-200.0, 200.0),
                enabled = (m["enabled"] as? Boolean) ?: false
            )
        }?.takeIf { it.isNotEmpty() } ?: com.example.domain.model.defaultMarginScoreRules(),
        volumeSmaEnabled = (this["volumeSmaEnabled"] as? Boolean) ?: false,
        volumeSmaJoin = enumOrDefault(this["volumeSmaJoin"] as? String, ConditionLogic.AND),
        volumeSmaMatchMode = enumOrNull<ConditionMatchMode>(this["volumeSmaMatchMode"] as? String),
        volumeSmaMinMatchCount = ((this["volumeSmaMinMatchCount"] as? Number)?.toInt() ?: 1).coerceIn(1, 20),
        volumeSmaRules = (this["volumeSmaRules"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            VolumeSmaConditionRule(
                id = (m["id"] as? String).orEmpty().ifBlank { "vol_sma_${idx + 1}" },
                timeframe = enumOrDefault(m["timeframe"] as? String, ChartTimeframe.D1),
                smaPeriod = ((m["smaPeriod"] as? Number)?.toInt() ?: 20).coerceIn(1, 500),
                operator = enumOrDefault(m["operator"] as? String, com.example.domain.model.RuleComparisonOperator.GREATER_THAN),
                thresholdVolume = ((m["thresholdVolume"] as? Number)?.toDouble() ?: 50_000.0)
                    .safeFirestoreDouble(50_000.0)
                    .coerceAtLeast(0.0),
                joinOperator = enumOrDefault(m["joinOperator"] as? String, ConditionLogic.AND),
                enabled = (m["enabled"] as? Boolean) ?: true
            )
        }?.takeIf { it.isNotEmpty() } ?: defaultVolumeSmaConditionRules(),
        filterGroups = (this["filterGroups"] as? List<*>)?.mapIndexedNotNull { idx, raw ->
            val m = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val groupId = (m["groupId"] as? String).orEmpty().ifBlank { "grp_${idx + 1}" }
            val title = (m["title"] as? String).orEmpty().ifBlank { "Filter Group ${idx + 1}" }
            val matchMode = enumOrDefault(m["matchMode"] as? String, ConditionMatchMode.AT_LEAST_N)
            val minPassN = ((m["minPassN"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
            val conditionsJson = m["conditionsJson"] as? String
            val conditions = if (!conditionsJson.isNullOrBlank()) {
                runCatching {
                    cloudScreenerJson.decodeFromString(
                        ListSerializer(ScreenerConditionInstance.serializer()),
                        conditionsJson
                    )
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            ScreenerFilterGroup(
                groupId = groupId,
                title = title,
                matchMode = matchMode,
                minPassN = minPassN,
                conditions = conditions
            )
        }.orEmpty()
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
