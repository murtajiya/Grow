package com.example.data.auth

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ScreenerPlatform(
    val displayName: String,
    val websiteLabel: String,
    val loginUrl: String,
    val cookieDomainUrl: String,
    val cookieDomains: List<String>
) {
    CHARTINK(
        displayName = "Chartink Screener",
        websiteLabel = "chartink.com",
        loginUrl = "https://chartink.com/login",
        cookieDomainUrl = "https://chartink.com",
        cookieDomains = listOf("https://chartink.com", "https://www.chartink.com")
    ),
    GROW(
        displayName = "Grow Screener",
        websiteLabel = "groww.in",
        loginUrl = "https://groww.in/login",
        cookieDomainUrl = "https://groww.in",
        cookieDomains = listOf("https://groww.in", "https://www.groww.in")
    )
}

data class SeparatedPlatformAuthState(
    val isChartinkCloudSyncEnabled: Boolean = true,
    val isGrowCloudSyncEnabled: Boolean = true,
    val isChartinkWebLoggedIn: Boolean = false,
    val chartinkWebAccountLabel: String = "",
    val isGrowWebLoggedIn: Boolean = false,
    val growWebAccountLabel: String = "",
    val lastChartinkSyncMillis: Long = 0L,
    val lastGrowSyncMillis: Long = 0L
)

/**
 * Maintains strictly separated login and settings-sync session state for
 * Chartink Screener (chartink.com) and Grow Screener (groww.in).
 *
 * Disconnecting or signing out of one platform's website cookies or cloud sync
 * never disrupts the other platform's session, while common stock symbol viewing
 * remains accessible across both tabs.
 */
class SeparatedPlatformAuthManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<SeparatedPlatformAuthState> = _state.asStateFlow()

    private fun loadInitialState(): SeparatedPlatformAuthState {
        val chartinkCookiePresent = hasAuthSessionCookie(
            rawCookies = readCookieHeaderSafe(ScreenerPlatform.CHARTINK.cookieDomainUrl),
            platform = ScreenerPlatform.CHARTINK
        )
        val growCookiePresent = hasAuthSessionCookie(
            rawCookies = readCookieHeaderSafe(ScreenerPlatform.GROW.cookieDomainUrl),
            platform = ScreenerPlatform.GROW
        )
        val savedChartinkWeb = prefs.getBoolean(KEY_CHARTINK_WEB_LOGGED_IN, false)
        val savedGrowWeb = prefs.getBoolean(KEY_GROW_WEB_LOGGED_IN, false)

        return SeparatedPlatformAuthState(
            isChartinkCloudSyncEnabled = prefs.getBoolean(KEY_CHARTINK_CLOUD_SYNC_ENABLED, true),
            isGrowCloudSyncEnabled = prefs.getBoolean(KEY_GROW_CLOUD_SYNC_ENABLED, true),
            isChartinkWebLoggedIn = savedChartinkWeb || chartinkCookiePresent,
            chartinkWebAccountLabel = prefs.getString(KEY_CHARTINK_WEB_LABEL, "").orEmpty(),
            isGrowWebLoggedIn = savedGrowWeb || growCookiePresent,
            growWebAccountLabel = prefs.getString(KEY_GROW_WEB_LABEL, "").orEmpty(),
            lastChartinkSyncMillis = prefs.getLong(KEY_CHARTINK_LAST_SYNC, 0L),
            lastGrowSyncMillis = prefs.getLong(KEY_GROW_LAST_SYNC, 0L)
        )
    }

    fun setCloudSyncEnabled(platform: ScreenerPlatform, enabled: Boolean) {
        when (platform) {
            ScreenerPlatform.CHARTINK -> {
                prefs.edit().putBoolean(KEY_CHARTINK_CLOUD_SYNC_ENABLED, enabled).apply()
                _state.update { it.copy(isChartinkCloudSyncEnabled = enabled) }
            }
            ScreenerPlatform.GROW -> {
                prefs.edit().putBoolean(KEY_GROW_CLOUD_SYNC_ENABLED, enabled).apply()
                _state.update { it.copy(isGrowCloudSyncEnabled = enabled) }
            }
        }
    }

    fun recordSyncSuccess(platform: ScreenerPlatform, nowMillis: Long = System.currentTimeMillis()) {
        when (platform) {
            ScreenerPlatform.CHARTINK -> {
                prefs.edit().putLong(KEY_CHARTINK_LAST_SYNC, nowMillis).apply()
                _state.update { it.copy(lastChartinkSyncMillis = nowMillis) }
            }
            ScreenerPlatform.GROW -> {
                prefs.edit().putLong(KEY_GROW_LAST_SYNC, nowMillis).apply()
                _state.update { it.copy(lastGrowSyncMillis = nowMillis) }
            }
        }
    }

    fun markWebLoginSuccess(platform: ScreenerPlatform, accountLabel: String = "") {
        val label = accountLabel.trim().ifBlank { "${platform.websiteLabel} session" }
        when (platform) {
            ScreenerPlatform.CHARTINK -> {
                prefs.edit()
                    .putBoolean(KEY_CHARTINK_WEB_LOGGED_IN, true)
                    .putString(KEY_CHARTINK_WEB_LABEL, label)
                    .apply()
                _state.update {
                    it.copy(
                        isChartinkWebLoggedIn = true,
                        chartinkWebAccountLabel = label
                    )
                }
            }
            ScreenerPlatform.GROW -> {
                prefs.edit()
                    .putBoolean(KEY_GROW_WEB_LOGGED_IN, true)
                    .putString(KEY_GROW_WEB_LABEL, label)
                    .apply()
                _state.update {
                    it.copy(
                        isGrowWebLoggedIn = true,
                        growWebAccountLabel = label
                    )
                }
            }
        }
    }

    fun signOutWebSessionOnly(platform: ScreenerPlatform) {
        clearDomainCookiesOnly(platform.cookieDomains)
        when (platform) {
            ScreenerPlatform.CHARTINK -> {
                prefs.edit()
                    .putBoolean(KEY_CHARTINK_WEB_LOGGED_IN, false)
                    .remove(KEY_CHARTINK_WEB_LABEL)
                    .apply()
                _state.update {
                    it.copy(
                        isChartinkWebLoggedIn = false,
                        chartinkWebAccountLabel = ""
                    )
                }
            }
            ScreenerPlatform.GROW -> {
                prefs.edit()
                    .putBoolean(KEY_GROW_WEB_LOGGED_IN, false)
                    .remove(KEY_GROW_WEB_LABEL)
                    .apply()
                _state.update {
                    it.copy(
                        isGrowWebLoggedIn = false,
                        growWebAccountLabel = ""
                    )
                }
            }
        }
    }

    fun refreshWebSessionsFromCookies() {
        val chartinkCookie = readCookieHeaderSafe(ScreenerPlatform.CHARTINK.cookieDomainUrl)
        val growCookie = readCookieHeaderSafe(ScreenerPlatform.GROW.cookieDomainUrl)
        val hasChartink = hasAuthSessionCookie(chartinkCookie, ScreenerPlatform.CHARTINK)
        val hasGrow = hasAuthSessionCookie(growCookie, ScreenerPlatform.GROW)

        _state.update { current ->
            current.copy(
                isChartinkWebLoggedIn = current.isChartinkWebLoggedIn || hasChartink,
                isGrowWebLoggedIn = current.isGrowWebLoggedIn || hasGrow
            )
        }
    }

    fun getChartinkCookieHeader(): String? {
        return readCookieHeaderSafe(ScreenerPlatform.CHARTINK.cookieDomainUrl)
    }

    fun getGrowCookieHeader(): String? {
        return readCookieHeaderSafe(ScreenerPlatform.GROW.cookieDomainUrl)
    }

    companion object {
        private const val PREFS_NAME = "separated_platform_auth_prefs"
        private const val KEY_CHARTINK_CLOUD_SYNC_ENABLED = "chartink_cloud_sync_enabled"
        private const val KEY_GROW_CLOUD_SYNC_ENABLED = "grow_cloud_sync_enabled"
        private const val KEY_CHARTINK_WEB_LOGGED_IN = "chartink_web_logged_in"
        private const val KEY_CHARTINK_WEB_LABEL = "chartink_web_label"
        private const val KEY_GROW_WEB_LOGGED_IN = "grow_web_logged_in"
        private const val KEY_GROW_WEB_LABEL = "grow_web_label"
        private const val KEY_CHARTINK_LAST_SYNC = "chartink_last_sync_ms"
        private const val KEY_GROW_LAST_SYNC = "grow_last_sync_ms"

        fun readCookieHeaderSafe(url: String): String? {
            return runCatching {
                CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }

        fun hasAuthSessionCookie(rawCookies: String?, platform: ScreenerPlatform): Boolean {
            if (rawCookies.isNullOrBlank()) return false
            val pairs = rawCookies.split(";")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null
                    else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
                }
            if (pairs.isEmpty()) return false
            return when (platform) {
                ScreenerPlatform.CHARTINK -> pairs.any { (name, value) ->
                    value.isNotBlank() && (
                        name.startsWith("remember_web", ignoreCase = true) ||
                            name.equals("chartink_session", ignoreCase = true) ||
                            name.equals("auth_token", ignoreCase = true)
                        )
                }
                ScreenerPlatform.GROW -> pairs.any { (name, value) ->
                    value.isNotBlank() && (
                        name.contains("token", ignoreCase = true) ||
                            name.contains("session", ignoreCase = true) ||
                            name.contains("auth", ignoreCase = true) ||
                            name.equals("_groww_session", ignoreCase = true)
                        )
                }
            }
        }

        /**
         * Expires cookies strictly for [domainUrls] without calling removeAllCookies(),
         * keeping Chartink and Groww web sessions completely isolated from each other.
         */
        fun clearDomainCookiesOnly(domainUrls: List<String>) {
            runCatching {
                val cm = CookieManager.getInstance()
                for (url in domainUrls) {
                    val existing = cm.getCookie(url) ?: continue
                    val host = url.removePrefix("https://").removePrefix("http://").substringBefore("/")
                    val rootDomain = host.removePrefix("www.")
                    existing.split(";").forEach { cookie ->
                        val name = cookie.substringBefore("=").trim()
                        if (name.isNotBlank()) {
                            cm.setCookie(url, "$name=; Max-Age=0; path=/")
                            cm.setCookie(url, "$name=; Max-Age=0; path=/; domain=.$rootDomain")
                        }
                    }
                }
                cm.flush()
            }
        }

        fun isChartinkPostLoginUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val lower = url.lowercase()
            val isChartink = lower.contains("chartink.com")
            if (!isChartink) return false
            val isAuthPage = lower.contains("/login") ||
                lower.contains("/register") ||
                lower.contains("/password") ||
                lower.contains("accounts.google.com")
            return !isAuthPage && (
                lower.contains("/dashboard") ||
                    lower.contains("/screener") ||
                    lower.contains("/atlas") ||
                    lower.contains("/user") ||
                    lower.contains("/profile") ||
                    lower.endsWith("chartink.com/") ||
                    lower.endsWith("chartink.com")
                )
        }

        fun isGrowPostLoginUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val lower = url.lowercase()
            val isGrow = lower.contains("groww.in")
            if (!isGrow) return false
            val isAuthPage = lower.contains("/login") ||
                lower.contains("/signup") ||
                lower.contains("accounts.google.com")
            return !isAuthPage && (
                lower.contains("/user") ||
                    lower.contains("/stocks") ||
                    lower.contains("/dashboard") ||
                    lower.contains("/investments") ||
                    lower.contains("/watchlist")
                )
        }
    }
}
