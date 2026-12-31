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
import com.example.domain.model.PriceAlertType
import com.example.domain.model.StockPriceAlert
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

data class FirestorePagedResult<T>(
    val items: List<T>,
    val lastSnapshot: DocumentSnapshot? = null,
    val hasMore: Boolean = false
)

data class SyncedScreenersBundle(
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap(),
    val deletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet(),
    val deletedTabIds: Set<String> = emptySet(),
    val deletedScreenerTimestamps: Map<String, Long> = emptyMap(),
    val deletedBuiltInTimestamps: Map<GrowwScreenerTab, Long> = emptyMap()
)

data class RemoteMasterQualityPool(
    val scanDate: String = "",
    val updatedAtMillis: Long = 0L,
    val activeSymbols: List<String> = emptyList()
)

data class ForceSyncResult(
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInConfigs: Map<GrowwScreenerTab, SavedScreener> = emptyMap(),
    val deletedBuiltInTabs: Set<GrowwScreenerTab> = emptySet(),
    val deletedTabIds: Set<String> = emptySet(),
    val deletedScreenerTimestamps: Map<String, Long> = emptyMap(),
    val deletedBuiltInTimestamps: Map<GrowwScreenerTab, Long> = emptyMap(),
    val watchlistSymbols: Set<String> = emptySet(),
    val masterQualityPool: RemoteMasterQualityPool? = null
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

    fun clearBackoff() {
        consecutiveNetworkErrors = 0
        firestoreBackoffUntilMillis = 0L
    }

    /**
     * Waits until FirebaseAuth.getInstance().currentUser matches [expectedUserId] and holds a
     * valid ID token before attaching Firestore snapshot listeners or executing reads/writes.
     * Prevents unauthenticated early calls that fail with PERMISSION_DENIED.
     */
    suspend fun awaitValidAuthUser(
        expectedUserId: String,
        forceRefreshToken: Boolean = false,
        timeoutMs: Long = AUTH_WAIT_TIMEOUT_MS
    ): Boolean {
        if (expectedUserId.isBlank()) return false
        val auth = runCatching { FirebaseAuth.getInstance() }.getOrNull()
            ?: return appContext == null
        val matchedUser = withTimeoutOrNull(timeoutMs) {
            val existing = auth.currentUser
            if (existing != null && existing.uid == expectedUserId) {
                existing
            } else {
                suspendCancellableCoroutine { cont ->
                    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
                        val candidate = firebaseAuth.currentUser
                        if (candidate != null && candidate.uid == expectedUserId && cont.isActive) {
                            cont.resume(candidate)
                        }
                    }
                    auth.addAuthStateListener(listener)
                    cont.invokeOnCancellation { auth.removeAuthStateListener(listener) }
                }
            }
        } ?: return false

        return try {
            val tokenResult = matchedUser.getIdToken(forceRefreshToken).await()
            !tokenResult?.token.isNullOrBlank()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Auth token refresh failed for cloud sync: ${e.message}")
            false
        }
    }

    private fun userDoc(userId: String) = db.collection("users").document(userId)

    private fun metaSyncStateDoc(userId: String) =
        userDoc(userId).collection("meta").document("syncState")

    private fun metaDeletedTabsDoc(userId: String) =
        userDoc(userId).collection("meta").document("deletedTabs")

    private fun watchlistCollection(userId: String) =
        userDoc(userId).collection("watchlist")

    private fun screenersCollection(userId: String) =
        userDoc(userId).collection("screeners")

    private fun tabsCollection(userId: String) =
        userDoc(userId).collection("tabs")

    private fun masterQualityDoc(userId: String) =
        userDoc(userId).collection("master_quality").document("latest")

    private fun alertsCollection(userId: String) =
        userDoc(userId).collection("alerts")

    private fun alertHistoryCollection(userId: String) =
        userDoc(userId).collection("alert_history")

    private fun portfolioCollection(userId: String) =
        userDoc(userId).collection("portfolio")

    fun observeWatchlistSymbols(
        userId: String,
        limit: Long = MAX_LIVE_WATCHLIST_DOCS
    ): Flow<Set<String>> = flow {
        if (shouldSkipFirestoreNetwork()) return@flow
        if (!awaitValidAuthUser(userId)) {
            Log.w(TAG, "Skipping watchlist listener: valid auth token unavailable for $userId")
            return@flow
        }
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
    private val tabCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val alertCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val alertHistoryCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val masterQualityCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
    private val seededUserIdsCache = ConcurrentHashMap.newKeySet<String>()

    private fun watchlistCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun portfolioCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun screenerCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun tabCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun alertCacheKey(userId: String, docId: String): String = "$userId/$docId"
    private fun alertHistoryCacheKey(userId: String, docId: String): String = "$userId/$docId"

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
    ): Flow<SyncedScreenersBundle> = flow<SyncedScreenersBundle> {
        if (shouldSkipFirestoreNetwork()) {
            SyncDiagnosticsStore.logWarn("Skipping screeners/tabs listener: offline or backoff active for uid=$userId")
            return@flow
        }
        if (!awaitValidAuthUser(userId)) {
            SyncDiagnosticsStore.logWarn("Skipping screeners/tabs listener: valid auth token unavailable for uid=$userId")
            return@flow
        }
        runCatching { db.enableNetwork() }

        data class ScreenerSnapshotData(
            val savedById: Map<String, SavedScreener>,
            val legacyBuiltIns: Map<GrowwScreenerTab, SavedScreener>,
            val tombstoneTimestamps: Map<String, Long>,
            val deletedBuiltInTimestamps: Map<GrowwScreenerTab, Long>
        )

        data class TabSnapshotData(
            val builtIns: Map<GrowwScreenerTab, SavedScreener>,
            val deletedBuiltInTimestamps: Map<GrowwScreenerTab, Long>
        )

        val customScreenersFlow: Flow<ScreenerSnapshotData> =
            screenersCollection(userId)
                .limit(limit.coerceIn(1L, 300L))
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    val savedById = LinkedHashMap<String, SavedScreener>()
                    val legacyBuiltIns = mutableMapOf<GrowwScreenerTab, SavedScreener>()
                    val docTombstoneTimestamps = LinkedHashMap<String, Long>()
                    val docDeletedBuiltInTimestamps = LinkedHashMap<GrowwScreenerTab, Long>()
                    for (doc in snapshot.documents) {
                        doc.getTimestamp("createdAt")?.let { ts ->
                            screenerCreatedAtCache[screenerCacheKey(userId, doc.id)] = ts
                        }
                        val isTombstone = doc.getBoolean("isDeleted") == true
                        val isBuiltIn = doc.getBoolean("isBuiltIn") ?: false
                        if (isTombstone) {
                            val tombstoneTs = doc.resolveTombstoneTimestampMillis()
                            docTombstoneTimestamps[doc.id] = maxOf(docTombstoneTimestamps[doc.id] ?: 0L, tombstoneTs)
                            doc.getString("id")?.trim()?.takeIf { it.isNotEmpty() }?.let { rawId ->
                                docTombstoneTimestamps[rawId] = maxOf(docTombstoneTimestamps[rawId] ?: 0L, tombstoneTs)
                            }
                            if (isBuiltIn) {
                                enumOrNull<GrowwScreenerTab>(doc.getString("screenerTab"))?.let { tab ->
                                    docDeletedBuiltInTimestamps[tab] = maxOf(docDeletedBuiltInTimestamps[tab] ?: 0L, tombstoneTs)
                                }
                            }
                            continue
                        }
                        val screener = doc.toSavedScreenerOrNull() ?: run {
                            SyncDiagnosticsStore.logWarn("Skipped unreadable screener doc id=${doc.id} path=${doc.reference.path}")
                            continue
                        }
                        if (isBuiltIn || screener.id.startsWith("builtin_")) {
                            legacyBuiltIns[screener.screenerTab] = screener
                        } else {
                            // Strict unique ID deduplication — never merge by display name
                            savedById[screener.id] = screener
                        }
                    }
                    ScreenerSnapshotData(savedById, legacyBuiltIns, docTombstoneTimestamps, docDeletedBuiltInTimestamps)
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    SyncDiagnosticsStore.logPullFail("users/$userId/screeners", err)
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "screeners")
                    } else {
                        throw CloudPathException("users/$userId/screeners", err)
                    }
                }

        val tabsFlow: Flow<TabSnapshotData> =
            tabsCollection(userId)
                .limit(50L)
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    val builtIns = mutableMapOf<GrowwScreenerTab, SavedScreener>()
                    val deletedBuiltInTimestamps = LinkedHashMap<GrowwScreenerTab, Long>()
                    for (doc in snapshot.documents) {
                        doc.getTimestamp("createdAt")?.let { ts ->
                            tabCreatedAtCache[tabCacheKey(userId, doc.id)] = ts
                        }
                        val isTombstone = doc.getBoolean("isDeleted") == true
                        val tabFromDoc = enumOrNull<GrowwScreenerTab>(doc.getString("screenerTab"))
                            ?: builtInTabFromDocId(doc.id)
                        if (isTombstone) {
                            val tombstoneTs = doc.resolveTombstoneTimestampMillis()
                            tabFromDoc?.let { tab ->
                                deletedBuiltInTimestamps[tab] = maxOf(deletedBuiltInTimestamps[tab] ?: 0L, tombstoneTs)
                            }
                            continue
                        }
                        val tabCfg = doc.toSavedScreenerOrNull() ?: run {
                            SyncDiagnosticsStore.logWarn("Skipped unreadable tab doc id=${doc.id} path=${doc.reference.path}")
                            continue
                        }
                        builtIns[tabCfg.screenerTab] = tabCfg
                    }
                    TabSnapshotData(builtIns, deletedBuiltInTimestamps)
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    SyncDiagnosticsStore.logPullFail("users/$userId/tabs", err)
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "tabs")
                    } else {
                        throw CloudPathException("users/$userId/tabs", err)
                    }
                }

        val deletedMetaFlow: Flow<Set<String>> = metaDeletedTabsDoc(userId)
            .snapshots()
            .map { snapshot ->
                if (!snapshot.exists()) return@map emptySet<String>()
                stringList(snapshot.get("deletedIds")).toSet()
            }
            .catch { err ->
                if (err is CancellationException) throw err
                SyncDiagnosticsStore.logPullFail("users/$userId/meta/deletedTabs", err)
                if (isDnsOrConnectivityError(err)) {
                    tripFirestoreNetworkBackoff(err, "deletedTabs")
                }
                emit(emptySet())
            }

        emitAll(
            combine(
                customScreenersFlow,
                tabsFlow.onStart { emit(TabSnapshotData(emptyMap(), emptyMap())) },
                deletedMetaFlow.onStart { emit(emptySet<String>()) }
            ) { screenerData, tabData, metaDeletedIds ->
                val allDeletedTimestamps = LinkedHashMap<String, Long>(screenerData.tombstoneTimestamps)
                val allDeletedIds = LinkedHashSet<String>()
                allDeletedIds.addAll(metaDeletedIds)
                allDeletedIds.addAll(allDeletedTimestamps.keys)

                val allDeletedBuiltInTimestamps = LinkedHashMap<GrowwScreenerTab, Long>(screenerData.deletedBuiltInTimestamps)
                tabData.deletedBuiltInTimestamps.forEach { (tab, ts) ->
                    allDeletedBuiltInTimestamps[tab] = maxOf(allDeletedBuiltInTimestamps[tab] ?: 0L, ts)
                }
                val allDeletedBuiltIns = LinkedHashSet<GrowwScreenerTab>()
                allDeletedBuiltIns.addAll(allDeletedBuiltInTimestamps.keys)
                for (rawId in allDeletedIds) {
                    builtInTabFromDocId(rawId)?.let { allDeletedBuiltIns.add(it) }
                }

                val mergedBuiltIns = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
                screenerData.legacyBuiltIns.forEach { (tab, cfg) ->
                    val tombTs = allDeletedBuiltInTimestamps[tab] ?: 0L
                    if (tab !in allDeletedBuiltIns || (tombTs > 0L && cfg.updatedAtMillis > tombTs)) {
                        mergedBuiltIns[tab] = cfg
                    }
                }
                tabData.builtIns.forEach { (tab, cfg) ->
                    val tombTs = allDeletedBuiltInTimestamps[tab] ?: 0L
                    if (tab !in allDeletedBuiltIns || (tombTs > 0L && cfg.updatedAtMillis > tombTs)) {
                        val existing = mergedBuiltIns[tab]
                        if (existing == null || cfg.updatedAtMillis > existing.updatedAtMillis) {
                            mergedBuiltIns[tab] = cfg
                        }
                    }
                }

                val activeSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                    screenerData.savedById.values.filterNot { screener ->
                        if (com.example.domain.indicator.isMasterQualityScreener(screener)) {
                            false
                        } else {
                            val tombTs = maxOf(
                                allDeletedTimestamps[screener.id] ?: 0L,
                                allDeletedTimestamps[sanitizeDocId(screener.id)] ?: 0L
                            )
                            val metaOnlyDeleted = tombTs == 0L &&
                                (screener.id in metaDeletedIds || sanitizeDocId(screener.id) in metaDeletedIds)
                            screener.isDeleted || metaOnlyDeleted || (tombTs > 0L && screener.updatedAtMillis <= tombTs)
                        }
                    }
                )

                SyncedScreenersBundle(
                    savedScreeners = activeSaved,
                    builtInConfigs = mergedBuiltIns,
                    deletedBuiltInTabs = allDeletedBuiltIns,
                    deletedTabIds = allDeletedIds,
                    deletedScreenerTimestamps = allDeletedTimestamps,
                    deletedBuiltInTimestamps = allDeletedBuiltInTimestamps
                )
            }
        )
    }.flowOn(Dispatchers.IO)

    fun observePriceAlerts(
        userId: String,
        limit: Long = 200L
    ): Flow<List<StockPriceAlert>> = flow {
        if (shouldSkipFirestoreNetwork()) return@flow
        if (!awaitValidAuthUser(userId)) return@flow
        runCatching { db.enableNetwork() }
        emitAll(
            alertsCollection(userId)
                .orderBy("createdAtMillis", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 500L))
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    snapshot.documents.mapNotNull { doc ->
                        doc.getTimestamp("createdAt")?.let { ts ->
                            alertCreatedAtCache[alertCacheKey(userId, doc.id)] = ts
                        }
                        doc.toStockPriceAlertOrNull()
                    }
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "alerts")
                    } else {
                        throw CloudPathException("users/$userId/alerts", err)
                    }
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun upsertPriceAlert(userId: String, alert: StockPriceAlert) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || alert.id.isBlank()) return@withContext
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                "users/$userId/alerts",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        val docId = sanitizeDocId(alert.id)
        val docRef = alertsCollection(userId).document(docId)
        val cacheKey = alertCacheKey(userId, docId)
        try {
            val knownCreatedAt = alertCreatedAtCache[cacheKey]
                ?: runCatching { docRef.get(Source.CACHE).await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { alertCreatedAtCache[cacheKey] = it }

            val baseFields = alert.toFirestoreMutableMap(userId)
            val payload = if (knownCreatedAt != null) {
                baseFields
            } else {
                baseFields + ("createdAt" to FieldValue.serverTimestamp())
            }
            try {
                docRef.set(payload, SetOptions.merge()).await()
            } catch (setErr: Exception) {
                if (setErr is CancellationException) throw setErr
                if (knownCreatedAt == null &&
                    unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                ) {
                    val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
                    if (serverSnap?.exists() == true) {
                        serverSnap.getTimestamp("createdAt")?.let { alertCreatedAtCache[cacheKey] = it }
                        docRef.set(baseFields, SetOptions.merge()).await()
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
            throw CloudPathException(docRef.path, e)
        }
    }

    suspend fun deletePriceAlert(userId: String, alertId: String) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || alertId.isBlank()) return@withContext
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                "users/$userId/alerts",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        val docId = sanitizeDocId(alertId)
        val docRef = alertsCollection(userId).document(docId)
        alertCreatedAtCache.remove(alertCacheKey(userId, docId))
        try {
            docRef.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw CloudPathException(docRef.path, e)
        }
    }

    fun observeAlertHistory(
        userId: String,
        limit: Long = com.example.notifications.ScreenerNewStockAlertTracker.MAX_ALERT_HISTORY_ITEMS.toLong()
    ): Flow<List<com.example.notifications.NewStockAlertNotificationItem>> = flow {
        if (shouldSkipFirestoreNetwork()) return@flow
        if (!awaitValidAuthUser(userId)) return@flow
        runCatching { db.enableNetwork() }
        emitAll(
            alertHistoryCollection(userId)
                .orderBy("lastHitTimestamp", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 200L))
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    snapshot.documents.mapNotNull { doc ->
                        doc.getTimestamp("createdAt")?.let { ts ->
                            alertHistoryCreatedAtCache[alertHistoryCacheKey(userId, doc.id)] = ts
                        }
                        doc.toAlertHistoryItemOrNull()
                    }
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "alert_history")
                    } else {
                        throw CloudPathException("users/$userId/alert_history", err)
                    }
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun upsertAlertHistoryEntries(
        userId: String,
        items: List<com.example.notifications.NewStockAlertNotificationItem>
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || items.isEmpty()) return@withContext
        if (shouldSkipFirestoreNetwork()) return@withContext
        if (!awaitValidAuthUser(userId)) return@withContext
        val normalized = com.example.notifications.ScreenerNewStockAlertTracker
            .normalizeAndDeduplicateHistory(items)
        for (item in normalized) {
            val docId = sanitizeDocId(
                com.example.notifications.ScreenerNewStockAlertTracker.alertHistoryKey(
                    item.screenerId,
                    item.symbol
                )
            )
            val docRef = alertHistoryCollection(userId).document(docId)
            val cacheKey = alertHistoryCacheKey(userId, docId)
            try {
                val knownCreatedAt = alertHistoryCreatedAtCache[cacheKey]
                    ?: runCatching { docRef.get(Source.CACHE).await() }
                        .getOrNull()
                        ?.takeIf { it.exists() }
                        ?.getTimestamp("createdAt")
                        ?.also { alertHistoryCreatedAtCache[cacheKey] = it }

                val baseFields = item.toAlertHistoryFirestoreMap(userId, docId)
                val payload = if (knownCreatedAt != null) {
                    baseFields
                } else {
                    baseFields + ("createdAt" to FieldValue.serverTimestamp())
                }
                try {
                    docRef.set(payload, SetOptions.merge()).await()
                } catch (setErr: Exception) {
                    if (setErr is CancellationException) throw setErr
                    if (knownCreatedAt == null &&
                        unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    ) {
                        val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
                        if (serverSnap?.exists() == true) {
                            serverSnap.getTimestamp("createdAt")?.let { alertHistoryCreatedAtCache[cacheKey] = it }
                            docRef.set(baseFields, SetOptions.merge()).await()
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
                if (isDnsOrConnectivityError(e)) {
                    tripFirestoreNetworkBackoff(e, "alert_history_upsert")
                    return@withContext
                }
                Log.w(TAG, "Failed to sync alert history $docId: ${e.message}")
            }
        }
        markFirestoreHealthy()
    }

    suspend fun markAlertHistoryRead(
        userId: String,
        item: com.example.notifications.NewStockAlertNotificationItem
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext
        if (shouldSkipFirestoreNetwork()) return@withContext
        if (!awaitValidAuthUser(userId)) return@withContext
        val docId = sanitizeDocId(
            com.example.notifications.ScreenerNewStockAlertTracker.alertHistoryKey(
                item.screenerId,
                item.symbol
            )
        )
        val docRef = alertHistoryCollection(userId).document(docId)
        try {
            docRef.set(
                mapOf(
                    "isRead" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            markFirestoreHealthy()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (unwrapFirestoreError(e)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                upsertAlertHistoryEntries(userId, listOf(item.copy(isRead = true)))
            } else if (isDnsOrConnectivityError(e)) {
                tripFirestoreNetworkBackoff(e, "alert_history_read")
            } else {
                Log.w(TAG, "Failed to mark alert history read $docId: ${e.message}")
            }
        }
    }

    suspend fun deleteAlertHistoryEntry(
        userId: String,
        symbol: String
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || symbol.isBlank()) return@withContext
        if (shouldSkipFirestoreNetwork()) return@withContext
        if (!awaitValidAuthUser(userId)) return@withContext
        val docId = sanitizeDocId(
            com.example.notifications.ScreenerNewStockAlertTracker.alertHistorySymbolKey(symbol)
        )
        try {
            alertHistoryCollection(userId).document(docId).delete().await()
            alertHistoryCreatedAtCache.remove(alertHistoryCacheKey(userId, docId))
            markFirestoreHealthy()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDnsOrConnectivityError(e)) {
                tripFirestoreNetworkBackoff(e, "alert_history_delete")
            } else {
                Log.w(TAG, "Failed to delete alert history $docId: ${e.message}")
            }
        }
    }

    suspend fun markAllAlertHistoryRead(
        userId: String,
        items: List<com.example.notifications.NewStockAlertNotificationItem>
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || items.isEmpty()) return@withContext
        if (shouldSkipFirestoreNetwork()) return@withContext
        if (!awaitValidAuthUser(userId)) return@withContext
        val ops: List<(WriteBatch) -> Unit> = items.map { item ->
            val docId = sanitizeDocId(
                com.example.notifications.ScreenerNewStockAlertTracker.alertHistoryKey(
                    item.screenerId,
                    item.symbol
                )
            )
            val docRef = alertHistoryCollection(userId).document(docId)
            val patch = mapOf(
                "isRead" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val op: (WriteBatch) -> Unit = { batch -> batch.set(docRef, patch, SetOptions.merge()) }
            op
        }
        try {
            commitBatchOpsInChunks(ops)
            markFirestoreHealthy()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDnsOrConnectivityError(e)) {
                tripFirestoreNetworkBackoff(e, "alert_history_mark_all")
            } else {
                Log.w(TAG, "Batch mark-all-read fallback to upsert: ${e.message}")
                upsertAlertHistoryEntries(userId, items.map { it.copy(isRead = true) })
            }
        }
    }

    suspend fun pruneAlertHistoryOverflow(
        userId: String,
        maxItems: Int = com.example.notifications.ScreenerNewStockAlertTracker.MAX_ALERT_HISTORY_ITEMS
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || shouldSkipFirestoreNetwork()) return@withContext
        if (!awaitValidAuthUser(userId)) return@withContext
        try {
            val snap = alertHistoryCollection(userId)
                .orderBy("lastHitTimestamp", Query.Direction.DESCENDING)
                .limit(250L)
                .get(Source.SERVER)
                .await()
            if (snap.documents.size <= maxItems) return@withContext
            val toDelete = snap.documents.drop(maxItems)
            val ops: List<(WriteBatch) -> Unit> = toDelete.map { doc ->
                alertHistoryCreatedAtCache.remove(alertHistoryCacheKey(userId, doc.id))
                val op: (WriteBatch) -> Unit = { batch -> batch.delete(doc.reference) }
                op
            }
            commitBatchOpsInChunks(ops)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Alert history overflow pruning skipped: ${e.message}")
        }
    }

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
        if (!awaitValidAuthUser(userId)) {
            Log.w(TAG, "Skipping portfolio listener: valid auth token unavailable for $userId")
            return@flow
        }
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
                        throw CloudPathException("users/$userId/portfolio", err)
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
        if (!awaitValidAuthUser(userId)) return@withContext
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
                val op: (WriteBatch) -> Unit = { batch -> batch.set(ref, payload, SetOptions.merge()) }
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
                val basePayload = mapOf(
                    "userId" to userId,
                    "symbol" to holding.symbol,
                    "quantity" to holding.quantity.coerceAtLeast(0.0),
                    "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                    "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val payload = if (existingCreatedAt != null) {
                    basePayload
                } else {
                    basePayload + ("createdAt" to FieldValue.serverTimestamp())
                }
                ops.add { batch -> batch.set(docRef, payload, SetOptions.merge()) }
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
        localBuiltIns: Map<GrowwScreenerTab, SavedScreener>,
        localTombstones: Map<String, Long> = emptyMap()
    ) = withContext(Dispatchers.IO) {
        if (userId in seededUserIdsCache || shouldSkipFirestoreNetwork()) return@withContext
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                "users/$userId/meta/syncState",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        val metaRef = metaSyncStateDoc(userId)
        try {
            // Always verify against Source.SERVER before seeding so a newly signed-in device
            // never overwrites or resurrects deleted tabs from an empty local cache.
            val metaSnap = metaRef.get(Source.SERVER).await()
            markFirestoreHealthy()
            if (metaSnap.exists() && metaSnap.getBoolean("seededFromLocal") == true) {
                seededUserIdsCache.add(userId)
                return@withContext
            }

            val deletedIdsOnServer = runCatching {
                metaDeletedTabsDoc(userId).get(Source.SERVER).await()
            }.getOrNull()?.let { stringList(it.get("deletedIds")).toSet() }.orEmpty()

            val ops = mutableListOf<(WriteBatch) -> Unit>()
            if (localWatchlist.isNotEmpty()) {
                val existingWatchlist = watchlistCollection(userId).limit(1).get(Source.SERVER).await()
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
                        ops.add { batch -> batch.set(ref, payload, SetOptions.merge()) }
                    }
                }
            }

            if (localSaved.isNotEmpty()) {
                val existingScreeners = screenersCollection(userId).limit(1).get(Source.SERVER).await()
                if (existingScreeners.isEmpty) {
                    localSaved
                        .filterNot { screener ->
                            if (com.example.domain.indicator.isMasterQualityScreener(screener)) {
                                false
                            } else {
                                val localTombTs = maxOf(
                                    localTombstones[screener.id] ?: 0L,
                                    localTombstones[sanitizeDocId(screener.id)] ?: 0L
                                )
                                screener.isDeleted ||
                                    screener.id in deletedIdsOnServer ||
                                    sanitizeDocId(screener.id) in deletedIdsOnServer ||
                                    (localTombTs > 0L && screener.updatedAtMillis <= localTombTs)
                            }
                        }
                        .distinctBy { it.id }
                        .forEachIndexed { idx, screener ->
                            val ref = screenersCollection(userId).document(sanitizeDocId(screener.id))
                            val payload = screener.copy(sortOrder = idx, isDeleted = false).toFirestoreMap(
                                userId = userId,
                                isBuiltIn = false,
                                includeCreatedAt = true,
                                preserveZeroUpdatedAt = true
                            )
                            ops.add { batch -> batch.set(ref, payload, SetOptions.merge()) }
                        }
                }
            }
            // Legacy GrowwScreenerTab built-in docs are no longer auto-seeded; only Master Quality Screener,
            // Dynamic Setups, and user-saved custom screeners are synced going forward.

            val metaBasePayload = mapOf<String, Any>(
                "userId" to userId,
                "seededFromLocal" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val metaPayload = if (metaSnap.exists()) {
                metaBasePayload
            } else {
                metaBasePayload + ("createdAt" to FieldValue.serverTimestamp())
            }
            ops.add { batch -> batch.set(metaRef, metaPayload, SetOptions.merge()) }
            commitBatchOpsInChunks(ops)
            seededUserIdsCache.add(userId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDnsOrConnectivityError(e)) {
                tripFirestoreNetworkBackoff(e, "seed_local")
                return@withContext
            }
            handleFirestoreError(e, OperationType.WRITE, metaRef.path)
            throw CloudPathException(metaRef.path, e)
        }
    }

    suspend fun setWatchlistSymbol(userId: String, symbol: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                "users/$userId/watchlist",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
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
                val mergeFields = mapOf<String, Any>(
                    "userId" to userId,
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
                val knownExists = existingCreatedAt != null

                if (knownExists) {
                    docRef.set(mergeFields, SetOptions.merge()).await()
                } else {
                    try {
                        docRef.set(createPayload, SetOptions.merge()).await()
                    } catch (setErr: Exception) {
                        if (setErr is CancellationException) throw setErr
                        if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                            val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
                            if (serverSnap?.exists() == true) {
                                serverSnap.getTimestamp("createdAt")?.let { watchlistCreatedAtCache[cacheKey] = it }
                                docRef.set(mergeFields, SetOptions.merge()).await()
                            } else {
                                throw setErr
                            }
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
            throw CloudPathException(docRef.path, e)
        }
    }

    suspend fun saveScreener(
        userId: String,
        screener: SavedScreener,
        isBuiltIn: Boolean,
        preserveZeroUpdatedAt: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val stableId = if (isBuiltIn) {
            builtInDocId(screener.screenerTab)
        } else {
            sanitizeDocId(screener.id)
        }
        if (!isBuiltIn && screener.isDeleted && !com.example.domain.indicator.isMasterQualityScreener(screener)) {
            deleteScreener(
                userId = userId,
                screenerId = screener.id,
                deletedAtMillis = screener.effectiveMutationTimestamp().takeIf { it > 0L } ?: System.currentTimeMillis()
            )
            return@withContext
        }
        val effectiveUpdatedAt = if (preserveZeroUpdatedAt) {
            screener.updatedAtMillis.coerceAtLeast(0L)
        } else {
            screener.updatedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        }
        val stampedScreener = screener.copy(
            id = (if (isBuiltIn) builtInDocId(screener.screenerTab) else screener.id).take(96),
            updatedAtMillis = effectiveUpdatedAt
        )
        val conditionCount = stampedScreener.conditionConfig.toEffectiveFilterGroups()
            .sumOf { g -> g.conditions.count { it.enabled } }
        val docRef = screenersCollection(userId).document(stableId)
        if (!awaitValidAuthUser(userId)) {
            val authErr = IllegalStateException("Google Sign-In session is not ready.")
            SyncDiagnosticsStore.logPushFail(
                uid = userId,
                path = docRef.path,
                screenerId = stampedScreener.id,
                conditionCount = conditionCount,
                updatedAt = effectiveUpdatedAt,
                error = authErr
            )
            throw CloudPathException(docRef.path, authErr)
        }
        val cacheKey = screenerCacheKey(userId, stableId)
        try {
            val cachedCreatedAt = screenerCreatedAtCache[cacheKey]
                ?: runCatching { docRef.get(Source.CACHE).await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { screenerCreatedAtCache[cacheKey] = it }
                ?: runCatching { docRef.get(Source.SERVER).await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { screenerCreatedAtCache[cacheKey] = it }

            val payload = stampedScreener.toFirestoreMap(
                userId = userId,
                isBuiltIn = isBuiltIn,
                includeCreatedAt = true,
                existingCreatedAt = cachedCreatedAt,
                preserveZeroUpdatedAt = preserveZeroUpdatedAt
            )
            // Hard overwrite (no SetOptions.merge()) so stale nested conditionConfig/filterGroups keys are removed.
            try {
                docRef.set(payload).await()
            } catch (setErr: Exception) {
                if (setErr is CancellationException) throw setErr
                if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    val serverCreatedAt = runCatching { docRef.get(Source.SERVER).await() }
                        .getOrNull()
                        ?.takeIf { it.exists() }
                        ?.getTimestamp("createdAt")
                        ?.also { screenerCreatedAtCache[cacheKey] = it }
                    if (serverCreatedAt != null && serverCreatedAt != cachedCreatedAt) {
                        docRef.set(
                            stampedScreener.toFirestoreMap(
                                userId = userId,
                                isBuiltIn = isBuiltIn,
                                includeCreatedAt = true,
                                existingCreatedAt = serverCreatedAt,
                                preserveZeroUpdatedAt = preserveZeroUpdatedAt
                            )
                        ).await()
                    } else {
                        throw setErr
                    }
                } else {
                    throw setErr
                }
            }
            if (isBuiltIn) {
                removeIdsFromDeletedTabs(
                    userId,
                    listOf(stampedScreener.screenerTab.name, tabDocId(stampedScreener.screenerTab), stableId)
                )
            } else {
                removeIdsFromDeletedTabs(userId, listOf(stampedScreener.id, stableId))
            }
            SyncDiagnosticsStore.logPushOk(
                uid = userId,
                path = docRef.path,
                screenerId = stampedScreener.id,
                conditionCount = conditionCount,
                updatedAt = effectiveUpdatedAt
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncDiagnosticsStore.logPushFail(
                uid = userId,
                path = docRef.path,
                screenerId = stampedScreener.id,
                conditionCount = conditionCount,
                updatedAt = effectiveUpdatedAt,
                error = e
            )
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            throw CloudPathException(docRef.path, e)
        }
    }

    private suspend fun addIdsToDeletedTabs(userId: String, ids: Collection<String>) {
        val cleanIds = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) return
        val ref = metaDeletedTabsDoc(userId)
        val snap = runCatching { ref.get(Source.SERVER).await() }.getOrNull()
        val payload = if (snap?.exists() == true) {
            val existing = stringList(snap.get("deletedIds"))
            val merged = (existing + cleanIds).distinct()
            if (merged.size > 200) {
                mapOf(
                    "userId" to userId,
                    "deletedIds" to merged.takeLast(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                mapOf(
                    "userId" to userId,
                    "deletedIds" to FieldValue.arrayUnion(*cleanIds.toTypedArray()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
        } else {
            mapOf(
                "userId" to userId,
                "deletedIds" to cleanIds.take(200),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }
        ref.set(payload, SetOptions.merge()).await()
    }

    private suspend fun removeIdsFromDeletedTabs(userId: String, ids: Collection<String>) {
        val cleanIds = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanIds.isEmpty()) return
        val ref = metaDeletedTabsDoc(userId)
        val snap = runCatching { ref.get(Source.SERVER).await() }.getOrNull()
            ?: runCatching { ref.get(Source.CACHE).await() }.getOrNull()
        if (snap?.exists() != true) return
        val existing = stringList(snap.get("deletedIds"))
        if (cleanIds.none { it in existing }) return
        try {
            ref.set(
                mapOf(
                    "userId" to userId,
                    "deletedIds" to FieldValue.arrayRemove(*cleanIds.toTypedArray()),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing deletedTabs tombstones for $userId", e)
        }
    }

    suspend fun deleteScreener(
        userId: String,
        screenerId: String,
        deletedAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val docId = sanitizeDocId(screenerId)
        if (com.example.domain.indicator.isMasterQualityScreenerId(screenerId)) {
            Log.w(TAG, "Ignoring attempt to delete non-deletable Master Quality Screener")
            return@withContext
        }
        val safeDeletedAt = deletedAtMillis.coerceAtLeast(1L)
        val docRef = screenersCollection(userId).document(docId)
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                docRef.path,
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        val cacheKey = screenerCacheKey(userId, docId)
        try {
            // Persist tombstone in meta/deletedTabs AND ALWAYS write a Firestore tombstone doc
            // (even when the doc doesn't exist yet on the server) so other devices receive a timestamped LWW delete.
            addIdsToDeletedTabs(userId, listOf(screenerId, docId))
            val existing = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
            val existingCreatedAt = existing?.takeIf { it.exists() }?.getTimestamp("createdAt")
                ?: screenerCreatedAtCache[cacheKey]
            val tombstonePayload = buildMap<String, Any> {
                put("userId", userId)
                put("id", screenerId.trim().take(96).ifEmpty { docId })
                put("isBuiltIn", false)
                put("screenerTab", GrowwScreenerTab.INTRADAY.name)
                put("isDeleted", true)
                put("deletedAtMillis", safeDeletedAt)
                put("deletedAt", FieldValue.serverTimestamp())
                put("updatedAtMillis", safeDeletedAt)
                put("createdAt", existingCreatedAt ?: FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(tombstonePayload, SetOptions.merge()).await()
            screenerCreatedAtCache.remove(cacheKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw CloudPathException(docRef.path, e)
        }
    }

    suspend fun deleteBuiltInScreener(
        userId: String,
        tab: GrowwScreenerTab,
        deletedAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val tabId = tabDocId(tab)
        val legacyDocId = builtInDocId(tab)
        val safeDeletedAt = deletedAtMillis.coerceAtLeast(1L)
        val docRef = tabsCollection(userId).document(tabId)
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                docRef.path,
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        val tabKey = tabCacheKey(userId, tabId)
        val legacyKey = screenerCacheKey(userId, legacyDocId)
        try {
            addIdsToDeletedTabs(userId, listOf(tab.name, tabId, legacyDocId))
            val existingTab = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
            val tabCreatedAt = existingTab?.takeIf { it.exists() }?.getTimestamp("createdAt")
                ?: tabCreatedAtCache[tabKey]
            docRef.set(
                buildMap<String, Any> {
                    put("userId", userId)
                    put("id", tabId)
                    put("isBuiltIn", true)
                    put("screenerTab", tab.name)
                    put("isDeleted", true)
                    put("deletedAtMillis", safeDeletedAt)
                    put("deletedAt", FieldValue.serverTimestamp())
                    put("updatedAtMillis", safeDeletedAt)
                    put("createdAt", tabCreatedAt ?: FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                },
                SetOptions.merge()
            ).await()
            tabCreatedAtCache.remove(tabKey)

            val legacyRef = screenersCollection(userId).document(legacyDocId)
            val existingLegacy = runCatching { legacyRef.get(Source.SERVER).await() }.getOrNull()
            if (existingLegacy?.exists() == true) {
                val legacyCreatedAt = existingLegacy.getTimestamp("createdAt") ?: screenerCreatedAtCache[legacyKey]
                runCatching {
                    legacyRef.set(
                        buildMap<String, Any> {
                            put("userId", userId)
                            put("id", legacyDocId)
                            put("isBuiltIn", true)
                            put("screenerTab", tab.name)
                            put("isDeleted", true)
                            put("deletedAtMillis", safeDeletedAt)
                            put("deletedAt", FieldValue.serverTimestamp())
                            put("updatedAtMillis", safeDeletedAt)
                            put("createdAt", legacyCreatedAt ?: FieldValue.serverTimestamp())
                            put("updatedAt", FieldValue.serverTimestamp())
                        },
                        SetOptions.merge()
                    ).await()
                }
            }
            screenerCreatedAtCache.remove(legacyKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docRef.path)
            throw CloudPathException(docRef.path, e)
        }
    }

    /**
     * Lightweight real-time sync of ONLY the daily Master Quality active NSE ticker list,
     * scan date, and LWW updatedAtMillis at `users/{uid}/master_quality/latest`.
     * Never pushes candles or live ticks.
     */
    suspend fun syncMasterQualityPool(
        userId: String,
        scanDateIst: String,
        activeSymbols: List<String>,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val docRef = masterQualityDoc(userId)
        if (shouldSkipFirestoreNetwork()) {
            SyncDiagnosticsStore.logPushSkip(userId, docRef.path, "master_quality_latest", "offline_or_backoff")
            return@withContext
        }
        if (!awaitValidAuthUser(userId)) {
            SyncDiagnosticsStore.logPushSkip(userId, docRef.path, "master_quality_latest", "auth_not_ready")
            return@withContext
        }
        val cleanTickers = activeSymbols
            .map { it.substringBefore('.').trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .take(3000)
        if (cleanTickers.size <= 1) {
            SyncDiagnosticsStore.logPushSkip(userId, docRef.path, "master_quality_latest", "collapsed_pool_${cleanTickers.size}")
            return@withContext
        }
        try {
            val cachedCreatedAt = masterQualityCreatedAtCache[userId]
                ?: runCatching { docRef.get(Source.CACHE).await() }
                    .getOrNull()
                    ?.takeIf { it.exists() }
                    ?.getTimestamp("createdAt")
                    ?.also { masterQualityCreatedAtCache[userId] = it }
            val basePayload = mutableMapOf<String, Any>(
                "userId" to userId,
                "scanDate" to scanDateIst.take(32),
                "activeSymbols" to cleanTickers,
                "updatedAtMillis" to updatedAtMillis.coerceAtLeast(0L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cachedCreatedAt == null) {
                basePayload["createdAt"] = FieldValue.serverTimestamp()
            }
            try {
                docRef.set(basePayload, SetOptions.merge()).await()
            } catch (setErr: Exception) {
                if (setErr is CancellationException) throw setErr
                if (cachedCreatedAt == null &&
                    unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                ) {
                    val serverCreatedAt = runCatching { docRef.get(Source.SERVER).await() }
                        .getOrNull()
                        ?.takeIf { it.exists() }
                        ?.getTimestamp("createdAt")
                        ?.also { masterQualityCreatedAtCache[userId] = it }
                    if (serverCreatedAt != null) {
                        basePayload.remove("createdAt")
                        docRef.set(basePayload, SetOptions.merge()).await()
                    } else {
                        throw setErr
                    }
                } else {
                    throw setErr
                }
            }
            markFirestoreHealthy()
            SyncDiagnosticsStore.logPushOk(
                uid = userId,
                path = docRef.path,
                screenerId = "master_quality_latest",
                conditionCount = cleanTickers.size,
                updatedAt = updatedAtMillis.coerceAtLeast(0L),
                mqActiveCount = cleanTickers.size
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncDiagnosticsStore.logPushFail(
                uid = userId,
                path = docRef.path,
                screenerId = "master_quality_latest",
                conditionCount = cleanTickers.size,
                updatedAt = updatedAtMillis.coerceAtLeast(0L),
                error = e
            )
            handleFirestoreError(e, OperationType.WRITE, docRef.path)
            Log.w(TAG, "syncMasterQualityPool failed: ${e.message}")
        }
    }

    fun observeMasterQualityPool(userId: String): Flow<RemoteMasterQualityPool?> = flow {
        if (shouldSkipFirestoreNetwork()) {
            SyncDiagnosticsStore.logWarn("Skipping master_quality listener: offline or backoff active for uid=$userId")
            return@flow
        }
        if (!awaitValidAuthUser(userId)) {
            SyncDiagnosticsStore.logWarn("Skipping master_quality listener: valid auth token unavailable for uid=$userId")
            return@flow
        }
        runCatching { db.enableNetwork() }
        emitAll(
            masterQualityDoc(userId)
                .snapshots()
                .map { snapshot ->
                    markFirestoreHealthy()
                    snapshot.getTimestamp("createdAt")?.let { masterQualityCreatedAtCache[userId] = it }
                    snapshot.toRemoteMasterQualityPoolOrNull()
                }
                .catch { err ->
                    if (err is CancellationException) throw err
                    SyncDiagnosticsStore.logPullFail("users/$userId/master_quality/latest", err)
                    if (isDnsOrConnectivityError(err)) {
                        tripFirestoreNetworkBackoff(err, "master_quality")
                    } else {
                        throw CloudPathException("users/$userId/master_quality/latest", err)
                    }
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun restoreAllBuiltInScreeners(userId: String) = withContext(Dispatchers.IO) {
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                "users/$userId/meta/deletedTabs",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        val idsToRestore = GrowwScreenerTab.entries.flatMap { tab ->
            listOf(tab.name, tabDocId(tab), builtInDocId(tab))
        }
        removeIdsFromDeletedTabs(userId, idsToRestore)
        for (tab in GrowwScreenerTab.entries) {
            val docRef = tabsCollection(userId).document(tabDocId(tab))
            val existing = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
            if (existing?.exists() == true && existing.getBoolean("isDeleted") == true) {
                runCatching {
                    docRef.set(
                        mapOf(
                            "isDeleted" to false,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }.onFailure { err ->
                    SyncDiagnosticsStore.logPushFail(userId, docRef.path, tabDocId(tab), 0, System.currentTimeMillis(), err)
                }
            }
            // Also clear any tombstone stored under users/{uid}/screeners/builtin_{tab}
            val legacyRef = screenersCollection(userId).document(builtInDocId(tab))
            val existingLegacy = runCatching { legacyRef.get(Source.SERVER).await() }.getOrNull()
            if (existingLegacy?.exists() == true && existingLegacy.getBoolean("isDeleted") == true) {
                runCatching {
                    legacyRef.set(
                        mapOf(
                            "isDeleted" to false,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    ).await()
                }.onFailure { err ->
                    SyncDiagnosticsStore.logPushFail(userId, legacyRef.path, builtInDocId(tab), 0, System.currentTimeMillis(), err)
                }
            }
        }
    }

    /**
     * One-tap Force Sync: pulls screeners, built-in tabs, deleted tombstones, and watchlist
     * directly from Firestore using [Source.SERVER] and returns a reconciled snapshot.
     */
    suspend fun forcePullFromServer(userId: String): ForceSyncResult = withContext(Dispatchers.IO) {
        clearBackoff()
        if (!awaitValidAuthUser(userId, forceRefreshToken = true)) {
            throw CloudPathException(
                "users/$userId/screeners",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        coroutineScope {
            val screenersDef = async { screenersCollection(userId).limit(MAX_LIVE_SCREENER_DOCS).get(Source.SERVER).await() }
            val tabsDef = async {
                runCatching { tabsCollection(userId).limit(50L).get(Source.SERVER).await() }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        SyncDiagnosticsStore.logPullFail("users/$userId/tabs", err)
                    }
                    .getOrNull()
            }
            val deletedDef = async {
                runCatching { metaDeletedTabsDoc(userId).get(Source.SERVER).await() }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        SyncDiagnosticsStore.logPullFail("users/$userId/meta/deletedTabs", err)
                    }
                    .getOrNull()
            }
            val watchlistDef = async {
                runCatching { watchlistCollection(userId).limit(MAX_LIVE_WATCHLIST_DOCS).get(Source.SERVER).await() }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        SyncDiagnosticsStore.logPullFail("users/$userId/watchlist", err)
                    }
                    .getOrNull()
            }
            val masterQualityDef = async {
                runCatching { masterQualityDoc(userId).get(Source.SERVER).await() }
                    .onFailure { err ->
                        if (err is CancellationException) throw err
                        SyncDiagnosticsStore.logPullFail("users/$userId/master_quality/latest", err)
                    }
                    .getOrNull()
            }

            val screenerSnap = screenersDef.await()
            val tabsSnap = tabsDef.await()
            val deletedSnap = deletedDef.await()
            val watchlistSnap = watchlistDef.await()
            val masterQualitySnap = masterQualityDef.await()
            masterQualitySnap?.getTimestamp("createdAt")?.let { masterQualityCreatedAtCache[userId] = it }
            markFirestoreHealthy()

            val metaDeletedIds = LinkedHashSet<String>()
            if (deletedSnap?.exists() == true) {
                metaDeletedIds.addAll(stringList(deletedSnap.get("deletedIds")))
            }
            val allDeletedIds = LinkedHashSet<String>(metaDeletedIds)
            val allDeletedTimestamps = LinkedHashMap<String, Long>()
            val allDeletedBuiltInTimestamps = LinkedHashMap<GrowwScreenerTab, Long>()
            val allDeletedBuiltIns = LinkedHashSet<GrowwScreenerTab>()

            val savedById = LinkedHashMap<String, SavedScreener>()
            val legacyBuiltIns = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
            for (doc in screenerSnap.documents) {
                doc.getTimestamp("createdAt")?.let { ts ->
                    screenerCreatedAtCache[screenerCacheKey(userId, doc.id)] = ts
                }
                val isTombstone = doc.getBoolean("isDeleted") == true
                val isBuiltIn = doc.getBoolean("isBuiltIn") ?: false
                if (isTombstone) {
                    val tombTs = doc.resolveTombstoneTimestampMillis()
                    allDeletedIds.add(doc.id)
                    allDeletedTimestamps[doc.id] = maxOf(allDeletedTimestamps[doc.id] ?: 0L, tombTs)
                    doc.getString("id")?.trim()?.takeIf { it.isNotEmpty() }?.let { rawId ->
                        allDeletedIds.add(rawId)
                        allDeletedTimestamps[rawId] = maxOf(allDeletedTimestamps[rawId] ?: 0L, tombTs)
                    }
                    if (isBuiltIn) {
                        enumOrNull<GrowwScreenerTab>(doc.getString("screenerTab"))?.let { tab ->
                            allDeletedBuiltIns.add(tab)
                            allDeletedBuiltInTimestamps[tab] = maxOf(allDeletedBuiltInTimestamps[tab] ?: 0L, tombTs)
                        }
                    }
                    continue
                }
                val screener = doc.toSavedScreenerOrNull() ?: run {
                    SyncDiagnosticsStore.logWarn("forcePull skipped unreadable screener doc id=${doc.id}")
                    continue
                }
                if (isBuiltIn || screener.id.startsWith("builtin_")) {
                    legacyBuiltIns[screener.screenerTab] = screener
                } else {
                    savedById[screener.id] = screener
                }
            }

            val syncedTabs = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
            tabsSnap?.documents.orEmpty().forEach { doc ->
                doc.getTimestamp("createdAt")?.let { ts ->
                    tabCreatedAtCache[tabCacheKey(userId, doc.id)] = ts
                }
                val isTombstone = doc.getBoolean("isDeleted") == true
                val tabFromDoc = enumOrNull<GrowwScreenerTab>(doc.getString("screenerTab"))
                    ?: builtInTabFromDocId(doc.id)
                if (isTombstone) {
                    val tombTs = doc.resolveTombstoneTimestampMillis()
                    tabFromDoc?.let { tab ->
                        allDeletedBuiltIns.add(tab)
                        allDeletedBuiltInTimestamps[tab] = maxOf(allDeletedBuiltInTimestamps[tab] ?: 0L, tombTs)
                    }
                    return@forEach
                }
                val tabCfg = doc.toSavedScreenerOrNull() ?: run {
                    SyncDiagnosticsStore.logWarn("forcePull skipped unreadable tab doc id=${doc.id}")
                    return@forEach
                }
                syncedTabs[tabCfg.screenerTab] = tabCfg
            }

            for (rawId in allDeletedIds) {
                builtInTabFromDocId(rawId)?.let { allDeletedBuiltIns.add(it) }
            }

            val mergedBuiltIns = LinkedHashMap<GrowwScreenerTab, SavedScreener>()
            legacyBuiltIns.forEach { (tab, cfg) ->
                val tombTs = allDeletedBuiltInTimestamps[tab] ?: 0L
                if (tab !in allDeletedBuiltIns || (tombTs > 0L && cfg.updatedAtMillis > tombTs)) {
                    mergedBuiltIns[tab] = cfg
                }
            }
            syncedTabs.forEach { (tab, cfg) ->
                val tombTs = allDeletedBuiltInTimestamps[tab] ?: 0L
                if (tab !in allDeletedBuiltIns || (tombTs > 0L && cfg.updatedAtMillis > tombTs)) {
                    val existing = mergedBuiltIns[tab]
                    if (existing == null || cfg.updatedAtMillis > existing.updatedAtMillis) {
                        mergedBuiltIns[tab] = cfg
                    }
                }
            }

            val activeSaved = com.example.domain.indicator.pinAndNormalizeMasterScreener(
                savedById.values.filterNot { screener ->
                    if (com.example.domain.indicator.isMasterQualityScreener(screener)) {
                        false
                    } else {
                        val tombTs = maxOf(
                            allDeletedTimestamps[screener.id] ?: 0L,
                            allDeletedTimestamps[sanitizeDocId(screener.id)] ?: 0L
                        )
                        // Only honor explicit timestamped tombstones; never let a stale timestamp-less
                        // meta/deletedTabs entry hide a live active screener under users/{uid}/screeners.
                        screener.isDeleted || (tombTs > 0L && screener.updatedAtMillis <= tombTs)
                    }
                }
            )

            val watchlist = watchlistSnap?.documents.orEmpty().mapNotNull { doc ->
                doc.getTimestamp("createdAt")?.let { ts ->
                    watchlistCreatedAtCache[watchlistCacheKey(userId, doc.id)] = ts
                }
                doc.getString("symbol")?.takeIf { it.isNotBlank() }
            }.toSet()

            ForceSyncResult(
                savedScreeners = activeSaved,
                builtInConfigs = mergedBuiltIns,
                deletedBuiltInTabs = allDeletedBuiltIns,
                deletedTabIds = allDeletedIds,
                deletedScreenerTimestamps = allDeletedTimestamps,
                deletedBuiltInTimestamps = allDeletedBuiltInTimestamps,
                watchlistSymbols = watchlist,
                masterQualityPool = masterQualitySnap?.toRemoteMasterQualityPoolOrNull()
            )
        }
    }

    /**
     * Reads a bounded, paginated snapshot of the signed-in user's Firestore portfolio, watchlist,
     * custom screeners, and customized built-in screeners for export (e.g. GitHub Gist sync).
     */
    suspend fun fetchUserCloudSnapshot(userId: String): CloudUserSnapshot = withContext(Dispatchers.IO) {
        if (!awaitValidAuthUser(userId)) {
            throw CloudPathException(
                "users/$userId/meta/syncState",
                IllegalStateException("Google Sign-In session is not ready.")
            )
        }
        coroutineScope {
            val portfolioDeferred = async { fetchAllDocsPaginated(portfolioCollection(userId), DEFAULT_PORTFOLIO_PAGE_SIZE) }
            val watchlistDeferred = async { fetchAllDocsPaginated(watchlistCollection(userId), DEFAULT_WATCHLIST_PAGE_SIZE) }
            val screenersDeferred = async { fetchAllDocsPaginated(screenersCollection(userId), DEFAULT_SCREENER_PAGE_SIZE) }
            val tabsDeferred = async {
                runCatching { fetchAllDocsPaginated(tabsCollection(userId), DEFAULT_SCREENER_PAGE_SIZE) }
                    .getOrDefault(emptyList())
            }

            val portfolioDocs = portfolioDeferred.await()
            val watchlistDocs = watchlistDeferred.await()
            val screenerDocs = screenersDeferred.await()
            val tabDocs = tabsDeferred.await()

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
            for (doc in tabDocs) {
                doc.getTimestamp("createdAt")?.let { ts ->
                    tabCreatedAtCache[tabCacheKey(userId, doc.id)] = ts
                }
                val tabCfg = doc.toSavedScreenerOrNull() ?: continue
                builtIns[tabCfg.screenerTab] = tabCfg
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

            val existingTabsDeferred = async {
                runCatching { fetchAllDocsPaginated(tabsCollection(userId), DEFAULT_SCREENER_PAGE_SIZE) }.getOrNull().orEmpty()
            }

            val existingPortfolioDocs = existingPortfolioDeferred.await()
            val existingWatchlistDocs = existingWatchlistDeferred.await()
            val existingScreenerDocs = existingScreenersDeferred.await()
            val existingTabDocs = existingTabsDeferred.await()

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
            val existingTabCreatedAt = existingTabDocs.associateBy(
                { it.id },
                { it.getTimestamp("createdAt")?.also { ts -> tabCreatedAtCache[tabCacheKey(userId, it.id)] = ts } }
            )

            val ops = mutableListOf<(WriteBatch) -> Unit>()

            // 1. Portfolio upserts & stale deletes (merge-safe, preserves createdAt)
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
                val basePayload = mapOf(
                    "userId" to userId,
                    "symbol" to holding.symbol,
                    "quantity" to holding.quantity.coerceAtLeast(0.0),
                    "avgBuyPrice" to holding.avgBuyPrice.coerceAtLeast(0.0),
                    "addedAtMillis" to holding.addedAtMillis.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val payload = if (existingCreated != null) {
                    basePayload
                } else {
                    basePayload + ("createdAt" to FieldValue.serverTimestamp())
                }
                ops.add { batch -> batch.set(docRef, payload, SetOptions.merge()) }
            }
            for (doc in existingPortfolioDocs) {
                if (doc.id !in targetPortfolioDocIds) {
                    portfolioCreatedAtCache.remove(portfolioCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            // 2. Watchlist upserts & stale deletes (merge-safe, preserves createdAt)
            val cleanWatchlist = watchlist.mapNotNull { sym -> sym.trim().take(32).ifEmpty { null } }.toSet()
            val targetWatchlistDocIds = cleanWatchlist.mapTo(HashSet()) { symbolDocId(it) }
            for (symbol in cleanWatchlist) {
                val docId = symbolDocId(symbol)
                val docRef = watchlistCollection(userId).document(docId)
                val existingCreated = watchlistCreatedAtCache[watchlistCacheKey(userId, docId)]
                    ?: existingWatchlistCreatedAt[docId]
                val basePayload = mapOf(
                    "userId" to userId,
                    "symbol" to symbol,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val payload = if (existingCreated != null) {
                    basePayload
                } else {
                    basePayload + ("createdAt" to FieldValue.serverTimestamp())
                }
                ops.add { batch -> batch.set(docRef, payload, SetOptions.merge()) }
            }
            for (doc in existingWatchlistDocs) {
                if (doc.id !in targetWatchlistDocIds) {
                    watchlistCreatedAtCache.remove(watchlistCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            // 3. Saved screeners under users/{uid}/screeners/{screenerId}
            val targetScreenerDocIds = savedScreeners.mapTo(HashSet()) { sanitizeDocId(it.id) }
            for (screener in savedScreeners) {
                val docId = sanitizeDocId(screener.id)
                val docRef = screenersCollection(userId).document(docId)
                val existingCreated = screenerCreatedAtCache[screenerCacheKey(userId, docId)]
                    ?: existingScreenerCreatedAt[docId]
                val payload = screener.toFirestoreMap(
                    userId = userId,
                    isBuiltIn = false,
                    includeCreatedAt = existingCreated == null
                )
                ops.add { batch -> batch.set(docRef, payload, SetOptions.merge()) }
            }
            for (doc in existingScreenerDocs) {
                if (doc.id !in targetScreenerDocIds) {
                    screenerCreatedAtCache.remove(screenerCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            // 4. Built-in tab configs under users/{uid}/tabs/{tabId}
            val targetTabDocIds = builtInConfigs.keys.mapTo(HashSet()) { tabDocId(it) }
            for ((tab, config) in builtInConfigs) {
                val docId = tabDocId(tab)
                val docRef = tabsCollection(userId).document(docId)
                val existingCreated = tabCreatedAtCache[tabCacheKey(userId, docId)]
                    ?: existingTabCreatedAt[docId]
                val payload = config.toFirestoreMap(
                    userId = userId,
                    isBuiltIn = true,
                    includeCreatedAt = existingCreated == null
                )
                ops.add { batch -> batch.set(docRef, payload, SetOptions.merge()) }
            }
            for (doc in existingTabDocs) {
                if (doc.id !in targetTabDocIds) {
                    tabCreatedAtCache.remove(tabCacheKey(userId, doc.id))
                    ops.add { batch -> batch.delete(doc.reference) }
                }
            }

            commitBatchOpsInChunks(ops)
        }
    }

    companion object {
        private const val TAG = "CloudSyncRepo"
        private const val AUTH_WAIT_TIMEOUT_MS = 5_000L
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

        fun tabDocId(tab: GrowwScreenerTab): String = tab.name.lowercase(Locale.US)

        fun builtInTabFromDocId(rawId: String): GrowwScreenerTab? {
            val clean = rawId.trim().lowercase(Locale.US)
            if (clean.isEmpty()) return null
            return GrowwScreenerTab.entries.firstOrNull { tab ->
                clean == tab.name.lowercase(Locale.US) ||
                    clean == tabDocId(tab) ||
                    clean == builtInDocId(tab)
            }
        }

        fun formatCloudSyncError(defaultPath: String, error: Throwable): String {
            val path = (error as? CloudPathException)?.collectionPath ?: defaultPath
            val root = unwrapFirestoreError(error) ?: (error as? CloudPathException)?.cause ?: error
            val code = (root as? FirebaseFirestoreException)?.code
            return if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                "PERMISSION_DENIED on $path"
            } else {
                val detail = root.localizedMessage?.takeIf { it.isNotBlank() } ?: "Sync paused"
                "$detail ($path)"
            }
        }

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

class CloudPathException(
    val collectionPath: String,
    cause: Throwable
) : Exception(cause.message, cause)

private fun StockPriceAlert.toFirestoreMutableMap(userId: String): Map<String, Any> {
    return buildMap {
        put("userId", userId)
        put("alertId", id.trim().take(128))
        put("symbol", symbol.trim().take(32))
        put("ticker", ticker.trim().take(32))
        put("companyName", companyName.trim().take(120))
        put("targetPrice", targetPrice.safeFirestoreDouble(0.0).coerceAtLeast(0.0))
        put("alertType", alertType.name)
        put("isEnabled", isEnabled)
        put("isTriggered", isTriggered)
        triggeredPrice?.takeIf { it.isFinite() && it >= 0.0 }?.let { put("triggeredPrice", it) }
        triggeredAtMillis?.takeIf { it >= 0L }?.let { put("triggeredAtMillis", it) }
        put("createdAtMillis", createdAtMillis.coerceAtLeast(0L))
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

private fun DocumentSnapshot.toStockPriceAlertOrNull(): StockPriceAlert? {
    val data = data ?: return null
    val symbol = (data["symbol"] as? String)?.takeIf { it.isNotBlank() } ?: return null
    val alertId = (data["alertId"] as? String)?.takeIf { it.isNotBlank() } ?: id
    val targetPrice = (data["targetPrice"] as? Number)?.toDouble() ?: return null
    val alertType = enumOrDefault(data["alertType"] as? String, PriceAlertType.SELL)
    return StockPriceAlert(
        id = alertId,
        symbol = symbol,
        ticker = (data["ticker"] as? String).orEmpty().ifBlank { symbol.substringBefore('.') },
        companyName = (data["companyName"] as? String).orEmpty().ifBlank { symbol },
        targetPrice = targetPrice.coerceAtLeast(0.0),
        alertType = alertType,
        isEnabled = (data["isEnabled"] as? Boolean) ?: true,
        isTriggered = (data["isTriggered"] as? Boolean) ?: false,
        triggeredPrice = (data["triggeredPrice"] as? Number)?.toDouble(),
        triggeredAtMillis = (data["triggeredAtMillis"] as? Number)?.toLong(),
        createdAtMillis = ((data["createdAtMillis"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
    )
}

private fun SavedScreener.toFirestoreMap(
    userId: String,
    isBuiltIn: Boolean,
    includeCreatedAt: Boolean,
    existingCreatedAt: Timestamp? = null,
    preserveZeroUpdatedAt: Boolean = false
): Map<String, Any> {
    val resolvedBasePool = com.example.domain.model.ScreenerBasePool.normalize(basePoolMode)
    val effectiveGroups = conditionConfig.toEffectiveFilterGroups().take(25)
    val normalizedConfig = if (conditionConfig.filterGroups.isEmpty() && conditionConfig.isCustomized) {
        conditionConfig.copy(filterGroups = effectiveGroups)
    } else {
        conditionConfig
    }
    val serializedConditionGroupsJson = try {
        cloudScreenerJson.encodeToString(
            ListSerializer(ScreenerFilterGroup.serializer()),
            effectiveGroups
        )
    } catch (e: Exception) {
        SyncDiagnosticsStore.logWarn("Failed to encode conditionGroupsJson for id=$id name=$name: ${e.message}", e)
        "[]"
    }.take(195_000)
    val activeGroupCount = effectiveGroups.count { g -> g.conditions.any { it.enabled } }
        .takeIf { it > 0 } ?: effectiveGroups.size
    val activeRuleCount = normalizedConfig.enabledSectionCount().coerceIn(0, 500)
    val effectiveUpdatedAtMillis = if (preserveZeroUpdatedAt) {
        updatedAtMillis.coerceAtLeast(0L)
    } else {
        updatedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
    }
    return buildMap {
        put("userId", userId)
        put("id", id.trim().take(96).ifEmpty { if (isBuiltIn) CloudSyncRepository.builtInDocId(screenerTab) else screenerTab.name })
        put("name", name.trim().take(80).ifEmpty { screenerTab.label })
        put("isBuiltIn", isBuiltIn)
        put("screenerTab", screenerTab.name)
        put("timeframe", timeframe.name)
        put("conditionLogic", conditionLogic.name)
        put("conditionMatchMode", conditionMatchMode.name)
        put("minMatchCount", minMatchCount.coerceIn(1, 20))
        put("marketCapMin", marketCapMin.name)
        put("selectedPresets", selectedPresets.take(30).map { it.name })
        put("selectedCaps", selectedCaps.take(10).map { it.name })
        put("selectedSectors", selectedSectors.take(50))
        put("selectedPriceRanges", selectedPriceRanges.take(15).map { it.name })
        put("selectedRsiZones", selectedRsiZones.take(15).map { it.name })
        put("selectedMacdFilters", selectedMacdFilters.take(15).map { it.name })
        put("selectedChanges", selectedChanges.take(20).map { it.name })
        put("selectedVolWeekAvgs", selectedVolWeekAvgs.take(20).map { it.name })
        put("selected52WHighs", selected52WHighs.take(20).map { it.name })
        put("selected52WLows", selected52WLows.take(20).map { it.name })
        put("selectedTsRatings", selectedTsRatings.take(10).map { it.name })
        put("selectedFsRatings", selectedFsRatings.take(10).map { it.name })
        put("sortOption", sortOption.name)
        put("conditionConfig", normalizedConfig.toFirestoreMap(overrideFilterGroups = effectiveGroups))
        put("conditionGroupsJson", serializedConditionGroupsJson)
        val effectiveRootNode = normalizedConfig.toEffectiveRootNode()
        val serializedRootNodeJson = runCatching {
            com.example.domain.model.ScreenerAstJson.encodeGroup(effectiveRootNode)
        }.onFailure { err ->
            SyncDiagnosticsStore.logWarn("Failed to encode rootNodeJson for id=$id name=$name: ${err.message}", err)
        }.getOrDefault("").take(195_000)
        if (serializedRootNodeJson.isNotBlank()) {
            put("rootNodeJson", serializedRootNodeJson)
        }
        put("groupJoinMode", normalizedConfig.groupJoinMode.name)
        put("groupCount", activeGroupCount.coerceIn(0, 50))
        put("activeRuleCount", activeRuleCount)
        tsTimeframe?.trim()?.takeIf { it.isNotEmpty() }?.let { put("tsTimeframe", it.take(16)) }
        put("sortOrder", if (isSystemMaster) 9999 else sortOrder.coerceIn(0, 9998))
        put("isDeleted", if (isSystemMaster) false else isDeleted)
        put("isSystemMaster", isSystemMaster)
        put("canDelete", if (isSystemMaster) false else canDelete)
        put("basePool", resolvedBasePool)
        put("basePoolMode", resolvedBasePool)
        put("alertEnabled", if (isSystemMaster) false else alertEnabled)
        put("createdAtMillis", createdAtMillis.coerceAtLeast(0L))
        put("updatedAtMillis", effectiveUpdatedAtMillis)
        put("deletedAtMillis", if (isSystemMaster) 0L else deletedAtMillis.coerceAtLeast(0L))
        if (isDeleted && !isSystemMaster) {
            put("deletedAt", FieldValue.serverTimestamp())
        }
        if (includeCreatedAt) {
            put("createdAt", existingCreatedAt ?: FieldValue.serverTimestamp())
        }
        put("updatedAt", FieldValue.serverTimestamp())
    }
}

private val cloudScreenerJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

private fun Double.safeFirestoreDouble(fallback: Double): Double =
    if (this.isFinite()) this else fallback

private fun ScreenerConditionConfig.toFirestoreMap(
    overrideFilterGroups: List<ScreenerFilterGroup>? = null
): Map<String, Any> {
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
            "enabled" to rule.enabled,
            "inclusive" to rule.inclusive,
            "ignoreNa" to rule.ignoreNa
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
        priceRangeMin?.takeIf { it.isFinite() && it >= 0.0 }?.let { put("priceRangeMin", it) }
        priceRangeMax?.takeIf { it.isFinite() && it >= 0.0 }?.let { put("priceRangeMax", it) }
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
        put("groupJoinMode", groupJoinMode.name)
        put(
            "filterGroups",
            (overrideFilterGroups ?: filterGroups).take(25).map { group ->
                val encodedConditions = try {
                    cloudScreenerJson.encodeToString(
                        ListSerializer(ScreenerConditionInstance.serializer()),
                        group.conditions.take(40)
                    )
                } catch (e: Exception) {
                    Log.e("CloudSyncRepository", "Failed to encode group conditions for ${group.groupId}: ${e.message}", e)
                    "[]"
                }
                mapOf(
                    "groupId" to group.groupId,
                    "title" to group.title.take(120),
                    "matchMode" to group.matchMode.name,
                    "minPassN" to group.minPassN.coerceIn(1, 50),
                    "enabled" to group.enabled,
                    "conditionsJson" to encodedConditions
                )
            }
        )
    }
}

private fun DocumentSnapshot.toRemoteMasterQualityPoolOrNull(): RemoteMasterQualityPool? {
    if (!exists()) return null
    val data = data ?: return null
    val symbols = stringList(data["activeSymbols"])
    val scanDate = (data["scanDate"] as? String).orEmpty().trim()
    val clientTs = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L
    val serverTs = getTimestamp("updatedAt")?.toDate()?.time ?: 0L
    val effectiveTs = maxOf(clientTs, serverTs)
    if (symbols.isEmpty()) return null
    return RemoteMasterQualityPool(
        scanDate = scanDate,
        updatedAtMillis = effectiveTs,
        activeSymbols = symbols
    )
}

private fun DocumentSnapshot.resolveTombstoneTimestampMillis(): Long {
    val deletedAtMillisField = getLong("deletedAtMillis") ?: 0L
    val deletedAtServer = getTimestamp("deletedAt")?.toDate()?.time ?: 0L
    val updatedAtMillisField = getLong("updatedAtMillis") ?: 0L
    val updatedAtServer = getTimestamp("updatedAt")?.toDate()?.time ?: 0L
    val best = maxOf(deletedAtMillisField, deletedAtServer, updatedAtMillisField, updatedAtServer)
    return if (best > 0L) best else 1L
}

private fun DocumentSnapshot.toSavedScreenerOrNull(): SavedScreener? {
    val data = data ?: run {
        SyncDiagnosticsStore.logWarn("toSavedScreenerOrNull: null data for doc id=$id")
        return null
    }
    val tab = enumOrDefault(data["screenerTab"] as? String, GrowwScreenerTab.INTRADAY)
    val resolvedId = (data["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: id
    val name = (data["name"] as? String)?.takeIf { it.isNotBlank() } ?: tab.label
    val conditionMap = data["conditionConfig"] as? Map<*, *>
    var parsedConditionConfig = conditionMap?.toScreenerConditionConfig() ?: ScreenerConditionConfig()
    val topLevelGroupsJson = data["conditionGroupsJson"] as? String
    if (!topLevelGroupsJson.isNullOrBlank()) {
        val decodedGroups = runCatching {
            cloudScreenerJson.decodeFromString(
                ListSerializer(ScreenerFilterGroup.serializer()),
                topLevelGroupsJson
            )
        }.onFailure { err ->
            SyncDiagnosticsStore.logWarn("Failed to decode conditionGroupsJson for id=$resolvedId name=$name: ${err.message}", err)
        }.getOrDefault(emptyList())
        if (decodedGroups.isNotEmpty()) {
            val topJoinMode = enumOrNull<ConditionLogic>(data["groupJoinMode"] as? String)
                ?: parsedConditionConfig.groupJoinMode
            // Top-level conditionGroupsJson is the authoritative full serialized group state.
            parsedConditionConfig = parsedConditionConfig.copy(
                isCustomized = true,
                filterGroups = decodedGroups,
                groupJoinMode = topJoinMode
            )
        }
    }
    val rawRootNodeJson = data["rootNodeJson"] as? String
    if (!rawRootNodeJson.isNullOrBlank()) {
        val decodedRoot = com.example.domain.model.ScreenerAstJson.decodeGroupOrNull(rawRootNodeJson)
        if (decodedRoot != null) {
            parsedConditionConfig = parsedConditionConfig.copy(
                isCustomized = true,
                rootNode = decodedRoot
            )
        } else {
            SyncDiagnosticsStore.logWarn("Failed to decode rootNodeJson for id=$resolvedId name=$name")
        }
    }
    parsedConditionConfig = parsedConditionConfig.migrateToUnifiedConditionConfig()

    val effectiveIsMaster = ((data["isSystemMaster"] as? Boolean) ?: false) ||
        resolvedId == com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID ||
        id == com.example.domain.indicator.MASTER_QUALITY_SCREENER_ID
    val resolvedSortOrder = if (effectiveIsMaster) 9999 else ((data["sortOrder"] as? Number)?.toInt() ?: 0).coerceIn(0, 9998)
    val resolvedIsDeleted = if (effectiveIsMaster) false else ((data["isDeleted"] as? Boolean) ?: false)
    val resolvedCanDelete = if (effectiveIsMaster) false else ((data["canDelete"] as? Boolean) ?: true)
    val resolvedAlertEnabled = if (effectiveIsMaster) false else ((data["alertEnabled"] as? Boolean) ?: true)
    val resolvedBasePool = com.example.domain.model.ScreenerBasePool.normalize(
        (data["basePool"] as? String)?.takeIf { it.isNotBlank() } ?: (data["basePoolMode"] as? String)
    )
    val resolvedTsTimeframe = (data["tsTimeframe"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
    val clientUpdatedAt = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L
    val serverUpdatedAt = getTimestamp("updatedAt")?.toDate()?.time ?: 0L
    val resolvedUpdatedAt = if (clientUpdatedAt > 0L) clientUpdatedAt else serverUpdatedAt

    val resolvedDeletedAt = if (effectiveIsMaster) {
        0L
    } else {
        maxOf(
            (data["deletedAtMillis"] as? Number)?.toLong() ?: 0L,
            getTimestamp("deletedAt")?.toDate()?.time ?: 0L
        )
    }

    return SavedScreener(
        id = resolvedId,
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
        conditionConfig = parsedConditionConfig,
        createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
        conditionMatchMode = enumOrDefault(data["conditionMatchMode"] as? String, ConditionMatchMode.ALL),
        minMatchCount = ((data["minMatchCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
        selectedPriceRanges = stringList(data["selectedPriceRanges"]).mapNotNull { enumOrNull<PriceRangeFilter>(it) },
        sortOrder = resolvedSortOrder,
        isDeleted = resolvedIsDeleted,
        isSystemMaster = effectiveIsMaster,
        canDelete = resolvedCanDelete,
        basePoolMode = resolvedBasePool,
        alertEnabled = resolvedAlertEnabled,
        updatedAtMillis = resolvedUpdatedAt,
        deletedAtMillis = resolvedDeletedAt,
        tsTimeframe = resolvedTsTimeframe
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
            enabled = (m["enabled"] as? Boolean) ?: (this["fundamentalScoreEnabled"] as? Boolean ?: false),
            inclusive = (m["inclusive"] as? Boolean) ?: false,
            ignoreNa = (m["ignoreNa"] as? Boolean) ?: false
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
                enabled = (m["enabled"] as? Boolean) ?: (this["shareholdingPdfEnabled"] as? Boolean ?: false)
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
                enabled = (m["enabled"] as? Boolean) ?: (this["returnPeriodEnabled"] as? Boolean ?: false)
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
                enabled = (m["enabled"] as? Boolean) ?: (this["marginScoreEnabled"] as? Boolean ?: false)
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
                }.onFailure { err ->
                    SyncDiagnosticsStore.logWarn("Failed to decode filterGroup[$idx] ($groupId) conditionsJson: ${err.message}", err)
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            ScreenerFilterGroup(
                groupId = groupId,
                title = title,
                matchMode = matchMode,
                minPassN = minPassN,
                conditions = conditions,
                enabled = (m["enabled"] as? Boolean) ?: true
            )
        }.orEmpty(),
        groupJoinMode = enumOrDefault(this["groupJoinMode"] as? String, ConditionLogic.AND)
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

private fun com.example.notifications.NewStockAlertNotificationItem.toAlertHistoryFirestoreMap(
    userId: String,
    alertKey: String
): Map<String, Any> {
    val safeSymbol = symbol.trim().take(32).ifEmpty { "UNKNOWN" }
    val safeTicker = ticker.trim().take(32).ifEmpty { safeSymbol.substringBefore('.') }
    val safeCompany = companyName.trim().take(120).ifEmpty { safeTicker }
    val safeExchange = exchange.trim().take(16).ifEmpty { "NSE" }
    val safeScreenerId = screenerId.trim().take(96).ifEmpty { "screener" }
    val safeScreenerName = screenerName.trim().take(120).ifEmpty { "Screener" }
    val safePrice = detectedPrice.safeFirestoreDouble(0.0).coerceAtLeast(0.0)
    val safeChangePct = detectedChangePercent.safeFirestoreDouble(0.0).coerceIn(-1000.0, 10000.0)
    return mapOf(
        "userId" to userId,
        "alertKey" to alertKey,
        "symbol" to safeSymbol,
        "ticker" to safeTicker,
        "companyName" to safeCompany,
        "exchange" to safeExchange,
        "screenerId" to safeScreenerId,
        "screenerName" to safeScreenerName,
        "lastHitTimestamp" to detectedAtMillis.coerceAtLeast(0L),
        "hitCount" to hitCount.coerceIn(1, 1_000_000),
        "price" to safePrice,
        "changePct" to safeChangePct,
        "isRead" to isRead,
        "matchedGroups" to matchedGroups.take(10),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

private fun DocumentSnapshot.toAlertHistoryItemOrNull(): com.example.notifications.NewStockAlertNotificationItem? {
    val map = data ?: return null
    val symbol = (map["symbol"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val screenerId = (map["screenerId"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: "screener"
    val key = com.example.notifications.ScreenerNewStockAlertTracker.alertHistoryKey(screenerId, symbol)
    val ticker = (map["ticker"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: symbol.substringBefore('.')
    val companyName = (map["companyName"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: ticker
    val exchange = (map["exchange"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: "NSE"
    val screenerName = (map["screenerName"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: "Screener"
    val lastHitTimestamp = (map["lastHitTimestamp"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
    val hitCount = (map["hitCount"] as? Number)?.toInt()?.coerceIn(1, 1_000_000) ?: 1
    val price = (map["price"] as? Number)?.toDouble()?.safeFirestoreDouble(0.0)?.coerceAtLeast(0.0) ?: 0.0
    val changePct = (map["changePct"] as? Number)?.toDouble()?.safeFirestoreDouble(0.0) ?: 0.0
    val isRead = (map["isRead"] as? Boolean) ?: false
    val matchedGroups = stringList(map["matchedGroups"]).take(10)
    return com.example.notifications.NewStockAlertNotificationItem(
        id = key,
        symbol = symbol,
        ticker = ticker,
        companyName = companyName,
        exchange = exchange,
        screenerId = screenerId,
        screenerName = screenerName,
        detectedAtMillis = lastHitTimestamp,
        detectedPrice = price,
        detectedChangePercent = changePct,
        isRead = isRead,
        hitCount = hitCount,
        matchedGroups = matchedGroups
    )
}
