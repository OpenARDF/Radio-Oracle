// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openardf.radiooracle.shared.event.*

class DesktopOrganizerStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private val path get() = folder.root.toPath().resolve("private/check-in.enc")
    private fun cache() = DesktopOrganizerCache(path) { now }
    private val token = WordPressTestSite.directorToken

    @Test
    fun selectingADifferentEventWithTheSameCredentialNeedsExplicitOfflineReplacement() {
        // A multi-event device can move between races while offline consent belongs to one.
        val local = cache()
        local.save(view, token)
        val next = view.copy(event = RegistrationEvent("new", "Second race"))
        val second = DesktopOrganizerAccess(token, local) { next }
        assertEquals(next, second.read())
        assertEquals(view, local.open(token, emptySet()))
        second.save(next)
        assertEquals(next, local.open(token, emptySet()))
    }
    private val view = OrganizerSnapshot(1, RegistrationEvent("lab", "Fictional lab"), true, "one", "2026-12-12T10:00:00Z", 1,
        listOf(OrganizerEntry("person", "a", "order", "Private Name",
            OrganizerDetails(plate = "LAB-555", comments = "Quiet note", email = "secret@example.invalid"))))

    @Test
    fun importRemovesOnlyTheMatchingPrivateCopyWhenPermissionOrScopeShrinks() {
        val local = cache()
        val allowed = java.util.concurrent.atomic.AtomicBoolean(true)
        val events = java.util.concurrent.atomic.AtomicReference(WordPressTestSite.multiple)
        WordPressTestSite.serve(allowed::get, events::get) { site, paths ->
            val client = DesktopWordPressClient(site, token, "lab", local)
            local.save(view, token)
            client.load()
            DesktopWordPressClient(site, WordPressTestSite.token, "lab", local).load()
            assertTrue(Files.exists(path))
            allowed.set(false)
            assertEquals("lab", client.load().event.id)
            assertFalse(Files.exists(path))
            allowed.set(true)
            local.save(view, token)
            events.set("""{"api_version":1,"events":[{"id":"other","name":"Winter"}]}""")
            // A valid import for another event must still notice the removed scope.
            DesktopWordPressClient(site, token, "other", local).load()
            assertFalse(Files.exists(path))
            assertFalse(paths.any { it.endsWith("/organizer") })
            val revoked = "7".repeat(64)
            local.save(view, revoked)
            assertTrue(assertThrows(WordPressFailure::class.java) {
                DesktopWordPressClient(site, revoked, "lab", local).load()
            }.denied)
            assertFalse(Files.exists(path))
        }
    }

    @Test
    fun shorterWordPressGrantBoundsACopyEvenAfterRefreshing() {
        // The wire uses epoch seconds. The local clock and cache use milliseconds.
        fun limited(seconds: Long): OrganizerSnapshot {
            val body = kotlinx.serialization.json.Json.encodeToString(OrganizerSnapshot.serializer(), view)
            return WordPressRegistrations.organizer(body.dropLast(1) + ""","access_expires_at":$seconds}""", "lab")
        }
        val local = cache()
        val deadline = now + 60_000
        val first = local.save(limited(deadline / 1000), token)
        assertEquals(deadline, first)
        val earlier = limited(deadline / 1000 - 10)
        DesktopOrganizerAccess(token, local) { earlier }.read()
        assertEquals(deadline - 10_000, local.expires())
        now = deadline - 10_000
        assertThrows(WordPressFailure::class.java) { local.open(token, emptySet()) }
        assertFalse(Files.exists(path))
        assertThrows(IllegalArgumentException::class.java) { local.save(earlier, token) }
    }

    @Test
    fun optInReopensOnlyWithTheRegistrationTokenForTheSameEventAndPurges() {
        val local = cache()
        assertFalse(Files.exists(path))
        val until = local.save(view, token)
        assertEquals(now + 86_400_000L, until)
        val bytes = Files.readString(path)
        for (secret in listOf(token, "Fictional lab", "Quiet note", "secret@example.invalid", "LAB-555", "Private Name")) {
            assertFalse(bytes.contains(secret))
        }
        assertEquals(view, cache().open(token, setOf("lab")))
        val error = assertThrows(WordPressFailure::class.java) { cache().open(WordPressTestSite.token, setOf("lab")) }
        assertNull(error.cause)
        assertThrows(WordPressFailure::class.java) { cache().open(token, setOf("other")) }
        cache().purge()
        assertFalse(Files.exists(path))
        assertThrows(WordPressFailure::class.java) { cache().open(token, emptySet()) }
    }

    @Test
    fun corruptedOrExpiredCopyCannotBeReopenedOrResurrected() {
        val until = cache().save(view, token)
        val contents = Files.readString(path)
        Files.writeString(path, contents.replace(until.toString(), (until + 1000L).toString()))
        assertThrows(WordPressFailure::class.java) { cache().open(token, emptySet()) }
        Files.writeString(path, contents.dropLast(8))
        assertThrows(WordPressFailure::class.java) { cache().open(token, emptySet()) }
        Files.writeString(path, contents)
        now = until
        assertThrows(WordPressFailure::class.java) { cache().open(token, emptySet()) }
        assertFalse(Files.exists(path))
        now -= 1000
        cache().save(view, token)
        now += 86_400_001
        assertNull(cache().expires())
        assertFalse(Files.exists(path))
    }

    @Test
    fun eventChangeDoesNotSuggestAnOfflineCopyExists() {
        var next = view
        val desk = DesktopOrganizerAccess(token, cache()) { next }
        desk.read()
        next = view.copy(event = RegistrationEvent("another", "Different race"))
        val message = assertThrows(WordPressFailure::class.java) { desk.read() }.message.orEmpty()
        assertFalse(message.contains("Your offline copy"))
        assertTrue(message.contains("Lock") && message.contains("Load check-in"))
        assertFalse(Files.exists(path))
    }

    @Test
    fun anotherEventCannotReplaceTheOfflineCopyOnRefresh() {
        var next = view
        val desk = DesktopOrganizerAccess(token, cache()) { next }
        desk.save(desk.read())
        next = view.copy(event = RegistrationEvent("another", "Different race"))
        val message = assertThrows(WordPressFailure::class.java) { desk.read() }.message.orEmpty()
        assertTrue(message.contains("Lock") && message.contains("Load check-in"))
        assertTrue(message.contains("No offline copy was replaced"))
        assertEquals(view, cache().open(token, setOf("lab")))
    }

    @Test
    fun refreshPreservesTheDeadlineAndTransientFailureButDenialErasesTheMatchingCopy() {
        var answer: () -> OrganizerSnapshot = { view }
        val desk = DesktopOrganizerAccess(token, cache()) { answer() }
        assertEquals(view, desk.read())
        assertFalse(Files.exists(path))
        val expiry = desk.save(view)
        now += 5000
        val corrected = view.copy(snapshotId = "two", entries = listOf(view.entries.single().copy(
            revision = "b", organizer = OrganizerDetails(plate = "LAB-777"))))
        answer = { corrected }
        assertEquals(corrected, desk.read())
        assertEquals(expiry, cache().expires())
        assertEquals(corrected, cache().open(token, setOf("lab")))
        answer = { throw WordPressFailure("Offline") }
        assertThrows(WordPressFailure::class.java) { desk.read() }
        assertEquals(corrected, cache().open(token, emptySet()))
        answer = { throw WordPressFailure("Denied", denied = true) }
        val wrong = DesktopOrganizerAccess(WordPressTestSite.token, cache()) { answer() }
        assertThrows(WordPressFailure::class.java) { wrong.read() }
        assertEquals(expiry, cache().expires())
        assertThrows(WordPressFailure::class.java) { desk.read() }
        assertFalse(Files.exists(path))
    }
}
