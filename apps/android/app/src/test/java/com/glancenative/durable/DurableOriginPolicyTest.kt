// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import org.junit.Assert.*
import org.junit.Test

class DurableOriginPolicyTest {
    @Test fun `only canonical local HTTP origins with explicit unprivileged ports support the option`() {
        for (host in listOf("127.0.0.1", "localhost")) {
            for (port in listOf(1024, 4178, 52123, 65535)) {
                assertTrue(DurableOriginPolicy.supportsLocalPortChanges("http://$host:$port"))
            }
        }
        for (origin in listOf(null, "null", "http://127.0.0.1", "http://localhost", "https://127.0.0.1:52123",
            "http://127.0.0.1:1023", "http://127.0.0.1:65536", "http://127.0.0.1:052123", "http://127.0.0.1:0",
            "http://127.0.0.1:52123/", "http://127.0.0.1:52123?x=1", "http://127.0.0.1:52123#fragment",
            "http://user@127.0.0.1:52123", "http://LOCALHOST:52123", "HTTP://localhost:52123",
            "http://localhost.:52123", "http://sub.localhost:52123", "http://127.0.0.2:52123", "http://127.1:52123",
            "http://[::1]:52123", "http://2130706433:52123", "http://127.0.0.1:52123\n")) {
            assertFalse(DurableOriginPolicy.supportsLocalPortChanges(origin))
        }
    }

    @Test fun `safe classification distinguishes missing invalid changed and same host local port changes`() {
        val pin = "http://127.0.0.1:52123"
        assertEquals(DurableOriginKind.MISSING, DurableOriginPolicy.classify(null, pin))
        assertEquals(DurableOriginKind.INVALID, DurableOriginPolicy.classify("", pin))
        assertEquals(DurableOriginKind.INVALID, DurableOriginPolicy.classify("file://", pin))
        assertEquals(DurableOriginKind.MATCHED, DurableOriginPolicy.classify(pin, pin))
        assertEquals(DurableOriginKind.LOCAL_PORT_CHANGED, DurableOriginPolicy.classify("http://127.0.0.1:52124", pin))
        assertEquals(DurableOriginKind.CHANGED, DurableOriginPolicy.classify("http://localhost:52124", pin))
        assertEquals(DurableOriginKind.CHANGED, DurableOriginPolicy.classify("https://127.0.0.1:52124", pin))
        assertEquals(DurableOriginKind.CHANGED, DurableOriginPolicy.classify("null", pin))
        assertEquals(DurableOriginKind.UNBOUND, DurableOriginPolicy.classify("null", null))
    }

    @Test fun `port flexibility is off by default and never crosses host or scheme boundaries`() {
        val pin = "http://127.0.0.1:52123"
        val changedPort = "http://127.0.0.1:52124"
        assertFalse(DurableOriginPolicy.permits(changedPort, pin))
        assertTrue(DurableOriginPolicy.permits(changedPort, pin, true))
        assertFalse(DurableOriginPolicy.permits("http://localhost:52124", pin, true))
        assertFalse(DurableOriginPolicy.permits(changedPort, "http://localhost:52123", true))
        assertFalse(DurableOriginPolicy.permits("https://127.0.0.1:52124", pin, true))
        assertFalse(DurableOriginPolicy.permits(changedPort, "https://127.0.0.1:52123", true))
        assertFalse(DurableOriginPolicy.permits(changedPort, "null", true))
        assertFalse(DurableOriginPolicy.permits(changedPort, "http://127.0.0.1", true))
        assertFalse(DurableOriginPolicy.permits(null, pin, true))
        assertFalse(DurableOriginPolicy.permits("", pin, true))
    }

    @Test fun `ordinary exact origins and unbound first pairing keep their existing behavior`() {
        for (origin in listOf("null", "https://hub.example.invalid", "http://127.0.0.1:4178")) {
            assertTrue(DurableOriginPolicy.permits(origin, origin))
            assertTrue(DurableOriginPolicy.permits(origin, null))
            assertTrue(DurableOriginPolicy.permits(origin, null, true))
        }
        assertFalse(DurableOriginPolicy.permits("file://", null, true))
        assertFalse(DurableOriginPolicy.permits("*", null, true))
    }
}
