package com.drdisagree.teledrive.core.sharing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelCredentialsTest {
    @Test
    fun acceptsConnectorTokenWithoutShellSyntax() {
        assertTrue(TunnelCredentials.validToken("eyJhIjoi" + "A".repeat(64) + "=="))
    }

    @Test
    fun rejectsCommandsWhitespaceAndShellMetacharacters() {
        val token = "a".repeat(64)
        assertFalse(TunnelCredentials.validToken("cloudflared tunnel run --token $token"))
        assertFalse(TunnelCredentials.validToken("$token;id"))
        assertFalse(TunnelCredentials.validToken("$token\n"))
        assertFalse(TunnelCredentials.validToken(""))
    }
}
