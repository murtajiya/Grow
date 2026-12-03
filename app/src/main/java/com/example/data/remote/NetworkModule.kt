package com.example.data.remote

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object NetworkModule {
    private const val PRIMARY_BASE_URL = "https://query1.finance.yahoo.com/"
    private const val FALLBACK_BASE_URL = "https://query2.finance.yahoo.com/"
    private const val SCANNER_BASE_URL = "https://scanner.tradingview.com/"

    private val sharedConnectionPool = ConnectionPool(12, 5, TimeUnit.MINUTES)

    private val sharedDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 6
        }
    }

    /**
     * Single shared base [OkHttpClient] singleton owning the process-wide [ConnectionPool] and
     * [Dispatcher] (`maxRequestsPerHost = 6`). All specialized clients derive from
     * [newSharedClientBuilder] so sockets, HTTP/2 streams, and worker threads are reused cleanly.
     */
    val baseHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cache(null)
            .connectionPool(sharedConnectionPool)
            .dispatcher(sharedDispatcher)
            .retryOnConnectionFailure(true)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    fun newSharedClientBuilder(): OkHttpClient.Builder = baseHttpClient.newBuilder()

    private val okHttpClient: OkHttpClient by lazy {
        baseHttpClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .header("Accept", "application/json")
                    .header("Connection", "keep-alive")
                    .header("Cache-Control", "no-cache, no-store, max-age=0")
                    .header("Pragma", "no-cache")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    private val scannerOkHttpClient: OkHttpClient by lazy {
        baseHttpClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .header("Accept", "application/json")
                    .header("Origin", "https://in.tradingview.com")
                    .header("Referer", "https://in.tradingview.com/")
                    .header("Connection", "keep-alive")
                    .header("Cache-Control", "no-cache, no-store, max-age=0")
                    .build()
                chain.proceed(request)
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
            includePrePost: Boolean,
            cacheBuster: Long
        ) = realYahooFinanceApi.getChart(symbol, interval, range, includePrePost, cacheBuster)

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
            includePrePost: Boolean,
            cacheBuster: Long
        ) = realYahooFinanceFallbackApi.getChart(symbol, interval, range, includePrePost, cacheBuster)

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
