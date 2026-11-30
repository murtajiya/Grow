package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.auth.ScreenerPlatform
import com.example.data.auth.SeparatedPlatformAuthManager
import com.example.data.local.MarketDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.network.ChartinkProNetworkClient
import com.example.data.remote.NetworkModule
import com.example.data.repository.MarketRepository
import com.example.ui.viewmodel.ChartinkViewModel
import com.example.ui.viewmodel.ScreenerViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SeparatedPlatformLoginAndSyncTest {

  private lateinit var context: Context
  private var testDb: MarketDatabase? = null

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("separated_platform_auth_prefs", Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences("chartink_last_symbol_prefs", Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences("chartink_atlas_customizations_v1", Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences("chartink_atlas_live_cache_v1", Context.MODE_PRIVATE)
      .edit().clear().commit()
  }

  @After
  fun tearDown() {
    testDb?.close()
    testDb = null
  }

  @Test
  fun cloudSyncToggles_areStrictlySeparatedPerPlatformAndPersisted() {
    val manager = SeparatedPlatformAuthManager(context)
    assertTrue(manager.state.value.isChartinkCloudSyncEnabled)
    assertTrue(manager.state.value.isGrowCloudSyncEnabled)

    // Disable Chartink cloud sync -> Grow must stay enabled
    manager.setCloudSyncEnabled(ScreenerPlatform.CHARTINK, false)
    assertFalse(manager.state.value.isChartinkCloudSyncEnabled)
    assertTrue(manager.state.value.isGrowCloudSyncEnabled)

    // Re-create manager to verify SharedPreferences persistence
    val reloaded = SeparatedPlatformAuthManager(context)
    assertFalse(reloaded.state.value.isChartinkCloudSyncEnabled)
    assertTrue(reloaded.state.value.isGrowCloudSyncEnabled)

    // Toggle Grow off and Chartink back on -> Chartink stays on, Grow stays off
    reloaded.setCloudSyncEnabled(ScreenerPlatform.CHARTINK, true)
    reloaded.setCloudSyncEnabled(ScreenerPlatform.GROW, false)
    assertTrue(reloaded.state.value.isChartinkCloudSyncEnabled)
    assertFalse(reloaded.state.value.isGrowCloudSyncEnabled)
  }

  @Test
  fun websiteSessions_signOutOfOnePlatformLeavesOtherPlatformIntact() {
    val manager = SeparatedPlatformAuthManager(context)

    manager.markWebLoginSuccess(ScreenerPlatform.CHARTINK, "chartink-trader")
    manager.markWebLoginSuccess(ScreenerPlatform.GROW, "groww-investor")
    assertTrue(manager.state.value.isChartinkWebLoggedIn)
    assertTrue(manager.state.value.isGrowWebLoggedIn)
    assertEquals("chartink-trader", manager.state.value.chartinkWebAccountLabel)
    assertEquals("groww-investor", manager.state.value.growWebAccountLabel)

    // Sign out of Chartink website only -> Grow website session must stay active
    manager.signOutWebSessionOnly(ScreenerPlatform.CHARTINK)
    assertFalse(manager.state.value.isChartinkWebLoggedIn)
    assertEquals("", manager.state.value.chartinkWebAccountLabel)
    assertTrue(manager.state.value.isGrowWebLoggedIn)
    assertEquals("groww-investor", manager.state.value.growWebAccountLabel)

    // Re-login Chartink and sign out of Grow website only -> Chartink must stay active
    manager.markWebLoginSuccess(ScreenerPlatform.CHARTINK, "chartink-pro")
    manager.signOutWebSessionOnly(ScreenerPlatform.GROW)
    assertTrue(manager.state.value.isChartinkWebLoggedIn)
    assertEquals("chartink-pro", manager.state.value.chartinkWebAccountLabel)
    assertFalse(manager.state.value.isGrowWebLoggedIn)
    assertEquals("", manager.state.value.growWebAccountLabel)
  }

  @Test
  fun authCookieAndPostLoginUrlDetectors_recognizeChartinkAndGrowSeparately() {
    assertTrue(
      SeparatedPlatformAuthManager.hasAuthSessionCookie(
        rawCookies = "XSRF-TOKEN=abc; chartink_session=xyz123; remember_web_59ba36addc=tok",
        platform = ScreenerPlatform.CHARTINK
      )
    )
    assertFalse(
      SeparatedPlatformAuthManager.hasAuthSessionCookie(
        rawCookies = "XSRF-TOKEN=abc; theme=dark",
        platform = ScreenerPlatform.CHARTINK
      )
    )
    assertTrue(
      SeparatedPlatformAuthManager.hasAuthSessionCookie(
        rawCookies = "_groww_session=abc987; locale=en",
        platform = ScreenerPlatform.GROW
      )
    )
    assertFalse(
      SeparatedPlatformAuthManager.hasAuthSessionCookie(
        rawCookies = "locale=en; ab_bucket=2",
        platform = ScreenerPlatform.GROW
      )
    )

    assertTrue(SeparatedPlatformAuthManager.isChartinkPostLoginUrl("https://chartink.com/dashboard/488230"))
    assertFalse(SeparatedPlatformAuthManager.isChartinkPostLoginUrl("https://chartink.com/login"))
    assertFalse(SeparatedPlatformAuthManager.isChartinkPostLoginUrl("https://groww.in/stocks"))

    assertTrue(SeparatedPlatformAuthManager.isGrowPostLoginUrl("https://groww.in/stocks/user/explore"))
    assertFalse(SeparatedPlatformAuthManager.isGrowPostLoginUrl("https://groww.in/login"))
    assertFalse(SeparatedPlatformAuthManager.isGrowPostLoginUrl("https://chartink.com/dashboard/488230"))
  }

  @Test
  fun chartinkNetworkClient_syncAndClearWebSessionCookies_doesNotThrow() {
    val client = ChartinkProNetworkClient()
    client.syncWebSessionCookies("XSRF-TOKEN=token123; chartink_session=sess456; remember_web_1=abc")
    client.clearWebSessionCookies()
    // Empty or malformed cookie headers should be safely ignored
    client.syncWebSessionCookies(null)
    client.syncWebSessionCookies("   ")
    client.syncWebSessionCookies("malformed_without_equals")
  }

  @Test
  fun chartinkSettingsBackupAndRestore_roundTripsRefreshDefaultScannerAndRejectsGrowPayload() {
    val vm = ChartinkViewModel()
    vm.attachContext(context)

    vm.setRefreshIntervalSec(45)
    assertEquals(45, vm.refreshIntervalSec.value)

    val baselineScanner = vm.currentDashboard.value?.scanners?.firstOrNull()
    requireNotNull(baselineScanner)
    val editedScanner = baselineScanner.copy(
      title = "QOQ Custom Momentum",
      chartinkQuery = "( {cash} ( latest close > latest sma( close, 20 ) ) )"
    )
    vm.saveCustomizedScanner(editedScanner, setAsDefault = true)
    vm.toggleWatchlist("TCS")

    val backupJson = vm.exportChartinkSettingsJson()
    assertTrue(backupJson.contains("\"platform\":\"CHARTINK\""))
    assertTrue(backupJson.contains("\"refreshIntervalSec\":45"))
    assertTrue(backupJson.contains("QOQ Custom Momentum"))

    // Reset local state and restore from exported JSON
    vm.setRefreshIntervalSec(10)
    assertEquals(10, vm.refreshIntervalSec.value)

    val restoreResult = vm.importChartinkSettingsJson(backupJson)
    assertTrue(restoreResult.isSuccess)
    assertEquals(45, vm.refreshIntervalSec.value)
    assertEquals(editedScanner.id, vm.defaultScreenerId.value)
    assertTrue(vm.watchlistSymbols.value.contains("TCS"))

    // Reject a Grow backup JSON in Chartink importer
    val wrongPlatform = vm.importChartinkSettingsJson("""{"platform":"GROW","isDarkTheme":false}""")
    assertTrue(wrongPlatform.isFailure)
    assertTrue(wrongPlatform.exceptionOrNull()?.message?.contains("GROW") == true)
  }

  @Test
  fun growSettingsBackupAndRestore_roundTripsThemeAndRejectsChartinkPayload() {
    val db = Room.inMemoryDatabaseBuilder(context, MarketDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    testDb = db
    val marketRepo = MarketRepository(
      api = NetworkModule.yahooFinanceApi,
      dao = db.stockSnapshotDao(),
      offlineCacheDao = db.offlineCacheDao()
    )
    val prefsRepo = UserPreferencesRepository(context)
    val vm = ScreenerViewModel(
      marketRepository = marketRepo,
      prefsRepository = prefsRepo
    )

    val exported = vm.exportGrowSettingsJson(isDarkTheme = false)
    assertTrue(exported.contains("\"platform\":\"GROW\""))
    assertTrue(exported.contains("\"isDarkTheme\":false"))

    var appliedDarkTheme: Boolean? = null
    val restoreResult = vm.importGrowSettingsJson(exported) { nextDark ->
      appliedDarkTheme = nextDark
    }
    assertTrue(restoreResult.isSuccess)
    assertEquals(false, appliedDarkTheme)

    // Reject a Chartink backup JSON in Grow importer
    val wrongPlatform = vm.importGrowSettingsJson("""{"platform":"CHARTINK","refreshIntervalSec":15}""")
    assertTrue(wrongPlatform.isFailure)
    assertTrue(wrongPlatform.exceptionOrNull()?.message?.contains("CHARTINK") == true)
  }
}
