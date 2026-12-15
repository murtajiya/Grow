package com.example.data.remote.broker

import android.util.Log
import com.example.data.remote.NetworkModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Optional sub-second Broker Live WebSocket Feed manager supporting:
 * - DhanHQ v2 (`wss://api-feed.dhan.co`)
 * - Angel One SmartAPI v2 (`wss://smartapisocket.angelone.in/smart-stream`)
 * - Zerodha Kite Connect (`wss://ws.kite.trade`)
 *
 * Uses the single shared [NetworkModule.webSocketHttpClient], parses all binary/JSON tick frames
 * strictly on [Dispatchers.IO], never logs user credentials, and automatically falls back to the
 * Fast Lane / NSE batch feed whenever unconfigured, disabled, or disconnected.
 */
class BrokerLiveWebSocketManager(
    private val credentialStore: BrokerCredentialStore,
    private val onTickBatch: suspend (List<LiveMarketTick>) -> Unit
) {
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
    )
    private val connectionMutex = Mutex()
    private val instrumentCacheMutex = Mutex()

    private val _status = MutableStateFlow(BrokerFeedStatus())
    val status: StateFlow<BrokerFeedStatus> = _status.asStateFlow()

    @Volatile
    private var activeWebSocket: WebSocket? = null
    @Volatile
    private var activeConfig: BrokerFeedConfig = credentialStore.getCurrentConfig()
    @Volatile
    private var desiredSymbols: Set<String> = emptySet()
    @Volatile
    private var subscribedTokens: Set<String> = emptySet()
    @Volatile
    private var reconnectAttempt: Int = 0

    private var reconnectJob: Job? = null
    private var tickFlushJob: Job? = null

    private val tickCounter = AtomicLong(0L)
    private val pendingTicksBySymbol = ConcurrentHashMap<String, LiveMarketTick>()

    // Per-broker NSE ticker -> numeric broker token and reverse lookup
    private val tickerToTokenByProvider = ConcurrentHashMap<BrokerProvider, Map<String, String>>()
    private val tokenToSymbolByProvider = ConcurrentHashMap<BrokerProvider, Map<String, String>>()
    private val masterLoadedAtByProvider = ConcurrentHashMap<BrokerProvider, Long>()

    val isConnectedAndStreaming: Boolean
        get() = _status.value.state == BrokerConnectionState.CONNECTED

    init {
        ioScope.launch {
            credentialStore.configFlow.collect { cfg ->
                activeConfig = cfg
                if (cfg.isReadyToConnect) {
                    reconnectAttempt = 0
                    connectOrReconnect()
                } else {
                    disconnectInternal(
                        state = BrokerConnectionState.DISABLED,
                        message = "Using Fast Lane / NSE batch feed"
                    )
                }
            }
        }
    }

    fun updateTrackedSymbols(symbols: Set<String>) {
        val normalized = symbols.asSequence()
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .take(MAX_SUBSCRIBED_SYMBOLS)
            .toSet()
        if (normalized == desiredSymbols) return
        desiredSymbols = normalized

        val cfg = activeConfig
        if (!cfg.isReadyToConnect) return

        ioScope.launch {
            val ws = activeWebSocket
            if (pausedForBackground) return@launch
            if (ws != null && _status.value.state == BrokerConnectionState.CONNECTED) {
                subscribeCurrentSymbols(ws, cfg)
            } else if (ws == null && desiredSymbols.isNotEmpty()) {
                connectOrReconnect()
            }
        }
    }

    @Volatile
    private var pausedForBackground: Boolean = false

    fun pauseForBackground() {
        pausedForBackground = true
        ioScope.launch {
            if (activeWebSocket != null || reconnectJob != null) {
                disconnectInternal(
                    state = BrokerConnectionState.FALLBACK_ACTIVE,
                    message = "Paused in background to save battery"
                )
            }
        }
    }

    fun resumeFromBackground() {
        pausedForBackground = false
        val cfg = activeConfig
        if (!cfg.isReadyToConnect) return
        reconnectAttempt = 0
        ioScope.launch {
            if (activeWebSocket == null && desiredSymbols.isNotEmpty()) {
                connectOrReconnect()
            }
        }
    }

    fun forceReconnect() {
        pausedForBackground = false
        val cfg = activeConfig
        if (!cfg.isReadyToConnect) {
            ioScope.launch {
                disconnectInternal(
                    state = BrokerConnectionState.DISABLED,
                    message = "Enter credentials and enable Broker Feed"
                )
            }
            return
        }
        reconnectAttempt = 0
        ioScope.launch { connectOrReconnect() }
    }

    fun shutdown() {
        ioScope.launch {
            disconnectInternal(
                state = BrokerConnectionState.DISABLED,
                message = "Broker feed stopped"
            )
        }
    }

    private suspend fun connectOrReconnect() = connectionMutex.withLock {
        if (pausedForBackground) return@withLock
        val cfg = activeConfig
        if (!cfg.isReadyToConnect) {
            disconnectLocked(BrokerConnectionState.DISABLED, "Using Fast Lane / NSE batch feed")
            return@withLock
        }

        reconnectJob?.cancel()
        reconnectJob = null
        closeSocketLocked()

        _status.value = BrokerFeedStatus(
            state = BrokerConnectionState.CONNECTING,
            provider = cfg.provider,
            message = "Connecting to ${cfg.provider.displayName} live feed..."
        )

        // Ensure official broker instrument master is loaded on Dispatchers.IO so symbols map to tokens
        val hasMaster = ensureInstrumentMasterLoaded(cfg.provider)
        if (!hasMaster) {
            _status.value = BrokerFeedStatus(
                state = BrokerConnectionState.FALLBACK_ACTIVE,
                provider = cfg.provider,
                message = "${cfg.provider.displayName} instrument master unavailable; using Fast Lane"
            )
            scheduleReconnectLocked()
            return@withLock
        }

        val request = buildAuthenticatedRequest(cfg)
        if (request == null) {
            _status.value = BrokerFeedStatus(
                state = BrokerConnectionState.ERROR,
                provider = cfg.provider,
                message = "Invalid ${cfg.provider.displayName} credentials; using Fast Lane"
            )
            return@withLock
        }

        startTickFlushLoopLocked()
        activeWebSocket = NetworkModule.webSocketHttpClient.newWebSocket(
            request,
            createListener(cfg)
        )
    }

    private fun buildAuthenticatedRequest(cfg: BrokerFeedConfig): Request? {
        val cleanClient = cfg.clientId.trim()
        val cleanToken = cfg.accessToken.trim()
        val cleanApiKey = cfg.apiKey.trim()
        if (cleanClient.isEmpty() || cleanToken.isEmpty()) return null

        return when (cfg.provider) {
            BrokerProvider.DHAN -> {
                val encToken = URLEncoder.encode(cleanToken, "UTF-8")
                val encClient = URLEncoder.encode(cleanClient, "UTF-8")
                val url = "${BrokerProvider.DHAN.wsEndpoint}?version=2&token=$encToken&clientId=$encClient&authType=2"
                Request.Builder().url(url).build()
            }
            BrokerProvider.ANGEL_ONE -> {
                if (cleanApiKey.isEmpty()) return null
                Request.Builder()
                    .url(BrokerProvider.ANGEL_ONE.wsEndpoint)
                    .header("Authorization", "Bearer $cleanToken")
                    .header("x-api-key", cleanApiKey)
                    .header("x-client-code", cleanClient)
                    .header("x-feed-token", cleanToken)
                    .build()
            }
            BrokerProvider.ZERODHA -> {
                val encKey = URLEncoder.encode(cleanClient, "UTF-8")
                val encToken = URLEncoder.encode(cleanToken, "UTF-8")
                val url = "${BrokerProvider.ZERODHA.wsEndpoint}?api_key=$encKey&access_token=$encToken"
                Request.Builder()
                    .url(url)
                    .header("X-Kite-Version", "3")
                    .build()
            }
            BrokerProvider.NONE -> null
        }
    }

    private fun createListener(cfg: BrokerFeedConfig): WebSocketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            response.close()
            ioScope.launch {
                if (activeWebSocket !== webSocket) return@launch
                reconnectAttempt = 0
                subscribedTokens = emptySet()
                _status.value = BrokerFeedStatus(
                    state = BrokerConnectionState.CONNECTED,
                    provider = cfg.provider,
                    message = "${cfg.provider.displayName} live stream active",
                    subscribedCount = 0,
                    ticksReceived = tickCounter.get(),
                    lastTickMillis = _status.value.lastTickMillis
                )
                subscribeCurrentSymbols(webSocket, cfg)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            ioScope.launch {
                if (activeWebSocket !== webSocket) return@launch
                val raw = bytes.toByteArray()
                val decoded = when (cfg.provider) {
                    BrokerProvider.DHAN -> parseDhanBinaryFrame(raw)
                    BrokerProvider.ANGEL_ONE -> parseAngelOneBinaryFrame(raw)
                    BrokerProvider.ZERODHA -> parseZerodhaBinaryFrame(raw)
                    BrokerProvider.NONE -> emptyList()
                }
                if (decoded.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    for (tick in decoded) {
                        pendingTicksBySymbol[tick.symbol] = tick
                    }
                    val count = tickCounter.addAndGet(decoded.size.toLong())
                    _status.value = _status.value.copy(
                        state = BrokerConnectionState.CONNECTED,
                        ticksReceived = count,
                        lastTickMillis = now
                    )
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            // Broker heartbeat / status text messages (e.g. "pong" from Angel One)
            if (text.equals("ping", ignoreCase = true)) {
                runCatching { webSocket.send("pong") }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            runCatching { webSocket.close(1000, null) }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            ioScope.launch {
                connectionMutex.withLock {
                    if (activeWebSocket !== webSocket) return@withLock
                    activeWebSocket = null
                    subscribedTokens = emptySet()
                    if (activeConfig.isReadyToConnect) {
                        _status.value = BrokerFeedStatus(
                            state = BrokerConnectionState.FALLBACK_ACTIVE,
                            provider = cfg.provider,
                            message = "${cfg.provider.displayName} closed (HTTP/WS $code); Fast Lane active"
                        )
                        scheduleReconnectLocked()
                    } else {
                        _status.value = BrokerFeedStatus(
                            state = BrokerConnectionState.DISABLED,
                            provider = BrokerProvider.NONE,
                            message = "Using Fast Lane / NSE batch feed"
                        )
                    }
                }
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val httpCode = response?.code
            response?.close()
            ioScope.launch {
                connectionMutex.withLock {
                    if (activeWebSocket !== webSocket) return@withLock
                    activeWebSocket = null
                    subscribedTokens = emptySet()
                    if (!activeConfig.isReadyToConnect) return@withLock
                    val msg = if (httpCode == 401 || httpCode == 403) {
                        "${cfg.provider.displayName} token rejected ($httpCode); Fast Lane active"
                    } else {
                        "${cfg.provider.displayName} disconnected; Fast Lane fallback active"
                    }
                    _status.value = BrokerFeedStatus(
                        state = if (httpCode == 401 || httpCode == 403) {
                            BrokerConnectionState.ERROR
                        } else {
                            BrokerConnectionState.FALLBACK_ACTIVE
                        },
                        provider = cfg.provider,
                        message = msg
                    )
                    if (httpCode != 401 && httpCode != 403) {
                        scheduleReconnectLocked()
                    }
                }
            }
        }
    }

    private suspend fun subscribeCurrentSymbols(ws: WebSocket, cfg: BrokerFeedConfig) {
        val tickerToToken = tickerToTokenByProvider[cfg.provider] ?: return
        val tokens = LinkedHashSet<String>()
        for (sym in desiredSymbols) {
            val ticker = sym.substringBefore('.').trim().uppercase(Locale.US)
            val tok = tickerToToken[ticker] ?: continue
            tokens.add(tok)
            if (tokens.size >= MAX_SUBSCRIBED_SYMBOLS) break
        }
        val newTokens = tokens - subscribedTokens
        if (newTokens.isEmpty()) return

        when (cfg.provider) {
            BrokerProvider.DHAN -> {
                // DhanHQ v2 Quote packet subscription (RequestCode 17 includes LTP + Volume)
                newTokens.chunked(100).forEach { chunk ->
                    val arr = JSONArray()
                    for (secId in chunk) {
                        arr.put(
                            JSONObject()
                                .put("ExchangeSegment", "NSE_EQ")
                                .put("SecurityId", secId)
                        )
                    }
                    val frame = JSONObject()
                        .put("RequestCode", 17)
                        .put("InstrumentCount", chunk.size)
                        .put("InstrumentList", arr)
                        .toString()
                    ws.send(frame)
                }
            }
            BrokerProvider.ANGEL_ONE -> {
                // SmartAPI v2 Quote mode (mode = 2 includes LTP + Volume; exchangeType = 1 is NSE-CM)
                newTokens.chunked(50).forEach { chunk ->
                    val tokArr = JSONArray()
                    chunk.forEach { tokArr.put(it) }
                    val tokenList = JSONArray().put(
                        JSONObject()
                            .put("exchangeType", 1)
                            .put("tokens", tokArr)
                    )
                    val frame = JSONObject()
                        .put("correlationID", "grow_live_feed")
                        .put("action", 1)
                        .put(
                            "params",
                            JSONObject()
                                .put("mode", 2)
                                .put("tokenList", tokenList)
                        )
                        .toString()
                    ws.send(frame)
                }
            }
            BrokerProvider.ZERODHA -> {
                // Kite Connect subscribe + switch to quote mode (44-byte packets with LTP + Volume)
                val numericTokens = newTokens.mapNotNull { it.toLongOrNull() }
                if (numericTokens.isNotEmpty()) {
                    val vArr = JSONArray()
                    numericTokens.forEach { vArr.put(it) }
                    ws.send(
                        JSONObject()
                            .put("a", "subscribe")
                            .put("v", vArr)
                            .toString()
                    )
                    ws.send(
                        JSONObject()
                            .put("a", "mode")
                            .put("v", JSONArray().put("quote").put(vArr))
                            .toString()
                    )
                }
            }
            BrokerProvider.NONE -> Unit
        }
        subscribedTokens = subscribedTokens + newTokens
        _status.value = _status.value.copy(
            subscribedCount = subscribedTokens.size,
            message = "${cfg.provider.displayName} streaming ${subscribedTokens.size} symbols"
        )
    }

    // ---- Binary Packet Decoders (all run strictly on Dispatchers.IO) -------------------------

    private fun parseDhanBinaryFrame(raw: ByteArray): List<LiveMarketTick> {
        if (raw.size < 12) return emptyList()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val responseCode = buf.get(0).toInt() and 0xFF
        // Dhan v2: 2 = Ticker (LTP only), 4 = Quote (LTP + Volume), 8 = Full (LTP + Volume + Depth)
        if (responseCode != 2 && responseCode != 4 && responseCode != 8) return emptyList()
        val secId = (buf.getInt(4).toLong() and 0xFFFFFFFFL).toString()
        val symbol = tokenToSymbolByProvider[BrokerProvider.DHAN]?.get(secId) ?: return emptyList()
        val ltp = buf.getFloat(8).toDouble()
        if (!ltp.isFinite() || ltp <= 0.0) return emptyList()
        val volume = if ((responseCode == 4 || responseCode == 8) && raw.size >= 26) {
            (buf.getInt(22).toLong() and 0xFFFFFFFFL).takeIf { it >= 0L }
        } else null
        return listOf(
            LiveMarketTick(
                symbol = symbol,
                lastPrice = ltp,
                volume = volume,
                timestampMillis = System.currentTimeMillis(),
                source = "Dhan Live WS"
            )
        )
    }

    private fun parseAngelOneBinaryFrame(raw: ByteArray): List<LiveMarketTick> {
        if (raw.size < 51) return emptyList()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val subMode = buf.get(0).toInt() and 0xFF
        if (subMode !in 1..3) return emptyList()
        val tokenBytes = raw.copyOfRange(2, 27)
        val nullIdx = tokenBytes.indexOf(0.toByte())
        val token = String(
            if (nullIdx >= 0) tokenBytes.copyOfRange(0, nullIdx) else tokenBytes,
            Charsets.UTF_8
        ).trim()
        if (token.isEmpty()) return emptyList()
        val symbol = tokenToSymbolByProvider[BrokerProvider.ANGEL_ONE]?.get(token) ?: return emptyList()
        val ltpPaise = buf.getLong(43)
        val ltp = ltpPaise / 100.0
        if (!ltp.isFinite() || ltp <= 0.0) return emptyList()
        val volume = if (subMode >= 2 && raw.size >= 75) {
            buf.getLong(67).takeIf { it >= 0L }
        } else null
        return listOf(
            LiveMarketTick(
                symbol = symbol,
                lastPrice = ltp,
                volume = volume,
                timestampMillis = System.currentTimeMillis(),
                source = "Angel One Live WS"
            )
        )
    }

    private fun parseZerodhaBinaryFrame(raw: ByteArray): List<LiveMarketTick> {
        if (raw.size < 4) return emptyList()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        val packetCount = buf.short.toInt() and 0xFFFF
        if (packetCount <= 0 || packetCount > 500) return emptyList()
        val tokenMap = tokenToSymbolByProvider[BrokerProvider.ZERODHA] ?: return emptyList()
        val out = ArrayList<LiveMarketTick>(packetCount.coerceAtMost(64))
        val now = System.currentTimeMillis()
        for (i in 0 until packetCount) {
            if (buf.remaining() < 2) break
            val packetLen = buf.short.toInt() and 0xFFFF
            if (packetLen < 8 || buf.remaining() < packetLen) break
            val startPos = buf.position()
            val instrumentToken = buf.getInt(startPos).toString()
            val ltpInt = buf.getInt(startPos + 4)
            val ltp = ltpInt / 100.0
            val volume = if (packetLen >= 44) {
                (buf.getInt(startPos + 16).toLong() and 0xFFFFFFFFL).takeIf { it >= 0L }
            } else null
            buf.position(startPos + packetLen)
            val symbol = tokenMap[instrumentToken] ?: continue
            if (ltp.isFinite() && ltp > 0.0) {
                out.add(
                    LiveMarketTick(
                        symbol = symbol,
                        lastPrice = ltp,
                        volume = volume,
                        timestampMillis = now,
                        source = "Zerodha Kite WS"
                    )
                )
            }
        }
        return out
    }

    // ---- Official Public Broker Instrument Master Resolution (cached 24h) --------------------

    private suspend fun ensureInstrumentMasterLoaded(provider: BrokerProvider): Boolean =
        instrumentCacheMutex.withLock {
            val now = System.currentTimeMillis()
            val loadedAt = masterLoadedAtByProvider[provider] ?: 0L
            if (loadedAt > 0L && (now - loadedAt) < MASTER_TTL_MS &&
                !tickerToTokenByProvider[provider].isNullOrEmpty()
            ) {
                return@withLock true
            }
            val client = NetworkModule.sharedHttpClient
            val result: Pair<Map<String, String>, Map<String, String>>? = when (provider) {
                BrokerProvider.DHAN -> runCatching {
                    val req = Request.Builder()
                        .url("https://images.dhan.co/api-data/api-scrip-master.csv")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val t2tok = HashMap<String, String>(4096)
                        val tok2sym = HashMap<String, String>(4096)
                        val reader = resp.body?.charStream()?.buffered() ?: return@use null
                        reader.useLines { lines ->
                            var exchIdx = -1
                            var instIdx = -1
                            var secIdIdx = -1
                            var symIdx = -1
                            var seriesIdx = -1
                            lines.forEachIndexed { idx, line ->
                                if (idx == 0) {
                                    val cols = line.split(',')
                                    cols.forEachIndexed { cIdx, col ->
                                        when (col.trim().uppercase(Locale.US)) {
                                            "SEM_EXM_EXCH_ID" -> exchIdx = cIdx
                                            "SEM_INSTRUMENT_NAME" -> instIdx = cIdx
                                            "SEM_SMST_SECURITY_ID" -> secIdIdx = cIdx
                                            "SEM_TRADING_SYMBOL" -> symIdx = cIdx
                                            "SEM_SERIES" -> seriesIdx = cIdx
                                        }
                                    }
                                    return@forEachIndexed
                                }
                                if (exchIdx < 0 || secIdIdx < 0 || symIdx < 0) return@forEachIndexed
                                val cols = line.split(',')
                                val maxNeeded = maxOf(exchIdx, secIdIdx, symIdx, instIdx, seriesIdx)
                                if (cols.size <= maxNeeded) return@forEachIndexed
                                if (!cols[exchIdx].trim().equals("NSE", ignoreCase = true)) return@forEachIndexed
                                val isEq = (instIdx < 0 || cols[instIdx].trim().equals("EQUITY", ignoreCase = true)) &&
                                    (seriesIdx < 0 || cols[seriesIdx].trim().equals("EQ", ignoreCase = true) || cols[seriesIdx].trim().equals("BE", ignoreCase = true))
                                if (!isEq) return@forEachIndexed
                                val secId = cols[secIdIdx].trim()
                                val ticker = cols[symIdx].trim().uppercase(Locale.US).removeSuffix("-EQ")
                                if (secId.isNotEmpty() && ticker.isNotEmpty()) {
                                    t2tok[ticker] = secId
                                    tok2sym[secId] = "$ticker.NS"
                                }
                            }
                        }
                        if (t2tok.isNotEmpty()) t2tok to tok2sym else null
                    }
                }.getOrNull()

                BrokerProvider.ANGEL_ONE -> runCatching {
                    val req = Request.Builder()
                        .url("https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@use null
                        val arr = JSONArray(body)
                        val t2tok = HashMap<String, String>(4096)
                        val tok2sym = HashMap<String, String>(4096)
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            if (!obj.optString("exch_seg").equals("NSE", ignoreCase = true)) continue
                            val sym = obj.optString("symbol").trim().uppercase(Locale.US)
                            if (!sym.endsWith("-EQ")) continue
                            val token = obj.optString("token").trim()
                            val ticker = sym.removeSuffix("-EQ")
                            if (token.isNotEmpty() && ticker.isNotEmpty()) {
                                t2tok[ticker] = token
                                tok2sym[token] = "$ticker.NS"
                            }
                        }
                        if (t2tok.isNotEmpty()) t2tok to tok2sym else null
                    }
                }.getOrNull()

                BrokerProvider.ZERODHA -> runCatching {
                    val req = Request.Builder()
                        .url("https://api.kite.trade/instruments/NSE")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val t2tok = HashMap<String, String>(4096)
                        val tok2sym = HashMap<String, String>(4096)
                        val reader = resp.body?.charStream()?.buffered() ?: return@use null
                        reader.useLines { lines ->
                            var tokIdx = -1
                            var symIdx = -1
                            var typeIdx = -1
                            lines.forEachIndexed { idx, line ->
                                if (idx == 0) {
                                    val cols = line.split(',')
                                    cols.forEachIndexed { cIdx, col ->
                                        when (col.trim().lowercase(Locale.US)) {
                                            "instrument_token" -> tokIdx = cIdx
                                            "tradingsymbol" -> symIdx = cIdx
                                            "instrument_type" -> typeIdx = cIdx
                                        }
                                    }
                                    return@forEachIndexed
                                }
                                if (tokIdx < 0 || symIdx < 0) return@forEachIndexed
                                val cols = line.split(',')
                                if (cols.size <= maxOf(tokIdx, symIdx, typeIdx)) return@forEachIndexed
                                if (typeIdx >= 0 && !cols[typeIdx].trim().equals("EQ", ignoreCase = true)) return@forEachIndexed
                                val tok = cols[tokIdx].trim()
                                val ticker = cols[symIdx].trim().uppercase(Locale.US)
                                if (tok.isNotEmpty() && ticker.isNotEmpty()) {
                                    t2tok[ticker] = tok
                                    tok2sym[tok] = "$ticker.NS"
                                }
                            }
                        }
                        if (t2tok.isNotEmpty()) t2tok to tok2sym else null
                    }
                }.getOrNull()

                BrokerProvider.NONE -> null
            }

            if (result != null) {
                tickerToTokenByProvider[provider] = result.first
                tokenToSymbolByProvider[provider] = result.second
                masterLoadedAtByProvider[provider] = now
                true
            } else {
                false
            }
        }

    private fun startTickFlushLoopLocked() {
        if (tickFlushJob?.isActive == true) return
        tickFlushJob = ioScope.launch {
            while (isActive) {
                delay(TICK_BATCH_FLUSH_MS)
                if (pendingTicksBySymbol.isEmpty()) continue
                val snapshot = ArrayList<LiveMarketTick>(pendingTicksBySymbol.size)
                val it = pendingTicksBySymbol.entries.iterator()
                while (it.hasNext()) {
                    val entry = it.next()
                    snapshot.add(entry.value)
                    it.remove()
                }
                if (snapshot.isNotEmpty()) {
                    runCatching { onTickBatch(snapshot) }
                        .onFailure { err ->
                            if (err is CancellationException) throw err
                            Log.w(TAG, "Tick batch ingestion error: ${err.message}")
                        }
                }
            }
        }
    }

    private fun scheduleReconnectLocked() {
        reconnectJob?.cancel()
        val backoffMs = when (reconnectAttempt) {
            0 -> 2_000L
            1 -> 5_000L
            2 -> 12_000L
            else -> 25_000L
        }
        reconnectAttempt = (reconnectAttempt + 1).coerceAtMost(5)
        reconnectJob = ioScope.launch {
            delay(backoffMs)
            if (activeConfig.isReadyToConnect) {
                connectOrReconnect()
            }
        }
    }

    private suspend fun disconnectInternal(state: BrokerConnectionState, message: String) {
        connectionMutex.withLock {
            disconnectLocked(state, message)
        }
    }

    private fun disconnectLocked(state: BrokerConnectionState, message: String) {
        reconnectJob?.cancel()
        reconnectJob = null
        tickFlushJob?.cancel()
        tickFlushJob = null
        pendingTicksBySymbol.clear()
        closeSocketLocked()
        subscribedTokens = emptySet()
        _status.value = BrokerFeedStatus(
            state = state,
            provider = if (state == BrokerConnectionState.DISABLED) BrokerProvider.NONE else activeConfig.provider,
            message = message,
            subscribedCount = 0,
            ticksReceived = tickCounter.get(),
            lastTickMillis = _status.value.lastTickMillis
        )
    }

    private fun closeSocketLocked() {
        val ws = activeWebSocket
        activeWebSocket = null
        if (ws != null) {
            runCatching { ws.close(1000, "Client closed") }
            runCatching { ws.cancel() }
        }
    }

    private companion object {
        const val TAG = "BrokerLiveWS"
        const val MAX_SUBSCRIBED_SYMBOLS = 80
        const val TICK_BATCH_FLUSH_MS = 350L
        const val MASTER_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
