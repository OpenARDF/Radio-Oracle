// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.material.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.event.*

/** Use fictional inputs only and keep all test requests on the loopback interface. */
class DesktopWordPressReviewUiTest {
    @get:Rule val rule = createComposeRule()

    // Exercise both actions through the same modal with the desired event listed last.
    private fun chooseEvent(action: String, check: (DesktopWordPressMonitor, List<String>) -> Unit) {
        WordPressTestSite.serve(events = { WordPressTestSite.multiple }) { site, paths ->
            val project = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
            val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, project)), null)
            val monitor = DesktopWordPressMonitor()
            rule.setContent { MaterialTheme { DesktopWordPressDialog(work, { _, _ -> error("No changes") }, {}, monitor) } }
            val fields = rule.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(site)
            fields[1].performTextInput(WordPressTestSite.token)
            rule.onNodeWithText(action).performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Choose WordPress event").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, paths.size)
            rule.onNodeWithText("Choose WordPress event").performScrollTo().performClick()
            rule.onNodeWithText("Test event", substring = true).performClick()
            check(monitor, paths)
        }
    }

    @Test
    fun directorSelectsTheEventBeforeLoadingAndPolling() {
        chooseEvent("Retrieve registrations") { monitor, paths ->
            // Choosing an event should finish the original request without a second click.
            rule.waitUntil(10_000) { monitor.current != null }
            rule.onNodeWithText("Refresh now").performScrollTo().performClick()
            rule.waitUntil(10_000) { !monitor.busy && paths.size == 5 }
            assertEquals(2, paths.count { it.endsWith("/lab/registrations") })
        }
    }

    @Test
    fun choosingWhileTestingChecksTheEventWithoutLoadingItsRoster() {
        chooseEvent("Test connection") { monitor, paths ->
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Connected to Test event").fetchSemanticsNodes().isNotEmpty() }
            assertTrue(paths.all { it.endsWith("/events") })
            assertNull(monitor.current)
            rule.onNodeWithText("Retrieve registrations").performClick()
            rule.waitUntil(10_000) { monitor.current != null }
            assertEquals(1, paths.count { it.endsWith("/lab/registrations") })
        }
    }

    // Switching targets must discard the Practice inclusion before a championship import.
    @Test
    fun practiceNeedsNoAddClickButChangingToAChampionshipRequiresOne() {
        val base = EventProjectFactory.createEmptyProject("practice", "Radio", "2026-12-12T10:00:00")
        val practice = EventProjectEditor.addCategory(base, "women", "W21")
        val formal = practice.copy(raceData = practice.raceData.copy(race = practice.raceData.race.copy(raceLevel = RaceLevel.NATIONAL)))
        val work = DesktopWordPressImport(listOf(
            DesktopSpreadsheetCompetitorImportTarget("p", "Practice", null, practice),
            DesktopSpreadsheetCompetitorImportTarget("c", "Championship", null, formal)), null)
        val entry = RegistrationEntry("a", "v", "order", 1, "paid", "Test Runner", "Test", "Runner",
            "", "12345", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "W21", "")), emptyList())
        val roster = RegistrationRoster(1, RegistrationEvent("test", "Test event"), true, "id", "now", 1,
            mapOf("paid" to 1), emptyList(), RegistrationSummary(1, 1, 1, mapOf("80m" to 1), 1, 0, 0, 0), listOf(entry))
        var applied: Map<String, RaceApproval>? = null
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, { applied = it }, {}) } }
        val apply = rule.onNodeWithTag("wordpress-apply")
        val add = rule.onNodeWithTag("wordpress-add-80m-a")
        rule.onNodeWithText("Choose Race File").performScrollTo().performClick()
        rule.onNodeWithText("Practice · Classic 80m").performClick()
        apply.assertIsEnabled().performClick()
        add.assertDoesNotExist()
        assertEquals(RaceApproval("p", mapOf("a" to RegistrationAssignment("women", false))), applied?.get("80m"))
        rule.onNodeWithText("Practice · Classic 80m").performScrollTo().performClick()
        rule.onNodeWithText("Championship · Classic 80m").performClick()
        apply.assertIsNotEnabled()
        add.assertIsOff().performScrollTo().performClick()
        apply.assertIsEnabled().performClick()
        assertEquals("c", applied?.get("80m")?.targetId)
    }

    @Test
    fun openPracticeNeedsNoGenderChoiceEvenWhenPaymentRequiresReview() {
        val file = EventProjectEditor.addCategory(
            EventProjectFactory.createEmptyProject("practice", "Radio", "2026-12-12T10:00:00"), "open", "Open")
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("p", "Radio", null, file)), null)
        val paid = RegistrationEntry("a", "v", "order", 1, "paid", "Test Runner", "Test", "Runner",
            "", "12345", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "", "")), emptyList())
        val pending = paid.copy(id = "b", order = "other", payment = "pending", si = "98765", name = "New Runner", first = "New")
        val roster = RegistrationRoster(1, RegistrationEvent("test", "Test event"), true, "id", "now", 2,
            mapOf("paid" to 1, "pending" to 1), emptyList(),
            RegistrationSummary(2, 2, 2, mapOf("80m" to 2), 2, 0, 0, 0), listOf(paid, pending))
        var applied: Map<String, RaceApproval>? = null
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, { applied = it }, {}) } }
        rule.onNodeWithText("Choose Race File").performScrollTo().performClick()
        rule.onNodeWithText("Radio · Classic 80m").performClick()
        rule.onNodeWithTag("wordpress-add-80m-b").assertIsEnabled().assertIsOff()
        rule.onNodeWithTag("wordpress-apply").performClick()
        assertEquals(mapOf("a" to RegistrationAssignment("open", true)), applied?.get("80m")?.rows)
        rule.onNodeWithTag("wordpress-add-80m-b").performScrollTo().performClick()
        rule.onNodeWithTag("wordpress-apply").performClick()
        assertEquals(setOf("a", "b"), applied?.get("80m")?.rows?.keys)
    }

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
    fun connectingRefreshingAndStoppingDoesNotLeaveAFalseConnectionMessage() {
        WordPressTestSite.serve { site, paths ->
            val project = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
            val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, project)), null)
            val monitor = DesktopWordPressMonitor()
            rule.setContent { MaterialTheme { DesktopWordPressDialog(work, { _, _ -> error("No changes") }, {}, monitor) } }
            val fields = rule.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(site)
            fields[1].performTextInput(WordPressTestSite.token)
            rule.onNodeWithText("Retrieve registrations").performClick()
            rule.waitUntil(10_000) { monitor.current != null }
            rule.onNodeWithText("Refresh now").performScrollTo().performClick()
            rule.waitUntil(10_000) { !monitor.busy && paths.size == 4 }
            rule.onNodeWithText("Stop and disconnect session").performScrollTo().performClick()
            rule.onNodeWithText("Retrieve registrations").assertIsDisplayed()
            rule.onNodeWithText("Connected to Test event").assertDoesNotExist()
        }
    }

    @Test
    fun existingRaceIsRecognizedAndOnlyCheckedCorrectionsAreApplied() {
        val event = RegistrationEvent("lab", "Test event")
        val selection = RegistrationSelection("80m", "radio_classic", "Green", "", "")
        val line = RegistrationEntry("a", "v1", "family", 1, "paid", "Test Runner", "Test", "Runner",
            "Local", "12345", false, false, listOf(selection), emptyList())
        val original = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
        val project = RegistrationReview(event, listOf(line), "80m", original)
            .apply(mapOf("a" to RegistrationAssignment(null, true))) { "runner" }
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, project)), null)
        val roster = RegistrationRoster(1, event, true, "id", "10:00", 1, mapOf("paid" to 1), emptyList(),
            RegistrationSummary(1, 1, 1, mapOf("80m" to 1), 1, 0, 0, 0),
            listOf(line.copy(club = "New", revision = "v2", si = "98765")))
        val monitor = DesktopWordPressMonitor()
        val empty = roster.copy(snapshotId = "empty", retrievedAt = "10:03", count = 0, payments = emptyMap(),
            summary = RegistrationSummary(0, 0, 0, emptyMap(), 0, 0, 0, 0), entries = emptyList())
        monitor.connect(roster) { empty }
        var applied: Map<String, RaceApproval>? = null
        rule.setContent { MaterialTheme { DesktopWordPressDialog(work, { _, rows -> applied = rows }, {}, monitor) } }
        val apply = rule.onNodeWithTag("wordpress-apply")
        apply.assertIsNotEnabled()
        rule.onNodeWithText("Keep assigned SI card", substring = true).assertExists()
        rule.onNodeWithTag("wordpress-field-80m-runner-a-CLUB").performScrollTo().performClick()
        apply.assertIsNotEnabled()
        rule.onNodeWithTag("wordpress-review-80m-runner-a").performScrollTo().performClick()
        apply.assertIsEnabled().performClick()
        assertEquals(mapOf("runner" to RegistrationEdit("a", "v2", setOf(RegistrationField.CLUB))),
            applied?.get("80m")?.edits)
        rule.onNodeWithText("Polling off").performScrollTo().performClick()
        rule.onNodeWithText("Every 5 minutes").performClick()
        rule.runOnIdle { assertEquals(5, monitor.minutes) }
        rule.onNodeWithText("Refresh now").performScrollTo().performClick()
        rule.waitForIdle()
        apply.assertIsNotEnabled()
        rule.onNodeWithText("Review latest").assertIsDisplayed().performClick()
        rule.onNodeWithText("Missing from WordPress", substring = true).assertExists()
        apply.assertIsNotEnabled()
        rule.onNodeWithText("Stop and disconnect session").performScrollTo().performClick()
        rule.runOnIdle { assertNull(monitor.current); assertEquals(0, monitor.minutes) }
    }

    @Test
    fun repeatReviewCanFocusOnChangesAndStillShowEveryParticipant() {
        val project = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
        val entry = RegistrationEntry("a", "v", "order", 1, "paid", "Unchanged Runner", "Unchanged", "Runner",
            "", "", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "", "")), emptyList())
        val roster = RegistrationRoster(1, RegistrationEvent("test", "Test event"), true, "id", "now", 1,
            mapOf("paid" to 1), emptyList(), RegistrationSummary(1, 1, 1, mapOf("80m" to 1), 1, 0, 1, 0), listOf(entry))
        val linked = RegistrationReview(roster.event, roster.entries, "80m", project)
            .apply(mapOf("a" to RegistrationAssignment(null, true))) { "runner" }
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, linked)), null)
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, {}, {}) } }
        val unchanged = rule.onNodeWithText("Unchanged Runner", substring = true)
        unchanged.assertDoesNotExist()
        rule.onNodeWithText("Show unchanged (1)").performScrollTo().performClick()
        unchanged.assertExists()
        rule.onNodeWithTag("wordpress-apply").assertIsNotEnabled()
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
