package com.drdisagree.teledrive.core.sharing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareRouteTest {
    @Test
    fun shortLinksAndLegacyDownloadsRemainValid() {
        val token = "0123456789abcdef0123456789abcdef"
        val route = ShareHttpServer.ROUTE
        assertEquals(token, route.matchEntire("/s/$token")?.groupValues?.get(1))
        assertEquals("", route.matchEntire("/s/$token")?.groupValues?.get(2))
        assertEquals("download", route.matchEntire("/s/$token/download")?.groupValues?.get(2))
        assertEquals("preview", route.matchEntire("/s/$token/preview")?.groupValues?.get(2))
        assertEquals("view", route.matchEntire("/s/$token/view")?.groupValues?.get(2))
        assertEquals("open", route.matchEntire("/s/$token/open")?.groupValues?.get(2))
        assertNull(route.matchEntire("/s/$token/unknown"))
        assertNull(route.matchEntire("/s/not-a-token"))
    }
}
