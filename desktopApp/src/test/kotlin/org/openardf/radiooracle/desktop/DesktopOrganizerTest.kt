// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openardf.radiooracle.shared.event.*

class DesktopOrganizerTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun privateReadRequiresItsOwnRouteAndValidatesTheCurrentRaceBeforeRequestingDetails() {
        WordPressTestSite.serve { site, paths ->
            val roster = DesktopWordPressClient(site, WordPressTestSite.token)
            val denial = assertThrows(WordPressFailure::class.java) { roster.organizer() }
            assertTrue(denial.denied)
            assertTrue(paths.single().endsWith("/events"))
            assertTrue(roster.load().entries.isEmpty())
            val privateClient = DesktopWordPressClient(site, WordPressTestSite.organizerToken)
            assertThrows(WordPressFailure::class.java) { privateClient.organizer(setOf("other")) }
            assertTrue(paths.last().endsWith("/events"))
            val details = privateClient.organizer(setOf("lab"))
            assertEquals("LAB-301", details.entries.single().organizer.plate)
            assertFalse(paths.any { it.contains(WordPressTestSite.organizerToken) })
        }
    }

    @Test
    fun grayOwlOrganizerThroughWordPress() {
        val privatePath = System.getProperty("radiooracle.wordpressOrganizerToken")
        org.junit.Assume.assumeTrue("Requires the isolated Gray Owl organizer lab", privatePath != null)
        val site = "http://127.0.0.1:8787"
        val token = Files.readString(Path.of(privatePath)).trim()
        val registrationToken = Files.readString(Path.of(System.getProperty("radiooracle.wordpressLabToken"))).trim()
        val ordinary = grayOwlRosterClient(registrationToken)
        assertTrue(assertThrows(WordPressFailure::class.java) { ordinary.organizer() }.denied)
        val roster = ordinary.load()
        assertEquals("Gray Owl registration lab", roster.event.name)
        val client = DesktopWordPressClient(site, token)
        val view = client.organizer(setOf(roster.event.id))
        // Both temporary and personal grants in the evaluation lab have an end date.
        assertTrue(requireNotNull(view.accessExpiresAt) > System.currentTimeMillis() / 1000)
        assertEquals(18, view.count)
        assertEquals(17, view.orders.size)
        assertTrue(view.orders.all { it.maps == 0 && !it.needsReview })
        assertEquals(setOf("Aster Owl", "Birch Owl"), view.orders.single { it.people.size == 2 }.people.map { it.name }.toSet())
        val names = "Aster Birch Cedar Daisy Elm Fern Grove Hazel Iris Juniper Kestrel Linden Maple Nutmeg Oak Pine Quartz Rowan"
        // Use the public line ID as the join. Store order and discipline ordering may differ.
        names.split(" ").forEachIndexed { index, first ->
            val n = index + 1
            val public = roster.entries.single { it.first == first }
            val privateRow = view.entries.single { it.id == public.id }
            assertEquals(public.name, privateRow.name)
            assertEquals(public.order, privateRow.order)
            val details = privateRow.organizer
            assertTrue(details.email == "owl$n@example.invalid" && details.phone == "202-555-01" + n.toString().padStart(2, '0'))
            assertTrue(details.vehicle == "LAB-" + (300 + n) + " Test Wagon")
            assertEquals(public.id, view.search("LAB" + (300 + n)).single().id)
        }
        // A prior phone correction is simulated locally. Refresh against the unchanged
        // store, then reopen without network access and exercise the event-end purge.
        val path = folder.root.toPath().resolve("private/check-in.enc")
        val cache = DesktopOrganizerCache(path)
        val earlier = view.copy(snapshotId = "prior", entries = view.entries.mapIndexed { index, row ->
            if (index == 0) row.copy(revision = "prior", organizer = row.organizer.copy(phone = "old")) else row
        })
        assertTrue(cache.save(earlier, token) <= view.accessDeadlineMillis)
        val access = DesktopOrganizerAccess(token, cache) { client.organizer(setOf(roster.event.id)) }
        val latest = access.read()
        assertEquals(setOf(view.entries.first().id), latest.changesFrom(earlier).updated)
        assertEquals(view.snapshotId, latest.snapshotId)
        assertTrue(latest.changesFrom(view).updated.isEmpty())
        val offline = DesktopOrganizerCache(path).open(token, setOf(roster.event.id))
        assertEquals(latest, offline)
        assertEquals(18, offline.search("Test Wagon").size)
        assertThrows(WordPressFailure::class.java) { cache.open(registrationToken, emptySet()) }
        val encrypted = Files.readString(path)
        assertFalse(encrypted.contains(token) || encrypted.contains("example.invalid") || encrypted.contains("Test Wagon"))
        cache.purge()
        assertFalse(Files.exists(path))
    }
}
