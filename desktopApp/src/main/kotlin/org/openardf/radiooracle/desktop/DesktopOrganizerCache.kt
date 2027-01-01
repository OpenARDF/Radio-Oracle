// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.openardf.radiooracle.shared.event.OrganizerSnapshot
import org.openardf.radiooracle.shared.event.WordPressRegistrations
import org.openardf.radiooracle.shared.publicresults.ProtectedCourseCipher

/** One opt-in copy per OS user, outside Race Files, backups and transferable archives.
 * Never write the grant. Its fingerprint allows timely removal without unlocking any PII. */
internal class DesktopOrganizerCache(
    private val path: Path = DesktopAppDirectories.appDataDirectory().resolve("organizer/check-in.enc"),
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val lifetime = 86_400_000L
    private fun scope(token: String) = courseFileDigest("organizer\n$token".encodeToByteArray())

    // The clock check also runs on every open. A suspended machine need not wake up
    // to enforce the deadline, and the next startup removes any expired ciphertext.
    suspend fun cleanExpiredCopies() = withContext(Dispatchers.IO) {
        while (true) {
            runCatching { expires() }
            delay(60_000)
        }
    }

    @Synchronized
    fun expires(token: String? = null): Long? {
        if (!Files.exists(path)) return null
        val now = clock()
        val (deadline, owner) = Files.newBufferedReader(path).use { it.readLine()?.toLongOrNull() to it.readLine() }
        if (deadline == null || deadline <= now || deadline > now + lifetime || owner == null) {
            purge()
            return null
        }
        return deadline.takeIf { token == null || owner == scope(token) }
    }

    @Synchronized
    fun save(view: OrganizerSnapshot, token: String, previousDeadline: Long = Long.MAX_VALUE): Long {
        // A shorter grant takes effect immediately. An extension needs fresh consent.
        val until = minOf(previousDeadline, clock() + lifetime, view.accessDeadlineMillis)
        require(until > clock())
        val encoded = Json.encodeToString(OrganizerSnapshot.serializer(), view)
        // Bind expiry and event inside authenticated ciphertext as well as checking the
        // public housekeeping deadline. Only the organizer token unlocks this copy.
        val protected = ProtectedCourseCipher.encrypt("check-in-v1\n$until\n${view.event.id}\n$encoded", token)
        writeDesktopTextAtomically(path, "$until\n${scope(token)}\n$protected")
        return until
    }

    fun open(token: String, events: Set<String>): OrganizerSnapshot = try {
        val deadline = requireNotNull(expires(token))
        val encrypted = Files.newBufferedReader(path).use {
            require(it.readLine() == deadline.toString() && it.readLine() == scope(token))
            requireNotNull(it.readLine())
        }
        val fields = ProtectedCourseCipher.decrypt(encrypted, token).split('\n', limit = 4)
        require(fields.size == 4 && fields[0] == "check-in-v1" && fields[1] == deadline.toString())
        require(events.isEmpty() || fields[2] in events)
        WordPressRegistrations.organizer(fields[3], fields[2])
    } catch (_: Exception) {
        throw WordPressFailure("Cannot open this offline copy. Check the event, ${RegistrationLabels.ORGANIZER} and expiration.")
    }

    @Synchronized
    fun purge() {
        Files.deleteIfExists(path)
    }
}

/** A failed connection leaves a valid copy in place. Explicit denial is different
 * from an outage and revokes access to this grant's local copy as well. */
internal class DesktopOrganizerAccess(
    private val token: String,
    private val cache: DesktopOrganizerCache,
    private val fetch: () -> OrganizerSnapshot
) {
    private var verifiedEvent: String? = null

    fun save(view: OrganizerSnapshot) = cache.save(view, token)
    fun read(): OrganizerSnapshot {
        val latest = try {
            fetch()
        } catch (failure: WordPressFailure) {
            if (failure.denied) {
                try {
                    if (cache.expires(token) != null) cache.purge()
                } catch (_: Exception) {
                    throw WordPressFailure("Access denied. Unable to delete the offline copy. Retry purge.", denied = true)
                }
            }
            throw failure
        }
        // A previously unlinked Race File may accept its first event. Pin that choice
        // before refreshing the stored copy, even if the WordPress event listing changes.
        if (verifiedEvent != null && verifiedEvent != latest.event.id) {
            throw WordPressFailure("The event changed. Lock this view and check the organizer connection.")
        }
        verifiedEvent = latest.event.id
        // Multi-event credentials can open another event online. Replacing a different
        // event's encrypted copy still needs consent, even with the same credential.
        cache.expires(token)?.let { deadline ->
            val sameEvent = runCatching { cache.open(token, setOf(latest.event.id)) }.isSuccess
            if (sameEvent) cache.save(latest, token, deadline)
        }
        return latest
    }
}
