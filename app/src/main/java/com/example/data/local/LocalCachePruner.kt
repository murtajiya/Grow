package com.example.data.local

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Automatic LRU + TTL disk cache pruner keeping local Room databases, chart OHLC caches,
 * AI/SWOT JSON caches, and temporary WebView/HTTP caches strictly bounded under 25 MB.
 *
 * Runs purely on [Dispatchers.IO] without touching user preferences, saved screeners,
 * watchlists, or portfolio holdings.
 */
object LocalCachePruner {
    private const val TAG = "LocalCachePruner"
    private const val PREFS_NAME = "grow_cache_pruner_meta"
    private const val KEY_LAST_PRUNED_MS = "last_pruned_ms"

    private const val MAX_TOTAL_CACHE_BYTES = 25L * 1024L * 1024L // 25 MB hard ceiling
    private const val MAX_CHART_CANDLE_ROWS = 160
    private const val MAX_SCREENER_RESULT_ROWS = 12
    private const val CHART_CANDLE_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
    private const val PRUNE_MIN_INTERVAL_MS = 4L * 60L * 60L * 1000L // 4 hours
    private const val DB_CANDLE_BLOB_SOFT_LIMIT_BYTES = 14L * 1024L * 1024L // 14 MB

    private val pruneMutex = Mutex()

    suspend fun pruneIfNeeded(
        context: Context,
        database: MarketDatabase,
        force: Boolean = false
    ) = withContext(Dispatchers.IO) {
        pruneMutex.withLock {
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastPruned = prefs.getLong(KEY_LAST_PRUNED_MS, 0L)
            val currentUsageBytes = estimateManagedStorageBytes(appContext)
            val overBudget = currentUsageBytes > MAX_TOTAL_CACHE_BYTES

            if (!force && !overBudget && (now - lastPruned) < PRUNE_MIN_INTERVAL_MS) {
                return@withLock
            }

            // 1. Prune Room offline chart candles by TTL (7 days) and LRU row count (160)
            runCatching {
                val offlineDao = database.offlineCacheDao()
                offlineDao.pruneStaleChartCandles(now - CHART_CANDLE_TTL_MS)
                offlineDao.pruneExcessChartCandles(MAX_CHART_CANDLE_ROWS)
                offlineDao.pruneExcessScreenerResults(MAX_SCREENER_RESULT_ROWS)
            }.onFailure { err ->
                Log.w(TAG, "OfflineCacheDao prune skipped: ${err.message}")
            }

            // 2. If SQLite database files alone exceed soft limit, strip heavy historical candle
            //    blobs from stock_snapshots (live prices & scores remain 100% intact)
            val dbBytes = directorySizeBytes(File(appContext.applicationInfo.dataDir, "databases"))
            if (dbBytes > DB_CANDLE_BLOB_SOFT_LIMIT_BYTES) {
                runCatching {
                    database.stockSnapshotDao().clearAllCandleBlobs()
                }.onFailure { err ->
                    Log.w(TAG, "StockSnapshot candle blob trim failed: ${err.message}")
                }
            }

            // 3. Enforce 25 MB hard ceiling across cacheDir (HTTP/WebView/temp) using LRU deletion
            pruneCacheDirectoryLru(appContext.cacheDir, maxBytes = 10L * 1024L * 1024L)

            // 4. Trim oversized ephemeral JSON caches in filesDir if still over 25 MB ceiling
            val afterCacheDirBytes = estimateManagedStorageBytes(appContext)
            if (afterCacheDirBytes > MAX_TOTAL_CACHE_BYTES) {
                val ephemeralCaches = listOf(
                    File(appContext.filesDir, "ai_stock_analysis_cache_v1.json"),
                    File(appContext.filesDir, "ai_fundamental_analysis_cache_v1.json"),
                    File(appContext.filesDir, "swot_analysis_cache_v1.json")
                ).filter { it.exists() }.sortedBy { it.lastModified() }

                var remaining = afterCacheDirBytes
                for (cacheFile in ephemeralCaches) {
                    if (remaining <= MAX_TOTAL_CACHE_BYTES) break
                    val len = cacheFile.length()
                    if (len > 1L * 1024L * 1024L && cacheFile.delete()) {
                        remaining -= len
                    }
                }
            }

            prefs.edit().putLong(KEY_LAST_PRUNED_MS, now).apply()
        }
    }

    private fun estimateManagedStorageBytes(context: Context): Long {
        val dbDir = File(context.applicationInfo.dataDir, "databases")
        val cacheBytes = directorySizeBytes(context.cacheDir)
        val dbBytes = directorySizeBytes(dbDir)
        val jsonCacheBytes = listOf(
            "ai_stock_analysis_cache_v1.json",
            "ai_fundamental_analysis_cache_v1.json",
            "swot_analysis_cache_v1.json"
        ).sumOf { name ->
            File(context.filesDir, name).takeIf { it.exists() }?.length() ?: 0L
        }
        return cacheBytes + dbBytes + jsonCacheBytes
    }

    private fun directorySizeBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else {
                    total += child.length()
                }
            }
        }
        return total
    }

    private fun pruneCacheDirectoryLru(cacheDir: File?, maxBytes: Long) {
        if (cacheDir == null || !cacheDir.exists()) return
        val files = ArrayList<File>()
        val stack = ArrayDeque<File>()
        stack.addLast(cacheDir)
        var totalBytes = 0L
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.addLast(child)
                } else {
                    files.add(child)
                    totalBytes += child.length()
                }
            }
        }
        if (totalBytes <= maxBytes) return
        // Delete oldest cache files first (LRU by lastModified) until under target ceiling
        files.sortBy { it.lastModified() }
        val targetBytes = (maxBytes * 8L) / 10L
        for (file in files) {
            if (totalBytes <= targetBytes) break
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                totalBytes -= size
            }
        }
    }
}
