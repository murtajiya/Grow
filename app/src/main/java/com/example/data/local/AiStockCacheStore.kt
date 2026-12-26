package com.example.data.local

import android.content.Context
import android.util.Log
import com.example.domain.model.AiFundamentalAnalysis
import com.example.domain.model.AiStockAnalysis
import com.example.domain.model.StockActionVerdict
import com.example.domain.model.normalizeStockActionVerdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Persistent 24-hour local cache for AI Stock & Fundamental analyses keyed by normalized ticker/symbol.
 * All disk reads, writes, and JSON serialization execute strictly off the main thread (Dispatchers.IO / Default).
 */
class AiStockCacheStore private constructor(
    private val stockCacheFile: File?,
    private val fundamentalCacheFile: File?
) {
    private val stockEntries = ConcurrentHashMap<String, AiStockAnalysis>()
    private val fundamentalEntries = ConcurrentHashMap<String, AiFundamentalAnalysis>()
    private val ioMutex = Mutex()

    @Volatile
    private var loadedFromDisk = stockCacheFile == null && fundamentalCacheFile == null

    constructor(context: Context) : this(
        stockCacheFile = File(context.applicationContext.filesDir, STOCK_CACHE_FILE_NAME),
        fundamentalCacheFile = File(context.applicationContext.filesDir, FUNDAMENTAL_CACHE_FILE_NAME)
    )

    suspend fun ensureLoaded() {
        if (loadedFromDisk) return
        ioMutex.withLock {
            if (loadedFromDisk) return
            withContext(Dispatchers.IO) {
                stockCacheFile?.takeIf { it.exists() }?.let { file ->
                    runCatching {
                        val raw = file.readText(Charsets.UTF_8)
                        if (raw.isNotBlank()) {
                            val arr = JSONArray(raw)
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                decodeStockAnalysis(obj)?.let { entry ->
                                    stockEntries.putIfAbsent(normalizeKey(entry.symbol), entry)
                                }
                            }
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to read AI stock cache: ${err.message}")
                    }
                }
                fundamentalCacheFile?.takeIf { it.exists() }?.let { file ->
                    runCatching {
                        val raw = file.readText(Charsets.UTF_8)
                        if (raw.isNotBlank()) {
                            val arr = JSONArray(raw)
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                decodeFundamentalAnalysis(obj)?.let { entry ->
                                    fundamentalEntries.putIfAbsent(normalizeKey(entry.symbol), entry)
                                }
                            }
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to read AI fundamental cache: ${err.message}")
                    }
                }
            }
            loadedFromDisk = true
        }
    }

    suspend fun getFreshStockAnalysis(
        symbol: String,
        nowMillis: Long = System.currentTimeMillis(),
        maxAgeMillis: Long? = null
    ): AiStockAnalysis? {
        ensureLoaded()
        val key = normalizeKey(symbol)
        val entry = stockEntries[key] ?: return null
        val ttlMs = maxAgeMillis ?: ttlForMode(entry.analysisMode)
        return if ((nowMillis - entry.generatedAtMillis) in 0L until ttlMs) entry else null
    }

    suspend fun getAllFreshStockAnalyses(
        nowMillis: Long = System.currentTimeMillis()
    ): Map<String, AiStockAnalysis> {
        ensureLoaded()
        return buildMap {
            for (entry in stockEntries.values) {
                val ttlMs = ttlForMode(entry.analysisMode)
                if ((nowMillis - entry.generatedAtMillis) in 0L until ttlMs) {
                    put(entry.symbol, entry)
                }
            }
        }
    }

    suspend fun putStockAnalysis(analysis: AiStockAnalysis) {
        ensureLoaded()
        val key = normalizeKey(analysis.symbol)
        stockEntries[key] = analysis
        persistStockCache()
    }

    suspend fun getFreshFundamentalAnalysis(
        symbol: String,
        nowMillis: Long = System.currentTimeMillis()
    ): AiFundamentalAnalysis? {
        ensureLoaded()
        val key = normalizeKey(symbol)
        val entry = fundamentalEntries[key] ?: return null
        return if ((nowMillis - entry.generatedAtMillis) in 0L until CACHE_TTL_MS) entry else null
    }

    suspend fun putFundamentalAnalysis(analysis: AiFundamentalAnalysis) {
        ensureLoaded()
        val key = normalizeKey(analysis.symbol)
        fundamentalEntries[key] = analysis
        persistFundamentalCache()
    }

    private suspend fun persistStockCache() {
        val file = stockCacheFile ?: return
        ioMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val pruned = stockEntries.values
                        .sortedByDescending { it.generatedAtMillis }
                        .take(MAX_CACHED_ENTRIES)
                    val arr = JSONArray()
                    for (item in pruned) {
                        arr.put(encodeStockAnalysis(item))
                    }
                    atomicWrite(file, arr.toString())
                }.onFailure { err ->
                    Log.w(TAG, "Failed to persist AI stock cache: ${err.message}")
                }
            }
        }
    }

    private suspend fun persistFundamentalCache() {
        val file = fundamentalCacheFile ?: return
        ioMutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val pruned = fundamentalEntries.values
                        .sortedByDescending { it.generatedAtMillis }
                        .take(MAX_CACHED_ENTRIES)
                    val arr = JSONArray()
                    for (item in pruned) {
                        arr.put(encodeFundamentalAnalysis(item))
                    }
                    atomicWrite(file, arr.toString())
                }.onFailure { err ->
                    Log.w(TAG, "Failed to persist AI fundamental cache: ${err.message}")
                }
            }
        }
    }

    private fun atomicWrite(file: File, content: String) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(content, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(content, Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun encodeStockAnalysis(item: AiStockAnalysis): JSONObject = JSONObject().apply {
        put("symbol", item.symbol)
        put("stance", item.stance)
        put("action", item.action)
        put("confidence", item.confidence)
        put("reason", item.reason)
        put("risk", item.risk)
        put("analysisMode", item.analysisMode)
        put("headline", item.headline)
        put("technicalSummary", item.technicalSummary)
        put("timeframeHighlights", JSONArray(item.timeframeHighlights))
        put("fundamentalSummary", item.fundamentalSummary)
        put("growthDrivers", JSONArray(item.growthDrivers))
        put("keyRisks", JSONArray(item.keyRisks))
        put("actionPlan", item.actionPlan)
        put("generatedAtMillis", item.generatedAtMillis)
    }

    private fun decodeStockAnalysis(obj: JSONObject): AiStockAnalysis? {
        val symbol = obj.optString("symbol", "").trim()
        if (symbol.isEmpty()) return null
        val rawStance = obj.optString("stance", "Hold").ifBlank { "Hold" }
        val normalizedAction = (
            normalizeStockActionVerdict(obj.optString("action", ""))
                ?: normalizeStockActionVerdict(rawStance)
                ?: StockActionVerdict.HOLD
            ).label
        return AiStockAnalysis(
            symbol = symbol,
            stance = rawStance,
            headline = obj.optString("headline", ""),
            technicalSummary = obj.optString("technicalSummary", ""),
            timeframeHighlights = obj.optJsonStringList("timeframeHighlights"),
            fundamentalSummary = obj.optString("fundamentalSummary", ""),
            growthDrivers = obj.optJsonStringList("growthDrivers"),
            keyRisks = obj.optJsonStringList("keyRisks"),
            actionPlan = obj.optString("actionPlan", ""),
            generatedAtMillis = obj.optLong("generatedAtMillis", 0L),
            action = normalizedAction,
            confidence = obj.optString("confidence", "").trim(),
            reason = obj.optString("reason", "").trim(),
            risk = obj.optString("risk", "").trim(),
            analysisMode = obj.optString("analysisMode", "Swing").ifBlank { "Swing" }
        )
    }

    private fun encodeFundamentalAnalysis(item: AiFundamentalAnalysis): JSONObject = JSONObject().apply {
        put("symbol", item.symbol)
        put("overallVerdict", item.overallVerdict)
        put("overallAssessment", item.overallAssessment)
        put("fundamentalDrivers", JSONArray(item.fundamentalDrivers))
        put("weaknesses", JSONArray(item.weaknesses))
        put("financialRisks", JSONArray(item.financialRisks))
        put("generatedAtMillis", item.generatedAtMillis)
    }

    private fun decodeFundamentalAnalysis(obj: JSONObject): AiFundamentalAnalysis? {
        val symbol = obj.optString("symbol", "").trim()
        if (symbol.isEmpty()) return null
        return AiFundamentalAnalysis(
            symbol = symbol,
            overallVerdict = obj.optString("overallVerdict", "Balanced / Fair"),
            overallAssessment = obj.optString("overallAssessment", ""),
            fundamentalDrivers = obj.optJsonStringList("fundamentalDrivers"),
            weaknesses = obj.optJsonStringList("weaknesses"),
            financialRisks = obj.optJsonStringList("financialRisks"),
            generatedAtMillis = obj.optLong("generatedAtMillis", 0L)
        )
    }

    private fun JSONObject.optJsonStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val value = arr.optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    companion object {
        private const val TAG = "AiStockCacheStore"
        private const val STOCK_CACHE_FILE_NAME = "ai_stock_analysis_cache_v1.json"
        private const val FUNDAMENTAL_CACHE_FILE_NAME = "ai_fundamental_analysis_cache_v1.json"
        private const val MAX_CACHED_ENTRIES = 120
        const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        const val INTRADAY_CACHE_TTL_MS = 15L * 60L * 1000L

        fun ttlForMode(mode: String?): Long =
            if (mode.equals("Intraday", ignoreCase = true)) INTRADAY_CACHE_TTL_MS else CACHE_TTL_MS

        @Volatile
        private var sharedInstance: AiStockCacheStore? = null

        fun initIfNeeded(context: Context): AiStockCacheStore {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: AiStockCacheStore(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }

        fun getSharedOrNull(): AiStockCacheStore? = sharedInstance

        fun normalizeKey(symbol: String): String =
            symbol.substringBefore('.').trim().uppercase(Locale.US)
    }
}
