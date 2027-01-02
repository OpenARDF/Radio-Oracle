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

    // Let import notice lost event access without decrypting or downloading any
    // personal information. Check the event fingerprint against the encrypted ID on open.
    private fun eventScope(token: String, id: String) = courseFileDigest("check-in-event\n$token\n$id".encodeToByteArray())

    @Synchronized
    fun restrict(token: String, permitted: Set<String>) {
        try {
            if (expires(token) == null) return
            val event = Files.newBufferedReader(path).use { reader ->
                reader.readLine()
                reader.readLine()
                reader.readLine()
            }
            if (permitted.none { eventScope(token, it) == event }) purge()
        } catch (_: Exception) {
            throw WordPressFailure("Could not check the offline copy. Use Purge offline copy in Organizer Check-in before continuing.", denied = true)
        }
    }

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
        // public housekeeping deadline. Only the Registration token unlocks this copy.
        val protected = ProtectedCourseCipher.encrypt("check-in-v2\n$until\n${view.event.id}\n$encoded", token)
        writeDesktopTextAtomically(path, "$until\n${scope(token)}\n${eventScope(token, view.event.id)}\n$protected")
        return until
    }

    @Synchronized
    fun open(token: String, events: Set<String>): OrganizerSnapshot = try {
        val deadline = requireNotNull(expires(token))
        val (event, encrypted) = Files.newBufferedReader(path).use {
            require(it.readLine() == deadline.toString() && it.readLine() == scope(token))
            requireNotNull(it.readLine()) to requireNotNull(it.readLine())
        }
        val fields = ProtectedCourseCipher.decrypt(encrypted, token).split('\n', limit = 4)
        require(fields.size == 4 && fields[0] == "check-in-v2" && fields[1] == deadline.toString())
        require(event == eventScope(token, fields[2]))
        require(events.isEmpty() || fields[2] in events)
        WordPressRegistrations.organizer(fields[3], fields[2])
    } catch (_: Exception) {
        throw WordPressFailure("Cannot open this offline copy. Check the event, ${RegistrationLabels.REGISTRATION} and expiration.")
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
            if (failure.denied) cache.restrict(token, emptySet())
            throw failure
        }
        // A previously unlinked Race File may accept its first event. Pin that choice
        // before refreshing the stored copy, even if the WordPress event listing changes.
        if (verifiedEvent != null && verifiedEvent != latest.event.id) {
            // The operator may never have saved an offline copy for this event.
            throw WordPressFailure("The event changed. No offline copy was replaced. Select Lock, check the Events URL and Registration token, then select Load check-in.")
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
