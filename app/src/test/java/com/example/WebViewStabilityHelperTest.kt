package com.example

import com.example.util.WebViewRecoveryAction
import com.example.util.WebViewStabilityHelper
import com.example.util.WebViewSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebViewStabilityHelperTest {

  @Before
  fun setUp() {
    WebViewStabilityHelper.resetAllForTesting()
  }

  @Test
  fun evaluateCrashRecovery_foregroundWithinBudget_recreatesWithLightweightFallback() {
    assertEquals(
      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK,
      WebViewStabilityHelper.evaluateCrashRecovery(currentAttempts = 0, isAppInForeground = true)
    )
    assertEquals(
      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI,
      WebViewStabilityHelper.evaluateCrashRecovery(currentAttempts = 1, isAppInForeground = true)
    )
  }

  @Test
  fun evaluateCrashRecovery_backgrounded_postponesUntilForeground() {
    assertEquals(
      WebViewRecoveryAction.POSTPONE_UNTIL_FOREGROUND,
      WebViewStabilityHelper.evaluateCrashRecovery(currentAttempts = 0, isAppInForeground = false)
    )
    assertEquals(
      WebViewRecoveryAction.POSTPONE_UNTIL_FOREGROUND,
      WebViewStabilityHelper.evaluateCrashRecovery(currentAttempts = 5, isAppInForeground = false)
    )
  }

  @Test
  fun recordSurfaceCrash_persistsAcrossScreensAndCapsSessionRecoveries() {
    assertFalse(WebViewStabilityHelper.shouldUseLightweightFallback(WebViewSurface.CHARTINK_SCREENER))
    assertFalse(WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER))

    // First crash triggers lightweight fallback
    assertEquals(
      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.CHARTINK_SCREENER, isAppInForeground = true)
    )
    assertTrue(WebViewStabilityHelper.shouldUseLightweightFallback(WebViewSurface.CHARTINK_SCREENER))
    assertFalse(WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER))

    // Second crash on same surface shows native fallback UI (stops respawn loop across recompositions)
    assertEquals(
      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.CHARTINK_SCREENER, isAppInForeground = true)
    )
    assertTrue(WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER))
    assertTrue(WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER))

    // Third crash continues returning SHOW_NATIVE_FALLBACK_UI
    assertEquals(
      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.CHARTINK_SCREENER, isAppInForeground = true)
    )

    // Explicit reset clears fallback & stopped flags for that surface
    WebViewStabilityHelper.resetSurfaceCrashState(WebViewSurface.CHARTINK_SCREENER)
    assertFalse(WebViewStabilityHelper.shouldUseLightweightFallback(WebViewSurface.CHARTINK_SCREENER))
    assertFalse(WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.CHARTINK_SCREENER))
  }

  @Test
  fun sessionCrashBudget_capsTotalRecoveriesAcrossAllSurfaces() {
    assertEquals(
      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.CHARTINK_SCREENER, isAppInForeground = true)
    )
    assertEquals(
      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.TRADINGVIEW_CHART, isAppInForeground = true)
    )
    // Budget MAX_SESSION_AUTO_RECOVERIES (2) is now exhausted -> third surface goes straight to native fallback
    assertEquals(
      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.LIVE_WIDGET, isAppInForeground = true)
    )
    assertTrue(WebViewStabilityHelper.isSurfaceStopped(WebViewSurface.LIVE_WIDGET))
  }

  @Test
  fun shouldBlockAdOrTrackerUrl_blocksAdHostsAndPreservesMarketHosts() {
    assertTrue(WebViewStabilityHelper.shouldBlockAdOrTrackerUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
    assertTrue(WebViewStabilityHelper.shouldBlockAdOrTrackerUrl("https://www.googletagmanager.com/gtag/js?id=G-123"))
    assertFalse(WebViewStabilityHelper.shouldBlockAdOrTrackerUrl("https://chartink.com/dashboard/488230"))
    assertFalse(WebViewStabilityHelper.shouldBlockAdOrTrackerUrl("https://in.tradingview.com/chart/?symbol=NSE%3ARELIANCE"))
    assertFalse(WebViewStabilityHelper.shouldBlockAdOrTrackerUrl("https://s3.tradingview.com/tv.js"))
    assertFalse(WebViewStabilityHelper.shouldBlockAdOrTrackerUrl("https://tv.dhan.co/"))
  }

  @Test
  fun destroyAndSafeHelpers_nullInput_doNotThrow() {
    assertTrue(WebViewStabilityHelper.isWebViewDestroyed(null))
    WebViewStabilityHelper.evaluateJavascriptSafe(null, "window.test()")
    WebViewStabilityHelper.setPausedSafe(null, paused = true)
    WebViewStabilityHelper.setPausedSafe(null, paused = false)
    WebViewStabilityHelper.destroyWebViewSafely(null)
    WebViewStabilityHelper.destroyWebViewSafely(null, isRendererAlreadyDead = true)
  }

  @Test
  fun isVirtualizedEmulatorEnvironment_executesSafelyWithoutException() {
    // Must cleanly inspect Build fields, system properties, and qemu device nodes without throwing
    WebViewStabilityHelper.isVirtualizedEmulatorEnvironment()
    WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()
  }

  @Test
  fun chartinkScreener_switchesToNativeEngineOnEmulatorOrExhaustedCrashBudget() {
    val expectEmulatorNative = WebViewStabilityHelper.shouldAvoidHeavyExternalWebView()
    assertEquals(
      expectEmulatorNative,
      WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER)
    )

    // First crash uses lightweight recovery (still native if emulator)
    assertEquals(
      WebViewRecoveryAction.RECREATE_WITH_LIGHTWEIGHT_FALLBACK,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.CHARTINK_SCREENER, isAppInForeground = true)
    )
    assertEquals(
      expectEmulatorNative,
      WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER)
    )

    // Second crash exhausts budget and always falls back to native Compose engine
    assertEquals(
      WebViewRecoveryAction.SHOW_NATIVE_FALLBACK_UI,
      WebViewStabilityHelper.recordSurfaceCrash(WebViewSurface.CHARTINK_SCREENER, isAppInForeground = true)
    )
    assertTrue(WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER))

    // Resetting crash state restores baseline decision
    WebViewStabilityHelper.resetSurfaceCrashState(WebViewSurface.CHARTINK_SCREENER)
    assertEquals(
      expectEmulatorNative,
      WebViewStabilityHelper.shouldUseNativeComposeEngine(WebViewSurface.CHARTINK_SCREENER)
    )
  }
}
