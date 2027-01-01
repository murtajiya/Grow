package com.example.data.remote

import android.content.Context
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object NetworkModule {
    private const val PRIMARY_BASE_URL = "https://query1.finance.yahoo.com/"
    private const val FALLBACK_BASE_URL = "https://query2.finance.yahoo.com/"
    private const val SCANNER_BASE_URL = "https://scanner.tradingview.com/"
    const val HTTP_DISK_CACHE_BYTES = 50L * 1024L * 1024L // 50 MB
    internal const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    @Volatile
    private var appCacheDir: File? = null

    fun init(context: Context) {
        if (appCacheDir == null) {
            appCacheDir = context.applicationContext.cacheDir
        }
    }

    private val httpDiskCache: Cache? by lazy {
        appCacheDir?.let { dir ->
            runCatching { Cache(File(dir, "http_cache"), HTTP_DISK_CACHE_BYTES) }.getOrNull()
        }
    }

    private val chartinkDiskCache: Cache? by lazy {
        appCacheDir?.let { dir ->
            runCatching { Cache(File(dir, "chartink_http_cache"), HTTP_DISK_CACHE_BYTES) }.getOrNull()
        }
    }

    private val CHARTINK_UNCACHED_PATHS = listOf(
        "/widget/process",
        "/screener/process",
        "/dashboard/widget/process"
    )

    private val STATIC_ASSET_EXTENSIONS = listOf(
        ".js", ".css", ".woff2", ".woff", ".ttf", ".otf", ".eot",
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".svg"
    )

    /**
     * Identifies live quote endpoints where HTTP `no-cache, no-store` should still be applied.
     */
    fun isLiveQuoteRequest(request: Request): Boolean {
        val url = request.url
        val host = url.host.lowercase(Locale.US)
        val path = url.encodedPath.lowercase(Locale.US)
        return path.contains("/v7/finance/quote") ||
            path.contains("allindices") ||
            path.contains("equity-stockindices") ||
            path.contains("quote-equity") ||
            (host.contains("scanner.tradingview.com") && path.contains("global"))
    }

    /**
     * Computes the server/network-interceptor `Cache-Control` `max-age` seconds for non-live
     * GET endpoints according to the app's Data Tiering Policy.
     */
    fun resolveCacheMaxAgeSeconds(request: Request): Int? {
        if (!request.method.equals("GET", ignoreCase = true)) return null
        val url = request.url
        val host = url.host.lowercase(Locale.US)
        val path = url.encodedPath.lowercase(Locale.US)
        if (isLiveQuoteRequest(request)) return null
        return when {
            path.contains("/v8/finance/chart/") -> {
                val interval = url.queryParameter("interval")?.lowercase(Locale.US).orEmpty()
                when (interval) {
                    "1d", "1wk", "1mo", "3mo" ->
                        DataFreshnessPolicy.computeDailyCandleCacheMaxAgeSeconds()
                    else -> DataFreshnessPolicy.HTTP_MAX_AGE_INTRADAY_CANDLES_SEC
                }
            }
            path.contains("timeseries") || path.contains("quotesummary") || path.contains("fundamentals") ->
                DataFreshnessPolicy.HTTP_MAX_AGE_FUNDAMENTALS_SEC
            host.contains("news.google.") ||
                path.contains("/rss") ||
                path.contains("news") ||
                path.contains("announcements") ||
                path.contains("corporate") ->
                DataFreshnessPolicy.HTTP_MAX_AGE_NEWS_SEC
            path.contains("scrip-master") || path.contains("instrument") ->
                DataFreshnessPolicy.HTTP_MAX_AGE_INSTRUMENT_MASTER_SEC
            else -> null
        }
    }

    /**
     * Network interceptor applying Data Tiering Policy `Cache-Control: public, max-age=...`
     * headers to cacheable GET responses so OkHttp's 50 MB disk cache avoids redundant transfers.
     */
    val cachePolicyNetworkInterceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isSuccessful) return@Interceptor response
        val maxAgeSec = resolveCacheMaxAgeSeconds(request) ?: return@Interceptor response
        response.newBuilder()
            .removeHeader("Pragma")
            .header("Cache-Control", "public, max-age=$maxAgeSec")
            .build()
    }

    /**
     * Chartink WebView asset caching network interceptor:
     * - Keeps main-frame HTML documents and `/widget/process`, `/screener/process`,
     *   `/dashboard/widget/process` uncached.
     * - For GET static assets (js/css/font/image/svg), honors server Cache-Control and,
     *   when missing or disallowing cache without reason, applies `public, max-age=86400`.
     */
    fun chartinkCacheNetworkInterceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (!request.method.equals("GET", ignoreCase = true) || !response.isSuccessful) {
            return@Interceptor response
        }
        val path = request.url.encodedPath.lowercase(Locale.US)
        val isProcessEndpoint = CHARTINK_UNCACHED_PATHS.any { path.contains(it) }
        val isStaticAsset = STATIC_ASSET_EXTENSIONS.any { path.endsWith(it) }
        val accept = request.header("Accept").orEmpty().lowercase(Locale.US)
        val isMainDocument = accept.contains("text/html") || path == "/" || path.startsWith("/dashboard/") || path.startsWith("/screener/")
        if (isProcessEndpoint || (isMainDocument && !isStaticAsset)) {
            return@Interceptor response.newBuilder()
                .header("Cache-Control", "no-store")
                .build()
        }
        if (isStaticAsset) {
            val serverCacheControl = response.header("Cache-Control")
            val hasExplicitMaxAge = serverCacheControl != null &&
                (serverCacheControl.contains("max-age=", ignoreCase = true) ||
                    serverCacheControl.contains("s-maxage=", ignoreCase = true))
            if (!hasExplicitMaxAge &&
                (serverCacheControl == null || serverCacheControl.contains("no-cache", ignoreCase = true))
            ) {
                return@Interceptor response.newBuilder()
                    .removeHeader("Pragma")
                    .header("Cache-Control", "public, max-age=86400")
                    .build()
            }
        }
        response
    }

    private val sharedConnectionPool = ConnectionPool(5, 2, TimeUnit.MINUTES)

    private val sharedDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 6
        }
    }

    /**
     * Bounded retry interceptor: performs at most 1 retry after a 500ms backoff on transient
     * network IOExceptions (never retries cancelled calls or HTTP 4xx/429 responses). Prevents
     * OkHttp retry storms while keeping brief mobile-network hiccups resilient.
     */
    private val singleRetryInterceptor = Interceptor { chain ->
        val request = chain.request()
        var lastException: IOException? = null
        for (attempt in 0..1) {
            try {
                val response: Response = chain.proceed(request)
                if (attempt == 0 && response.code in 502..504 && request.method.equals("GET", ignoreCase = true)) {
                    response.close()
                    Thread.sleep(250L)
                    continue
                }
                return@Interceptor response
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                // Fail fast on offline/DNS/TLS errors so screens fall back immediately instead of stalling
                if (e is java.net.UnknownHostException ||
                    e is java.net.ConnectException ||
                    e is javax.net.ssl.SSLException
                ) {
                    throw e
                }
                lastException = e
                if (attempt == 0) {
                    try {
                        Thread.sleep(250L)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw e
                    }
                }
            }
        }
        throw lastException ?: IOException("Request failed after single retry")
    }

    /**
     * Thread-safe persistent session [CookieJar] used by the shared [OkHttpClient] singleton.
     * Captures NSE India (`nseindia.com`) and Yahoo Finance (`fc.yahoo.com` / `query1.finance.yahoo.com`)
     * session cookies automatically while enforcing strict domain/path/HTTPS cookie matching.
     */
    private class PersistentSessionCookieJar : CookieJar {
        private val store = ConcurrentHashMap<String, ConcurrentHashMap<String, Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val now = System.currentTimeMillis()
            for (cookie in cookies) {
                val domainKey = cookie.domain.lowercase().removePrefix(".")
                val bucket = store.computeIfAbsent(domainKey) { ConcurrentHashMap() }
                val cookieKey = "${cookie.name}|${cookie.path}"
                if (cookie.expiresAt <= now) {
                    bucket.remove(cookieKey)
                } else {
                    bucket[cookieKey] = cookie
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val host = url.host.lowercase()
            val now = System.currentTimeMillis()
            val matched = ArrayList<Cookie>()
            val entries = store.entries.iterator()
            while (entries.hasNext()) {
                val (domainKey, bucket) = entries.next()
                if (host == domainKey || host.endsWith(".$domainKey")) {
                    val cookieIt = bucket.entries.iterator()
                    while (cookieIt.hasNext()) {
                        val cookie = cookieIt.next().value
                        if (cookie.expiresAt <= now) {
                            cookieIt.remove()
                        } else if (cookie.matches(url)) {
                            matched.add(cookie)
                        }
                    }
                }
            }
            return matched
        }

        fun clearForHost(hostSuffix: String) {
            val clean = hostSuffix.lowercase().removePrefix(".")
            val it = store.keys.iterator()
            while (it.hasNext()) {
                val domainKey = it.next()
                if (domainKey == clean || domainKey.endsWith(".$clean")) {
                    it.remove()
                }
            }
        }

        fun hasCookiesForHost(hostSuffix: String): Boolean {
            val clean = hostSuffix.lowercase().removePrefix(".")
            val now = System.currentTimeMillis()
            return store.any { (domainKey, bucket) ->
                (domainKey == clean || domainKey.endsWith(".$clean")) &&
                    bucket.values.any { it.expiresAt > now }
            }
        }
    }

    private val sessionCookieJar = PersistentSessionCookieJar()

    fun clearSessionCookiesForHost(hostSuffix: String) {
        sessionCookieJar.clearForHost(hostSuffix)
    }

    fun hasSessionCookiesForHost(hostSuffix: String): Boolean =
        sessionCookieJar.hasCookiesForHost(hostSuffix)

    /**
     * Single shared base [OkHttpClient] singleton owning the process-wide [ConnectionPool] (5),
     * HTTP/2 + HTTP/1.1 negotiation, transparent gzip, [Dispatcher] (`maxRequestsPerHost = 6`),
     * and persistent [CookieJar]. All specialized clients derive from [newSharedClientBuilder]
     * so sockets, HTTP/2 streams, and worker threads are reused.
     */
    val baseHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cache(httpDiskCache)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectionPool(sharedConnectionPool)
            .dispatcher(sharedDispatcher)
            .retryOnConnectionFailure(false)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .addNetworkInterceptor(cachePolicyNetworkInterceptor)
            .addNetworkInterceptor(DataUsageTracker.networkInterceptor())
            .build()
    }

    fun newSharedClientBuilder(): OkHttpClient.Builder = baseHttpClient.newBuilder()

    /**
     * Dedicated Chartink WebView OkHttpClient with its own 50 MB disk cache, asset-caching
     * network interceptor, and per-tag byte counting (`chartink-webview`).
     */
    fun newChartinkHttpClient(): OkHttpClient = baseHttpClient.newBuilder()
        .cache(chartinkDiskCache ?: httpDiskCache)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .addNetworkInterceptor(chartinkCacheNetworkInterceptor())
        .build()

    /**
     * Shared WebSocket client derived from [baseHttpClient] with no read timeout and periodic pings
     * so broker live ticker WebSockets reuse the single process-wide ConnectionPool & Dispatcher.
     */
    val webSocketHttpClient: OkHttpClient by lazy {
        baseHttpClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val okHttpClient: OkHttpClient by lazy {
        baseHttpClient.newBuilder()
            .cookieJar(sessionCookieJar)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .addInterceptor(singleRetryInterceptor)
            .addInterceptor { chain ->
                val orig = chain.request()
                val builder = orig.newBuilder()
                if (orig.header("User-Agent") == null) {
                    builder.header("User-Agent", BROWSER_USER_AGENT)
                }
                if (orig.header("Accept") == null) {
                    builder.header("Accept", "application/json, text/plain, */*")
                }
                if (orig.header("Accept-Language") == null) {
                    builder.header("Accept-Language", "en-US,en;q=0.9")
                }
                if (orig.header("Connection") == null) {
                    builder.header("Connection", "keep-alive")
                }
                if (isLiveQuoteRequest(orig)) {
                    if (orig.header("Cache-Control") == null) {
                        builder.header("Cache-Control", "no-cache, no-store, max-age=0")
                    }
                    if (orig.header("Pragma") == null) {
                        builder.header("Pragma", "no-cache")
                    }
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    private val scannerOkHttpClient: OkHttpClient by lazy {
        baseHttpClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(singleRetryInterceptor)
            .addInterceptor { chain ->
                val orig = chain.request()
                val builder = orig.newBuilder()
                    .header(
                        "User-Agent",
                        BROWSER_USER_AGENT
                    )
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Origin", "https://www.tradingview.com")
                    .header("Referer", "https://www.tradingview.com/")
                    .header("Connection", "keep-alive")
                if (isLiveQuoteRequest(orig)) {
                    builder.header("Cache-Control", "no-cache, no-store, max-age=0")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    private val tradingViewRowAdapter = object : JsonAdapter<TradingViewScanRow>() {
        override fun fromJson(reader: JsonReader): TradingViewScanRow? {
            if (reader.peek() == JsonReader.Token.NULL) {
                reader.nextNull<Any?>()
                return null
            }
            var s: String? = null
            var d: List<Any?>? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "s" -> {
                        s = if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<String?>()
                        } else {
                            reader.nextString()
                        }
                    }
                    "d" -> {
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Any?>()
                            d = null
                        } else {
                            val cols = ArrayList<Any?>(140)
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val value: Any? = when (reader.peek()) {
                                    JsonReader.Token.NUMBER -> reader.nextDouble()
                                    JsonReader.Token.STRING -> reader.nextString()
                                    JsonReader.Token.BOOLEAN -> reader.nextBoolean()
                                    JsonReader.Token.NULL -> reader.nextNull<Any?>()
                                    else -> reader.readJsonValue()
                                }
                                cols.add(value)
                            }
                            reader.endArray()
                            d = cols
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            return TradingViewScanRow(s = s, d = d)
        }

        override fun toJson(writer: JsonWriter, value: TradingViewScanRow?) {
            if (value == null) {
                writer.nullValue()
                return
            }
            writer.beginObject()
            writer.name("s").value(value.s)
            writer.name("d")
            val cols = value.d
            if (cols == null) {
                writer.nullValue()
            } else {
                writer.beginArray()
                for (item in cols) {
                    when (item) {
                        null -> writer.nullValue()
                        is Number -> writer.value(item)
                        is String -> writer.value(item)
                        is Boolean -> writer.value(item)
                        else -> writer.value(item.toString())
                    }
                }
                writer.endArray()
            }
            writer.endObject()
        }
    }

    private val tradingViewResponseAdapter = object : JsonAdapter<TradingViewScanResponse>() {
        override fun fromJson(reader: JsonReader): TradingViewScanResponse? {
            if (reader.peek() == JsonReader.Token.NULL) {
                reader.nextNull<Any?>()
                return null
            }
            var totalCount: Int? = null
            var rows: List<TradingViewScanRow>? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "totalCount" -> {
                        totalCount = if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Int?>()
                        } else {
                            reader.nextInt()
                        }
                    }
                    "data" -> {
                        if (reader.peek() == JsonReader.Token.NULL) {
                            reader.nextNull<Any?>()
                            rows = null
                        } else {
                            val list = ArrayList<TradingViewScanRow>(512)
                            reader.beginArray()
                            while (reader.hasNext()) {
                                tradingViewRowAdapter.fromJson(reader)?.let { list.add(it) }
                            }
                            reader.endArray()
                            rows = list
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            return TradingViewScanResponse(totalCount = totalCount, data = rows)
        }

        override fun toJson(writer: JsonWriter, value: TradingViewScanResponse?) {
            if (value == null) {
                writer.nullValue()
                return
            }
            writer.beginObject()
            writer.name("totalCount").value(value.totalCount)
            writer.name("data")
            val data = value.data
            if (data == null) {
                writer.nullValue()
            } else {
                writer.beginArray()
                for (row in data) {
                    tradingViewRowAdapter.toJson(writer, row)
                }
                writer.endArray()
            }
            writer.endObject()
        }
    }

    internal val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(TradingViewScanResponse::class.java, tradingViewResponseAdapter)
            .add(TradingViewScanRow::class.java, tradingViewRowAdapter)
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val realYahooFinanceApi: YahooFinanceApi by lazy {
        Retrofit.Builder()
            .baseUrl(PRIMARY_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(YahooFinanceApi::class.java)
    }

    private val realYahooFinanceFallbackApi: YahooFinanceApi by lazy {
        Retrofit.Builder()
            .baseUrl(FALLBACK_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(YahooFinanceApi::class.java)
    }

    private val realTradingViewScannerApi: TradingViewScannerApi by lazy {
        Retrofit.Builder()
            .baseUrl(SCANNER_BASE_URL)
            .client(scannerOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(TradingViewScannerApi::class.java)
    }

    private val realTradingViewGlobalScannerApi: TradingViewGlobalScannerApi by lazy {
        Retrofit.Builder()
            .baseUrl(SCANNER_BASE_URL)
            .client(scannerOkHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(TradingViewGlobalScannerApi::class.java)
    }

    val yahooFinanceApi: YahooFinanceApi = object : YahooFinanceApi {
        override suspend fun getChart(
            symbol: String,
            interval: String,
            range: String,
            includePrePost: Boolean
        ) = realYahooFinanceApi.getChart(symbol, interval, range, includePrePost)

        override suspend fun searchSymbols(
            query: String,
            quotesCount: Int,
            newsCount: Int
        ) = realYahooFinanceApi.searchSymbols(query, quotesCount, newsCount)

        override suspend fun getRawJson(url: String) = realYahooFinanceApi.getRawJson(url)
    }

    val yahooFinanceFallbackApi: YahooFinanceApi = object : YahooFinanceApi {
        override suspend fun getChart(
            symbol: String,
            interval: String,
            range: String,
            includePrePost: Boolean
        ) = realYahooFinanceFallbackApi.getChart(symbol, interval, range, includePrePost)

        override suspend fun searchSymbols(
            query: String,
            quotesCount: Int,
            newsCount: Int
        ) = realYahooFinanceFallbackApi.searchSymbols(query, quotesCount, newsCount)

        override suspend fun getRawJson(url: String) = realYahooFinanceFallbackApi.getRawJson(url)
    }

    internal val sharedHttpClient: OkHttpClient
        get() = okHttpClient

    val rssHttpClient: OkHttpClient by lazy {
        baseHttpClient.newBuilder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val builder = req.newBuilder()
                if (req.header("User-Agent") == null) {
                    builder.header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                    )
                }
                if (req.header("Accept") == null) {
                    builder.header("Accept", "application/rss+xml, application/xml, text/xml, text/html;q=0.9, */*;q=0.8")
                }
                chain.proceed(builder.build())
            }
            .build()
    }

    val tradingViewScannerApi: TradingViewScannerApi = object : TradingViewScannerApi {
        override suspend fun scanIndiaStocks(request: TradingViewScanRequest) =
            realTradingViewScannerApi.scanIndiaStocks(request)
    }

    val tradingViewGlobalScannerApi: TradingViewGlobalScannerApi = object : TradingViewGlobalScannerApi {
        override suspend fun scanGlobalSymbols(request: TradingViewScanRequest) =
            realTradingViewGlobalScannerApi.scanGlobalSymbols(request)
    }
}
