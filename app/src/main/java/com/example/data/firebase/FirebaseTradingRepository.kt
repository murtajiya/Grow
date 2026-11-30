package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.data.repository.CloudSyncRepository
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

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

  private fun cacheKey(uid: String, docId: String): String = "$uid/$docId"

  private fun profileDoc(uid: String) = db.collection("users").document(uid)
  private fun watchlistCollection(uid: String) =
    db.collection("users").document(uid).collection("chartink_watchlist")
  private fun customScannersCollection(uid: String) =
    db.collection("users").document(uid).collection("custom_scanners")

  fun observeUserProfile(): Flow<UserProfile?> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null) {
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
  }

  suspend fun fetchUserProfileOnce(): UserProfile? {
    val uid = auth.currentUser?.uid ?: return null
    val docRef = profileDoc(uid)
    return try {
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
  ) {
    val uid = requireUserId()
    val docRef = profileDoc(uid)
    try {
      val existingSnap = runCatching { docRef.get().await() }.getOrNull()
      val exists = existingSnap?.exists() == true
      val existingCreatedAt = profileCreatedAtCache[uid]
        ?: existingSnap?.takeIf { it.exists() }
          ?.getTimestamp("createdAt")
          ?.also { profileCreatedAtCache[uid] = it }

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

      if (exists) {
        // Use update() so immutable createdAt/userId fields are never overwritten even if pending locally
        docRef.update(mutableFields).await()
      } else {
        val createPayload = buildMap<String, Any> {
          put("userId", uid)
          putAll(mutableFields)
          put("createdAt", existingCreatedAt ?: FieldValue.serverTimestamp())
        }
        docRef.set(createPayload).await()
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      throw e
    }
  }

  fun observeWatchlist(): Flow<List<UserWatchlistItem>> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null) {
      emit(emptyList())
      return@flow
    }
    val collRef = watchlistCollection(uid)
    emitAll(
      collRef.snapshots()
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
  }

  suspend fun seedChartinkWatchlistIfNeeded(
    symbols: Set<String>,
    resolveNameAndExchange: (String) -> Pair<String, String>
  ) {
    if (symbols.isEmpty()) return
    val uid = requireUserId()
    val col = watchlistCollection(uid)
    try {
      val existing = col.limit(1).get().await()
      if (!existing.isEmpty) return

      val batch = db.batch()
      for (rawSym in symbols.take(400)) {
        val cleanSymbol = rawSym.uppercase().trim().take(32)
        if (cleanSymbol.isEmpty()) continue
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
        batch.set(col.document(docId), payload)
      }
      batch.commit().await()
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
  ) {
    val uid = requireUserId()
    val cleanSymbol = symbol.uppercase().trim().take(32)
    if (cleanSymbol.isEmpty()) return
    val docId = CloudSyncRepository.symbolDocId(cleanSymbol)
    val docRef = watchlistCollection(uid).document(docId)
    val key = cacheKey(uid, docId)
    try {
      val existingSnap = runCatching { docRef.get().await() }.getOrNull()
      val exists = existingSnap?.exists() == true
      val existingCreatedAt = watchlistCreatedAtCache[key]
        ?: existingSnap?.takeIf { it.exists() }
          ?.getTimestamp("createdAt")
          ?.also { watchlistCreatedAtCache[key] = it }

      val mutableFields = mutableMapOf<String, Any>(
        "symbol" to cleanSymbol,
        "companyName" to companyName.trim().take(120),
        "exchange" to exchange.trim().take(16).ifEmpty { "NSE" },
        "notes" to notes.trim().take(500),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      if (alertTargetPrice != null && alertTargetPrice > 0) {
        mutableFields["alertTargetPrice"] = alertTargetPrice
      }

      if (exists) {
        docRef.update(mutableFields).await()
      } else {
        val createPayload = mutableMapOf<String, Any>(
          "userId" to uid,
          "createdAt" to (existingCreatedAt ?: FieldValue.serverTimestamp())
        )
        createPayload.putAll(mutableFields)
        docRef.set(createPayload).await()
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      throw e
    }
  }

  suspend fun removeFromWatchlist(symbol: String) {
    val uid = requireUserId()
    val cleanSymbol = symbol.uppercase().trim().take(32)
    if (cleanSymbol.isEmpty()) return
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

  fun observeCustomScanners(): Flow<List<UserCustomScanner>> = flow {
    val uid = auth.currentUser?.uid
    if (uid == null) {
      emit(emptyList())
      return@flow
    }
    val collRef = customScannersCollection(uid)
    emitAll(
      collRef.snapshots()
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
  }

  suspend fun seedCustomScannersIfNeeded(scanners: List<UserCustomScanner>) {
    if (scanners.isEmpty()) return
    val uid = requireUserId()
    val col = customScannersCollection(uid)
    try {
      val existingDocs = col.get().await()
      val existingDocIds = existingDocs.documents.mapTo(HashSet()) { it.id }

      val missingScanners = scanners.take(100).filter { scanner ->
        val rawId = scanner.scannerId.trim().take(128)
        rawId.isNotEmpty() && CloudSyncRepository.sanitizeDocId(rawId) !in existingDocIds
      }
      if (missingScanners.isEmpty()) return

      val batch = db.batch()
      for (scanner in missingScanners) {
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
        batch.set(col.document(docId), payload)
      }
      batch.commit().await()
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
  ) {
    val uid = requireUserId()
    val cleanScannerId = scannerId.trim().take(128)
    if (cleanScannerId.isEmpty()) return
    val docId = CloudSyncRepository.sanitizeDocId(cleanScannerId)
    val docRef = customScannersCollection(uid).document(docId)
    val key = cacheKey(uid, docId)
    try {
      val existingSnap = runCatching { docRef.get().await() }.getOrNull()
      val exists = existingSnap?.exists() == true
      val existingCreatedAt = scannerCreatedAtCache[key]
        ?: existingSnap?.takeIf { it.exists() }
          ?.getTimestamp("createdAt")
          ?.also { scannerCreatedAtCache[key] = it }

      if (exists) {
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
        docRef.update(updateFields).await()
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
          existingCreatedAt = existingCreatedAt
        )
        docRef.set(payload).await()
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docRef.path)
      throw e
    }
  }

  suspend fun deleteCustomScanner(scannerId: String) {
    val uid = requireUserId()
    val cleanScannerId = scannerId.trim().take(128)
    if (cleanScannerId.isEmpty()) return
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
}
