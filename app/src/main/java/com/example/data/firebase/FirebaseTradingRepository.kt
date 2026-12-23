package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.remote.unwrapFirestoreError
import com.example.data.repository.CloudSyncRepository
import com.example.data.repository.FirestorePagedResult
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

class FirebaseTradingRepository(private val db: FirebaseFirestore) {

  constructor(context: Context) : this(
    FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id)
    )
  )

  private val auth = Firebase.auth
  private val profileCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
  private val watchlistCreatedAtCache = ConcurrentHashMap<String, Timestamp>()
  private val scannerCreatedAtCache = ConcurrentHashMap<String, Timestamp>()

  private fun requireUserId(): String {
    return auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
  }

  private suspend fun awaitValidAuthUser(expectedUid: String, timeoutMs: Long = 5_000L): Boolean {
    if (expectedUid.isBlank()) return false
    val matchedUser = withTimeoutOrNull(timeoutMs) {
      val existing = auth.currentUser
      if (existing != null && existing.uid == expectedUid) {
        existing
      } else {
        suspendCancellableCoroutine { cont ->
          val listener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { firebaseAuth ->
            val candidate = firebaseAuth.currentUser
            if (candidate != null && candidate.uid == expectedUid && cont.isActive) {
              cont.resume(candidate)
            }
          }
          auth.addAuthStateListener(listener)
          cont.invokeOnCancellation { auth.removeAuthStateListener(listener) }
        }
      }
    } ?: return false
    return try {
      !matchedUser.getIdToken(false).await()?.token.isNullOrBlank()
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      false
    }
  }

  private fun cacheKey(uid: String, docId: String): String = "$uid/$docId"

  private fun profileDoc(uid: String) = db.collection("users").document(uid)
  private fun watchlistCollection(uid: String) =
    db.collection("users").document(uid).collection("chartink_watchlist")
  private fun customScannersCollection(uid: String) =
    db.collection("users").document(uid).collection("custom_scanners")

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

  fun observeUserProfile(): Flow<UserProfile?> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null || !awaitValidAuthUser(uid)) {
      emit(null)
      return@flow
    }
    val docRef = profileDoc(uid)
    emitAll(
      docRef.snapshots()
        .map { snapshot ->
          if (snapshot.exists()) {
            snapshot.getTimestamp("createdAt")?.let { ts ->
              profileCreatedAtCache[uid] = ts
            }
            snapshot.toObject(UserProfile::class.java)
          } else null
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
          }
          throw error
        }
    )
  }.flowOn(Dispatchers.IO)

  suspend fun fetchUserProfileOnce(): UserProfile? = withContext(Dispatchers.IO) {
    val uid = auth.currentUser?.uid ?: return@withContext null
    val docRef = profileDoc(uid)
    try {
      val snap = docRef.get().await()
      if (snap.exists()) {
        snap.getTimestamp("createdAt")?.let { ts ->
          profileCreatedAtCache[uid] = ts
        }
        snap.toObject(UserProfile::class.java)
      } else {
        null
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.GET, docRef.path)
      throw e
    }
  }

  suspend fun saveUserProfile(
    displayName: String,
    email: String,
    selectedDashboardId: String,
    refreshIntervalSec: Int,
    defaultScreenerId: String = ""
  ) = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val docRef = profileDoc(uid)
    val mutableFields = buildMap<String, Any> {
      put("displayName", displayName.trim().take(120))
      put("email", email.trim().take(160))
      put("selectedDashboardId", selectedDashboardId.trim().take(64).ifEmpty { "488230" })
      put("refreshIntervalSec", refreshIntervalSec.coerceIn(5, 3600))
      if (defaultScreenerId.isNotBlank()) {
        put("defaultScreenerId", defaultScreenerId.trim().take(128))
      }
      put("updatedAt", FieldValue.serverTimestamp())
    }
    try {
      val cachedSnap = if (profileCreatedAtCache.containsKey(uid)) {
        null
      } else {
        runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
      }
      cachedSnap?.takeIf { it.exists() }?.getTimestamp("createdAt")?.let {
        profileCreatedAtCache[uid] = it
      }
      val knownExists = profileCreatedAtCache.containsKey(uid) || cachedSnap?.exists() == true

      if (knownExists) {
        try {
          docRef.update(mutableFields).await()
        } catch (updateErr: Exception) {
          if (updateErr is CancellationException) throw updateErr
          if (unwrapFirestoreError(updateErr)?.code == FirebaseFirestoreException.Code.NOT_FOUND) {
            profileCreatedAtCache.remove(uid)
            docRef.set(
              mutableFields + mapOf(
                "userId" to uid,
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
              "userId" to uid,
              "createdAt" to FieldValue.serverTimestamp()
            )
          ).await()
        } catch (setErr: Exception) {
          if (setErr is CancellationException) throw setErr
          if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
            if (serverSnap?.exists() == true) {
              serverSnap.getTimestamp("createdAt")?.let { profileCreatedAtCache[uid] = it }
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

  fun observeWatchlist(limit: Long = DEFAULT_WATCHLIST_LIMIT): Flow<List<UserWatchlistItem>> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null || !awaitValidAuthUser(uid)) {
      emit(emptyList())
      return@flow
    }
    val collRef = watchlistCollection(uid)
    emitAll(
      collRef
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .limit(limit.coerceIn(1L, 500L))
        .snapshots()
        .map { snapshot ->
          snapshot.documents.mapNotNull { doc ->
            doc.getTimestamp("createdAt")?.let { ts ->
              watchlistCreatedAtCache[cacheKey(uid, doc.id)] = ts
            }
            doc.toObject(UserWatchlistItem::class.java)
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collRef.path)
          }
          throw error
        }
    )
  }.flowOn(Dispatchers.IO)

  fun observeWatchlistByExchange(
    exchange: String,
    limit: Long = DEFAULT_WATCHLIST_LIMIT
  ): Flow<List<UserWatchlistItem>> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null || !awaitValidAuthUser(uid)) {
      emit(emptyList())
      return@flow
    }
    val cleanExchange = exchange.trim().take(16).ifEmpty { "NSE" }
    val collRef = watchlistCollection(uid)
    emitAll(
      collRef
        .whereEqualTo("exchange", cleanExchange)
        .orderBy("symbol", Query.Direction.ASCENDING)
        .limit(limit.coerceIn(1L, 500L))
        .snapshots()
        .map { snapshot ->
          snapshot.documents.mapNotNull { doc ->
            doc.getTimestamp("createdAt")?.let { ts ->
              watchlistCreatedAtCache[cacheKey(uid, doc.id)] = ts
            }
            doc.toObject(UserWatchlistItem::class.java)
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collRef.path)
          }
          throw error
        }
    )
  }.flowOn(Dispatchers.IO)

  suspend fun fetchWatchlistPage(
    pageSize: Int = DEFAULT_PAGE_SIZE,
    lastSnapshot: DocumentSnapshot? = null
  ): FirestorePagedResult<UserWatchlistItem> = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val boundedSize = pageSize.coerceIn(1, 200)
    val collRef = watchlistCollection(uid)
    try {
      var query = collRef
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .limit((boundedSize + 1).toLong())
      if (lastSnapshot != null) {
        query = query.startAfter(lastSnapshot)
      }
      val snapshot = query.get().await()
      val docs = snapshot.documents
      val hasMore = docs.size > boundedSize
      val pageDocs = if (hasMore) docs.take(boundedSize) else docs
      val items = pageDocs.mapNotNull { doc ->
        doc.getTimestamp("createdAt")?.let { ts ->
          watchlistCreatedAtCache[cacheKey(uid, doc.id)] = ts
        }
        doc.toObject(UserWatchlistItem::class.java)
      }
      FirestorePagedResult(
        items = items,
        lastSnapshot = pageDocs.lastOrNull(),
        hasMore = hasMore
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, collRef.path)
      throw e
    }
  }

  suspend fun seedChartinkWatchlistIfNeeded(
    symbols: Set<String>,
    resolveNameAndExchange: (String) -> Pair<String, String>
  ) = withContext(Dispatchers.IO) {
    if (symbols.isEmpty()) return@withContext
    val uid = requireUserId()
    val col = watchlistCollection(uid)
    try {
      val existing = col.limit(1).get().await()
      if (!existing.isEmpty) return@withContext

      val ops = symbols.mapNotNull { rawSym ->
        val cleanSymbol = rawSym.uppercase().trim().take(32)
        if (cleanSymbol.isEmpty()) return@mapNotNull null
        val docId = CloudSyncRepository.symbolDocId(cleanSymbol)
        val (name, exchange) = resolveNameAndExchange(cleanSymbol)
        val payload = mapOf(
          "userId" to uid,
          "symbol" to cleanSymbol,
          "companyName" to name.trim().take(120),
          "exchange" to exchange.trim().take(16).ifEmpty { "NSE" },
          "notes" to "",
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
        val ref = col.document(docId)
        val op: (WriteBatch) -> Unit = { batch -> batch.set(ref, payload) }
        op
      }
      commitBatchOpsInChunks(ops)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, col.path)
      throw e
    }
  }

  suspend fun addToWatchlist(
    symbol: String,
    companyName: String,
    exchange: String = "NSE",
    notes: String = "",
    alertTargetPrice: Double? = null
  ) = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val cleanSymbol = symbol.uppercase().trim().take(32)
    if (cleanSymbol.isEmpty()) return@withContext
    val docId = CloudSyncRepository.symbolDocId(cleanSymbol)
    val docRef = watchlistCollection(uid).document(docId)
    val key = cacheKey(uid, docId)
    val mutableFields = mutableMapOf<String, Any>(
      "symbol" to cleanSymbol,
      "companyName" to companyName.trim().take(120),
      "exchange" to exchange.trim().take(16).ifEmpty { "NSE" },
      "notes" to notes.trim().take(500),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    if (alertTargetPrice != null && alertTargetPrice >= 0) {
      mutableFields["alertTargetPrice"] = alertTargetPrice
    }
    try {
      val cachedSnap = if (watchlistCreatedAtCache.containsKey(key)) {
        null
      } else {
        runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
      }
      cachedSnap?.takeIf { it.exists() }?.getTimestamp("createdAt")?.let {
        watchlistCreatedAtCache[key] = it
      }
      val knownExists = watchlistCreatedAtCache.containsKey(key) || cachedSnap?.exists() == true

      if (knownExists) {
        try {
          docRef.update(mutableFields).await()
        } catch (updateErr: Exception) {
          if (updateErr is CancellationException) throw updateErr
          if (unwrapFirestoreError(updateErr)?.code == FirebaseFirestoreException.Code.NOT_FOUND) {
            watchlistCreatedAtCache.remove(key)
            val createPayload = mutableFields + mapOf(
              "userId" to uid,
              "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(createPayload).await()
          } else {
            throw updateErr
          }
        }
      } else {
        val createPayload = mutableFields + mapOf(
          "userId" to uid,
          "createdAt" to FieldValue.serverTimestamp()
        )
        try {
          docRef.set(createPayload).await()
        } catch (setErr: Exception) {
          if (setErr is CancellationException) throw setErr
          if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
            if (serverSnap?.exists() == true) {
              serverSnap.getTimestamp("createdAt")?.let { watchlistCreatedAtCache[key] = it }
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

  suspend fun removeFromWatchlist(symbol: String) = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val cleanSymbol = symbol.uppercase().trim().take(32)
    if (cleanSymbol.isEmpty()) return@withContext
    val docId = CloudSyncRepository.symbolDocId(cleanSymbol)
    val docRef = watchlistCollection(uid).document(docId)
    watchlistCreatedAtCache.remove(cacheKey(uid, docId))
    try {
      docRef.delete().await()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docRef.path)
      throw e
    }
  }

  fun observeCustomScanners(limit: Long = DEFAULT_SCANNERS_LIMIT): Flow<List<UserCustomScanner>> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null || !awaitValidAuthUser(uid)) {
      emit(emptyList())
      return@flow
    }
    val collRef = customScannersCollection(uid)
    emitAll(
      collRef
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .limit(limit.coerceIn(1L, 300L))
        .snapshots()
        .map { snapshot ->
          snapshot.documents.mapNotNull { doc ->
            doc.getTimestamp("createdAt")?.let { ts ->
              scannerCreatedAtCache[cacheKey(uid, doc.id)] = ts
            }
            doc.toObject(UserCustomScanner::class.java)
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collRef.path)
          }
          throw error
        }
    )
  }.flowOn(Dispatchers.IO)

  fun observePinnedCustomScanners(limit: Long = DEFAULT_PINNED_SCANNERS_LIMIT): Flow<List<UserCustomScanner>> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null || !awaitValidAuthUser(uid)) {
      emit(emptyList())
      return@flow
    }
    val collRef = customScannersCollection(uid)
    emitAll(
      collRef
        .whereEqualTo("isPinned", true)
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .limit(limit.coerceIn(1L, 100L))
        .snapshots()
        .map { snapshot ->
          snapshot.documents.mapNotNull { doc ->
            doc.getTimestamp("createdAt")?.let { ts ->
              scannerCreatedAtCache[cacheKey(uid, doc.id)] = ts
            }
            doc.toObject(UserCustomScanner::class.java)
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, collRef.path)
          }
          throw error
        }
    )
  }.flowOn(Dispatchers.IO)

  suspend fun fetchCustomScannersPage(
    pageSize: Int = DEFAULT_PAGE_SIZE,
    lastSnapshot: DocumentSnapshot? = null
  ): FirestorePagedResult<UserCustomScanner> = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val boundedSize = pageSize.coerceIn(1, 100)
    val collRef = customScannersCollection(uid)
    try {
      var query = collRef
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .limit((boundedSize + 1).toLong())
      if (lastSnapshot != null) {
        query = query.startAfter(lastSnapshot)
      }
      val snapshot = query.get().await()
      val docs = snapshot.documents
      val hasMore = docs.size > boundedSize
      val pageDocs = if (hasMore) docs.take(boundedSize) else docs
      val items = pageDocs.mapNotNull { doc ->
        doc.getTimestamp("createdAt")?.let { ts ->
          scannerCreatedAtCache[cacheKey(uid, doc.id)] = ts
        }
        doc.toObject(UserCustomScanner::class.java)
      }
      FirestorePagedResult(
        items = items,
        lastSnapshot = pageDocs.lastOrNull(),
        hasMore = hasMore
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, collRef.path)
      throw e
    }
  }

  suspend fun fetchCustomScannersByCategoryPage(
    category: String,
    pageSize: Int = DEFAULT_PAGE_SIZE,
    lastSnapshot: DocumentSnapshot? = null
  ): FirestorePagedResult<UserCustomScanner> = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val cleanCategory = category.trim().take(64).ifEmpty { "Custom Pro" }
    val boundedSize = pageSize.coerceIn(1, 100)
    val collRef = customScannersCollection(uid)
    try {
      var query = collRef
        .whereEqualTo("category", cleanCategory)
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .limit((boundedSize + 1).toLong())
      if (lastSnapshot != null) {
        query = query.startAfter(lastSnapshot)
      }
      val snapshot = query.get().await()
      val docs = snapshot.documents
      val hasMore = docs.size > boundedSize
      val pageDocs = if (hasMore) docs.take(boundedSize) else docs
      val items = pageDocs.mapNotNull { doc ->
        doc.getTimestamp("createdAt")?.let { ts ->
          scannerCreatedAtCache[cacheKey(uid, doc.id)] = ts
        }
        doc.toObject(UserCustomScanner::class.java)
      }
      FirestorePagedResult(
        items = items,
        lastSnapshot = pageDocs.lastOrNull(),
        hasMore = hasMore
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, collRef.path)
      throw e
    }
  }

  suspend fun seedCustomScannersIfNeeded(scanners: List<UserCustomScanner>) = withContext(Dispatchers.IO) {
    if (scanners.isEmpty()) return@withContext
    val uid = requireUserId()
    val col = customScannersCollection(uid)
    try {
      val existingDocIds = HashSet<String>()
      var cursor: DocumentSnapshot? = null
      do {
        val pageQuery = if (cursor != null) {
          col.orderBy("createdAt", Query.Direction.ASCENDING).limit(100L).startAfter(cursor)
        } else {
          col.orderBy("createdAt", Query.Direction.ASCENDING).limit(100L)
        }
        val page = pageQuery.get().await()
        page.documents.forEach { doc ->
          existingDocIds.add(doc.id)
          doc.getTimestamp("createdAt")?.let { ts ->
            scannerCreatedAtCache[cacheKey(uid, doc.id)] = ts
          }
        }
        cursor = page.documents.lastOrNull()
      } while (page.documents.size >= 100)

      val missingScanners = scanners.take(200).filter { scanner ->
        val rawId = scanner.scannerId.trim().take(128)
        rawId.isNotEmpty() && CloudSyncRepository.sanitizeDocId(rawId) !in existingDocIds
      }
      if (missingScanners.isEmpty()) return@withContext

      val ops = missingScanners.map { scanner ->
        val rawId = scanner.scannerId.trim().take(128)
        val docId = CloudSyncRepository.sanitizeDocId(rawId)
        val payload = buildScannerPayload(
          uid = uid,
          scannerId = rawId,
          title = scanner.title,
          description = scanner.description,
          chartinkQuery = scanner.chartinkQuery,
          timeframe = scanner.timeframe,
          category = scanner.category,
          isPinned = scanner.isPinned,
          isCustomized = scanner.isCustomized,
          isDefault = scanner.isDefault,
          matchAll = scanner.matchAll,
          optionalColumns = scanner.optionalColumns,
          versionHistoryJson = scanner.versionHistoryJson,
          existingCreatedAt = null
        )
        val ref = col.document(docId)
        val op: (WriteBatch) -> Unit = { batch -> batch.set(ref, payload) }
        op
      }
      commitBatchOpsInChunks(ops)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, col.path)
      throw e
    }
  }

  suspend fun saveCustomScanner(
    scannerId: String,
    title: String,
    description: String,
    chartinkQuery: String,
    timeframe: String,
    category: String,
    isPinned: Boolean = false,
    isCustomized: Boolean = true,
    isDefault: Boolean = false,
    matchAll: Boolean = true,
    optionalColumns: List<String> = emptyList(),
    versionHistoryJson: String = ""
  ) = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val cleanScannerId = scannerId.trim().take(128)
    if (cleanScannerId.isEmpty()) return@withContext
    val docId = CloudSyncRepository.sanitizeDocId(cleanScannerId)
    val docRef = customScannersCollection(uid).document(docId)
    val key = cacheKey(uid, docId)
    val updateFields = buildMap<String, Any> {
      put("scannerId", cleanScannerId)
      put("title", title.trim().take(120).ifEmpty { "Custom Screener" })
      put("description", description.trim().take(500))
      put("chartinkQuery", chartinkQuery.trim().take(8000))
      put("timeframe", timeframe.trim().take(32).ifEmpty { "5 min" })
      put("category", category.trim().take(64).ifEmpty { "Custom Pro" })
      put("isPinned", isPinned)
      put("isCustomized", isCustomized)
      put("isDefault", isDefault)
      put("matchAll", matchAll)
      put("optionalColumns", optionalColumns.take(20))
      put("versionHistoryJson", versionHistoryJson.take(50000))
      put("updatedAt", FieldValue.serverTimestamp())
    }
    try {
      val cachedSnap = if (scannerCreatedAtCache.containsKey(key)) {
        null
      } else {
        runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
      }
      cachedSnap?.takeIf { it.exists() }?.getTimestamp("createdAt")?.let {
        scannerCreatedAtCache[key] = it
      }
      val knownExists = scannerCreatedAtCache.containsKey(key) || cachedSnap?.exists() == true

      if (knownExists) {
        try {
          docRef.update(updateFields).await()
        } catch (updateErr: Exception) {
          if (updateErr is CancellationException) throw updateErr
          if (unwrapFirestoreError(updateErr)?.code == FirebaseFirestoreException.Code.NOT_FOUND) {
            scannerCreatedAtCache.remove(key)
            val payload = buildScannerPayload(
              uid = uid,
              scannerId = cleanScannerId,
              title = title,
              description = description,
              chartinkQuery = chartinkQuery,
              timeframe = timeframe,
              category = category,
              isPinned = isPinned,
              isCustomized = isCustomized,
              isDefault = isDefault,
              matchAll = matchAll,
              optionalColumns = optionalColumns,
              versionHistoryJson = versionHistoryJson,
              existingCreatedAt = null
            )
            docRef.set(payload).await()
          } else {
            throw updateErr
          }
        }
      } else {
        val payload = buildScannerPayload(
          uid = uid,
          scannerId = cleanScannerId,
          title = title,
          description = description,
          chartinkQuery = chartinkQuery,
          timeframe = timeframe,
          category = category,
          isPinned = isPinned,
          isCustomized = isCustomized,
          isDefault = isDefault,
          matchAll = matchAll,
          optionalColumns = optionalColumns,
          versionHistoryJson = versionHistoryJson,
          existingCreatedAt = null
        )
        try {
          docRef.set(payload).await()
        } catch (setErr: Exception) {
          if (setErr is CancellationException) throw setErr
          if (unwrapFirestoreError(setErr)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            val serverSnap = runCatching { docRef.get(Source.SERVER).await() }.getOrNull()
            if (serverSnap?.exists() == true) {
              serverSnap.getTimestamp("createdAt")?.let { scannerCreatedAtCache[key] = it }
              docRef.update(updateFields).await()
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

  suspend fun deleteCustomScanner(scannerId: String) = withContext(Dispatchers.IO) {
    val uid = requireUserId()
    val cleanScannerId = scannerId.trim().take(128)
    if (cleanScannerId.isEmpty()) return@withContext
    val docId = CloudSyncRepository.sanitizeDocId(cleanScannerId)
    val docRef = customScannersCollection(uid).document(docId)
    scannerCreatedAtCache.remove(cacheKey(uid, docId))
    try {
      docRef.delete().await()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docRef.path)
      throw e
    }
  }

  private fun buildScannerPayload(
    uid: String,
    scannerId: String,
    title: String,
    description: String,
    chartinkQuery: String,
    timeframe: String,
    category: String,
    isPinned: Boolean,
    isCustomized: Boolean,
    isDefault: Boolean,
    matchAll: Boolean,
    optionalColumns: List<String>,
    versionHistoryJson: String,
    existingCreatedAt: Timestamp?
  ): Map<String, Any> {
    return buildMap {
      put("userId", uid)
      put("scannerId", scannerId)
      put("title", title.trim().take(120).ifEmpty { "Custom Screener" })
      put("description", description.trim().take(500))
      put("chartinkQuery", chartinkQuery.trim().take(8000))
      put("timeframe", timeframe.trim().take(32).ifEmpty { "5 min" })
      put("category", category.trim().take(64).ifEmpty { "Custom Pro" })
      put("isPinned", isPinned)
      put("isCustomized", isCustomized)
      put("isDefault", isDefault)
      put("matchAll", matchAll)
      put("optionalColumns", optionalColumns.take(20))
      put("versionHistoryJson", versionHistoryJson.take(50000))
      put("createdAt", existingCreatedAt ?: FieldValue.serverTimestamp())
      put("updatedAt", FieldValue.serverTimestamp())
    }
  }

  companion object {
    const val DEFAULT_PAGE_SIZE = 50
    private const val DEFAULT_WATCHLIST_LIMIT = 250L
    private const val DEFAULT_SCANNERS_LIMIT = 100L
    private const val DEFAULT_PINNED_SCANNERS_LIMIT = 50L
    private const val BATCH_CHUNK_SIZE = 400
  }
}
