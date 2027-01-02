// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import kotlin.test.*

class WordPressOrganizerTest {
    private val row = """{"registration_id":"a","revision":"one","order_ref":"family","name":"Casey Example",
        "organizer":{"email":"casey@example.invalid","cell_phone":"202-555-0111","plate":"LAB-123",
        "make":"Sample","model":"Wagon","vehicle":"Blue car","extra_maps":"2~ Extra maps","comments":"  Bring\nmap  "}}"""
    private val response = """{"api_version":1,"event":{"id":"lab","name":"Test"},"complete":true,
        "snapshot_id":"one","record_count":1,"retrieved_at":"2026-12-12T10:00:00Z","entries":[$row]}"""
    private fun read(value: String = response) = WordPressRegistrations.organizer(value, "lab")

    @Test
    fun optionalAccessDeadlineCannotOverflowTheDeviceClock() {
        // A pre-3.1 response has only the device's own lifetime limit.
        assertEquals(Long.MAX_VALUE, read().accessDeadlineMillis)
        fun limited(seconds: Long) = read(response.dropLast(1) + ""","access_expires_at":$seconds}""")
        assertEquals(1_800_000_000_000L, limited(1_800_000_000).accessDeadlineMillis)
        for (seconds in listOf(0L, -1L, Long.MAX_VALUE)) assertFails { limited(seconds) }
    }

    @Test
    fun acceptsOnlyACompletePrivateSnapshotAndKeepsTextOutOfDiagnostics() {
        val snapshot = read()
        val person = snapshot.entries.single()
        assertEquals("  Bring\nmap  ", person.organizer.comments)
        val rejected = assertFailsWith<IllegalArgumentException> { WordPressRegistrations.organizer(response, "different") }
        assertEquals("A complete Organizer Check-in response for this event is required.", rejected.message)
        listOf(response.replace("complete\":true", "complete\":false"), response.replace("version\":1","version\":2"),
            response.replace("count\":1","count\":0"), response.replace("count\":1","count\":2").replace(row, "$row,$row"),
            response.replace("organizer","wrong"), response.replace("one",""), response.replace("family",""),
            response.replace("\"entries\"", "\"summary\":{},\"entries\""),
            response.replace("2026-12-12T10:00:00Z","nonsense")).forEach { assertFails { read(it) } }
        for (value in listOf(snapshot, person, person.organizer)) {
            assertFalse(value.toString().contains("casey@example.invalid"))
            assertFalse(value.toString().contains("LAB-123"))
        }
    }

    @Test
    fun findsEachParticipantAndPreservesSharedOrderContext() {
        val sibling = row.replace("\"a\"", "\"b\"").replace("Casey", "Taylor")
            .replace("casey@", "taylor@").replace("LAB-123", "LAB-456")
        val view = read(response.replace("count\":1","count\":2").replace(row, "$row,$sibling"))
        assertEquals(1, view.orders.size)
        assertEquals(2, view.orders.single().maps)
        assertTrue(view.orders.single().needsReview)
        for (query in listOf("lab123", "CaSeY", "LAB-123")) assertEquals("a", view.search(query).single().id)
        for (query in listOf("2025550111", "BLUE", "wagon", "sample", "bring", "@example.invalid")) {
            assertEquals(2, view.search(query).size)
        }
        assertTrue(view.search("nonexistent").isEmpty())
        assertEquals(2, view.search("").size)
        // Conflicting answers are for the organizer, never a guessed order total.
        val conflict = view.copy(entries = listOf(view.entries.first(), view.entries.last().copy(
            organizer = OrganizerDetails(extraMaps = "3"))))
        assertNull(conflict.orders.single().maps)
        assertTrue(conflict.orders.single().needsReview)
    }

    @Test
    fun distinguishesExplicitZeroFromMissingOrAmbiguousAnswers() {
        val zero = read(response.replace("2~ Extra maps", "0~ The map with my entry is enough"))
        assertEquals(0, zero.orders.single().maps)
        assertFalse(zero.orders.single().needsReview)
        listOf("", "2 or 3", "1.5", "-1", "999999999999999").forEach {
            assertNull(read(response.replace("2~ Extra maps", it)).orders.single().maps)
        }
        assertNull(read(response.replace("extra_maps", "other")).orders.single().maps)
    }

    @Test
    fun joinsOnlyByEventAndRegistrationAndNeverSavesPrivateFieldsToTheRace() {
        val project = EventProjectFactory.createEmptyProject("race", "Test", "2026-12-12T10:00:00")
        val view = read()
        val entrant = RegistrationEntry("a", "v", "family", 1, "paid", "Local Runner", "Local", "Runner",
            "", "12345", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "", "")), emptyList())
        val file = RegistrationReview(view.event, listOf(entrant), "80m", project)
            .apply(mapOf("a" to RegistrationAssignment(null, false))) { "local-id" }
        val before = EventProjectFileJson.encode(file)
        val links = OrganizerRaceLinks(file.raceData)
        assertEquals(setOf("lab"), links.events)
        assertEquals("local-id", links.find("lab", "a")?.id)
        assertNull(links.find("lab", "other"))
        assertNull(links.find("another", "a"))
        assertEquals("a", view.search("12345", links).single().id)
        assertEquals("a", view.search("local", links).single().id)
        val otherEvent = view.copy(event = RegistrationEvent("another", "Test"))
        assertTrue(otherEvent.search("12345", links).isEmpty())
        val after = EventProjectFileJson.encode(file)
        assertEquals(before, after)
        assertFalse(after.contains("casey@example.invalid") || after.contains("LAB-123"))
    }

    @Test
    fun aMissingCountIsNotReportedAsZeroInTheEventTotal() {
        val noCount = read(response.replace("extra_maps", "other"))
        assertNull(noCount.knownMaps)
        assertEquals(1, noCount.unresolvedOrders)
        val zero = read(response.replace("2~ Extra maps", "0"))
        assertEquals(0L, zero.knownMaps)
        assertEquals(0, zero.unresolvedOrders)
    }

    @Test
    fun tracksPrivateCorrectionsByEventAndIdOnly() {
        val before = read()
        val after = read(response.replace("one", "two").replace("LAB-123", "LAB-777"))
        assertEquals(setOf("a"), after.changesFrom(before).updated)
        assertTrue(after.search("LAB-123").isEmpty())
        assertTrue(after.changesFrom(after).updated.isEmpty())
        val replacement = read(response.replace("\"a\"", "\"b\""))
        assertEquals(setOf("a"), replacement.changesFrom(before).missing)
        assertEquals(setOf("b"), replacement.changesFrom(before).added)
        assertFails { after.changesFrom(before.copy(event = RegistrationEvent("other", "Test"))) }
    }
}
