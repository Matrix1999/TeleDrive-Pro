package com.drdisagree.teledrive.core.sharing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareStartupTest {
    @Test
    fun transientFailuresRemainEligibleForAutomaticReconnect() {
        listOf(ShareServerService.STOPPED, ShareServerService.NOT_READY,
            ShareServerService.LAUNCH_FAILED, ShareServerService.BIND_FAILED).forEach {
            assertTrue(ShareServerService.canRetryStartup(it))
        }
    }

    @Test
    fun activeTransitionsAndConfigurationFailuresAreNotRetried() {
        listOf(ShareServerService.RUNNING, ShareServerService.STARTING,
            ShareServerService.STOPPING, "Enter your Cloudflare connector token first.",
            "This APK is missing the native Cloudflare connector.").forEach {
            assertFalse(ShareServerService.canRetryStartup(it))
        }
    }
}
