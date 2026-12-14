package com.example.data.remote.broker

enum class BrokerProvider(
    val displayName: String,
    val wsEndpoint: String,
    val clientIdLabel: String,
    val tokenLabel: String,
    val requiresApiKey: Boolean = false
) {
    NONE(
        displayName = "None",
        wsEndpoint = "",
        clientIdLabel = "Client ID",
        tokenLabel = "Access Token"
    ),
    DHAN(
        displayName = "Dhan",
        wsEndpoint = "wss://api-feed.dhan.co",
        clientIdLabel = "Dhan Client ID",
        tokenLabel = "Dhan Access Token"
    ),
    ANGEL_ONE(
        displayName = "Angel One",
        wsEndpoint = "wss://smartapisocket.angelone.in/smart-stream",
        clientIdLabel = "Client Code",
        tokenLabel = "Feed Token / JWT",
        requiresApiKey = true
    ),
    ZERODHA(
        displayName = "Zerodha",
        wsEndpoint = "wss://ws.kite.trade",
        clientIdLabel = "Kite API Key",
        tokenLabel = "Kite Access Token"
    )
}

data class BrokerFeedConfig(
    val provider: BrokerProvider = BrokerProvider.DHAN,
    val enabled: Boolean = false,
    val clientId: String = "",
    val accessToken: String = "",
    val apiKey: String = ""
) {
    val hasCredentials: Boolean
        get() = provider != BrokerProvider.NONE &&
            clientId.isNotBlank() &&
            accessToken.isNotBlank() &&
            (!provider.requiresApiKey || apiKey.isNotBlank())

    val isReadyToConnect: Boolean
        get() = enabled && hasCredentials
}

enum class BrokerConnectionState {
    DISABLED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    FALLBACK_ACTIVE,
    ERROR
}

data class BrokerFeedStatus(
    val state: BrokerConnectionState = BrokerConnectionState.DISABLED,
    val provider: BrokerProvider = BrokerProvider.NONE,
    val message: String = "Using Fast Lane / NSE batch feed",
    val subscribedCount: Int = 0,
    val ticksReceived: Long = 0L,
    val lastTickMillis: Long = 0L
)

data class LiveMarketTick(
    val symbol: String,
    val lastPrice: Double,
    val changePercent: Double? = null,
    val volume: Long? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
    val source: String
)
