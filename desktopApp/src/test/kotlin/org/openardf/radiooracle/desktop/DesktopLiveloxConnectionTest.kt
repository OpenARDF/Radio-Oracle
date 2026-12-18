package org.openardf.radiooracle.desktop

import com.sun.net.httpserver.HttpServer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.openardf.radiooracle.shared.files.LiveloxClass
import org.openardf.radiooracle.shared.files.LiveloxCourseDataFormat
import org.openardf.radiooracle.shared.files.LiveloxCoursePreview
import org.openardf.radiooracle.shared.files.LiveloxEventSchedule
import org.openardf.radiooracle.shared.files.LiveloxEventUpload
import org.openardf.radiooracle.shared.files.LiveloxImportStatus
import org.openardf.radiooracle.shared.map.LiveloxRasterMap
import kotlin.time.Instant

class DesktopLiveloxConnectionTest {
    @Test
    fun usesVerifiedLoopbackCallbackByDefaultAndAcceptsAnotherLoopbackPort() {
        assertEquals(URI.create("http://127.0.0.1:49187/livelox/oauth"), configuredLiveloxRedirect(null))
        val alternate = "http://127.0.0.1:49188/livelox/oauth"
        assertEquals(URI.create(alternate), configuredLiveloxRedirect(alternate))
        assertNull(configuredLiveloxRedirect("https://example.org/livelox/oauth"))
    }

    @Test
    fun oauthRedirectAcceptsOnlyTheExplicitLoopbackListener() {
        assertEquals(49187, parseLiveloxRedirect("http://127.0.0.1:49187/livelox/oauth").port)
        listOf("https://127.0.0.1:49187/livelox/oauth", "http://0.0.0.0:49187/livelox/oauth",
            "http://127.0.0.1/livelox/oauth", "http://127.0.0.1:49187/livelox/oauth?state=other",
            "http://localhost:49187/livelox/oauth").forEach {
            assertThrows(IllegalArgumentException::class.java) { parseLiveloxRedirect(it) }
        }
    }

    @Test
    fun callbackRequiresTheExpectedMethodPathAndUniqueState() {
        val path = "/livelox/oauth"
        fun callback(query: String, method: String = "GET", callbackPath: String = path) =
            parseLiveloxCallback(method, URI.create("$callbackPath?$query"), path, "login-state")
        assertEquals("sample+code", callback("code=sample%2Bcode&state=login-state")?.code)
        assertEquals(LiveloxAuthorizationCallback(null), callback("error=access_denied&state=login-state"))
        assertNull(callback("code=sample&state=wrong"))
        assertNull(callback("code=sample"))
        assertNull(callback("code=sample&state=login-state&state=other"))
        assertNull(callback("code=sample&code=other&state=login-state"))
        assertNull(callback("code=sample&error=access_denied&state=login-state"))
        assertNull(callback("code=sample&state=login-state", method = "POST"))
        assertNull(callback("code=sample&state=login-state", callbackPath = "$path/extra"))
    }

    @Test(timeout = 10_000)
    fun loopbackListenerReceivesOnlyTheCurrentAuthorization(): Unit = runBlocking {
        val redirect = testRedirect()
        val code = awaitLiveloxAuthorization(redirect, "current-attempt") {
            // Send both callbacks over local HTTP, in the order a stale browser tab could deliver them.
            assertEquals(400, request(redirect, "code=old-code&state=old-attempt").statusCode())
            val response = request(redirect, "code=synthetic%2Bcode&state=current-attempt")
            assertEquals(200, response.statusCode())
            assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow())
            assertFalse(response.body().contains("synthetic"))
        }
        assertEquals("synthetic+code", code)
        assertThrows(IOException::class.java) { request(redirect, "code=another-code&state=current-attempt") }
    }

    @Test(timeout = 10_000)
    fun declinedAuthorizationClosesTheLoopbackListener() {
        val redirect = testRedirect()
        val failure = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                awaitLiveloxAuthorization(redirect, "current-attempt") {
                    assertEquals(200, request(redirect, "error=access_denied&state=current-attempt").statusCode())
                }
            }
        }
        assertEquals("Livelox sign-in was declined. You can try again.", failure.message)
        assertThrows(IOException::class.java) { request(redirect, "code=another-code&state=current-attempt") }
    }

    @Test(timeout = 10_000)
    fun cancellingSignInClosesTheLoopbackListener(): Unit = runBlocking {
        val redirect = testRedirect()
        val listening = CompletableDeferred<Unit>()
        val signIn = launch {
            awaitLiveloxAuthorization(redirect, "current-attempt") { listening.complete(Unit) }
        }
        listening.await()
        assertEquals(400, request(redirect, "code=old-code&state=old-attempt").statusCode())
        signIn.cancelAndJoin()
        assertThrows(IOException::class.java) { request(redirect, "code=another-code&state=current-attempt") }
    }

    @Test(timeout = 10_000)
    fun browserAuthorizationLeadsToAnAuthenticatedUploadAndImportLookup(): Unit = runBlocking {
        val provider = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        try {
            val redirect = testRedirect()
            val requests = ConcurrentLinkedQueue<RecordedRequest>()
            val imported = AtomicBoolean(false)
            startSimulatedProvider(provider, redirect, requests, imported)
            val api = URI.create("http://127.0.0.1:${provider.address.port}")
            val connection = DesktopLiveloxConnection(apiBase = api)
            val browser = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NORMAL).build()

            // The browser follows the provider's redirect to the actual desktop callback listener.
            val importer = connection.signIn(redirect) { url ->
                val response = browser.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2)).build(),
                    HttpResponse.BodyHandlers.ofString())
                assertEquals(200, response.statusCode())
                assertEquals(redirect.port, response.uri().port)
            }
            val reviewed = reviewedUpload()
            val pending = importer.upload(reviewed) as LiveloxImportStatus.Pending
            assertEquals(emptyList<String>(), pending.validation.errors)
            // Simulate the organizer completing the validated import on the provider site.
            imported.set(true)
            assertEquals(LiveloxImportStatus.Linked("417"), importer.check(reviewed.id))

            val seen = requests.toList()
            val resource = "/importableEvents/${reviewed.id}"
            val expected = listOf("GET /oauth2/authorize", "POST /oauth2/token", "GET $resource", "POST /importableEvents") +
                reviewed.files.map { "POST $resource/files/${it.name}" } +
                listOf("GET $resource/validationErrors", "GET $resource")
            assertEquals(expected, seen.map { "${it.method} ${it.path}" })
            val authorization = decodeForm(seen[0].query)
            val exchange = decodeForm(seen[1].body.decodeToString())
            assertEquals("Radio-Oracle", authorization["client_id"])
            assertEquals("code", authorization["response_type"])
            assertEquals(redirect.toString(), authorization["redirect_uri"])
            assertEquals("S256", authorization["code_challenge_method"])
            assertEquals("events.import", authorization["scope"])
            assertFalse("code_verifier" in authorization)
            assertEquals("Radio-Oracle", exchange["client_id"])
            assertEquals("authorization_code", exchange["grant_type"])
            assertEquals(authorization["redirect_uri"], exchange["redirect_uri"])
            assertEquals("events.import", exchange["scope"])
            assertEquals("test+code&step", exchange["code"])
            assertEquals("application/x-www-form-urlencoded", seen[1].contentType)
            val verifier = exchange.getValue("code_verifier")
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray())
            assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(digest), authorization["code_challenge"])
            assertNotEquals(verifier, authorization["state"])
            assertNull(seen[0].authorization)
            assertNull(seen[1].authorization)
            seen.drop(2).forEach { assertEquals("Bearer synthetic-access-token", it.authorization) }
            reviewed.files.forEach { file ->
                val sent = seen.single { it.path == "$resource/files/${file.name}" }
                assertEquals(file.contentType, sent.contentType)
                assertArrayEquals(file.bytes, sent.body)
            }
            assertEquals("includeImportedEvent=true", seen.last().query)
        } finally {
            provider.stop(0)
        }
    }

    @Test
    fun eventTimeZoneIsExplicitAndAmbiguousTimesAreRejected() {
        val now = Instant.parse("2026-12-01T00:00:00Z")
        val schedule = desktopLiveloxSchedule("2027-01-11 11:00", "2027-01-11 13:00", "2027-01-11 13:30",
            "America/New_York", now)
        assertEquals(Instant.parse("2027-01-11T16:00:00Z"), schedule.start)
        assertEquals(Instant.parse("2027-01-11T18:30:00Z"), schedule.publication)
        assertThrows(IllegalArgumentException::class.java) {
            desktopLiveloxSchedule("2027-11-07 01:30", "2027-11-07 02:30", "2027-11-07 03:30",
                "America/New_York", now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            desktopLiveloxSchedule("2026-11-07 11:30", "2026-11-07 12:30", "2026-11-07 13:30",
                "America/New_York", now)
        }
    }

    @Test
    fun sameRaceUsesTheSameStableIdentifierAcrossRetries() {
        assertEquals(64, liveloxImportId("race-123").length)
        assertEquals(liveloxImportId("race-123"), liveloxImportId("race-123"))
        assertNotEquals(liveloxImportId("race-123"), liveloxImportId("race-456"))
    }

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val query: String,
        val body: ByteArray,
        val contentType: String?,
        val authorization: String?
    )

    private fun startSimulatedProvider(
        provider: HttpServer,
        redirect: URI,
        requests: ConcurrentLinkedQueue<RecordedRequest>,
        imported: AtomicBoolean
    ) {
        provider.createContext("/") { exchange ->
            try {
                val request = RecordedRequest(
                    exchange.requestMethod, exchange.requestURI.path, exchange.requestURI.rawQuery.orEmpty(),
                    exchange.requestBody.use { it.readBytes() },
                    exchange.requestHeaders.getFirst("Content-Type"), exchange.requestHeaders.getFirst("Authorization")
                )
                requests.add(request)
                if (request.path == "/oauth2/authorize") {
                    val state = decodeForm(request.query).getValue("state")
                    exchange.responseHeaders.set("Location", "$redirect?code=test%2Bcode%26step&state=$state")
                    exchange.sendResponseHeaders(302, -1)
                } else {
                    val (status, body) = importResponse(request.path, imported.get())
                    exchange.responseHeaders.set("Content-Type", "application/json")
                    val bytes = body?.encodeToByteArray()
                    exchange.sendResponseHeaders(status, bytes?.size?.toLong() ?: -1)
                    bytes?.let { exchange.responseBody.write(it) }
                }
            } finally {
                exchange.close()
            }
        }
        provider.start()
    }

    private fun importResponse(path: String, imported: Boolean): Pair<Int, String?> =
        when (path) {
            "/oauth2/token" -> 200 to """
                {"access_token":"synthetic-access-token","refresh_token":"synthetic-refresh-token","expires_in":86400}
            """.trimIndent()
            "/importableEvents" -> 200 to """
                {"id":"offline-race","liveloxImportEventUrl":
                "https://www.livelox.com/Admin/Events/ImportEvent?externalIdentifier=RadioOracle%3Aoffline-race"}
            """.trimIndent()
            "/importableEvents/offline-race/files/map.png",
            "/importableEvents/offline-race/files/map.pgw",
            "/importableEvents/offline-race/files/courses.xml" -> 201 to null
            "/importableEvents/offline-race/validationErrors" -> 200 to """{"errors":[],"warnings":[]}"""
            "/importableEvents/offline-race" -> if (imported) {
                200 to """
                    {"importedEvent":{},"link":{"id":"offline-race",
                    "liveloxShowEventUrl":"https://www.livelox.com/Events/Show/417",
                    "liveloxEditEventUrl":"https://www.livelox.com/Admin/Events/Overview/417"}}
                """.trimIndent()
            } else 404 to null
            else -> 404 to null
        }

    private fun reviewedUpload(): LiveloxEventUpload {
        val world = "2\n0\n0\n-2\n500000\n4316780"
        val image = ByteArrayOutputStream().use { bytes ->
            check(ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", bytes))
            bytes.toByteArray()
        }
        return LiveloxEventUpload(
            "offline-race",
            "Offline event",
            LiveloxEventSchedule(Instant.parse("2030-01-01T16:00:00Z"), Instant.parse("2030-01-01T18:00:00Z"),
                Instant.parse("2030-01-02T02:00:00Z"), "America/New_York"),
            LiveloxCoursePreview("<CourseData/>", LiveloxCourseDataFormat.FULL_COURSES, emptyList(),
                listOf(LiveloxClass("Synthetic", emptyList()))),
            LiveloxRasterMap.fromWorldFile(4, 4, 32617, 10000, world),
            image,
            world
        )
    }

    private fun decodeForm(encoded: String): Map<String, String> = encoded.split('&').associate { parameter ->
        URLDecoder.decode(parameter.substringBefore('='), Charsets.UTF_8) to
            URLDecoder.decode(parameter.substringAfter('='), Charsets.UTF_8)
    }

    private fun testRedirect(): URI {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        return URI.create("http://127.0.0.1:$port/livelox/oauth")
    }

    private fun request(redirect: URI, query: String): HttpResponse<String> =
        http.send(
            HttpRequest.newBuilder(URI.create("$redirect?$query")).timeout(Duration.ofSeconds(2)).build(),
            HttpResponse.BodyHandlers.ofString()
        )

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
}
