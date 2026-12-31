package com.example.data.remote

import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.Source
import okio.buffer
import java.io.IOException
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Debug-visible per-tag network byte counter tracking exact wire bytes across all HTTP clients
 * and Firestore traffic. Powers the hourly budget guard (> 40 MB/hour auto-switches to Data saver)
 * and logs per-hour totals grouped by tag.
 */
object DataUsageTracker {
    const val TAG_QUOTES = "quotes"
    const val TAG_SCAN = "scan"
    const val TAG_CANDLES = "candles"
    const val TAG_CHARTINK_WEBVIEW = "chartink-webview"
    const val TAG_PDF = "pdf"
    const val TAG_NEWS = "news"
    const val TAG_BROKER_MASTER = "broker-master"
    const val TAG_FIRESTORE = "firestore"
    const val TAG_BACKGROUND_ALERTS = "background-alerts"

    val ALL_TAGS: List<String> = listOf(
        TAG_QUOTES,
        TAG_SCAN,
        TAG_CANDLES,
        TAG_CHARTINK_WEBVIEW,
        TAG_PDF,
        TAG_NEWS,
        TAG_BROKER_MASTER,
        TAG_FIRESTORE,
        TAG_BACKGROUND_ALERTS
    )

    const val ONE_HOUR_MS = 60L * 60L * 1000L
    const val HOURLY_BUDGET_BYTES = 40L * 1024L * 1024L // 40 MB/hour auto Data Saver guard
    private const val LOG_TAG = "DataUsage"

    data class TagKey(val name: String)

    data class ByteEvent(
        val timestampMillis: Long,
        val tag: String,
        val bytes: Long,
        val isEstimatedHeader: Boolean = false
    )

    data class DataUsageSnapshot(
        val totalBytesLastHour: Long = 0L,
        val measuredBodyBytesLastHour: Long = 0L,
        val estimatedHeaderBytesLastHour: Long = 0L,
        val perTagBytesLastHour: Map<String, Long> = emptyMap(),
        val perTagBytesTotal: Map<String, Long> = emptyMap(),
        val totalBytesSession: Long = 0L,
        val lastUpdatedMillis: Long = 0L,
        val lastLoggedHourBucket: Long = 0L
    ) {
        val totalMbLastHour: Double get() = totalBytesLastHour / (1024.0 * 1024.0)
        val measuredBodyMbLastHour: Double get() = measuredBodyBytesLastHour / (1024.0 * 1024.0)
        val estimatedHeaderMbLastHour: Double get() = estimatedHeaderBytesLastHour / (1024.0 * 1024.0)

        fun topFiveLastHour(): List<Pair<String, Long>> =
            perTagBytesLastHour.entries
                .sortedByDescending { it.value }
                .take(5)
                .map { it.key to it.value }

        fun inspectableHourlyBreakdown(): List<Pair<String, Long>> =
            listOf(
                TAG_QUOTES,
                TAG_SCAN,
                TAG_CANDLES,
                TAG_CHARTINK_WEBVIEW,
                TAG_NEWS,
                TAG_BACKGROUND_ALERTS
            ).map { tag -> tag to (perTagBytesLastHour[tag] ?: 0L) }
    }

    private val lock = Any()
    private val rollingWindow = ArrayDeque<ByteEvent>()
    private val totalByTag = ConcurrentHashMap<String, AtomicLong>()
    private val lastHourByTag = ConcurrentHashMap<String, Long>()
    private val totalSessionBytes = AtomicLong(0L)
    private val lastLoggedHourBucket = AtomicLong(0L)
    private val budgetFiredForHourBucket = AtomicLong(-1L)
    private val snapshotPublishThrottleMs = 1_000L
    @Volatile
    private var lastSnapshotPublishMs = 0L
    private val budgetGuardArmed = AtomicBoolean(true)
    private val backgroundAlertDepth = java.util.concurrent.atomic.AtomicInteger(0)

    suspend inline fun <T> withBackgroundAlertScope(block: () -> T): T {
        enterBackgroundAlertScope()
        return try {
            block()
        } finally {
            exitBackgroundAlertScope()
        }
    }

    fun enterBackgroundAlertScope() {
        backgroundAlertDepth.incrementAndGet()
    }

    fun exitBackgroundAlertScope() {
        val next = backgroundAlertDepth.decrementAndGet()
        if (next < 0) backgroundAlertDepth.set(0)
    }

    @Volatile
    var clockMillis: () -> Long = { System.currentTimeMillis() }

    private val _snapshot = MutableStateFlow(DataUsageSnapshot())
    val snapshot: StateFlow<DataUsageSnapshot> = _snapshot.asStateFlow()

    private val _budgetExceededEvents = MutableSharedFlow<Long>(extraBufferCapacity = 4)
    val budgetExceededEvents: SharedFlow<Long> = _budgetExceededEvents.asSharedFlow()

    fun tagForRequest(request: Request): String {
        request.tag(TagKey::class.java)?.name?.takeIf { it.isNotBlank() }?.let { return it }
        if (backgroundAlertDepth.get() > 0) return TAG_BACKGROUND_ALERTS
        val url = request.url
        val host = url.host.lowercase(Locale.US)
        val path = url.encodedPath.lowercase(Locale.US)
        return when {
            host.contains("chartink.com") -> TAG_CHARTINK_WEBVIEW
            host.contains("firestore.googleapis.com") -> TAG_FIRESTORE
            path.endsWith(".pdf") ||
                path.contains("shareholding") ||
                path.contains("shp") ||
                path.contains("archives.nseindia.com") -> TAG_PDF
            host.contains("news.google.") ||
                host.contains("rss") ||
                path.contains("/rss") ||
                path.contains("news") ||
                path.contains("announcements") ||
                path.contains("corporate") -> TAG_NEWS
            host.contains("scanner.tradingview.com") -> {
                if (path.contains("global")) TAG_QUOTES else TAG_SCAN
            }
            path.contains("/v8/finance/chart/") -> TAG_CANDLES
            path.contains("/v7/finance/quote") ||
                path.contains("/v1/finance/search") ||
                path.contains("allindices") ||
                path.contains("equity-stockindices") ||
                path.contains("quote-equity") ||
                host.contains("nseindia.com") -> TAG_QUOTES
            path.contains("scrip-master") || path.contains("instrument") -> TAG_BROKER_MASTER
            else -> TAG_QUOTES
        }
    }

    /**
     * OkHttp network interceptor measuring exact wire bytes (request + response headers +
     * compressed response body read via [ForwardingSource]). Cache hits never reach this
     * interceptor, so cached responses correctly count as 0 network bytes.
     */
    fun networkInterceptor(forcedTag: String? = null): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val tag = forcedTag ?: tagForRequest(request)
        val reqHeaderBytes = estimateHeadersBytes(request.headers.toMultimap()) +
            request.method.length + request.url.toString().length + 16L
        val reqBodyBytes = runCatching { request.body?.contentLength()?.coerceAtLeast(0L) ?: 0L }
            .getOrDefault(0L)
        val sentBytes = reqHeaderBytes + reqBodyBytes

        val response: Response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            recordBytes(tag, sentBytes, isEstimatedHeader = true)
            throw e
        }

        val respHeaderBytes = estimateHeadersBytes(response.headers.toMultimap()) + 32L
        recordBytes(tag, sentBytes + respHeaderBytes, isEstimatedHeader = true)

        val body = response.body ?: return@Interceptor response
        val contentType = body.contentType()
        val contentLength = body.contentLength()
        val countingSource: Source = object : ForwardingSource(body.source()) {
            private var countedForBody = 0L

            override fun read(sink: Buffer, byteCount: Long): Long {
                val read = super.read(sink, byteCount)
                if (read > 0L) {
                    countedForBody += read
                    recordBytes(tag, read, isEstimatedHeader = false)
                }
                return read
            }
        }
        response.newBuilder()
            .body(countingSource.buffer().asResponseBody(contentType, contentLength))
            .build()
    }

    private fun estimateHeadersBytes(headers: Map<String, List<String>>): Long {
        var total = 0L
        for ((name, values) in headers) {
            for (v in values) {
                total += name.length + v.length + 4L
            }
        }
        return total
    }

    fun recordBytes(tag: String, bytes: Long, isEstimatedHeader: Boolean = false) {
        if (bytes <= 0L) return
        val normalizedTag = tag.ifBlank { TAG_QUOTES }
        val now = clockMillis()
        totalByTag.computeIfAbsent(normalizedTag) { AtomicLong(0L) }.addAndGet(bytes)
        totalSessionBytes.addAndGet(bytes)

        val hourBucket = now / ONE_HOUR_MS
        var lastHourTotal: Long
        var lastHourMeasuredBody = 0L
        var lastHourEstimatedHeaders = 0L
        var perTagSnapshot: Map<String, Long>? = null
        var shouldLogHour = false

        synchronized(lock) {
            rollingWindow.addLast(ByteEvent(now, normalizedTag, bytes, isEstimatedHeader))
            pruneExpiredLocked(now)
            var sum = 0L
            val map = HashMap<String, Long>(ALL_TAGS.size)
            for (ev in rollingWindow) {
                sum += ev.bytes
                if (ev.isEstimatedHeader) lastHourEstimatedHeaders += ev.bytes else lastHourMeasuredBody += ev.bytes
                map[ev.tag] = (map[ev.tag] ?: 0L) + ev.bytes
            }
            lastHourTotal = sum
            lastHourByTag.clear()
            lastHourByTag.putAll(map)

            val prevBucket = lastLoggedHourBucket.get()
            if (prevBucket == 0L) {
                lastLoggedHourBucket.set(hourBucket)
            } else if (hourBucket > prevBucket && lastLoggedHourBucket.compareAndSet(prevBucket, hourBucket)) {
                shouldLogHour = true
                perTagSnapshot = HashMap(map)
            } else if (now - lastSnapshotPublishMs >= snapshotPublishThrottleMs) {
                perTagSnapshot = HashMap(map)
            }
        }

        if (shouldLogHour && perTagSnapshot != null) {
            logHourlyTotals(hourBucket, perTagSnapshot!!)
        }

        if (perTagSnapshot != null) {
            lastSnapshotPublishMs = now
            publishSnapshot(now, lastHourTotal, lastHourMeasuredBody, lastHourEstimatedHeaders, perTagSnapshot!!)
        }

        if (budgetGuardArmed.get() && lastHourTotal > HOURLY_BUDGET_BYTES) {
            val prevFired = budgetFiredForHourBucket.get()
            if (hourBucket != prevFired && budgetFiredForHourBucket.compareAndSet(prevFired, hourBucket)) {
                runCatching {
                    Log.w(
                        LOG_TAG,
                        String.format(
                            Locale.US,
                            "Hourly mobile data budget exceeded: %.2f MB (limit 40 MB). Triggering Data Saver.",
                            lastHourTotal / (1024.0 * 1024.0)
                        )
                    )
                }
                _budgetExceededEvents.tryEmit(lastHourTotal)
            }
        }
    }

    fun getCurrentSnapshot(): DataUsageSnapshot {
        val now = clockMillis()
        synchronized(lock) {
            pruneExpiredLocked(now)
            var sum = 0L
            var bodyBytes = 0L
            var headerBytes = 0L
            val map = HashMap<String, Long>(ALL_TAGS.size)
            for (ev in rollingWindow) {
                sum += ev.bytes
                if (ev.isEstimatedHeader) headerBytes += ev.bytes else bodyBytes += ev.bytes
                map[ev.tag] = (map[ev.tag] ?: 0L) + ev.bytes
            }
            lastHourByTag.clear()
            lastHourByTag.putAll(map)
            return DataUsageSnapshot(
                totalBytesLastHour = sum,
                measuredBodyBytesLastHour = bodyBytes,
                estimatedHeaderBytesLastHour = headerBytes,
                perTagBytesLastHour = map,
                perTagBytesTotal = totalByTag.mapValues { it.value.get() },
                totalBytesSession = totalSessionBytes.get(),
                lastUpdatedMillis = now,
                lastLoggedHourBucket = lastLoggedHourBucket.get()
            )
        }
    }

    fun setBudgetGuardArmed(armed: Boolean) {
        budgetGuardArmed.set(armed)
    }

    fun resetForTesting() {
        synchronized(lock) {
            rollingWindow.clear()
            lastHourByTag.clear()
        }
        totalByTag.clear()
        totalSessionBytes.set(0L)
        lastLoggedHourBucket.set(0L)
        budgetFiredForHourBucket.set(-1L)
        lastSnapshotPublishMs = 0L
        backgroundAlertDepth.set(0)
        budgetGuardArmed.set(true)
        clockMillis = { System.currentTimeMillis() }
        _snapshot.value = DataUsageSnapshot()
    }

    private fun pruneExpiredLocked(nowMillis: Long) {
        val cutoff = nowMillis - ONE_HOUR_MS
        while (rollingWindow.isNotEmpty() && rollingWindow.first.timestampMillis < cutoff) {
            rollingWindow.removeFirst()
        }
    }

    private fun publishSnapshot(
        nowMillis: Long,
        lastHourTotal: Long,
        measuredBodyBytes: Long,
        estimatedHeaderBytes: Long,
        perTag: Map<String, Long>
    ) {
        _snapshot.value = DataUsageSnapshot(
            totalBytesLastHour = lastHourTotal,
            measuredBodyBytesLastHour = measuredBodyBytes,
            estimatedHeaderBytesLastHour = estimatedHeaderBytes,
            perTagBytesLastHour = perTag,
            perTagBytesTotal = totalByTag.mapValues { it.value.get() },
            totalBytesSession = totalSessionBytes.get(),
            lastUpdatedMillis = nowMillis,
            lastLoggedHourBucket = lastLoggedHourBucket.get()
        )
    }

    fun logHourlyTotals(hourBucket: Long = clockMillis() / ONE_HOUR_MS, perTag: Map<String, Long> = getCurrentSnapshot().perTagBytesLastHour) {
        val sorted = perTag.entries.sortedByDescending { it.value }
        val totalBytes = sorted.sumOf { it.value }
        val breakdown = sorted.joinToString(", ") { (k, v) ->
            String.format(Locale.US, "%s=%.2f MB", k, v / (1024.0 * 1024.0))
        }.ifEmpty { "none" }
        runCatching {
            Log.i(
                LOG_TAG,
                String.format(
                    Locale.US,
                    "Hour#%d total=%.2f MB/hr | %s",
                    hourBucket,
                    totalBytes / (1024.0 * 1024.0),
                    breakdown
                )
            )
        }
    }
}

fun Request.Builder.dataTag(tag: String): Request.Builder =
    tag(DataUsageTracker.TagKey::class.java, DataUsageTracker.TagKey(tag))
