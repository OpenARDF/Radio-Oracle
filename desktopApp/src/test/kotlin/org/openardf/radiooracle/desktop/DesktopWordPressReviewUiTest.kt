// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.event.*
import java.nio.file.Files
import java.nio.file.Path

/** Use fictional inputs only and keep all test requests on the loopback interface. */
class DesktopWordPressReviewUiTest {
    @get:Rule val rule = createComposeRule()

    // Render only synthetic examples. Never capture credentials or a downloaded participant list.
    private fun capture(name: String) {
        val dir = Files.createDirectories(Path.of("build/reports/wordpress-review"))
        val bitmap = rule.onNodeWithTag("desktop-alert").captureToImage().asSkiaBitmap()
        org.jetbrains.skia.Image.makeFromBitmap(bitmap).use { image ->
            Files.write(dir.resolve("$name.png"), requireNotNull(image.encodeToData()).bytes)
        }
    }

    @Test
    fun grayOwlReviewFiltersByReasonAndRaceAndCountsPineOnlyOnce() {
        // Local synthetic distribution for CI. The opt-in import suite separately checks the actual lab feed.
        val event = RegistrationEvent("lab", "Gray Owl registration lab")
        val races = mapOf("80m" to "radio_classic", "Sprint" to "radio_sprint", "Orienteering" to "foot")
        val names = "Pine Fern Oak Grove Hazel Quartz Rowan Aster Birch Kestrel Linden Cedar Daisy Elm Iris Juniper Maple Nutmeg"
        val entries = names.split(" ").mapIndexed { index, name ->
            val missing = index < 3 || index in 7..10
            val rental = name == "Quartz" || name == "Cedar"
            val choices = races.filterKeys { index < 7 || it == "Orienteering" }
            RegistrationEntry(name, "one", if (name == "Birch") "Aster" else name, 1,
                if (name == "Pine") "pending" else "paid", "$name Owl", name, "Owl", "",
                if (missing || rental) "" else (710000 + index).toString(), rental, name in listOf("Pine", "Quartz"),
                choices.map { RegistrationSelection(it.key, it.value, "", "", "") },
                if (missing) listOf("Missing SI number") else emptyList())
        }
        val roster = RegistrationRoster(1, event, true, "snapshot", "now", 18, mapOf("paid" to 16, "pending" to 1),
            emptyList(), RegistrationSummary(17, 18, 18, mapOf("80m" to 7, "Sprint" to 7, "Orienteering" to 18),
                7, 18, 7, 7), entries)
        val targets = entries.first().selections.map { selection ->
            val name = selection.race
            val empty = EventProjectEditor.addCategory(
                EventProjectFactory.createEmptyProject(name, name, "2026-12-12T10:00:00"), "open", "Open")
            val file = empty.copy(raceData = empty.raceData.copy(race = empty.raceData.race.copy(
                raceType = requireNotNull(selection.raceType))))
            DesktopSpreadsheetCompetitorImportTarget(name, name, null, file)
        }
        val matches = WordPressRaceMatches(event.id, roster.snapshotId, races.keys.associateWith { it })
        val work = DesktopWordPressImport(targets, Path.of("synthetic.roseries"), priorMatches = matches)
        val monitor = DesktopWordPressMonitor().apply { connect(roster) { roster } }
        rule.setContent { MaterialTheme { DesktopWordPressDialog(work, { _, approvals ->
            assertEquals(listOf(4, 4, 11), approvals.values.map { it.rows.size }.sorted())
        }, {}, monitor) } }
        rule.onNodeWithText("18 foot · 7 radio · 7 missing SI numbers · 7 flagged by WordPress").assertExists()
        // A director may be near the bottom of the last race when opening the review list.
        rule.onNodeWithTag("wordpress-si-Orienteering-Linden").performScrollTo()
        rule.onNodeWithText("Registrations requiring review").performClick()
        rule.onNodeWithText("All races").assertIsDisplayed()
        rule.onNodeWithText("7 registrants · 13 race entries").assertIsDisplayed()
        rule.onAllNodesWithText("Review").assertCountEquals(7)
        capture("gray-owl-review")
        rule.onNodeWithText("All races").performScrollTo().performClick()
        rule.onNodeWithText("Sprint").performClick()
        rule.onAllNodesWithText("Review").assertCountEquals(3)
        rule.onNode(hasSetTextAction()).performTextInput("payment")
        rule.onAllNodesWithText("Review").assertCountEquals(1)
        rule.onNodeWithText("Pine Owl").assertExists()
        rule.onNodeWithText("Apply · 19 new · 0 reviewed").performClick()
        rule.onNodeWithText("Still to review · 7 registrants · 13 race entries").assertIsDisplayed()
        capture("gray-owl-summary")
        rule.runOnIdle {
            assertEquals(13, monitor.reviewCount)
            monitor.closeDialog()
            assertFalse(monitor.connected)
            assertEquals(matches, monitor.matches)
            assertSame(roster, monitor.current)
        }
    }

    @Test
    fun headingFollowsTheSelectedRaceWithoutCountingExtraReadouts() {
        val empty = EventProjectFactory.createEmptyProject("p", "Radio", "2026-12-12T10:00:00")
        val manual = EventProjectEditor.addCompetitor(empty, "id", "Aster", "Owl", "", "").raceData
        val race = mutableStateOf(empty.raceData)
        val pending = mutableStateOf<Int?>(null)
        var clicked = false
        rule.setContent { MaterialTheme { CompetitorRosterHeader(race.value, pending.value) { clicked = true } } }
        rule.onNodeWithText("Competitors (0)").assertIsDisplayed()
        rule.onNodeWithText("Registrations requiring review").assertIsNotEnabled()
        rule.runOnIdle { race.value = manual.copy(competitorData = manual.competitorData + manual.competitorData) }
        rule.onNodeWithText("Competitors (1)").assertIsDisplayed()
        rule.runOnIdle { pending.value = 0 }
        rule.onNodeWithText("Review complete").assertExists()
        rule.onNodeWithText("Registrations requiring review").assertIsNotEnabled()
        rule.runOnIdle { pending.value = 13 }
        rule.onNodeWithText("Registrations requiring review (13)").performClick()
        assertTrue(clicked)
    }

    @Test
    fun finishingAnImportCannotChooseDestinationsForADifferentWordPressEvent() {
        val project = EventProjectEditor.addCategory(
            EventProjectFactory.createEmptyProject("p", "Radio", "2026-12-12T10:00:00"), "open", "Open")
        val target = DesktopSpreadsheetCompetitorImportTarget("p", "Radio", null, project)
        val line = RegistrationEntry("new", "1", "family", 1, "paid", "Test Owl", "Test", "Owl",
            "", "654321", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "", "")), emptyList())
        val roster = RegistrationRoster(1, RegistrationEvent("different", "Other event"), true, "id", "now", 1,
            mapOf("paid" to 1), emptyList(), RegistrationSummary(1, 1, 1, mapOf("80m" to 1), 1, 0, 0, 0), listOf(line))
        val work = DesktopWordPressImport(listOf(target), null,
            priorMatches = WordPressRaceMatches("lab", roster.snapshotId, mapOf("80m" to "p")))
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, {}, {}) } }
        rule.onNodeWithTag("wordpress-apply").assertIsNotEnabled()
        rule.onNodeWithText("Choose Race File").assertExists()
    }

    @Test
    fun practiceReceiptSeparatesRaceEntriesFromPeople() {
        val project = EventProjectEditor.addCategory(
            EventProjectFactory.createEmptyProject("p", "Radio", "2026-12-12T10:00:00"), "open", "Open")
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("p", "Radio", null, project)), null)
        val clean = RegistrationEntry("a", "1", "family", 1, "paid", "Aster Owl", "Aster", "Owl",
            "", "654321", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "", "")), emptyList())
        val other = clean.copy(id = "b", name = "Birch Owl", first = "Birch", si = "")
        val roster = RegistrationRoster(1, RegistrationEvent("lab", "Gray Owl"), true, "id", "now", 2,
            mapOf("paid" to 1), emptyList(), RegistrationSummary(1, 2, 2, mapOf("80m" to 2), 2, 0, 1, 0), listOf(clean, other))
        val monitor = DesktopWordPressMonitor().apply { connect(roster) { roster } }
        val session = mutableStateOf(work)
        var saved = project
        var cancelled = false
        var attempts = 0
        rule.setContent { MaterialTheme {
            DesktopWordPressDialog(session.value, { source, approved ->
                if (++attempts == 1) error("synthetic write failure")
                saved = session.value.apply(source, approved) {}.values.single()
            }, { cancelled = true }, monitor, onReview = { matches ->
                session.value = DesktopWordPressImport(listOf(work.targets.single().copy(projectFile = saved)),
                    null, reviewOnly = true, priorMatches = matches)
            })
        } }
        rule.onNodeWithText("Choose Race File").performScrollTo().performClick()
        rule.onNodeWithText("Radio · Classic 80m").performClick()
        rule.onNodeWithTag("wordpress-apply").performClick()
        rule.onNodeWithText("Failed").assertIsDisplayed()
        rule.onNodeWithText("Check the Race Files", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Success").assertDoesNotExist()
        rule.onNodeWithText("synthetic write failure", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("wordpress-apply").performClick()
        rule.onNodeWithText("Registration import complete").assertIsDisplayed()
        rule.onNodeWithText("Success").assertIsDisplayed()
        rule.onNodeWithText("1 registrant · 1 race entry", substring = true).assertExists()
        capture("receipt")
        rule.onNodeWithText("Finish").assertIsDisplayed()
        rule.onNodeWithText("Registrations requiring review").assertIsDisplayed().performClick()
        rule.onNodeWithText("Birch Owl").assertExists()
        rule.onNodeWithText("Aster Owl", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Review").performScrollTo().performClick()
        rule.onNodeWithTag("wordpress-add-80m-b").performScrollTo().performClick()
        rule.onNodeWithText("Apply · 1 new · 0 reviewed").assertIsEnabled()
        rule.onNodeWithText("Leave for later").performScrollTo().performClick()
        rule.onNodeWithText("Left for later", substring = true).assertExists()
        rule.onNodeWithTag("wordpress-apply").assertIsNotEnabled()
        rule.onNodeWithText("Cancel").performClick()
        assertTrue(cancelled)
        assertEquals("Aster", saved.raceData.competitorData.single().competitorCategory.competitor.firstName)
    }

    @Test
    fun reviewGroupsByRegistrationAndAllowsALocalMissingCardDecision() {
        val project = EventProjectEditor.addCategory(
            EventProjectFactory.createEmptyProject("race", "Radio", "2026-12-12T10:00:00"), "open", "Open")
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("p", "Radio", null, project)), null)
        val missing = RegistrationEntry("a", "1", "family", 1, "pending", "Aster Owl", "Aster", "Owl",
            "", "", false, false, listOf(RegistrationSelection("80m", "radio_classic", "", "", "")), listOf("Missing SI number"))
        val clean = missing.copy(id = "b", order = "second", name = "Birch Owl", first = "Birch", si = "654321", issues = emptyList(), payment = "paid")
        val roster = RegistrationRoster(1, RegistrationEvent("lab", "Gray Owl"), true, "id", "now", 2,
            mapOf("paid" to 1, "pending" to 1), emptyList(), RegistrationSummary(1, 2, 2, mapOf("80m" to 2), 2, 0, 1, 1),
            listOf(missing, clean))
        var result: EventProjectFile? = null
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, {
            var id = 0
            result = work.review(roster, "80m", work.targets.single()).apply(it.getValue("80m").rows) { (++id).toString() }
        }, {}) } }
        rule.onNodeWithText("Choose Race File").performScrollTo().performClick()
        rule.onNodeWithText("Radio · Classic 80m").performClick()
        rule.onNodeWithText("Registrations requiring review").assertIsDisplayed().performClick()
        rule.onNodeWithText("1 registrant · 1 race entry").assertExists()
        rule.onNodeWithText("Birch Owl", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Review").performScrollTo().performClick()
        rule.onNodeWithText("Payment pending", substring = true).assertExists()
        capture("missing-card")
        val card = rule.onNodeWithTag("wordpress-si-80m-a")
        val add = rule.onNodeWithTag("wordpress-add-80m-a")
        card.performScrollTo().performTextInput("654321")
        add.assertIsNotEnabled()
        card.performTextReplacement("650123")
        add.performScrollTo().performClick()
        rule.onNodeWithText("Apply · 2 new · 0 reviewed").performClick()
        assertEquals(setOf(650123, 654321), result!!.raceData.competitorData.map { it.competitorCategory.competitor.siNumber }.toSet())
        assertEquals("", missing.si)
    }

    @Test
    fun oneApprovalCanPreviewTheSameClubRemovalAcrossNamedRaces() {
        val event = RegistrationEvent("lab", "Gray Owl")
        val races = listOf("Day one", "Day two")
        val line = RegistrationEntry("fern", "1", "one", 1, "paid", "Fern Owl", "Fern", "Owl", "Old club",
            "654321", false, false, races.map { RegistrationSelection(it, "radio_classic", "", "", "") }, emptyList())
        val work = DesktopWordPressImport(races.map { race ->
            val original = EventProjectFactory.createEmptyProject(race, race, "2026-12-12T10:00:00")
            val linked = RegistrationReview(event, listOf(line), race, original)
                .apply(mapOf("fern" to RegistrationAssignment(null, true))) { "local" }
            DesktopSpreadsheetCompetitorImportTarget(race, race, null, linked)
        }, null)
        val roster = RegistrationRoster(1, event, true, "id", "now", 1, mapOf("paid" to 1), emptyList(),
            RegistrationSummary(1, 1, 1, races.associateWith { 1 }, 1, 0, 0, 0), listOf(line.copy(revision = "2", club = "")))
        var approved = emptyMap<String, RaceApproval>()
        rule.setContent { MaterialTheme { WordPressReviewPanel(work, roster, { approved = it }, {}) } }
        rule.onNodeWithTag("wordpress-field-Day one-local-fern-CLUB").performScrollTo().performClick()
        rule.onNodeWithText("Awaiting approval", substring = true).assertExists()
        rule.onNodeWithText("Approve club removal for Day one, Day two").performScrollTo()
        capture("club-correction")
        // Keep Cancel and Apply together in the standard dialog so decisions have room.
        val cancel = rule.onNodeWithText("Cancel").fetchSemanticsNode().boundsInRoot
        val apply = rule.onNodeWithTag("wordpress-apply").fetchSemanticsNode().boundsInRoot
        assertTrue("Apply and Cancel should be in the same row", cancel.center.y in apply.top..apply.bottom)
        rule.onNodeWithTag("wordpress-apply").assertIsNotEnabled()
        rule.onNodeWithText("Approve club removal for Day one, Day two").performScrollTo().performClick()
        rule.onNodeWithText("Apply · 0 new · 2 reviewed").performClick()
        assertEquals(races.toSet(), approved.keys)
        approved.values.forEach { assertEquals(setOf(RegistrationField.CLUB), it.edits.getValue("local").fields) }
        rule.onNodeWithTag("wordpress-field-Day two-local-fern-CLUB").performScrollTo().performClick()
        rule.onNodeWithText("Apply · 0 new · 1 reviewed").assertExists()
        rule.onNodeWithText("Choose fields to change or keep the local values for Day two.").assertExists()
        rule.onAllNodesWithText("Leave for later").onFirst().performScrollTo().performClick()
        rule.onNodeWithTag("wordpress-apply").assertIsNotEnabled()
        rule.onNodeWithTag("wordpress-field-Day two-local-fern-CLUB").performScrollTo().performClick()
        rule.onNodeWithText("Approve club removal for Day one, Day two").assertDoesNotExist()
        rule.onNodeWithText("Approve club removal for Day two").assertExists()
    }

    private fun openConnection(site: String, token: String): DesktopWordPressMonitor {
        val project = EventProjectFactory.createEmptyProject("target", "Radio", "2026-12-12T10:00:00")
        val work = DesktopWordPressImport(listOf(DesktopSpreadsheetCompetitorImportTarget("target", "Radio", null, project)), null)
        val monitor = DesktopWordPressMonitor()
        rule.setContent { MaterialTheme { DesktopWordPressDialog(work, { _, _ -> error("No changes") }, {}, monitor) } }
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(site)
        fields[1].performTextInput(token)
        return monitor
    }

    private fun checkResult(label: String, color: Color) {
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText("Test connection") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(label).assertIsDisplayed()
        // Sample the banner padding, independent of font size and glyph rendering.
        val banner = rule.onNodeWithTag("wordpress-connection-result").assertIsDisplayed()
        val pixels = banner.captureToImage().toPixelMap()
        assertEquals(color, pixels[pixels.width / 2, 2])
    }

    @Test
    fun singleEventTestExplainsHowToRecoverThenShowsTheNextAction() {
        WordPressTestSite.serve { site, paths ->
            val monitor = openConnection(site, "1".repeat(64))
            val test = rule.onNodeWithText("Test connection")
            val fields = rule.onAllNodes(hasSetTextAction())
            test.performClick()
            checkResult("Failed", DesktopPalette.Error)
            rule.onNodeWithText("Access denied.", substring = true).assertIsDisplayed()
            rule.onNodeWithText("Copy a current Registration token", substring = true).assertIsDisplayed()
            rule.onNodeWithText("website administrator", substring = true).assertIsDisplayed()
            capture("connection-denied")
            fields[1].performTextReplacement(WordPressTestSite.token)
            rule.onNodeWithText("Failed").assertDoesNotExist()
            test.performClick()
            checkResult("Success", Color(0xFF2E7D32))
            rule.onNodeWithText("Connected to Test event").assertIsDisplayed()
            rule.onNodeWithText("Select Retrieve registrations to review the entries.").assertIsDisplayed()
            capture("connection-success")
            fields[0].performTextReplacement("invalid")
            rule.onNodeWithText("Success").assertDoesNotExist()
            fields[1].performTextReplacement(WordPressTestSite.token)
            test.performClick()
            checkResult("Failed", DesktopPalette.Error)
            rule.onNodeWithText("Copy the Events URL", substring = true).assertIsDisplayed()
            assertTrue(paths.size == 2 && paths.all { it.endsWith("/events") })
            assertNull(monitor.current)
        }
    }

    @Test
    fun incompleteRegistrationTokenGetsSpecificHelpBeforeSending() {
        WordPressTestSite.serve { site, paths ->
            openConnection(site, "123")
            rule.onNodeWithText("Test connection").performClick()
            checkResult("Failed", DesktopPalette.Error)
            rule.onNodeWithText("Copy the Registration token", substring = true).assertIsDisplayed()
            assertTrue(paths.isEmpty())
        }
    }

    // Exercise both actions through the same modal with the desired event listed last.
    private fun chooseEvent(action: String, check: (DesktopWordPressMonitor, List<String>) -> Unit) {
        WordPressTestSite.serve(events = { WordPressTestSite.multiple }) { site, paths ->
            val monitor = openConnection(site, WordPressTestSite.token)
            rule.onNodeWithText(action).performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Choose WordPress event").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(1, paths.size)
            rule.onNodeWithTag("wordpress-connection-result").assertDoesNotExist()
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
            rule.onNodeWithText("Success").assertIsDisplayed()
            rule.onNodeWithText("Match each race", substring = true).assertIsDisplayed()
            rule.onNodeWithText("Refresh now").performScrollTo().performClick()
            rule.waitUntil(10_000) { !monitor.busy && paths.size == 5 }
            rule.onNodeWithText("Registrations refreshed.").assertIsDisplayed()
            assertEquals(2, paths.count { it.endsWith("/lab/registrations") })
        }
    }

    @Test
    fun choosingWhileTestingChecksTheEventWithoutLoadingItsRoster() {
        chooseEvent("Test connection") { monitor, paths ->
            rule.waitUntil(10_000) { rule.onAllNodesWithText("Connected to Test event").fetchSemanticsNodes().isNotEmpty() }
            checkResult("Success", Color(0xFF2E7D32))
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
        rule.onNodeWithText("Events URL").assertExists()
        rule.onNodeWithText("Paste Events URL and Registration token").assertExists()
        rule.onNodeWithText("Copy Events URL and Registration token", substring = true).assertExists()
        rule.onNodeWithText("Registration token").assertExists()
        rule.onNodeWithText("Retrieve registrations from WordPress").assertExists()
        rule.onNodeWithText("Test connection").assertExists()
        rule.onNodeWithText("Device access", substring = true).assertTextContains("assistant", substring = true)
        rule.onNodeWithText("Connect Radio-Oracle", substring = true).assertExists()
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
        // A combined clipboard value must never appear in the visible address.
        url.performTextReplacement("Radio-Oracle · Registration token\nhttps://club.invalid/wp-json/radio-oracle/v1/events\n" + "a".repeat(64))
        url.assertTextContains("https://other.invalid")
        rule.onNodeWithText("Use Paste Events URL and Registration token", substring = true).assertExists()
    }

    @Test
    fun connectingRefreshingAndStoppingDoesNotLeaveAFalseConnectionMessage() {
        WordPressTestSite.serve { site, paths ->
            val monitor = openConnection(site, WordPressTestSite.token)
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
        // Finish closes the receipt. Reopen the polling session with fresh Race File references.
        val currentWork = mutableStateOf(work)
        rule.setContent { MaterialTheme {
            DesktopWordPressDialog(currentWork.value, { _, rows -> applied = rows }, {
                currentWork.value = DesktopWordPressImport(work.targets, null)
            }, monitor)
        } }
        val apply = rule.onNodeWithTag("wordpress-apply")
        apply.assertIsNotEnabled()
        rule.onNodeWithText("Keep assigned SI card", substring = true).assertExists()
        rule.onNodeWithTag("wordpress-field-80m-runner-a-CLUB").performScrollTo().performClick()
        apply.assertIsNotEnabled()
        rule.onNodeWithTag("wordpress-review-80m-runner-a").performScrollTo().performClick()
        apply.assertIsEnabled().performClick()
        assertEquals(mapOf("runner" to RegistrationEdit("a", "v2", setOf(RegistrationField.CLUB))),
            applied?.get("80m")?.edits)
        rule.onNodeWithText("Finish").performClick()
        rule.onNodeWithText("Automatic checks off").performScrollTo().performClick()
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
