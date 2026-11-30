package com.example.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.local.UserPreferencesRepository
import com.example.data.repository.CloudSyncRepository
import com.example.domain.model.ChartIndicatorSettings
import com.example.domain.model.GrowwScreenerTab
import com.example.domain.model.PortfolioHolding
import com.example.domain.model.SavedScreener
import com.example.domain.model.StockPriceAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import java.net.URI
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface GitHubGistApi {
    @POST("gists")
    suspend fun createGist(
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @PATCH("gists/{gistId}")
    suspend fun updateGist(
        @Header("Authorization") authorization: String,
        @Path("gistId") gistId: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @GET("gists/{gistId}")
    suspend fun getGist(
        @Header("Authorization") authorization: String?,
        @Path("gistId") gistId: String
    ): Response<ResponseBody>
}

@Serializable
data class GitHubSyncAppSettings(
    val isDarkTheme: Boolean = true,
    val chartIndicatorSettings: ChartIndicatorSettings = ChartIndicatorSettings(),
    val growAutoRefreshEnabled: Boolean = true,
    val growAutoRefreshIntervalSec: Int = 3,
    val growAutoRefreshAfterHours: Boolean = false,
    val screenerAlertIds: List<String> = emptyList(),
    val activeScreenerNewStockAlertsEnabled: Boolean = false,
    val priceAlerts: List<StockPriceAlert> = emptyList()
)

@Serializable
data class GitHubSyncBackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long = 0L,
    val sourceAccountEmail: String? = null,
    val dataSource: String = "firestore",
    val portfolioHoldings: List<PortfolioHolding> = emptyList(),
    val watchlistSymbols: List<String> = emptyList(),
    val savedScreeners: List<SavedScreener> = emptyList(),
    val builtInScreenerConfigs: List<SavedScreener> = emptyList(),
    val deletedBuiltInTabs: List<String> = emptyList(),
    val settings: GitHubSyncAppSettings = GitHubSyncAppSettings()
)

data class GitHubGistSyncResult(
    val gistId: String,
    val htmlUrl: String,
    val portfolioCount: Int,
    val watchlistCount: Int,
    val screenersCount: Int,
    val priceAlertsCount: Int,
    val dataSource: String,
    val syncedToFirestore: Boolean,
    val timestampMillis: Long
)

data class SavedGitHubSyncConfig(
    val gistId: String = "",
    val hasSavedToken: Boolean = false,
    val savedToken: String = "",
    val lastSyncedAtMillis: Long = 0L
)

/**
 * Stores non-secret Gist metadata and optionally encrypts the user-provided GitHub PAT at rest
 * using an Android Keystore AES-256/GCM key. Tokens are never logged or written in plaintext.
 */
class GitHubGistCredentialStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): SavedGitHubSyncConfig {
        val gistId = prefs.getString(KEY_GIST_ID, "").orEmpty()
        val lastSynced = prefs.getLong(KEY_LAST_SYNCED_MS, 0L)
        val encrypted = prefs.getString(KEY_TOKEN_CIPHERTEXT, null)
        val iv = prefs.getString(KEY_TOKEN_IV, null)
        val decrypted = if (!encrypted.isNullOrBlank() && !iv.isNullOrBlank()) {
            decryptToken(encrypted, iv).orEmpty()
        } else {
            ""
        }
        return SavedGitHubSyncConfig(
            gistId = gistId,
            hasSavedToken = decrypted.isNotEmpty(),
            savedToken = decrypted,
            lastSyncedAtMillis = lastSynced
        )
    }

    fun saveGistMetadata(gistId: String, syncedAtMillis: Long) {
        prefs.edit()
            .putString(KEY_GIST_ID, gistId)
            .putLong(KEY_LAST_SYNCED_MS, syncedAtMillis)
            .apply()
    }

    fun saveTokenEncrypted(token: String): Boolean {
        val clean = token.trim()
        if (clean.isEmpty()) {
            clearSavedToken()
            return false
        }
        return runCatching {
            val secretKey = getOrCreateAesKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val cipherBytes = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val ivBytes = cipher.iv
            prefs.edit()
                .putString(KEY_TOKEN_CIPHERTEXT, Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
                .putString(KEY_TOKEN_IV, Base64.encodeToString(ivBytes, Base64.NO_WRAP))
                .apply()
            true
        }.getOrDefault(false)
    }

    fun clearSavedToken() {
        prefs.edit()
            .remove(KEY_TOKEN_CIPHERTEXT)
            .remove(KEY_TOKEN_IV)
            .apply()
    }

    private fun decryptToken(ciphertextB64: String, ivB64: String): String? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val secretKey = (keyStore.getKey(KEY_ALIAS, null) as? SecretKey) ?: return null
            val cipherBytes = Base64.decode(ciphertextB64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, ivBytes))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "grow_github_gist_sync_prefs"
        private const val KEY_GIST_ID = "last_gist_id"
        private const val KEY_LAST_SYNCED_MS = "last_synced_at_ms"
        private const val KEY_TOKEN_CIPHERTEXT = "enc_pat_ciphertext"
        private const val KEY_TOKEN_IV = "enc_pat_iv"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "grow_github_gist_pat_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

class GitHubGistSyncRepository(
    context: Context,
    private val prefsRepository: UserPreferencesRepository,
    private val cloudSyncRepository: CloudSyncRepository?
) {
    private val credentialStore = GitHubGistCredentialStore(context.applicationContext)

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cache(null)
            .retryOnConnectionFailure(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "Grow-Android-App")
                    .build()
                chain.proceed(req)
            }
            .build()
    }

    private val api: GitHubGistApi by lazy {
        Retrofit.Builder()
            .baseUrl(GITHUB_API_BASE_URL)
            .client(okHttpClient)
            .build()
            .create(GitHubGistApi::class.java)
    }

    fun loadSavedConfig(): SavedGitHubSyncConfig = credentialStore.loadConfig()

    fun clearSavedToken() = credentialStore.clearSavedToken()

    /**
     * Exports the current user's Firestore portfolio, watchlist, and screeners together with all
     * local app settings (theme, chart indicators, refresh schedule, price alerts) to a
     * user-provided GitHub Gist (or creates a new private Gist if gistIdInput is blank).
     */
    suspend fun exportToGitHubGist(
        rawToken: String,
        gistIdInput: String,
        userId: String?,
        userEmail: String?,
        rememberToken: Boolean
    ): Result<GitHubGistSyncResult> = withContext(Dispatchers.IO) {
        try {
            val token = sanitizeToken(rawToken)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Enter a valid GitHub Personal Access Token with 'gist' scope.")
                )

            val trimmedGistInput = gistIdInput.trim()
            val targetGistId = if (trimmedGistInput.isNotEmpty()) {
                extractAndValidateGistId(trimmedGistInput)
                    ?: return@withContext Result.failure(
                        IllegalArgumentException("Invalid GitHub Gist ID or URL. Paste a valid gist.github.com link or hex Gist ID.")
                    )
            } else {
                null
            }

            // 1. Read Firestore snapshot when signed in; fall back to local DataStore if offline or signed out
            val localHoldings = prefsRepository.portfolioHoldings.first()
            val localWatchlist = prefsRepository.watchlistSymbols.first()
            val localSavedScreeners = prefsRepository.savedScreeners.first()
            val localBuiltIns = prefsRepository.builtInScreenerConfigs.first()
            val deletedBuiltInTabs = prefsRepository.deletedBuiltInTabs.first()

            val firestoreSnapshot = if (cloudSyncRepository != null && !userId.isNullOrBlank()) {
                runCatching { cloudSyncRepository.fetchUserCloudSnapshot(userId) }.getOrNull()
            } else {
                null
            }

            val finalHoldings = firestoreSnapshot?.portfolioHoldings?.takeIf { it.isNotEmpty() || localHoldings.isEmpty() }
                ?: localHoldings
            val finalWatchlist = firestoreSnapshot?.watchlistSymbols?.takeIf { it.isNotEmpty() || localWatchlist.isEmpty() }
                ?: localWatchlist
            val finalSavedScreeners = firestoreSnapshot?.savedScreeners?.takeIf { it.isNotEmpty() || localSavedScreeners.isEmpty() }
                ?: localSavedScreeners
            val finalBuiltIns = firestoreSnapshot?.builtInConfigs?.takeIf { it.isNotEmpty() || localBuiltIns.isEmpty() }
                ?: localBuiltIns
            val dataSource = if (firestoreSnapshot != null) "firestore" else "local_storage"

            // 2. Gather app settings from UserPreferencesRepository
            val settings = GitHubSyncAppSettings(
                isDarkTheme = prefsRepository.isDarkTheme.first(),
                chartIndicatorSettings = prefsRepository.chartIndicatorSettings.first(),
                growAutoRefreshEnabled = prefsRepository.growAutoRefreshEnabled.first(),
                growAutoRefreshIntervalSec = prefsRepository.growAutoRefreshIntervalSec.first(),
                growAutoRefreshAfterHours = prefsRepository.growAutoRefreshAfterHours.first(),
                screenerAlertIds = prefsRepository.screenerAlertIds.first().sorted(),
                activeScreenerNewStockAlertsEnabled = prefsRepository.activeScreenerNewStockAlertsEnabled.first(),
                priceAlerts = prefsRepository.priceAlerts.first()
            )

            val nowMillis = System.currentTimeMillis()
            val payload = GitHubSyncBackupPayload(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                exportedAtMillis = nowMillis,
                sourceAccountEmail = userEmail?.trim()?.take(120),
                dataSource = dataSource,
                portfolioHoldings = finalHoldings,
                watchlistSymbols = finalWatchlist.sorted(),
                savedScreeners = finalSavedScreeners,
                builtInScreenerConfigs = finalBuiltIns.values.toList(),
                deletedBuiltInTabs = deletedBuiltInTabs.map { it.name }.sorted(),
                settings = settings
            )

            val payloadJson = json.encodeToString(payload)
            val requestJson = buildJsonObject {
                put("description", GIST_DESCRIPTION)
                if (targetGistId == null) {
                    put("public", false)
                }
                put(
                    "files",
                    buildJsonObject {
                        put(
                            BACKUP_FILENAME,
                            buildJsonObject {
                                put("content", payloadJson)
                            }
                        )
                    }
                )
            }.toString()

            val authHeader = "Bearer $token"
            val requestBody = requestJson.toRequestBody(JSON_MEDIA_TYPE)
            val response = if (targetGistId != null) {
                api.updateGist(authorization = authHeader, gistId = targetGistId, body = requestBody)
            } else {
                api.createGist(authorization = authHeader, body = requestBody)
            }

            if (!response.isSuccessful) {
                val errHint = parseGitHubApiErrorMessage(response.code(), response.errorBody()?.string())
                return@withContext Result.failure(IllegalStateException(errHint))
            }

            val rawResponse = response.body()?.string().orEmpty()
            val responseObj = runCatching { json.parseToJsonElement(rawResponse).jsonObject }.getOrNull()
            val resolvedGistId = responseObj?.get("id")?.jsonPrimitive?.contentOrNull
                ?.takeIf { isValidGistId(it) }
                ?: targetGistId
                ?: return@withContext Result.failure(IllegalStateException("GitHub returned an unexpected Gist response."))
            val htmlUrl = responseObj?.get("html_url")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.startsWith("https://gist.github.com/") }
                ?: "https://gist.github.com/$resolvedGistId"

            credentialStore.saveGistMetadata(resolvedGistId, nowMillis)
            if (rememberToken) {
                credentialStore.saveTokenEncrypted(token)
            }

            Result.success(
                GitHubGistSyncResult(
                    gistId = resolvedGistId,
                    htmlUrl = htmlUrl,
                    portfolioCount = finalHoldings.size,
                    watchlistCount = finalWatchlist.size,
                    screenersCount = finalSavedScreeners.size + finalBuiltIns.size,
                    priceAlertsCount = settings.priceAlerts.size,
                    dataSource = dataSource,
                    syncedToFirestore = firestoreSnapshot != null,
                    timestampMillis = nowMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(sanitizeExceptionMessage(e, "Failed to sync to GitHub Gist.")))
        }
    }

    /**
     * Restores portfolio holdings, watchlist, screeners, and app settings from a user-provided
     * GitHub Gist into both local DataStore and (when signed in) the active user's Firestore.
     */
    suspend fun restoreFromGitHubGist(
        rawToken: String?,
        gistIdInput: String,
        userId: String?,
        rememberToken: Boolean
    ): Result<GitHubGistSyncResult> = withContext(Dispatchers.IO) {
        try {
            val gistId = extractAndValidateGistId(gistIdInput)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Enter a valid GitHub Gist ID or gist.github.com URL to restore from.")
                )

            val token = rawToken?.let(::sanitizeToken)
            val authHeader = token?.let { "Bearer $it" }

            val response = api.getGist(authorization = authHeader, gistId = gistId)
            if (!response.isSuccessful) {
                val errHint = parseGitHubApiErrorMessage(response.code(), response.errorBody()?.string())
                return@withContext Result.failure(IllegalStateException(errHint))
            }

            val rawResponse = readBoundedString(response.body(), MAX_BACKUP_BYTES)
                ?: return@withContext Result.failure(IllegalStateException("Gist response exceeded maximum allowed size (2 MB)."))

            val rootObj = runCatching { json.parseToJsonElement(rawResponse).jsonObject }.getOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Could not parse GitHub Gist response."))
            val filesObj = rootObj["files"]?.jsonObject
                ?: return@withContext Result.failure(IllegalStateException("No files found in this GitHub Gist."))

            val backupFileObj = (filesObj[BACKUP_FILENAME] as? JsonObject)
                ?: filesObj.entries.firstOrNull { (name, _) -> name.endsWith(".json", ignoreCase = true) }?.value as? JsonObject
                ?: return@withContext Result.failure(
                    IllegalStateException("Gist does not contain $BACKUP_FILENAME.")
                )

            val isTruncated = backupFileObj["truncated"]?.jsonPrimitive?.booleanOrNull == true
            val contentJson = if (isTruncated) {
                val rawUrl = backupFileObj["raw_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                fetchAllowlistedRawGistContent(rawUrl)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Could not download full backup file from GitHub Gist.")
                    )
            } else {
                backupFileObj["content"]?.jsonPrimitive?.contentOrNull
                    ?: return@withContext Result.failure(IllegalStateException("Backup file in Gist is empty."))
            }

            if (contentJson.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
                return@withContext Result.failure(IllegalStateException("Backup JSON exceeds the 2 MB safety limit."))
            }

            val decoded = runCatching { json.decodeFromString<GitHubSyncBackupPayload>(contentJson) }.getOrElse {
                return@withContext Result.failure(
                    IllegalStateException("Backup file is not a valid Grow sync JSON snapshot.")
                )
            }

            // Sanitize untrusted values before persisting locally or to Firestore
            val cleanHoldings = decoded.portfolioHoldings
                .take(MAX_HOLDINGS)
                .mapNotNull { h ->
                    val sym = h.symbol.trim().take(32)
                    if (sym.isEmpty()) return@mapNotNull null
                    val qty = if (h.quantity.isFinite()) h.quantity.coerceAtLeast(0.0) else 0.0
                    val avg = if (h.avgBuyPrice.isFinite()) h.avgBuyPrice.coerceAtLeast(0.0) else 0.0
                    PortfolioHolding(
                        symbol = sym,
                        quantity = qty,
                        avgBuyPrice = avg,
                        addedAtMillis = h.addedAtMillis.coerceAtLeast(0L)
                    )
                }
                .distinctBy { it.symbol.uppercase() }

            val cleanWatchlist = decoded.watchlistSymbols
                .take(MAX_WATCHLIST)
                .mapNotNull { it.trim().take(32).ifEmpty { null } }
                .toSet()

            val cleanSavedScreeners = decoded.savedScreeners
                .take(MAX_SCREENERS)
                .map { sc ->
                    sc.copy(
                        id = sc.id.trim().take(128).ifEmpty { "restored_${sc.createdAtMillis}" },
                        name = sc.name.trim().take(80).ifEmpty { sc.screenerTab.label },
                        minMatchCount = sc.minMatchCount.coerceIn(1, 20),
                        createdAtMillis = sc.createdAtMillis.coerceAtLeast(0L)
                    )
                }
                .distinctBy { it.id }

            val cleanBuiltIns = decoded.builtInScreenerConfigs
                .take(GrowwScreenerTab.entries.size)
                .associate { sc ->
                    sc.screenerTab to sc.copy(
                        name = sc.name.trim().take(80).ifEmpty { sc.screenerTab.label },
                        minMatchCount = sc.minMatchCount.coerceIn(1, 20),
                        createdAtMillis = sc.createdAtMillis.coerceAtLeast(0L)
                    )
                }

            val cleanDeletedBuiltIns = decoded.deletedBuiltInTabs
                .mapNotNull { name -> runCatching { GrowwScreenerTab.valueOf(name) }.getOrNull() }
                .toSet()

            val cleanAlerts = decoded.settings.priceAlerts
                .take(MAX_PRICE_ALERTS)
                .filter { alert ->
                    alert.symbol.isNotBlank() && alert.targetPrice.isFinite() && alert.targetPrice > 0.0
                }
                .distinctBy { it.id }

            val cleanAlertIds = decoded.settings.screenerAlertIds
                .take(MAX_SCREENERS)
                .mapNotNull { it.trim().take(128).ifEmpty { null } }
                .toSet()

            // 1. Apply atomically to local DataStore (updates UI immediately)
            prefsRepository.applyFullBackupRestore(
                portfolioHoldings = cleanHoldings,
                watchlistSymbols = cleanWatchlist,
                savedScreeners = cleanSavedScreeners,
                builtInConfigs = cleanBuiltIns,
                deletedBuiltInTabs = cleanDeletedBuiltIns,
                isDarkTheme = decoded.settings.isDarkTheme,
                chartIndicatorSettings = decoded.settings.chartIndicatorSettings,
                growAutoRefreshEnabled = decoded.settings.growAutoRefreshEnabled,
                growAutoRefreshIntervalSec = decoded.settings.growAutoRefreshIntervalSec.coerceIn(2, 60),
                growAutoRefreshAfterHours = decoded.settings.growAutoRefreshAfterHours,
                screenerAlertIds = cleanAlertIds,
                activeScreenerNewStockAlertsEnabled = decoded.settings.activeScreenerNewStockAlertsEnabled,
                priceAlerts = cleanAlerts
            )

            // 2. Push restored state into the active user's Firestore account if signed in
            var syncedToFirestore = false
            if (cloudSyncRepository != null && !userId.isNullOrBlank()) {
                syncedToFirestore = runCatching {
                    cloudSyncRepository.restoreUserCloudSnapshot(
                        userId = userId,
                        portfolio = cleanHoldings,
                        watchlist = cleanWatchlist,
                        savedScreeners = cleanSavedScreeners,
                        builtInConfigs = cleanBuiltIns
                    )
                    true
                }.getOrDefault(false)
            }

            val nowMillis = System.currentTimeMillis()
            val htmlUrl = rootObj["html_url"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.startsWith("https://gist.github.com/") }
                ?: "https://gist.github.com/$gistId"

            credentialStore.saveGistMetadata(gistId, nowMillis)
            if (rememberToken && token != null) {
                credentialStore.saveTokenEncrypted(token)
            }

            Result.success(
                GitHubGistSyncResult(
                    gistId = gistId,
                    htmlUrl = htmlUrl,
                    portfolioCount = cleanHoldings.size,
                    watchlistCount = cleanWatchlist.size,
                    screenersCount = cleanSavedScreeners.size + cleanBuiltIns.size,
                    priceAlertsCount = cleanAlerts.size,
                    dataSource = decoded.dataSource,
                    syncedToFirestore = syncedToFirestore,
                    timestampMillis = nowMillis
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(sanitizeExceptionMessage(e, "Failed to restore from GitHub Gist.")))
        }
    }

    private fun fetchAllowlistedRawGistContent(rawUrl: String): String? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "gist.githubusercontent.com") return null
        val req = Request.Builder().url(rawUrl).get().build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            readBoundedString(resp.body, MAX_BACKUP_BYTES)
        }
    }

    private fun readBoundedString(body: ResponseBody?, maxBytes: Int): String? {
        if (body == null) return null
        val bytes = body.byteStream().use { input ->
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun parseGitHubApiErrorMessage(code: Int, rawErrorBody: String?): String {
        val apiMessage = rawErrorBody?.let { raw ->
            runCatching {
                (json.parseToJsonElement(raw).jsonObject["message"] as? JsonPrimitive)?.contentOrNull
            }.getOrNull()
        }
        return when (code) {
            401 -> "GitHub rejected the token (401). Check your Personal Access Token and ensure it has 'gist' permission."
            403 -> "GitHub access denied (403): ${apiMessage ?: "ensure your token grants 'gist' scope."}"
            404 -> "Gist not found (404). Verify the Gist ID and make sure your token can access it."
            422 -> "GitHub could not save the Gist (422): ${apiMessage ?: "invalid payload."}"
            else -> "GitHub API error ($code): ${apiMessage ?: "please check your network connection and retry."}"
        }
    }

    private fun sanitizeExceptionMessage(e: Exception, fallback: String): String {
        val msg = e.localizedMessage?.take(180)?.trim().orEmpty()
        if (msg.isEmpty() || msg.contains("Bearer", ignoreCase = true) || msg.contains("ghp_", ignoreCase = true) || msg.contains("github_pat_", ignoreCase = true)) {
            return fallback
        }
        return msg
    }

    companion object {
        private const val GITHUB_API_BASE_URL = "https://api.github.com/"
        const val BACKUP_FILENAME = "grow_sync_backup.json"
        private const val GIST_DESCRIPTION = "Grow Portfolio, Watchlist, Screeners & Settings Sync Backup"
        private const val CURRENT_SCHEMA_VERSION = 1
        private const val MAX_BACKUP_BYTES = 2 * 1024 * 1024 // 2 MiB
        private const val MAX_HOLDINGS = 500
        private const val MAX_WATCHLIST = 500
        private const val MAX_SCREENERS = 100
        private const val MAX_PRICE_ALERTS = 300
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val GIST_ID_REGEX = Regex("^[a-fA-F0-9]{20,64}$")

        fun isValidGistId(value: String): Boolean = GIST_ID_REGEX.matches(value)

        fun sanitizeToken(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.length < 10 || trimmed.length > 256) return null
            if (trimmed.any { it.isWhitespace() || it.code < 0x21 || it.code > 0x7E }) return null
            return trimmed
        }

        /**
         * Accepts either a raw hexadecimal GitHub Gist ID or an HTTPS gist.github.com / api.github.com URL,
         * and returns the validated hex Gist ID or null if malformed/disallowed.
         */
        fun extractAndValidateGistId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            if (isValidGistId(trimmed)) return trimmed

            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase() ?: return null
            if (host != "gist.github.com" && host != "api.github.com") return null

            val segments = uri.path.orEmpty()
                .split('/')
                .filter { it.isNotBlank() }
            val candidate = segments.lastOrNull() ?: return null
            return candidate.takeIf { isValidGistId(it) }
        }
    }
}
