// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.files.CompetitorCsvImportRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordPressRegistrationTest {
    private val project = EventProjectFactory.createEmptyProject("local", "Classic", "2026-12-12T10:00:00")

    @Test
    fun registrationLinkSurvivesRaceFileRoundTripSeparatelyFromPersonId() {
        val row = CompetitorCsvImportRow(null, null, "Test", "Runner", "", true, null, "", "", null, true)
        val saved = EventProjectEditor.importCompetitorRowsWithOutcome(project, listOf(row), { "comp" }, { "cat" })
        // A linked Race File must reopen offline even without the WordPress connection.
        val link = """{"eventId":"lab","registrationId":"reg","revision":"v1","race":"80m","course":"","receiverRent":true}"""
        val text = EventProjectFileJson.encode(saved.projectFile).replace(
            "\"id\": \"comp\"", "\"id\": \"comp\", \"registrationLink\": $link"
        )
        assertTrue(text.contains("registrationLink"))
        val reopened = EventProjectFileJson.decode(text)
        assertEquals("", reopened.raceData.competitorData.single().competitorCategory.competitor.index)
        val json = EventProjectFileJson.encode(reopened)
        assertTrue(json.contains("\"registrationId\": \"reg\""))
        assertTrue(json.contains("\"receiverRent\": true"))
    }
}
