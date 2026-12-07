package com.drdisagree.teledrive.core.accounts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountProfilesTest {
    private val other = "81e962d4-f0b0-4ced-ae5a-2a8c90cf8175"

    @Test fun acceptsOnlySafeProfileIds() {
        assertTrue(AccountProfiles.validId(AccountProfiles.PRIMARY))
        assertTrue(AccountProfiles.validId(other))
        assertFalse(AccountProfiles.validId("../other"))
        assertFalse(AccountProfiles.validId(""))
    }

    @Test fun staleWorkCannotRunUnderAnotherAccount() {
        assertTrue(ProfileRuntime.ownsWork("primary", emptySet()))
        assertFalse(ProfileRuntime.ownsWork(other, emptySet()))
        assertTrue(ProfileRuntime.ownsWork(other, setOf("teledrive-profile:$other")))
        assertFalse(ProfileRuntime.ownsWork("primary", setOf("teledrive-profile:$other")))
        assertFalse(ProfileRuntime.ownsWork(other, setOf("teledrive-profile:primary", "teledrive-profile:$other")))
    }
}
