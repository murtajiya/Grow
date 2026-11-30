package com.example.data.remote

import retrofit2.http.Body
import retrofit2.http.POST

interface TradingViewScannerApi {

    @POST("india/scan")
    suspend fun scanIndiaStocks(
        @Body request: TradingViewScanRequest
    ): TradingViewScanResponse
}

interface TradingViewGlobalScannerApi {

    @POST("global/scan")
    suspend fun scanGlobalSymbols(
        @Body request: TradingViewScanRequest
    ): TradingViewScanResponse
}
