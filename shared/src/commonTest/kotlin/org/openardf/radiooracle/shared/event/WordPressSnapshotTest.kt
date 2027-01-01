// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import kotlin.test.*
import org.openardf.radiooracle.shared.domain.RaceType

class WordPressSnapshotTest {
    private val listing = """{"api_version":1,"access_level":"registration","events":[{"id":"lab","name":"Test"}]}"""

    @Test
    fun catalogRequiresUniqueSafeIdsEvenWhenLabelsRepeat() {
        // A name is display text. The ID determines the REST path on every platform.
        val many = listing.replace("]}", """,{"id":"second","name":"Test"}]}""")
        val catalog = WordPressRegistrations.catalog(many)
        assertEquals(listOf("lab", "second"), catalog.events.map { it.id })
        assertTrue(catalog.choices("second", setOf("lab")).isEmpty())
        assertEquals("second", catalog.choices(null, setOf("second")).single().id)
        assertFails { WordPressRegistrations.event(many) }
        for (bad in listOf("lab", "../other", "")) {
            assertFails { WordPressRegistrations.catalog(many.replace("second", bad)) }
        }
    }

    @Test
    fun catalogRequiresAnExplicitTokenPurpose() {
        // Without a purpose the app cannot know whether the token is safe to remember.
        val missing = """{"api_version":1,"events":[{"id":"lab","name":"Test"}]}"""
        assertFails { WordPressRegistrations.catalog(missing) }
        for (invalid in listOf("unknown", "roster", "")) {
            assertFails { WordPressRegistrations.catalog(listing.replace("registration", invalid)) }
        }
        assertEquals("lab", WordPressRegistrations.event(listing.replace("registration", "organizer")).id)
    }
    // Deliberately reverse the familiar names and disciplines to catch guesses based on labels.
    private val line = """{"registration_id":"abc","revision":"1","order_ref":"family","quantity":1,
        "payment_state":"pending","name":"Test Runner","first_name":"Test","last_name":"Runner",
        "club":"","si_number":"","si_rent":false,"receiver_rent":true,"issues":["Missing SI number"],
        "selections":[{"race":"Sprint","format":"foot","course":"Blue","category":"","warning":""},
        {"race":"Short","format":"radio_sprint","course":"","category":"","warning":""}]}"""
    private val data = """{"api_version":1,"event":{"id":"lab","name":"Test"},"complete":true,
        "snapshot_id":"v1","record_count":1,"retrieved_at":"2026-12-12T09:10:00Z","payment_counts":{"pending":1},
        "unobserved_fields":[],"summary":{"orders":1,"entries":1,"participants":1,"foot_competitors":1,
        "radio_competitors":1,"races":{"Sprint":1,"Short":1},"missing_si":1,"review":1},"entries":[$line]}"""

    @Test
    fun refusesOrganizerDataInAnOtherwiseValidRoster() {
        // Reject a mixed response even if the server also returned every expected public field.
        val mixed = data.replace("\"club\"", "\"organizer\":{\"plate\":\"PRIVATE\"},\"club\"")
        assertFails { WordPressRegistrations.roster(mixed, "lab") }
    }

    @Test
    fun eventScopedCompleteSnapshotsOnly() {
        assertEquals("lab", WordPressRegistrations.event(listing).id)
        assertFails { WordPressRegistrations.event(listing.replace("version\":1","version\":2")) }
        assertFails { WordPressRegistrations.roster(data, "other") }
    }

    @Test
    fun rejectPartialMalformedOrDuplicateRowsBeforePreview() {
        listOf(
            data.replace("true", "false"), data.replace("version\":1", "version\":2"),
            data.replace("count\":1", "count\":2"), data.replace("v1",""), data.replace("abc",""),
            data.replace("quantity\":1","quantity\":0"), data.replace("Sprint\":1","Sprint\":3"),
            data.replace("count\":1","count\":2").replace(line, "$line,$line"),
            data.replace("registration_id", "missing"), data.dropLast(10)
        ).forEach { broken -> assertFails { WordPressRegistrations.roster(broken, "lab") } }
    }

    @Test
    fun checksDisciplineCountsPerPersonAcrossSelections() {
        val twoRadio = data.replace("\"foot\"", "\"radio_classic\"")
        assertFails { WordPressRegistrations.roster(twoRadio, "lab") }
        val corrected = twoRadio.replace("foot_competitors\":1", "foot_competitors\":0")
        assertEquals(1, WordPressRegistrations.roster(corrected, "lab").summary.radio)
        assertFails { WordPressRegistrations.roster(corrected.replace("radio_competitors\":1", "radio_competitors\":0"), "lab") }
    }

    @Test
    fun formatsDetermineTargetsEvenWhenTheNamesSuggestOtherwise() {
        val roster = WordPressRegistrations.roster(data, "lab")
        val (foot, sprint) = roster.entries.single().selections
        assertEquals(RaceType.ORIENTEERING, foot.raceType)
        assertEquals(RaceType.SPRINT, sprint.raceType)
        assertNull(foot.copy(format = "foot_sprint").raceType)
        assertNull(foot.copy(format = "future").raceType)
        assertNull(sprint.copy(warning = "Check format").raceType)
    }
}
