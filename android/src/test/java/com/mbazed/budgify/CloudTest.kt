package com.mbazed.budgify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTest {
    @Test fun separateOwnerStoresAndLegacyGuest() {
        val a = java.util.UUID.randomUUID().toString()
        val b = java.util.UUID.randomUUID().toString()
        assertEquals("budgify.db", AccountScope(a, a).database)
        assertEquals("sms_import", AccountScope(a, a).imports)
        assertEquals("budgify.db", AccountScope(null, null).database)
        assertFalse(AccountScope(b, a).database == AccountScope(a, a).database)
        assertFalse(AccountScope(a, null).imports == AccountScope(null, null).imports)
        assertFalse(AccountScope(a, null).database == AccountScope(b, null).database)
    }
    @Test fun linkedLedgerLocksWithoutSessionButGuestStaysAvailable() {
        assertFalse(shouldLockLocalLedger(null, false))
        assertFalse(shouldLockLocalLedger(" ", false))
        assertFalse(shouldLockLocalLedger("owner", true))
        assertTrue(shouldLockLocalLedger("owner", false))
    }

    @Test fun refreshOnlyWhenMissingOrNearExpiry() {
        val now = 1_700_000_000L
        assertTrue(sessionNeedsRefresh(null, now + 3600, now))
        assertTrue(sessionNeedsRefresh("", now + 3600, now))
        assertTrue(sessionNeedsRefresh("token", null, now))
        assertTrue(sessionNeedsRefresh("token", 0L, now))
        assertTrue(sessionNeedsRefresh("token", now - 10, now))
        assertTrue(sessionNeedsRefresh("token", now + 120, now))
        assertFalse(sessionNeedsRefresh("token", now + 121, now))
        assertFalse(sessionNeedsRefresh("token", now + 3600, now))
    }

    @Test fun resolvesExpiryFromExpiresAtOrExpiresIn() {
        val now = 1_700_000_000L
        assertEquals(1_700_003_600L, resolveSessionExpiry(1_700_003_600L, 60L, now))
        assertEquals(1_700_003_600L, resolveSessionExpiry(null, 3600L, now))
        assertEquals(1_700_003_600L, resolveSessionExpiry(0L, 3600L, now))
        assertNull(resolveSessionExpiry(null, null, now))
        assertNull(resolveSessionExpiry(0L, 0L, now))
    }

    @Test fun serializesAndExtractsUnlockHintsFromUserMetadata() {
        val meta = buildUnlockHintsMetadata(UnlockHintsProfile("  Rahul Sharma  ", "15/08/1995", "xx4321"))
        val user = org.json.JSONObject().put("user_metadata", meta)
        val roundTrip = extractUnlockHintsFromUser(user)
        assertEquals(UnlockHintsProfile("Rahul Sharma", "15081995", "4321"), roundTrip)

        val clearedUser = org.json.JSONObject().put("user_metadata", buildUnlockHintsMetadata(null))
        assertNull(extractUnlockHintsFromUser(clearedUser))
        assertNull(extractUnlockHintsFromUser(null))
    }
}
