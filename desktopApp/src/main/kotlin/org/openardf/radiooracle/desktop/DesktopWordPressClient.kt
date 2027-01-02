// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import org.openardf.radiooracle.shared.event.RegistrationEvent
import org.openardf.radiooracle.shared.event.RegistrationRoster
import org.openardf.radiooracle.shared.event.OrganizerSnapshot
import org.openardf.radiooracle.shared.event.WordPressRegistrations
import org.openardf.radiooracle.shared.event.WordPressRegistrations.AccessLevel

/** Only these messages may leave the transport. Parse exceptions can contain the whole response. */
internal class WordPressFailure(
    message: String, val denied: Boolean = false, val choices: List<RegistrationEvent> = emptyList()
) : Exception(message)

// The caller can identify the affected field without echoing a rejected credential or URI.
internal class InvalidWordPressToken : IllegalArgumentException("Check the token you copied from WordPress.")
internal val wordPressTokenPattern = Regex("[a-fA-F0-9]{64}")

// Only a successful catalog read can confirm that registration access remains.
// A rejected request can also mean an expired token or a revoked assignment.
private const val REGISTRATION_ONLY = "Access denied for ${RegistrationLabels.CHECK_IN}. You can still build competitor lists. " +
    "Ask your website administrator to review ${RegistrationLabels.CHECK_IN_SETTINGS}. Then select ${RegistrationLabels.LOAD_CHECK_IN}."
private const val CHECK_IN_DENIED = "Access denied. Check your Registration token and ask your website administrator to review your event access in Authorized Users. Then select ${RegistrationLabels.LOAD_CHECK_IN}."

internal class DesktopWordPressClient(
    address: String, private val token: String, selection: String? = null,
    private val offline: DesktopOrganizerCache? = null
) {
    private val endpoint: String
    private var pinnedEvent: String?

    init {
        if (!wordPressTokenPattern.matches(token)) throw InvalidWordPressToken()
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
        val catalog = WordPressRegistrations.catalog(get(endpoint, organizer = allowedEvents != null))
        // A normal refresh can discover revocation before the next check-in.
        // Only inspect local metadata. Never request personal information while polling.
        offline?.restrict(token, if (catalog.accessLevel == AccessLevel.ORGANIZER)
            catalog.events.mapTo(mutableSetOf()) { it.id } else emptySet())
        // Personal information is requested only from Organizer Check-in. Never make
        // an Event Director pair again after a permission change.
        if (allowedEvents != null && catalog.accessLevel != AccessLevel.ORGANIZER) {
            throw WordPressFailure(REGISTRATION_ONLY, denied = true)
        }
        val id = pinnedEvent
        if (id != null && catalog.events.none { it.id == id }) {
            throw WordPressFailure("Access denied for the selected event. Reconnect to choose another.", denied = true)
        }
        val choices = catalog.choices(id, allowedEvents.orEmpty())
        if (choices.isEmpty()) throw WordPressFailure("This token belongs to a different event. Open the matching Race File or copy a token for this event.")
        val event = choices.singleOrNull() ?: throw WordPressFailure("Choose an event to continue.", choices = choices)
        // Pin even an initially single event. A later grant edit must never redirect polling.
        pinnedEvent = event.id
        event
    }

    fun load(): RegistrationRoster = guarded {
        val event = test()
        WordPressRegistrations.roster(get("$endpoint/${event.id}/registrations"), event.id)
    }

    // Import access alone cannot authorize this endpoint. Check the linked
    // race's event before retrieving any personal information.
    fun organizer(allowedEvents: Set<String> = emptySet()): OrganizerSnapshot = guarded {
        val event = select(allowedEvents)
        val snapshot = WordPressRegistrations.organizer(get("$endpoint/${event.id}/organizer", organizer = true), event.id)
        if (snapshot.accessDeadlineMillis <= System.currentTimeMillis()) {
            throw WordPressFailure("Access denied. " + RegistrationLabels.CHECK_IN_EXPIRED, denied = true)
        }
        snapshot
    }

    private fun <T> guarded(action: () -> T): T = try {
        action()
    } catch (error: WordPressFailure) {
        throw error
    } catch (_: IOException) {
        throw WordPressFailure("Could not reach WordPress. Check your internet connection and the Events URL, then try again.")
    } catch (_: Exception) {
        throw WordPressFailure("Radio-Oracle could not read the registration data. Ask the website administrator to check the event and the Radio-Oracle plugin.")
    }

    private fun get(url: String, organizer: Boolean = false): String {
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
                401, 403 -> {
                    offline?.restrict(token, emptySet())
                    if (organizer) throw WordPressFailure(CHECK_IN_DENIED, denied = true)
                    val label = RegistrationLabels.REGISTRATION
                    throw WordPressFailure("Access denied. Copy a current $label from WordPress. " +
                        "If access is still denied, ask the website administrator to check your event access in Authorized Users.", denied = true)
                }
                404 -> throw WordPressFailure("WordPress could not find the registration page. Copy the Events URL again and check that the plugin is active.")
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
