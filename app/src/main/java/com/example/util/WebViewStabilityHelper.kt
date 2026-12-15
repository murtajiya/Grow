package com.example.util

import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class WebViewSurface {
  CHARTINK_SCREENER,
  TRADINGVIEW_CHART,
  LIVE_WIDGET
}

enum class WebViewRecoveryAction {
  RECREATE_WITH_LIGHTWEIGHT_FALLBACK,
  POSTPONE_UNTIL_FOREGROUND,
  SHOW_NATIVE_FALLBACK_UI
}

object WebViewStabilityHelper {

  /**
   * Allow at most 1 automatic fallback reload per surface per session (never reload the same
   * heavy external URL right after a crash), and cap total session auto-recoveries at 2 to
   * prevent repeated Chromium renderer crash loops (`aw_browser_terminator.cc` code -1).
   */
  const val MAX_AUTO_RECOVERY_ATTEMPTS_PER_SURFACE = 1
  const val MAX_SESSION_AUTO_RECOVERIES = 2

  private val surfaceCrashCounts = ConcurrentHashMap<WebViewSurface, Int>()
  private val stoppedSurfaces = ConcurrentHashMap<WebViewSurface, Boolean>()
  private val sessionAutoRecoveryCount = AtomicInteger(0)
  private val destroyedWebViews = Collections.synchronizedSet(
    Collections.newSetFromMap(WeakHashMap<WebView, Boolean>())
  )

  private val blockedAdTrackerDomains = listOf(
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "adservice.google.",
    "googletagmanager.com",
    "google-analytics.com",
    "analytics.google.com",
    "connect.facebook.net",
    "facebook.com/tr",
    "criteo.com",
    "criteo.net",
    "pubmatic.com",
    "rubiconproject.com",
    "openx.net",
    "taboola.com",
    "outbrain.com",
    "hotjar.com",
    "clarity.ms",
    "scorecardresearch.com",
    "quantserve.com",
    "amazon-adsystem.com",
    "moatads.com",
    "adsafeprotected.com",
    "adnxs.com",
    "casalemedia.com",
    "mixpanel.com",
    "segment.io",
    "sentry.io"
  )

  private fun readSystemProperty(key: String): String {
    return try {
      val cls = Class.forName("android.os.SystemProperties")
      val getMethod = cls.getMethod("get", String::class.java, String::class.java)
      (getMethod.invoke(null, key, "") as? String).orEmpty().trim().lowercase()
    } catch (_: Throwable) {
      ""
    }
  }

  private val cachedIsVirtualizedEmulator: Boolean by lazy {
    detectVirtualizedEmulatorEnvironment()
  }

  /**
   * Detects virtualized Android emulator environments (AVD, Cuttlefish, vsoc, QEMU, SwiftShader,
   * cloud streaming emulators) where Chromium WebView renderers crash (`code -1`).
   */
  fun isVirtualizedEmulatorEnvironment(): Boolean = cachedIsVirtualizedEmulator

  private fun detectVirtualizedEmulatorEnvironment(): Boolean {
    return try {
      val fingerprint = Build.FINGERPRINT.orEmpty().lowercase()
      val model = Build.MODEL.orEmpty().lowercase()
      val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
      val brand = Build.BRAND.orEmpty().lowercase()
      val device = Build.DEVICE.orEmpty().lowercase()
      val product = Build.PRODUCT.orEmpty().lowercase()
      val hardware = Build.HARDWARE.orEmpty().lowercase()
      val board = Build.BOARD.orEmpty().lowercase()
      val host = Build.HOST.orEmpty().lowercase()

      val buildMatches = fingerprint.startsWith("generic") ||
        fingerprint.startsWith("unknown") ||
        fingerprint.contains("emulator") ||
        fingerprint.contains("sdk_gphone") ||
        fingerprint.contains("sdk_phone") ||
        fingerprint.contains("cuttlefish") ||
        fingerprint.contains("vsoc") ||
        fingerprint.contains("aosp_cf") ||
        model.contains("google_sdk") ||
        model.contains("emulator") ||
        model.contains("android sdk built for") ||
        model.contains("cuttlefish") ||
        model.contains("sdk_phone") ||
        model.contains("sdk_gphone") ||
        manufacturer.contains("genymotion") ||
        (brand.startsWith("generic") && device.startsWith("generic")) ||
        product.contains("sdk_gphone") ||
        product.contains("sdk_phone") ||
        product.contains("sdk_x86") ||
        product.contains("emulator") ||
        product.contains("vbox") ||
        product.contains("vsoc") ||
        product.contains("cf_") ||
        product.contains("aosp_cf") ||
        product.contains("emu64") ||
        device.contains("emu64") ||
        device.contains("vsoc") ||
        device.contains("cf_") ||
        device.contains("cutf") ||
        hardware.contains("ranchu") ||
        hardware.contains("goldfish") ||
        hardware.contains("cutf") ||
        hardware.contains("cuttlefish") ||
        hardware.contains("vsoc") ||
        hardware.contains("qemu") ||
        board.contains("goldfish") ||
        board.contains("ranchu") ||
        board.contains("cutf") ||
        board.contains("vsoc") ||
        host.contains("cuttlefish")

      if (buildMatches) return true

      // x86 / x86_64 ABIs are used by Android emulators (physical Android phones are ARM/ARM64)
      val abis = Build.SUPPORTED_ABIS.orEmpty()
      if (abis.any { it.equals("x86", ignoreCase = true) || it.equals("x86_64", ignoreCase = true) }) {
        return true
      }

      val qemuProp = readSystemProperty("ro.kernel.qemu")
      val bootQemuProp = readSystemProperty("ro.boot.qemu")
      val bootHardwareProp = readSystemProperty("ro.boot.hardware")
      val eglProp = readSystemProperty("ro.hardware.egl")
      val grallocProp = readSystemProperty("ro.hardware.gralloc")
      val vulkanProp = readSystemProperty("ro.hardware.vulkan")
      val characteristicsProp = readSystemProperty("ro.build.characteristics")

      if (qemuProp == "1" ||
        bootQemuProp == "1" ||
        bootHardwareProp.contains("ranchu") ||
        bootHardwareProp.contains("goldfish") ||
        bootHardwareProp.contains("cutf") ||
        bootHardwareProp.contains("vsoc") ||
        eglProp.contains("swiftshader") ||
        eglProp.contains("emulation") ||
        grallocProp.contains("ranchu") ||
        grallocProp.contains("goldfish") ||
        grallocProp.contains("cutf") ||
        vulkanProp.contains("pastel") ||
        vulkanProp.contains("swiftshader") ||
        characteristicsProp.split(',').any { it.trim() == "emulator" }
      ) {
        return true
      }

      if (File("/dev/qemu_pipe").exists() ||
        File("/dev/goldfish_pipe").exists() ||
        File("/dev/socket/qemud").exists() ||
        File("/dev/vboxguest").exists()
      ) {
        return true
      }

      // Inspect /proc/cpuinfo only for explicit emulator names (never generic "hypervisor",
      // because modern physical ARM64 Android phones with pKVM/AVF expose hypervisor/virtio).
      val cpuInfo = runCatching {
        File("/proc/cpuinfo").takeIf { it.canRead() }?.readText()?.lowercase().orEmpty()
      }.getOrDefault("")
      cpuInfo.contains("goldfish") ||
        cpuInfo.contains("ranchu") ||
        cpuInfo.contains("cuttlefish") ||
        cpuInfo.contains("qemu")
    } catch (_: Throwable) {
      false
    }
  }

  /**
   * Pure decision helper for bounded crash recovery.
   */
  fun evaluateCrashRecovery(
    currentAttempts: Int,
    isAppInForeground: Boolean = true,
    maxAttempts: Int = MAX_AUTO_RECOVERY_ATTEMPTS_PER_SURFACE
  ): WebViewRecoveryAction {
    if (!isAppInForeground) {
      return WebViewRecoveryAction.POSTPONE_UNTIL_FOREGROUND
    }
    return if (currentAttempts < maxAttempts) {
      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK
    } else {
      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI
    }
  }

  /**
   * Process-wide crash tracker per WebView surface so navigating away and returning does not
   * reset crash protection back to zero and re-trigger crashing pages.
   */
  @Synchronized
  fun recordSurfaceCrash(
    surface: WebViewSurface,
    isAppInForeground: Boolean
  ): WebViewRecoveryAction {
    val priorSurfaceAttempts = surfaceCrashCounts[surface] ?: 0
    val nextAttemptCount = priorSurfaceAttempts + 1
    surfaceCrashCounts[surface] = nextAttemptCount

    val totalSessionRecoveries = sessionAutoRecoveryCount.get()
    val withinBudget = priorSurfaceAttempts < MAX_AUTO_RECOVERY_ATTEMPTS_PER_SURFACE &&
      totalSessionRecoveries < MAX_SESSION_AUTO_RECOVERIES

    if (!isAppInForeground) {
      if (!withinBudget) {
        stoppedSurfaces[surface] = true
      }
      return WebViewRecoveryAction.POSTPONE_UNTIL_FOREGROUND
    }

    if (withinBudget) {
      sessionAutoRecoveryCount.incrementAndGet()
      return WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK
    }
    stoppedSurfaces[surface] = true
    return WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI
  }

  fun shouldUseLightweightFallback(surface: WebViewSurface): Boolean {
    return (surfaceCrashCounts[surface] ?: 0) > 0
  }

  /**
   * Returns true once a surface has exhausted its crash recovery budget for the current app
   * session so navigating away and returning never respawns another failing WebView renderer.
   */
  fun isSurfaceStopped(surface: WebViewSurface): Boolean {
    if (stoppedSurfaces[surface] == true) return true
    val surfaceCrashes = surfaceCrashCounts[surface] ?: 0
    if (surfaceCrashes > MAX_AUTO_RECOVERY_ATTEMPTS_PER_SURFACE) return true
    if (sessionAutoRecoveryCount.get() >= MAX_SESSION_AUTO_RECOVERIES && surfaceCrashes > 0) return true
    return false
  }

  /**
   * Returns true when this surface should avoid instantiating Chromium [WebView] altogether and
   * render the pure Jetpack Compose native engine instead (either after exhausting renderer
   * recovery or inside virtualized/cloud emulators where Chromium renderers crash with code -1).
   */
  fun shouldUseNativeComposeEngine(surface: WebViewSurface): Boolean {
    return isSurfaceStopped(surface) || shouldAvoidHeavyExternalWebView()
  }

  /**
   * Returns true on virtualized Android emulators where loading Chromium WebViews
   * risks `aw_browser_terminator.cc` `code -1` renderer crashes.
   */
  fun shouldAvoidHeavyExternalWebView(): Boolean {
    return isVirtualizedEmulatorEnvironment()
  }

  @Synchronized
  fun resetSurfaceCrashState(surface: WebViewSurface) {
    surfaceCrashCounts.remove(surface)
    stoppedSurfaces.remove(surface)
  }

  @Synchronized
  fun resetAllForTesting() {
    surfaceCrashCounts.clear()
    stoppedSurfaces.clear()
    sessionAutoRecoveryCount.set(0)
    destroyedWebViews.clear()
  }

  /**
   * Returns true if the URL belongs to known third-party ad networks or heavy telemetry/tracker
   * scripts that bloat WebView renderer memory and trigger renderer crashes without providing
   * market/chart functionality.
   */
  fun shouldBlockAdOrTrackerUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val low = url.lowercase()
    val host = try {
      Uri.parse(low).host.orEmpty()
    } catch (_: Throwable) {
      ""
    }
    // Never block core financial/auth origins
    if (host.endsWith("chartink.com") ||
      host.endsWith("tradingview.com") ||
      host.endsWith("dhan.co") ||
      host.endsWith("screener.in") ||
      host.endsWith("scanx.trade") ||
      host.endsWith("accounts.google.com")
    ) {
      return false
    }
    return blockedAdTrackerDomains.any { domain ->
      host == domain || host.endsWith(".$domain") || low.contains(domain)
    }
  }

  fun emptyNoContentResponse(): WebResourceResponse {
    return WebResourceResponse(
      "text/plain",
      "UTF-8",
      204,
      "No Content",
      mapOf("Cache-Control" to "no-store"),
      ByteArrayInputStream(ByteArray(0))
    )
  }

  /**
   * Configures WebView renderer priority and resource/sandbox hygiene WITHOUT forcing
   * `View.LAYER_TYPE_SOFTWARE` (which allocates massive per-frame CPU bitmaps and causes
   * frequent compositor/renderer crashes on high-DPI emulator views).
   */
  fun applyStableWebViewConfig(webView: WebView) {
    try {
      // Ensure system/hardware compositor path is used cleanly (never force CPU bitmap layer)
      if (webView.layerType != View.LAYER_TYPE_NONE) {
        webView.setLayerType(View.LAYER_TYPE_NONE, null)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // Prevent Android from waiving renderer importance when modals/dialogs overlay the WebView
        webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
      }
      webView.settings.apply {
        setGeolocationEnabled(false)
        mediaPlaybackRequiresUserGesture = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
      }
    } catch (_: Throwable) {
    }
  }

  fun isWebViewDestroyed(webView: WebView?): Boolean {
    return webView == null || destroyedWebViews.contains(webView)
  }

  fun evaluateJavascriptSafe(
    webView: WebView?,
    script: String,
    resultCallback: ((String?) -> Unit)? = null
  ) {
    if (webView == null || destroyedWebViews.contains(webView)) return
    try {
      webView.evaluateJavascript(script) { res -> resultCallback?.invoke(res) }
    } catch (_: Throwable) {
    }
  }

  fun setPausedSafe(webView: WebView?, paused: Boolean, pauseJsTimers: Boolean = false) {
    if (webView == null || destroyedWebViews.contains(webView)) return
    try {
      if (paused) {
        webView.onPause()
        if (pauseJsTimers) {
          webView.pauseTimers()
        }
      } else {
        webView.resumeTimers()
        webView.onResume()
      }
    } catch (_: Throwable) {
    }
  }

  /**
   * Cleanly detaches and destroys a WebView idempotently. When [isRendererAlreadyDead] is true
   * (e.g., from `onRenderProcessGone`), skips IPC calls (`stopLoading`, `onPause`, `clearHistory`)
   * on the terminated renderer and immediately detaches + destroys the WebView wrapper.
   */
  fun destroyWebViewSafely(webView: WebView?, isRendererAlreadyDead: Boolean = false) {
    if (webView == null) return
    if (!destroyedWebViews.add(webView)) return
    try {
      if (!isRendererAlreadyDead) {
        webView.stopLoading()
        webView.onPause()
        webView.clearHistory()
      }
      webView.webChromeClient = null
      webView.webViewClient = WebViewClient()
      (webView.parent as? ViewGroup)?.removeView(webView)
      webView.removeAllViews()
      webView.destroy()
    } catch (_: Throwable) {
    }
  }
}
