package com.example

import com.example.base.FirestoreEmulatorTestBase
import com.example.data.firebase.FirebaseTradingRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

@Ignore("Requires running Firebase emulator daemon")
class FirebaseTradingRepositoryRuleTest : FirestoreEmulatorTestBase() {

  @Test
  fun testUserProfile_createAndRead() = runBlocking {
    val uid = signInTestUser("trader_alice@example.com")
    val repo = FirebaseTradingRepository(firestore)

    withTimeout(10000L) {
      repo.saveUserProfile(
        displayName = "Alice Trader",
        email = "trader_alice@example.com",
        selectedDashboardId = "488230",
        refreshIntervalSec = 30
      )
    }

    val profile = withTimeout(10000L) {
      repo.observeUserProfile().first { it != null }
    }

    assertNotNull(profile)
    assertEquals(uid, profile?.userId)
    assertEquals("Alice Trader", profile?.displayName)
    assertEquals("488230", profile?.selectedDashboardId)
  }

  @Test
  fun testWatchlist_addAndRemove() = runBlocking {
    signInTestUser("trader_bob@example.com")
    val repo = FirebaseTradingRepository(firestore)

    withTimeout(10000L) {
      repo.addToWatchlist(
        symbol = "RELIANCE",
        companyName = "Reliance Industries Ltd",
        exchange = "NSE",
        notes = "Consolidation breakout target 3100"
      )
    }

    val list = withTimeout(10000L) {
      repo.observeWatchlist().first { it.isNotEmpty() }
    }

    assertEquals(1, list.size)
    assertEquals("RELIANCE", list[0].symbol)
    assertEquals("Reliance Industries Ltd", list[0].companyName)

    withTimeout(10000L) {
      repo.removeFromWatchlist("RELIANCE")
    }

    val afterRemove = withTimeout(10000L) {
      repo.observeWatchlist().first { it.isEmpty() }
    }
    assertTrue(afterRemove.isEmpty())
  }
}
