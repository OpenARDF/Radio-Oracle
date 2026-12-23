// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.Assert.*
import org.junit.Test

/** The dialog and transport tests exercise exactly the same local v1 endpoints. */
internal object WordPressTestSite {
    val token = "9".repeat(64)
    val organizerToken = "8".repeat(64)
    private val privateView = """{"api_version":1,"event":{"id":"lab","name":"Test event"},"complete":true,
        "snapshot_id":"p","retrieved_at":"2026-12-12T10:15:00Z","record_count":1,
        "entries":[{"registration_id":"a","order_ref":"family","revision":"r1","name":"Test Runner",
        "organizer":{"plate":"LAB-301","email":"check@example.invalid","extra_maps":"0","comments":"Lunch"}}]}"""
    private val listing = """{"api_version":1,"events":[{"id":"lab","name":"Test event"}]}"""
    private val roster = """{"api_version":1,"event":{"id":"lab","name":"Test event"},"complete":true,
        "snapshot_id":"s","retrieved_at":"2026-12-12T10:15:00Z","record_count":0,"payment_counts":{},
        "unobserved_fields":[],"summary":{"orders":0,"entries":0,"participants":0,"races":{"80m":0},
        "radio_competitors":0,"foot_competitors":0,"missing_si":0,"review":0},"entries":[]}"""

    fun serve(organizerAllowed: () -> Boolean = { true }, test: (String, List<String>) -> Unit) {
        val paths = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.toString()
            paths.add(path)
            val private = path.endsWith("/organizer")
            val bytes = (when { path.endsWith("/events") -> listing; private -> privateView; else -> roster }).toByteArray()
            val bearer = exchange.requestHeaders.getFirst("Authorization")
            val valid = exchange.requestMethod == "GET" &&
                ((bearer == "Bearer $organizerToken" && (!private || organizerAllowed())) ||
                    (!private && bearer == "Bearer $token"))
            exchange.sendResponseHeaders(if (valid) 200 else 403, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val site = "http://127.0.0.1:" + server.address.port + "/club"
            test(site, paths)
        } finally {
            server.stop(0)
        }
    }
}

/** Exercise the actual HTTP headers and paths with a disposable loopback server. */
class DesktopWordPressClientTest {
    private val token = WordPressTestSite.token

    @Test
    fun usesOnlyTheEventRosterAndSupportsBothPermalinkStyles() {
        WordPressTestSite.serve { site, paths ->
            val expected = mutableListOf<String>()
            for (url in listOf("$site/", "$site/wp-json/radio-oracle/v1/events",
                "$site/index.php?rest_route=/radio-oracle/v1/events/lab/registrations")) {
                val client = DesktopWordPressClient(url, token)
                assertEquals("lab", client.load().event.id)
                val prefix = if (url.contains("wp-json")) "/club/wp-json" else "/club/index.php?rest_route="
                expected.add("$prefix/radio-oracle/v1/events")
                expected.add("$prefix/radio-oracle/v1/events/lab/registrations")
            }
            assertEquals(expected, paths)
        }
    }

    @Test
    fun acceptsTheOrganizersPinnedEventUrlWithoutRedirectingRosterReads() {
        WordPressTestSite.serve { site, paths ->
            val route = "/club/index.php?rest_route=/radio-oracle/v1/events"
            val client = DesktopWordPressClient("$site/index.php?rest_route=/radio-oracle/v1/events/lab/organizer", token)
            assertEquals("lab", client.test().id)
            assertEquals(listOf(route), paths)
        }
    }

    @Test
    fun rejectsUnsafeAddressesAndMalformedCredentialsBeforeSending() {
        for (bad in listOf("http://club.example", "http://127.0.0.1.example", "https://user:pass@club.example",
            "https://club.example/#secret", "https://club.example/?token=secret", "file:///tmp/fake",
            "https://club.example/index.php?rest_route=/radio-oracle/v1/events/../organizer")) {
            assertThrows(IllegalArgumentException::class.java) { DesktopWordPressClient(bad, token) }
        }
        assertThrows(IllegalArgumentException::class.java) { DesktopWordPressClient("https://club.example", "bad\ncredential") }
    }

    @Test
    fun deniesRedirectsAndSanitizesFailures() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var status = 302
        var leaked = false
        server.createContext("/") { exchange ->
            if (exchange.requestURI.path == "/elsewhere") leaked = true
            val body = "private $token".toByteArray()
            exchange.responseHeaders.add("Location", "/elsewhere")
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val client = DesktopWordPressClient("http://127.0.0.1:" + server.address.port, token)
            for (code in listOf(302, 401, 403, 502, 200)) {
                status = code
                val failure = assertThrows(WordPressFailure::class.java) { client.load() }
                assertFalse(failure.toString().contains(token))
                assertFalse(failure.toString().contains("private"))
                assertNull(failure.cause)
                assertEquals(code == 401 || code == 403, failure.denied)
            }
            assertFalse(leaked)
        } finally {
            server.stop(0)
        }
    }
}
