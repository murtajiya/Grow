package com.example.data.remote

import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url

interface YahooFinanceApi {

    @GET("v8/finance/chart/{symbol}")
    suspend fun getChart(
        @Path("symbol") symbol: String,
        @Query("interval") interval: String = "5m",
        @Query("range") range: String = "1d",
        @Query("includePrePost") includePrePost: Boolean = false,
        @Query("_") cacheBuster: Long = System.currentTimeMillis()
    ): YahooChartResponse

    @GET("v1/finance/search")
    suspend fun searchSymbols(
        @Query("q") query: String,
        @Query("quotesCount") quotesCount: Int = 8,
        @Query("newsCount") newsCount: Int = 0
    ): YahooSearchResponse

    @GET
    suspend fun getRawJson(
        @Url url: String
    ): ResponseBody
}
