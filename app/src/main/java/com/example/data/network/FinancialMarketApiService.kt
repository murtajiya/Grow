package com.example.data.network

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

/**
 * Retrofit API service interface for fetching real-time NSE/BSE market data
 * from the financial Chart API.
 */
interface FinancialMarketApiService {

  @GET("v8/finance/chart/{ticker}")
  suspend fun fetchStockChartQuote(
    @Path("ticker") ticker: String,
    @Query("interval") interval: String = "1d",
    @Query("range") range: String = "1mo",
    @Header("User-Agent") userAgent: String = DEFAULT_USER_AGENT,
    @Header("Accept") accept: String = "application/json"
  ): Response<ResponseBody>

  companion object {
    const val BASE_URL = "https://query1.finance.yahoo.com/"
    const val DEFAULT_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    fun create(okHttpClient: OkHttpClient? = null): FinancialMarketApiService {
      val client = okHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
        .build()

      return Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(client)
        .build()
        .create(FinancialMarketApiService::class.java)
    }
  }
}
