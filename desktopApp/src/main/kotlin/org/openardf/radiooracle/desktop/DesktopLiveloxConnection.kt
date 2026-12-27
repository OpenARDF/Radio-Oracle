package org.openardf.radiooracle.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.Base64
import java.util.HexFormat
import java.util.prefs.Preferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.openardf.radiooracle.shared.files.LiveloxApiResponse
import org.openardf.radiooracle.shared.files.LiveloxEventImporter
import org.openardf.radiooracle.shared.files.LiveloxEventSchedule
import org.openardf.radiooracle.shared.files.LiveloxImportStatus
import kotlin.time.Clock
import kotlin.time.Instant

private const val LIVELOX_API = "https://api.livelox.com"
private const val LIVELOX_CLIENT_ID = "Radio-Oracle"
private const val LIVELOX_IMPORT_SCOPE = "events.import"
private const val REDIRECT_PROPERTY = "radiooracle.livelox.redirectUri"
private const val DEFAULT_LIVELOX_REDIRECT = "http://127.0.0.1:49187/livelox/oauth"
private val oauthRandom = SecureRandom()

internal class DesktopLiveloxConnection(
    // A local test server can exercise the connection. Production always uses the application-defined origin.
    private val apiBase: URI = URI.create(LIVELOX_API)
) {
    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    suspend fun signIn(redirect: URI, openBrowser: (String) -> Unit): LiveloxEventImporter {
        val verifier = oauthNonce()
        val state = oauthNonce()
        val challenge = MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray())
        val url = apiBase.resolve("/oauth2/authorize").toString() + "?" + form(
            "response_type" to "code",
            "scope" to LIVELOX_IMPORT_SCOPE,
            "redirect_uri" to redirect.toString(),
            "client_id" to LIVELOX_CLIENT_ID,
            "state" to state,
            "code_challenge" to base64Url(challenge),
            "code_challenge_method" to "S256"
        )
        val code = awaitLiveloxAuthorization(redirect, state) { openBrowser(url) }
        val tokenRequest = form(
            "grant_type" to "authorization_code",
            "code" to code,
            "client_id" to LIVELOX_CLIENT_ID,
            // Livelox requires the same redirect URI when exchanging the authorization code.
            "redirect_uri" to redirect.toString(),
            "code_verifier" to verifier,
            "scope" to LIVELOX_IMPORT_SCOPE
        ).encodeToByteArray()
        val response = send("POST", "/oauth2/token", "application/x-www-form-urlencoded", tokenRequest, null)
        check(response.status == 200) { "Livelox could not complete sign-in (HTTP ${response.status})." }
        // Read only the in-memory access token. Extra fields such as refresh_token are not needed here.
        val token = runCatching {
            (Json.parseToJsonElement(response.body).jsonObject["access_token"] as? JsonPrimitive)
                ?.takeIf { it.isString }?.content
        }.getOrNull()?.takeIf { it.matches(Regex("[a-zA-Z0-9._~+/-]+=*")) }
        checkNotNull(token) { "Livelox did not return a usable access token." }
        // The access token lives only in this dialog session. Signing in again replaces it.
        return LiveloxEventImporter { method, path, contentType, body -> send(method, path, contentType, body, token) }
    }

    private suspend fun send(
        method: String, path: String, contentType: String?, body: ByteArray?, accessToken: String?
    ): LiveloxApiResponse = runInterruptible(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(apiBase.resolve(path))
            .timeout(Duration.ofMinutes(2))
            .header("Accept", "application/json")
            .method(method, body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody())
        contentType?.let { request.header("Content-Type", it) }
        accessToken?.let { request.header("Authorization", "Bearer $it") }
        val response = client.send(request.build(), HttpResponse.BodyHandlers.ofString())
        LiveloxApiResponse(response.statusCode(), response.body())
    }
}

internal fun parseLiveloxRedirect(value: String): URI {
    val uri = URI.create(value)
    require(uri.scheme == "http" && uri.host == "127.0.0.1" && uri.port in 1024..65535 &&
        uri.userInfo == null && uri.query == null && uri.fragment == null &&
        uri.rawPath.matches(Regex("/[a-zA-Z0-9/_-]+"))) {
        "The Livelox redirect must be an HTTP URL on 127.0.0.1 with a port and callback path."
    }
    return uri
}

internal fun configuredLiveloxRedirect(configuredUri: String? = System.getProperty(REDIRECT_PROPERTY)): URI? =
    // The registered desktop client accepts a loopback callback. Keep the override for port conflicts.
    runCatching { parseLiveloxRedirect(configuredUri ?: DEFAULT_LIVELOX_REDIRECT) }.getOrNull()

internal suspend fun awaitLiveloxAuthorization(
    redirect: URI, expectedState: String, openBrowser: () -> Unit
): String = withContext(Dispatchers.IO) {
    val result = CompletableDeferred<String?>()
    val address = InetSocketAddress(InetAddress.getByName("127.0.0.1"), redirect.port)
    val server = HttpServer.create(address, 0)
    try {
        server.createContext(redirect.rawPath) { exchange ->
            handleLiveloxCallback(exchange, redirect.rawPath, expectedState, result)
        }
        server.start()
        openBrowser()
        val code = withTimeoutOrNull(180_000) {
            checkNotNull(result.await()) { "Livelox sign-in was declined. You can try again." }
        }
        checkNotNull(code) { "Livelox sign-in timed out. You can try again." }
    } finally {
        server.stop(0)
    }
}

private fun handleLiveloxCallback(
    exchange: HttpExchange, path: String, expectedState: String, result: CompletableDeferred<String?>
) {
    try {
        val callback = parseLiveloxCallback(exchange.requestMethod, exchange.requestURI, path, expectedState)
        val message = when {
            callback == null -> "This is not a matching Radio-Oracle sign-in request."
            callback.code == null -> "Livelox sign-in was declined. Return to Radio-Oracle."
            else -> "Livelox sign-in response received. Return to Radio-Oracle."
        }.encodeToByteArray()
        exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
        exchange.responseHeaders.add("Cache-Control", "no-store")
        exchange.sendResponseHeaders(if (callback != null) 200 else 400, message.size.toLong())
        exchange.responseBody.use { it.write(message) }
        // Leave the listener open until a callback for this specific authorization arrives.
        if (callback != null) result.complete(callback.code)
    } finally {
        exchange.close()
    }
}

internal data class LiveloxAuthorizationCallback(val code: String?)

internal fun parseLiveloxCallback(
    method: String, uri: URI, path: String, expectedState: String
): LiveloxAuthorizationCallback? {
    if (method != "GET" || uri.rawPath != path) return null
    val params = runCatching {
        uri.rawQuery.orEmpty().split('&').filter { '=' in it }.groupBy(
            keySelector = { URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) },
            valueTransform = { URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        )
    }.getOrNull() ?: return null
    val state = params["state"]?.singleOrNull() ?: return null
    if (!MessageDigest.isEqual(expectedState.encodeToByteArray(), state.encodeToByteArray())) return null
    if ("error" in params) {
        return LiveloxAuthorizationCallback(null).takeIf {
            params["error"]?.singleOrNull()?.isNotBlank() == true && "code" !in params
        }
    }
    val code = params["code"]?.singleOrNull()?.takeIf(String::isNotBlank) ?: return null
    return LiveloxAuthorizationCallback(code)
}

private fun form(vararg values: Pair<String, String>): String = values.joinToString("&") { (key, value) ->
    "$key=${URLEncoder.encode(value, Charsets.UTF_8)}"
}

private fun oauthNonce(): String = base64Url(ByteArray(32).also(oauthRandom::nextBytes))
private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

internal fun liveloxImportId(raceId: String): String {
    // Derivation from the portable race ID lets another desktop find a pending or linked import.
    val digest = MessageDigest.getInstance("SHA-256").digest("Radio-Oracle:$raceId".encodeToByteArray())
    return HexFormat.of().formatHex(digest)
}

internal object DesktopLiveloxEventLinks {
    private val preferences by lazy { Preferences.userNodeForPackage(javaClass).node("livelox-links") }

    fun read(importId: String): LiveloxImportStatus.Linked? =
        preferences.get(importId, null)?.let { runCatching { LiveloxImportStatus.Linked(it) }.getOrNull() }

    fun remember(importId: String, event: LiveloxImportStatus.Linked) {
        preferences.put(importId, event.eventId)
        preferences.flush()
    }
}

internal fun desktopLiveloxSchedule(
    start: String, end: String, publication: String, zone: String, now: Instant = Clock.System.now()
): LiveloxEventSchedule {
    val zoneName = zone.trim()
    require(zoneName in ZoneId.getAvailableZoneIds()) { "Enter an IANA time zone such as America/New_York." }
    val timeZone = ZoneId.of(zoneName)
    fun localInstant(text: String, label: String): Instant {
        val local = try {
            LocalDateTime.parse(text.trim().replace(' ', 'T'))
        } catch (_: DateTimeParseException) {
            error("Enter $label as a local date and time (YYYY-MM-DD HH:MM).")
        }
        val offset = timeZone.rules.getValidOffsets(local).singleOrNull()
        requireNotNull(offset) { "Choose a $label outside the daylight-saving clock transition." }
        return Instant.parse(local.toInstant(offset).toString())
    }
    val schedule = LiveloxEventSchedule(
        localInstant(start, "race start"),
        localInstant(end, "race end"),
        localInstant(publication, "publication time"),
        zoneName
    )
    require(schedule.publication > now) { "Choose a future publication time." }
    return schedule
}
