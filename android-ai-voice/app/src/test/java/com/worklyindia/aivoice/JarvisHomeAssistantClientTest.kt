package com.worklyindia.aivoice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisHomeAssistantClientTest {
    @Test
    fun acceptsHttpsAndPrivateLanHttpOnly() {
        assertEquals("https", JarvisHomeAssistantClient.validateBaseEndpoint("https://ha.example.com").scheme)
        assertEquals("http", JarvisHomeAssistantClient.validateBaseEndpoint("http://192.168.1.20:8123").scheme)
        assertEquals("http", JarvisHomeAssistantClient.validateBaseEndpoint("http://homeassistant.local:8123").scheme)
    }

    @Test
    fun rejectsPublicPlainHttpAndCredentialBearingEndpoint() {
        assertThrows(IllegalArgumentException::class.java) {
            JarvisHomeAssistantClient.validateBaseEndpoint("http://ha.example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            JarvisHomeAssistantClient.validateBaseEndpoint("https://user:pass@ha.example.com")
        }
    }

    @Test
    fun rejectsServiceOutsideExplicitAllowListBeforeNetworkAccess() {
        var networkOpened = false
        val client = JarvisHomeAssistantClient(
            baseEndpoint = "https://ha.example.com",
            accessToken = { "test-token" },
            allowedServices = setOf("light.turn_on"),
            confirmSensitiveWrite = { _, _, _ -> true },
            connectionFactory = {
                networkOpened = true
                throw AssertionError("Network must not be opened for a disallowed service.")
            }
        )
        assertThrows(IllegalArgumentException::class.java) {
            client.callService("switch", "turn_on", JSONObject().put("entity_id", "switch.test"))
        }
        assertFalse(networkOpened)
    }

    @Test
    fun sensitiveWriteRequiresConfirmation() {
        var networkOpened = false
        val client = JarvisHomeAssistantClient(
            baseEndpoint = "https://ha.example.com",
            accessToken = { "test-token" },
            allowedServices = setOf("lock.unlock"),
            confirmSensitiveWrite = { _, _, _ -> false },
            connectionFactory = {
                networkOpened = true
                throw AssertionError("Network must not be opened before confirmation.")
            }
        )
        assertThrows(IllegalArgumentException::class.java) {
            client.callService("lock", "unlock", JSONObject().put("entity_id", "lock.front_door"))
        }
        assertFalse(networkOpened)
    }

    @Test
    fun sensitiveWriteConfirmationIsRequiredOnlyForSensitiveDomains() {
        var asked = false
        val client = JarvisHomeAssistantClient(
            baseEndpoint = "https://ha.example.com",
            accessToken = { null },
            allowedServices = setOf("light.turn_on"),
            confirmSensitiveWrite = { _, _, _ -> asked = true; true },
            connectionFactory = { throw AssertionError("Missing token must stop before network.") }
        )
        assertThrows(IllegalArgumentException::class.java) {
            client.callService("light", "turn_on", JSONObject().put("entity_id", "light.office"))
        }
        assertFalse(asked)
    }
}
