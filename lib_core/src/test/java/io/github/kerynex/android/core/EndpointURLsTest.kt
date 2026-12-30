package io.github.kerynex.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EndpointURLsTest {
  @Test
  fun featuresDependOnServerResponse() {
    assertEquals(ServiceFeatures(), ServiceFeatures.fromHeaders(emptyMap()))
    val headers = mapOf("kerynex-disabled-features" to listOf(" media, PUSH", "unknown"))
    assertEquals(ServiceFeatures(media = false, push = false), ServiceFeatures.fromHeaders(headers))
  }

  @Test
  fun defaultServiceAndTransportBoundaries() {
    val defaultApi = "https://kerynex.codectn.com"
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.gatewayFor("https://example.org", "wss://kerynex.codectn.com/ws")
    }
    assertEquals(true, EndpointURLs.isDefaultService("$defaultApi:443/"))
    assertEquals(false, EndpointURLs.isDefaultService("$defaultApi.example.org"))
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.gatewayFor(defaultApi, "wss://elsewhere.example.org/ws")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.gatewayFor("https://example.org", "ws://example.org/ws")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.normalizeApiBaseURL("https://user@example.org")
    }
  }

  @Test
  fun `normalizes api base url by trimming whitespace and trailing slash`() {
    assertEquals(
      "https://api.example.com/v1",
      EndpointURLs.normalizeApiBaseURL("  https://api.example.com/v1/  ")
    )
  }

  @Test
  fun `derives websocket url from http and https api base urls`() {
    assertEquals(
      "wss://api.example.com/ws",
      EndpointURLs.deriveWsURL("https://api.example.com")
    )
    assertEquals(
      "ws://10.0.2.2:8080/api/ws",
      EndpointURLs.deriveWsURL("http://10.0.2.2:8080/api/")
    )
  }

  @Test
  fun `normalizes discovered websocket url`() {
    assertEquals(
      "wss://api.example.com/ws",
      EndpointURLs.normalizeWsURL(" wss://api.example.com/ws/ ")
    )
  }

  @Test
  fun `rejects invalid api and websocket urls`() {
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.normalizeApiBaseURL("ftp://api.example.com")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.normalizeApiBaseURL("https:///missing-host")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.normalizeApiBaseURL("https://api.example.com?debug=true")
    }
    assertThrows(IllegalArgumentException::class.java) {
      EndpointURLs.normalizeWsURL("https://api.example.com/ws")
    }
  }
}
