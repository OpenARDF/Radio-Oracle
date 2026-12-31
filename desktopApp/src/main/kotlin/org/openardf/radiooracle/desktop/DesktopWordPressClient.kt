// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import org.openardf.radiooracle.shared.event.RegistrationEvent
import org.openardf.radiooracle.shared.event.RegistrationRoster
import org.openardf.radiooracle.shared.event.OrganizerSnapshot
import org.openardf.radiooracle.shared.event.WordPressRegistrations

/** Only these messages may leave the transport. Parse exceptions can contain the whole response. */
internal class WordPressFailure(
    message: String, val denied: Boolean = false, val choices: List<RegistrationEvent> = emptyList()
) : Exception(message)

internal class DesktopWordPressClient(address: String, private val token: String, selection: String? = null) {
    private val endpoint: String
    private var pinnedEvent: String?

    init {
        require(token.matches(Regex("[a-fA-F0-9]{64}"))) { "Check the token you copied from WordPress." }
        val url = address.trim().trimEnd('/')
        val uri = runCatching { URI(url) }.getOrNull()
        require(uri != null && uri.host != null && uri.userInfo == null && uri.fragment == null &&
            (uri.scheme == "https" || uri.scheme == "http" && uri.host in listOf("127.0.0.1", "[::1]")) &&
            uri.normalize() == uri && !uri.path.contains("..") && uri.port in -1..65535) {
            "Use an HTTPS site or the local WordPress lab."
        }
        // Accept the Device access links for both permalink styles. A site URL uses WordPress's
        // query route, which also works when rewrite rules are disabled or WordPress is in a subfolder.
        val route = Regex("""^(.+?(?:/wp-json|\?rest_route=)/radio-oracle/v1/events)(?:/([a-z0-9-]+)/(?:summary|registrations|organizer))?$""")
            .matchEntire(url)
        require(uri.query == null || route != null && uri.rawQuery.matches(
            Regex("""rest_route=/radio-oracle/v1/events(?:/[a-z0-9-]+/(?:summary|registrations|organizer))?""")
        )) { "Use the Events URL from WordPress." }
        endpoint = route?.groupValues?.get(1) ?: "$url/index.php?rest_route=/radio-oracle/v1/events"
        pinnedEvent = route?.groups?.get(2)?.value
        require(pinnedEvent == null || selection == null || selection == pinnedEvent)
        if (selection != null) pinnedEvent = selection
    }

    fun test(): RegistrationEvent = select(null)

    private fun select(allowedEvents: Set<String>?): RegistrationEvent = guarded {
        val catalog = WordPressRegistrations.catalog(get(endpoint))
        // Only the check-in flow may accept a known organizer secret. Early v1
        // servers omitted the level, so the private route still enforces permission.
        if (allowedEvents == null && catalog.accessLevel == "organizer") {
            throw WordPressFailure("Use a Roster token here. Use the Organizer token in Organizer Check-in.")
        }
        // Explain a swapped credential before offering events it cannot open privately.
        if (allowedEvents != null && catalog.accessLevel == "roster") {
            throw WordPressFailure("Access denied. Pair an Organizer token in WordPress → Connect Radio-Oracle.", denied = true)
        }
        val id = pinnedEvent
        if (id != null && catalog.events.none { it.id == id }) {
            throw WordPressFailure("Access denied for the selected event. Reconnect to choose another.", denied = true)
        }
        val choices = catalog.choices(id, allowedEvents.orEmpty())
        if (choices.isEmpty()) throw WordPressFailure("This token belongs to a different event from the open race.")
        val event = choices.singleOrNull() ?: throw WordPressFailure("Choose an event to continue.", choices = choices)
        // Pin even an initially single event. A later grant edit must never redirect polling.
        pinnedEvent = event.id
        event
    }

    fun load(): RegistrationRoster = guarded {
        val event = test()
        WordPressRegistrations.roster(get("$endpoint/${event.id}/registrations"), event.id)
    }

    // A working roster connection does not authorize this second endpoint. Check a
    // linked race's event before retrieving any private fields.
    fun organizer(allowedEvents: Set<String> = emptySet()): OrganizerSnapshot = guarded {
        val event = select(allowedEvents)
        val snapshot = WordPressRegistrations.organizer(get("$endpoint/${event.id}/organizer"), event.id)
        if (snapshot.accessDeadlineMillis <= System.currentTimeMillis()) {
            throw WordPressFailure("Access denied. Organizer access expired.", denied = true)
        }
        snapshot
    }

    private fun <T> guarded(action: () -> T): T = try {
        action()
    } catch (error: WordPressFailure) {
        throw error
    } catch (_: IOException) {
        throw WordPressFailure("Could not reach WordPress. Check the site address and connection.")
    } catch (_: Exception) {
        throw WordPressFailure("Check the event, plugin version and response. A complete v1 response is required.")
    }

    private fun get(url: String): String {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            // A redirected request must never take the bearer token to a different endpoint.
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 40_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")
            when (connection.responseCode) {
                200 -> Unit
                401, 403 -> throw WordPressFailure("Access denied. Check your access to this event in WordPress and copy a current token.", denied = true)
                in 300..399 -> throw WordPressFailure("Copy the Events URL again from WordPress. Radio-Oracle cannot follow redirects.")
                else -> throw WordPressFailure("Registration service unavailable. Check the site and try again.")
            }
            val limit = 16 * 1024 * 1024
            val bytes = connection.inputStream.use { it.readNBytes(limit + 1) }
            require(bytes.size <= limit)
            return bytes.decodeToString(throwOnInvalidSequence = true)
        } finally {
            connection.disconnect()
        }
    }
}
