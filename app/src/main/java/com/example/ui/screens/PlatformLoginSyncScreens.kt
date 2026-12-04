package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.auth.ScreenerPlatform
import com.example.data.auth.SeparatedPlatformAuthManager
import com.example.ui.theme.LocalMarketColors
import com.example.util.WebViewStabilityHelper

/**
 * Separated Login & Settings Sync dialog for either Chartink Screener (chartink.com)
 * or Grow Screener (groww.in). Keeps each website's login session and cloud settings sync
 * completely independent while common stock symbol viewing remains shared across the app.
 */
@Composable
fun PlatformLoginSyncDialog(
    platform: ScreenerPlatform,
    googleUserEmail: String?,
    isCloudSyncEnabled: Boolean,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    secondarySyncLabel: String? = null,
    secondarySyncStatus: String? = null,
    isWebLoggedIn: Boolean,
    webAccountLabel: String,
    onDismiss: () -> Unit,
    onToggleCloudSync: (Boolean) -> Unit,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onRetryCloudSync: () -> Unit,
    onOpenWebsiteLogin: () -> Unit,
    onSignOutWebsiteOnly: () -> Unit,
    onExportSettingsJson: () -> String,
    onImportSettingsJson: (String) -> Result<String>
) {
    val marketColors = LocalMarketColors.current
    val clipboard = LocalClipboardManager.current

    var showRestoreBox by remember { mutableStateOf(false) }
    var importPayload by remember { mutableStateOf("") }
    var transferFeedback by remember { mutableStateOf<String?>(null) }
    var transferIsError by remember { mutableStateOf(false) }

    val isChartink = platform == ScreenerPlatform.CHARTINK
    val syncScopeDescription = if (isChartink) {
        "Syncs Atlas Dashboard #488230 refresh interval, default scanner, customized scanner queries, saved versions, and Chartink watchlist."
    } else {
        "Syncs Grow built-in tabs (Volume & Price/MA rules), custom saved screeners, Watchlist, and Portfolio."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${platform.displayName} Login & Sync",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Separated session for ${platform.websiteLabel} • Common stock viewing stays active",
                    style = MaterialTheme.typography.labelSmall,
                    color = marketColors.subtleText
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // SECTION 1: Cloud Settings Sync (Google Sign-In -> Firestore)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, marketColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                val icon = when {
                                    !isCloudSyncEnabled -> Icons.Rounded.CloudOff
                                    cloudSyncError != null -> Icons.Rounded.CloudOff
                                    isCloudSynced && !googleUserEmail.isNullOrBlank() -> Icons.Rounded.CloudDone
                                    else -> Icons.Rounded.CloudSync
                                }
                                val tint = when {
                                    !isCloudSyncEnabled -> marketColors.subtleText
                                    cloudSyncError != null -> MaterialTheme.colorScheme.error
                                    isCloudSynced && !googleUserEmail.isNullOrBlank() -> marketColors.gain
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = "Settings Cloud Sync",
                                    tint = tint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Settings Cloud Sync",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Switch(
                                checked = isCloudSyncEnabled,
                                onCheckedChange = onToggleCloudSync,
                                modifier = Modifier.testTag("${platform.name.lowercase()}_sync_toggle")
                            )
                        }

                        Text(
                            text = syncScopeDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = marketColors.subtleText
                        )

                        val statusText = when {
                            !isCloudSyncEnabled -> "Paused for ${platform.displayName} (does not affect ${if (isChartink) "Grow" else "Chartink"})"
                            googleUserEmail.isNullOrBlank() -> "Not signed in. Sign in with Google to sync ${platform.displayName} settings across devices."
                            cloudSyncError != null -> "Sync issue: $cloudSyncError"
                            isCloudSynced -> "Synced as $googleUserEmail"
                            else -> "Connecting cloud sync for $googleUserEmail…"
                        }
                        val statusColor = when {
                            !isCloudSyncEnabled -> marketColors.subtleText
                            cloudSyncError != null -> MaterialTheme.colorScheme.error
                            isCloudSynced && !googleUserEmail.isNullOrBlank() -> marketColors.gain
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = statusColor
                        )

                        if (!secondarySyncLabel.isNullOrBlank() && !secondarySyncStatus.isNullOrBlank() && !googleUserEmail.isNullOrBlank() && isCloudSyncEnabled) {
                            Text(
                                text = "$secondarySyncLabel: $secondarySyncStatus",
                                style = MaterialTheme.typography.labelSmall,
                                color = marketColors.subtleText
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (googleUserEmail.isNullOrBlank()) {
                                Button(
                                    onClick = onGoogleSignIn,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .testTag("${platform.name.lowercase()}_google_sign_in_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Login,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Sign in with Google", fontSize = 12.sp)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onRetryCloudSync,
                                    enabled = isCloudSyncEnabled,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                        .testTag("${platform.name.lowercase()}_retry_sync_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Sync Now", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = onGoogleSignOut,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .testTag("${platform.name.lowercase()}_google_sign_out_btn")
                                ) {
                                    Text("Sign Out", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // SECTION 2: Isolated Website Account Login (chartink.com OR groww.in)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, marketColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isWebLoggedIn) Icons.Rounded.CheckCircle else Icons.Rounded.Language,
                                contentDescription = "${platform.websiteLabel} website login",
                                tint = if (isWebLoggedIn) marketColors.gain else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${platform.websiteLabel} Website Login",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Text(
                            text = if (isWebLoggedIn) {
                                "Connected (${webAccountLabel.ifBlank { platform.websiteLabel }}). Cookies are isolated to ${platform.websiteLabel} only."
                            } else if (isChartink) {
                                "Optional: Sign in to chartink.com separately to sync your Pro dashboard session cookies with Atlas scans."
                            } else {
                                "Optional: Sign in to groww.in separately without affecting your Chartink session."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isWebLoggedIn) marketColors.gain else marketColors.subtleText
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenWebsiteLogin,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .testTag("${platform.name.lowercase()}_web_login_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Login,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isWebLoggedIn) "Manage ${platform.websiteLabel}" else "Log in to ${platform.websiteLabel}",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isWebLoggedIn) {
                                OutlinedButton(
                                    onClick = onSignOutWebsiteOnly,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 42.dp)
                                        .testTag("${platform.name.lowercase()}_web_logout_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                                        contentDescription = "Sign out ${platform.websiteLabel}",
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // SECTION 3: Portable Settings Backup & Restore (Works across devices even offline)
                HorizontalDivider(color = marketColors.cardBorder)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Instant Settings Backup / Restore",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Copy your ${platform.displayName} settings to paste on another phone anytime.",
                        style = MaterialTheme.typography.labelSmall,
                        color = marketColors.subtleText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val exported = onExportSettingsJson()
                                clipboard.setText(AnnotatedString(exported))
                                transferIsError = false
                                transferFeedback = "Copied ${platform.displayName} settings backup to clipboard."
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .testTag("${platform.name.lowercase()}_export_settings_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy Backup", fontSize = 11.5.sp)
                        }
                        OutlinedButton(
                            onClick = { showRestoreBox = !showRestoreBox },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .testTag("${platform.name.lowercase()}_toggle_restore_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Restore,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Restore", fontSize = 11.5.sp)
                        }
                    }

                    if (showRestoreBox) {
                        OutlinedTextField(
                            value = importPayload,
                            onValueChange = { importPayload = it },
                            label = { Text("Paste ${platform.displayName} backup JSON") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("${platform.name.lowercase()}_restore_input")
                        )
                        Button(
                            onClick = {
                                val result = onImportSettingsJson(importPayload)
                                result.fold(
                                    onSuccess = { msg ->
                                        transferIsError = false
                                        transferFeedback = msg
                                        importPayload = ""
                                        showRestoreBox = false
                                    },
                                    onFailure = { err ->
                                        transferIsError = true
                                        transferFeedback = err.localizedMessage ?: "Invalid settings backup JSON."
                                    }
                                )
                            },
                            enabled = importPayload.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                                .testTag("${platform.name.lowercase()}_confirm_restore_btn")
                        ) {
                            Text("Apply Backup Settings", fontSize = 12.sp)
                        }
                    }

                    transferFeedback?.let { fb ->
                        Text(
                            text = fb,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (transferIsError) MaterialTheme.colorScheme.error else marketColors.gain
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("${platform.name.lowercase()}_login_dialog_done_btn")
            ) {
                Text("Done")
            }
        }
    )
}

/**
 * Dedicated, crash-safe website login overlay for Chartink (chartink.com/login)
 * OR Groww (groww.in/login). Captures and flushes domain cookies when login succeeds
 * and never interferes with the other platform's cookies.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlatformWebLoginOverlay(
    platform: ScreenerPlatform,
    onLoginCompleted: (cookieHeader: String?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val marketColors = LocalMarketColors.current
    var currentUrl by remember(platform) { mutableStateOf(platform.loginUrl) }
    var progress by remember { mutableIntStateOf(15) }
    var isLoading by remember { mutableStateOf(true) }
    var webError by remember { mutableStateOf<String?>(null) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var autoCompleted by remember { mutableStateOf(false) }

    DisposableEffect(platform) {
        onDispose {
            WebViewStabilityHelper.destroyWebViewSafely(webViewInstance)
            webViewInstance = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("${platform.name.lowercase()}_web_login_overlay")
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.5.dp, marketColors.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("web_login_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close login"
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${platform.displayName} Login",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = marketColors.subtleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(platform.loginUrl)))
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("web_login_open_browser_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open in browser"
                        )
                    }
                    Button(
                        onClick = {
                            runCatching { CookieManager.getInstance().flush() }
                            val cookies = SeparatedPlatformAuthManager.readCookieHeaderSafe(platform.cookieDomainUrl)
                            onLoginCompleted(cookies)
                        },
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("web_login_done_sync_btn")
                    ) {
                        Text("Done & Sync", fontSize = 12.sp)
                    }
                }
            }
        }

        if (isLoading) {
            LinearProgressIndicator(
                progress = { (progress / 100f).coerceIn(0.1f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
        }

        val useExternalBrowserSafeMode = remember {
            WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()
        }

        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose {
                WebViewStabilityHelper.destroyWebViewSafely(webViewInstance)
                webViewInstance = null
            }
        }

        if (webError != null || useExternalBrowserSafeMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.errorContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = webError ?: "Embedded WebView login is paused in emulator safe mode to prevent Chromium renderer crashes. Sign in using your browser, then tap Done & Sync.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Button(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(platform.loginUrl)))
                            }
                        }
                    ) {
                        Text("Open ${platform.websiteLabel} in Browser")
                    }
                }
            }
        } else {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
                factory = { ctx ->
                    val wv = WebView(ctx)
                    webViewInstance = wv
                    WebViewStabilityHelper.applyStableWebViewConfig(wv)
                    wv.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        setSupportMultipleWindows(false)
                        javaScriptCanOpenWindowsAutomatically = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                    }
                    runCatching {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(wv, true)
                    }
                    wv.webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                            isLoading = newProgress < 100
                        }
                    }
                    wv.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): android.webkit.WebResourceResponse? {
                            val url = request?.url?.toString()
                            if (request?.isForMainFrame == false && WebViewStabilityHelper.shouldBlockAdOrTrackerUrl(url)) {
                                return WebViewStabilityHelper.emptyNoContentResponse()
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (!url.isNullOrBlank()) currentUrl = url
                            isLoading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            isLoading = false
                            if (!url.isNullOrBlank()) currentUrl = url
                            runCatching { CookieManager.getInstance().flush() }
                            val isLoggedInUrl = when (platform) {
                                ScreenerPlatform.CHARTINK -> SeparatedPlatformAuthManager.isChartinkPostLoginUrl(url)
                                ScreenerPlatform.GROW -> SeparatedPlatformAuthManager.isGrowPostLoginUrl(url)
                            }
                            if (isLoggedInUrl && !autoCompleted) {
                                val cookies = SeparatedPlatformAuthManager.readCookieHeaderSafe(platform.cookieDomainUrl)
                                if (SeparatedPlatformAuthManager.hasAuthSessionCookie(cookies, platform)) {
                                    autoCompleted = true
                                    onLoginCompleted(cookies)
                                }
                            }
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val target = request?.url?.toString().orEmpty()
                            if (target.startsWith("http://") || target.startsWith("https://")) {
                                return false
                            }
                            return true
                        }

                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            WebViewStabilityHelper.destroyWebViewSafely(view, isRendererAlreadyDead = true)
                            webViewInstance = null
                            webError = "WebView renderer stopped. Use 'Open ${platform.websiteLabel} in Browser' or tap Done & Sync."
                            return true
                        }
                    }
                    wv.loadUrl(platform.loginUrl)
                    wv
                }
            )
        }
    }
}
