// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.material.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.openardf.radiooracle.shared.event.*

/** Use fictional inputs only. The connection dialog must discard them without sending a request. */
class DesktopWordPressReviewUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun editingTheDestinationClearsAnyPastedSecretAndSaveChoice() {
        val project = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, project)), null)
        rule.setContent { MaterialTheme { DesktopWordPressDialog(work, { _, _ -> error("Unexpected apply") }, {}) } }
        val fields = rule.onAllNodes(hasSetTextAction())
        val url = fields[0]
        val token = fields[1]
        val retain = rule.onNode(isToggleable())
        token.performTextInput("a".repeat(64))
        retain.performClick()
        retain.assertIsOn()
        url.performTextReplacement("https://other.invalid")
        retain.assertIsOff()
        token.assertTextContains("")
    }

    @Test
    fun requiresMappingGenderAndApprovalAndRetainsWarnings() {
        val project = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, project)), null)
        val row = RegistrationEntry("a", "v", "order", 1, "pending", "Test Runner", "Test", "Runner",
            "", "", false, true, listOf(RegistrationSelection("80m", "radio_classic", "", "", ""),
                RegistrationSelection("Short", "score", "", "", "Score-O needs review")), listOf("Missing SI number"))
        val roster = RegistrationRoster(1, RegistrationEvent("test", "Test event"), true, "id", "now", 1,
            mapOf("pending" to 1), emptyList(), RegistrationSummary(1, 1, 1, mapOf("80m" to 1, "Short" to 1), 1, 1, 1, 1),
            listOf(row))
        var applied: Map<String, RaceApproval>? = null
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, { applied = it }, {}) } }
        val apply = rule.onNodeWithTag("wordpress-apply")
        apply.assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithText("Score-O needs review", substring = true).assertExists()
        rule.onNodeWithText("Choose Race File").performScrollTo().performClick()
        rule.onNodeWithText("Radio · Classic 80m").performClick()
        rule.onAllNodesWithText("Missing SI number", substring = true).onFirst().assertExists()
        val add = rule.onNodeWithTag("wordpress-add-80m-a")
        add.assertIsNotEnabled()
        rule.onNodeWithText("Gender").performScrollTo().performClick()
        rule.onNodeWithText("Women").performClick()
        add.performScrollTo().performClick()
        assertNull(applied)
        apply.assertIsEnabled().performClick()
        assertEquals(mapOf("80m" to RaceApproval("target", mapOf("a" to RegistrationAssignment(null, false)))), applied)
    }
}
