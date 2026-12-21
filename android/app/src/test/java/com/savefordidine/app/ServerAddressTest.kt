package com.savefordidine.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {
    @Test
    fun typedOnAPhone() {
        for (typed in listOf("example.org", " Example.org/ ", "https://example.org/some/page?x=1", "HTTPS://example.org")) {
            assertEquals(typed, "https://example.org", serverAddress(typed, debug = false))
        }
        assertEquals("https://example.org:8443", serverAddress("example.org:8443", debug = false))
    }

    @Test
    fun refused() {
        for (typed in listOf("", "http://example.org", "http://localhost:8095", "ftp://a.org", "me@example.org", "a b")) {
            assertNull(typed, serverAddress(typed, debug = false))
        }
    }

    @Test
    fun onlyTheDebugBuildAcceptsTheDevelopmentStack() {
        assertEquals("http://localhost:8095", serverAddress("http://localhost:8095", debug = true))
        assertNull(serverAddress("http://example.org", debug = true))
    }
}
