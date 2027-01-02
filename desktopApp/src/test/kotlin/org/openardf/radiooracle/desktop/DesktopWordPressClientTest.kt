// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.Assert.*
import org.junit.Test

/** The dialog and transport tests exercise exactly the same local v1 endpoints. */
internal object WordPressTestSite {
    val token = "9".repeat(64)
    val directorToken = "8".repeat(64)
    private val privateView = """{"api_version":1,"event":{"id":"lab","name":"Test event"},"complete":true,
        "snapshot_id":"p","retrieved_at":"2026-12-12T10:15:00Z","record_count":1,
        "entries":[{"registration_id":"a","order_ref":"family","revision":"r1","name":"Test Runner",
        "organizer":{"plate":"LAB-301","email":"check@example.invalid","extra_maps":"0","comments":"Lunch"}}]}"""
    private val listing = """{"api_version":1,"events":[{"id":"lab","name":"Test event"}]}"""
    private val roster = """{"api_version":1,"event":{"id":"lab","name":"Test event"},"complete":true,
        "snapshot_id":"s","retrieved_at":"2026-12-12T10:15:00Z","record_count":0,"payment_counts":{},
        "unobserved_fields":[],"summary":{"orders":0,"entries":0,"participants":0,"races":{"80m":0},
        "radio_competitors":0,"foot_competitors":0,"missing_si":0,"review":0},"entries":[]}"""

    // Personal devices see a changing list. Test both orders without changing any roster data.
    val multiple = """{"api_version":1,"events":[{"id":"other","name":"Winter"},{"id":"lab","name":"Test event"}]}"""
    fun serve(organizerAllowed: () -> Boolean = { true }, events: () -> String = { listing },
              extraMapsMissing: Boolean = false, test: (String, List<String>) -> Unit) {
        val paths = java.util.concurrent.CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.toString()
            paths.add(path)
            val private = path.endsWith("/organizer")
            // The store can omit a question entirely. A recorded zero must still display as zero.
            val details = if (extraMapsMissing) privateView.replace("\"extra_maps\":\"0\",", "") else privateView
            val bearer = exchange.requestHeaders.getFirst("Authorization")
            // Match the real plugin. The catalog reports the member's current permissions.
            val bytes = when {
                path.endsWith("/events") -> {
                    val level = if (bearer == "Bearer $directorToken" && organizerAllowed()) "organizer" else "registration"
                    events().dropLast(1) + ""","access_level":"$level"}"""
                }
                private -> details
                path.endsWith("/other/registrations") -> roster.replace("\"lab\"", "\"other\"")
                else -> roster
            }.toByteArray()
            val valid = exchange.requestMethod == "GET" &&
                ((bearer == "Bearer $directorToken" && (!private || organizerAllowed())) ||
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

/** Replay the same acceptance suite with either a temporary token or a club director.
 * Select the unique fixture by name only in this isolated lab, then pin its real ID. */
internal fun grayOwlRosterClient(token: String): DesktopWordPressClient {
    val port = System.getProperty("radiooracle.wordpressLabPort", "8787").toInt()
    require(port in 1..65535)
    val site = "http://127.0.0.1:$port"
    val client = DesktopWordPressClient(site, token)
    return try {
        check(client.test().name == "Gray Owl registration lab")
        client
    } catch (choice: WordPressFailure) {
        if (choice.choices.isEmpty()) throw choice
        check(choice.choices.size == 3)
        val event = choice.choices.single { it.name == "Gray Owl registration lab" }
        DesktopWordPressClient(site, token, event.id)
    }
}

/** Exercise the actual HTTP headers and paths with a disposable loopback server. */
class DesktopWordPressClientTest {
    private val token = WordPressTestSite.token

    @Test
    fun restrictedAccessExplainsWhoCanChangeItBeforeShowingAnEventPicker() {
        // The current permission is known at discovery, even for a club-wide device.
        WordPressTestSite.serve(events = { WordPressTestSite.multiple }) { site, paths ->
            val error = assertThrows(WordPressFailure::class.java) { DesktopWordPressClient(site, token).organizer() }
            assertTrue(error.denied)
            assertTrue(error.choices.isEmpty())
            assertTrue(error.message.orEmpty().contains("Authorized Users"))
            val reason = error.message.orEmpty()
            assertTrue(reason.contains("You can still build competitor lists"))
            assertTrue(reason.contains("website administrator"))
            assertTrue(reason.contains("Include personal information"))
            assertTrue(reason.contains("Club-wide access settings"))
            assertTrue(reason.contains("Load check-in"))
            assertFalse(reason.contains("private", ignoreCase = true))
            assertTrue(paths.single().endsWith("/events"))
        }
    }

    @Test
    fun deniedTokenDoesNotPromiseRegistrationAccess() {
        WordPressTestSite.serve { site, paths ->
            // A rejected catalog never confirms even registration-only access.
            val rejected = "7".repeat(64)
            val error = assertThrows(WordPressFailure::class.java) { DesktopWordPressClient(site, rejected).organizer() }
            val reason = error.message.orEmpty()
            assertTrue(error.denied)
            assertTrue(reason.contains("Registration token") && reason.contains("website administrator"))
            assertTrue(reason.contains("Load check-in"))
            assertFalse(reason.contains("still build") || reason.contains(rejected))
            assertTrue(paths.single().endsWith("/events"))
        }
    }

    @Test
    fun linkedOrganizerAutomaticallySelectsTheOnlyMatchingEvent() {
        WordPressTestSite.serve(events = { WordPressTestSite.multiple }) { site, paths ->
            val client = DesktopWordPressClient(site, WordPressTestSite.directorToken)
            assertEquals("lab", client.organizer(setOf("lab")).event.id)
            assertTrue(paths.last().endsWith("/lab/organizer"))
            assertThrows(WordPressFailure::class.java) { client.organizer(setOf("other")) }
            assertTrue(paths.last().endsWith("/events"))
        }
    }

    @Test
    fun oneRegistrationTokenFollowsTheMembersCurrentPermission() {
        val allowed = java.util.concurrent.atomic.AtomicBoolean(true)
        WordPressTestSite.serve(allowed::get) { site, paths ->
            val client = DesktopWordPressClient(site, WordPressTestSite.directorToken)
            assertEquals("lab", client.test().id)
            assertEquals("lab", client.load().event.id)
            assertFalse(paths.any { it.endsWith("/organizer") })
            assertEquals("lab", client.organizer().event.id)
            allowed.set(false)
            assertTrue(assertThrows(WordPressFailure::class.java) { client.organizer() }.denied)
            assertEquals("lab", client.load().event.id)
            assertEquals(1, paths.count { it.endsWith("/organizer") })
            allowed.set(true)
            assertEquals("lab", client.organizer().event.id)
        }
    }

    @Test
    fun multipleEventsRequireAChoiceAndPinnedReadsStopWhenPermissionChanges() {
        val catalog = java.util.concurrent.atomic.AtomicReference(WordPressTestSite.multiple)
        WordPressTestSite.serve(events = catalog::get) { site, paths ->
            assertThrows(WordPressFailure::class.java) { DesktopWordPressClient(site, token).load() }
            assertEquals(1, paths.size)
            val pinned = DesktopWordPressClient("$site/wp-json/radio-oracle/v1/events/lab/registrations", token)
            assertEquals("lab", pinned.load().event.id)
            catalog.set(WordPressTestSite.multiple.replace("other", "lab"))
            assertThrows(WordPressFailure::class.java) { pinned.load() }
            catalog.set("""{"api_version":1,"events":[{"id":"other","name":"Winter"}]}""")
            assertTrue(assertThrows(WordPressFailure::class.java) { pinned.load() }.denied)
            assertEquals(1, paths.count { it.endsWith("/registrations") })
        }
    }

    @Test
    fun anInitiallySingleEventCannotSwitchOnTheNextPoll() {
        val id = java.util.concurrent.atomic.AtomicReference("lab")
        WordPressTestSite.serve(events = { """{"api_version":1,"events":[{"id":"${id.get()}","name":"One"}]}""" }) { site, paths ->
            val client = DesktopWordPressClient(site, token)
            client.load()
            id.set("other")
            assertTrue(assertThrows(WordPressFailure::class.java) { client.load() }.denied)
            assertTrue(paths.last().endsWith("/events"))
        }
    }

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
            // Offer a safe corrective action even if the server returns private text instead of event data.
            val guidance = mapOf(302 to "Copy the Events URL", 401 to "website administrator",
                403 to "website administrator", 404 to "Events URL", 502 to "try again", 200 to "Radio-Oracle plugin")
            for ((code, action) in guidance) {
                status = code
                val failure = assertThrows(WordPressFailure::class.java) { client.load() }
                assertFalse(failure.toString().contains(token))
                assertFalse(failure.toString().contains("private"))
                assertNull(failure.cause)
                assertEquals(code == 401 || code == 403, failure.denied)
                assertTrue(failure.message.orEmpty().contains(action))
            }
            assertFalse(leaked)
        } finally {
            server.stop(0)
        }
    }
}
