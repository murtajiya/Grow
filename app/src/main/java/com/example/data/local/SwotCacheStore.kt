package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.domain.model.StockSwotAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Isolated persistent local cache for stock SWOT analyses.
 * Keyed strictly by canonical NSE/BSE company key so dual-listed stocks share one cached entry.
 * Uses an atomic JSON file in app internal storage to avoid touching the Room schema.
 */
class SwotCacheStore private constructor(
    private val cacheFile: File?
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val mutex = Mutex()
    private val _entries = MutableStateFlow<Map<String, StockSwotAnalysis>>(emptyMap())
    val entries: StateFlow<Map<String, StockSwotAnalysis>> = _entries.asStateFlow()

    @Volatile
    private var loadedFromDisk = cacheFile == null

    constructor(context: Context) : this(
        cacheFile = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
    )

    suspend fun ensureLoaded() {
        if (loadedFromDisk) return
        mutex.withLock {
            if (loadedFromDisk) return
            val file = cacheFile
            if (file != null) {
                val decoded = withContext(Dispatchers.IO) {
                    if (!file.exists()) {
                        emptyMap()
                    } else {
                        runCatching {
                            val raw = file.readText(Charsets.UTF_8)
                            if (raw.isBlank()) {
                                emptyMap()
                            } else {
                                json.decodeFromString<List<StockSwotAnalysis>>(raw)
                                    .associateBy { it.canonicalKey }
                            }
                        }.onFailure { err ->
                            Log.w(TAG, "Failed to read SWOT cache file: ${err.message}")
                        }.getOrDefault(emptyMap())
                    }
                }
                if (decoded.isNotEmpty()) {
                    _entries.value = decoded + _entries.value
                }
            }
            loadedFromDisk = true
        }
    }

    suspend fun get(canonicalKey: String): StockSwotAnalysis? {
        ensureLoaded()
        return _entries.value[canonicalKey]
    }

    fun getMemoryCached(canonicalKey: String): StockSwotAnalysis? {
        return _entries.value[canonicalKey]
    }

    suspend fun put(analysis: StockSwotAnalysis) {
        ensureLoaded()
        mutex.withLock {
            val updated = LinkedHashMap(_entries.value)
            updated[analysis.canonicalKey] = analysis
            val pruned = if (updated.size > MAX_CACHED_STOCKS) {
                updated.values
                    .sortedByDescending { it.analyzedAtMillis }
                    .take(MAX_CACHED_STOCKS)
                    .associateBy { it.canonicalKey }
            } else {
                updated
            }
            _entries.value = pruned
            persistLocked(pruned.values.toList())
        }
    }

    private suspend fun persistLocked(items: List<StockSwotAnalysis>) {
        val file = cacheFile ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = json.encodeToString(items)
                val temp = File(file.parentFile, "$CACHE_FILE_NAME.tmp")
                temp.writeText(encoded, Charsets.UTF_8)
                if (!temp.renameTo(file)) {
                    file.writeText(encoded, Charsets.UTF_8)
                    temp.delete()
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to persist SWOT cache: ${err.message}")
            }
        }
    }

    companion object {
        private const val TAG = "SwotCacheStore"
        private const val CACHE_FILE_NAME = "swot_analysis_cache_v1.json"
        private const val MAX_CACHED_STOCKS = 100

        fun inMemory(): SwotCacheStore = SwotCacheStore(cacheFile = null)
    }
}
