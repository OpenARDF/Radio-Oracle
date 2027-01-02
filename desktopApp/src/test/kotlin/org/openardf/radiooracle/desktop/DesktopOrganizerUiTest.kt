// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import java.util.prefs.Preferences
import java.util.UUID
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openardf.radiooracle.shared.event.EventProjectFactory

class DesktopOrganizerUiTest {
    @get:Rule val rule = createComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val file get() = folder.root.toPath().resolve("check-in.enc")
    private val race = EventProjectFactory.createEmptyProject("race", "Test", "2026-12-12T10:00:00").raceData

    // Use a unique test node and in-memory vault, even if the OS has a saved site.
    private val prefs = Preferences.userRoot().node("test-" + UUID.randomUUID())
    private val secrets = mutableMapOf<String, String>()
    private val vault = object : RosterVault {
        override fun read(account: String) = secrets.getValue(account)
        override fun save(account: String, token: String) { secrets[account] = token }
        override fun delete(account: String) { secrets.remove(account) }
    }
    private fun connection() = RegistrationAddress(WordPressConnections(prefs, vault))
    private val book = connection()
    @org.junit.After fun removeTestSite() = prefs.removeNode()

    private fun awaitText(value: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun oneSavedRegistrationTokenWorksForImportAndCheckInWithoutAnotherPaste() {
        WordPressTestSite.serve { site, paths ->
            val project = EventProjectFactory.createEmptyProject("race", "Test", "2026-12-12T10:00:00")
            val target = DesktopSpreadsheetCompetitorImportTarget("race", "Test", null, project)
            val work = DesktopWordPressImport(listOf(target), null)
            val checkIn = mutableStateOf(false)
            rule.setContent { MaterialTheme {
                if (checkIn.value) DesktopOrganizerDialog(race, DesktopOrganizerCache(file), connection()) {}
                else DesktopWordPressDialog(work, { _, _ -> fail() }, {}, addressBook = book)
            } }
            rule.onNodeWithText("Organizer Check-in", substring = true).assertExists()
            rule.onNodeWithText("personal information", substring = true, ignoreCase = true).assertExists()
            val fields = rule.onAllNodes(hasSetTextAction())
            fields[0].performTextReplacement(site)
            fields[1].performTextInput(WordPressTestSite.directorToken)
            rule.onNode(isToggleable()).performScrollTo().performClick()
            rule.onNodeWithText("Anyone using", substring = true).assertTextContains("personal information", substring = true)
            rule.onNodeWithText("Test connection").performClick()
            awaitText("Success")
            assertEquals(1, secrets.size)
            assertTrue(paths.single().endsWith("/events"))
            rule.runOnIdle { checkIn.value = true }
            rule.onNodeWithTag("organizer-address").assertTextContains(site)
            rule.onNodeWithTag("organizer-token").assertTextContains("")
            rule.onNodeWithText("Registration token · Saved", substring = true).assertExists()
            rule.onNodeWithText("If a participant is overdue", substring = true).assertExists()
            rule.onNodeWithText("Load check-in").assertIsEnabled().performClick()
            awaitText("Test Runner")
            rule.onNodeWithText("Save offline up to 24 hours").performClick()
            awaitText("Offline copy expires")
            rule.onNodeWithText("Lock").performClick()
            rule.onNodeWithText("Lock hides the list", substring = true).assertExists()
            val count = paths.size
            rule.onNodeWithText("Open offline").assertIsEnabled().performClick()
            awaitText("Test Runner")
            rule.onNodeWithText("Personal information").assertExists()
            assertEquals(count, paths.size)
            rule.onNodeWithText("Lock").performClick()
            rule.onNodeWithTag("organizer-address").performTextReplacement("https://other.invalid")
            rule.onNodeWithText("Load check-in").assertIsNotEnabled()
            rule.onNodeWithText("Open offline").assertIsNotEnabled()
        }
    }

    @Test
    fun pairingInCheckInSavesOnlyAfterApprovalAndAValidPrivateRead() {
        WordPressTestSite.serve { site, _ ->
            rule.setContent { MaterialTheme { DesktopOrganizerDialog(race, DesktopOrganizerCache(file), book) {} } }
            rule.onNodeWithTag("organizer-address").performTextInput(site)
            rule.onNodeWithTag("organizer-token").performTextInput(WordPressTestSite.token)
            rule.onNode(isToggleable()).performScrollTo().performClick()
            rule.onNodeWithText("Load check-in").performClick()
            awaitText("Access denied")
            assertTrue(secrets.isEmpty())
            rule.onNodeWithTag("organizer-token").performTextReplacement(WordPressTestSite.directorToken)
            rule.onNode(isToggleable()).assertIsOff().performScrollTo().performClick()
            rule.onNodeWithText("Load check-in").performClick()
            awaitText("Test Runner")
            assertTrue(connection().settings.resolve(site, "") == WordPressTestSite.directorToken)
            rule.onNodeWithText("Lock").performClick()
            rule.onNodeWithText("Registration token · Saved", substring = true).assertExists()
        }
    }

    @Test
    fun organizerChoosesAnEventBeforeRetrievingPrivateDetails() {
        // Until the operator chooses, only the catalog may leave the server.
        WordPressTestSite.serve(events = { WordPressTestSite.multiple }, extraMapsMissing = true) { site, paths ->
            rule.setContent { MaterialTheme { DesktopOrganizerDialog(race, DesktopOrganizerCache(file), book) {} } }
            rule.onNodeWithText("Events URL").assertExists()
            rule.onNodeWithText("Paste Events URL and Registration token").assertExists()
            rule.onNodeWithText("Copy Events URL and Registration token", substring = true).assertExists()
            rule.onNodeWithText("Registration token").assertExists()
            rule.onNodeWithText("Organizer token", substring = true).assertDoesNotExist()
            rule.onNodeWithText("same Registration token", substring = true).assertExists()
            rule.onNodeWithText("Private registrant information", substring = true, ignoreCase = true).assertDoesNotExist()
            rule.onNodeWithText("By default, Event Directors", substring = true).assertIsDisplayed()
            rule.onNodeWithText("phone numbers, email addresses, vehicle descriptions and license plate numbers", substring = true).assertExists()
            rule.onNodeWithText("If a participant is overdue", substring = true).assertTextContains("parking lot", substring = true)
            rule.onNodeWithText("out of competitor lists, scoring and published results", substring = true).assertExists()
            rule.onNodeWithTag("organizer-address").performTextReplacement(WordPressTestSite.directorToken)
            rule.onNodeWithTag("organizer-address").assertTextContains("")
            rule.onNodeWithText("Use Paste Events URL and Registration token", substring = true).assertExists()
            rule.onNodeWithTag("organizer-address").performTextInput(site)
            rule.onNodeWithTag("organizer-token").performTextInput(WordPressTestSite.directorToken)
            rule.onNodeWithText("Load check-in").performClick()
            awaitText("Choose WordPress event")
            rule.onNodeWithText("Failed").assertDoesNotExist()
            rule.onNodeWithText("Success").assertDoesNotExist()
            assertEquals(1, paths.size)
            rule.onNodeWithText("Choose WordPress event").performScrollTo().performClick()
            rule.onNodeWithText("Test event", substring = true).performClick()
            // Selecting the event completes the explicitly requested private read.
            awaitText("Test Runner")
            rule.onNodeWithText("Success").assertIsDisplayed()
            rule.onNodeWithText("Use Search registrations", substring = true).assertIsDisplayed()
            rule.onNodeWithText("Extra maps · Not provided", substring = true).assertExists()
            rule.onNodeWithText("Search registrations").assertExists()
            assertTrue(paths.last().endsWith("/lab/organizer"))
        }
    }

    @Test
    fun denialOnRefreshHidesTheOpenRecordAndRemovesTheOfflineCopy() {
        val allowed = java.util.concurrent.atomic.AtomicBoolean(true)
        WordPressTestSite.serve(allowed::get) { site, _ ->
            rule.setContent { MaterialTheme { DesktopOrganizerDialog(race, DesktopOrganizerCache(file), book) {} } }
            rule.onNodeWithTag("organizer-address").performTextInput(site)
            rule.onNodeWithTag("organizer-token").performTextInput(WordPressTestSite.directorToken)
            rule.onNodeWithText("Load check-in").performClick()
            awaitText("Test Runner")
            rule.onNodeWithText("0 extra maps", substring = true).assertExists()
            rule.onNodeWithText("Test Runner").performScrollTo().performClick()
            rule.onNodeWithText("LAB-301", substring = true).assertExists()
            rule.onNodeWithText("Save offline up to 24 hours").performClick()
            awaitText("Offline copy expires")
            allowed.set(false)
            rule.onNodeWithText("Refresh").performClick()
            awaitText("Access denied")
            rule.onNodeWithText("Failed").assertIsDisplayed()
            rule.onNodeWithText("Success").assertDoesNotExist()
            // Changing a permission does not require pairing a different token.
            rule.onNodeWithText("Authorized Users", substring = true).assertIsDisplayed()
            rule.onNodeWithText("You can still build competitor lists", substring = true).assertIsDisplayed()
            rule.onNodeWithText("Include personal information", substring = true).assertIsDisplayed()
            rule.onNodeWithText("Club-wide access settings", substring = true).assertIsDisplayed()
            rule.onNodeWithText("LAB-301", substring = true).assertDoesNotExist()
            rule.onNodeWithText("Test Runner").assertDoesNotExist()
            rule.onNodeWithTag("organizer-token").assertTextContains("")
            assertFalse(Files.exists(file))
        }
    }

    @Test
    fun organizerCanSearchInspectLockAndReopenOfflineWithoutAnotherNetworkRead() {
        WordPressTestSite.serve { site, paths ->
            rule.setContent { MaterialTheme { DesktopOrganizerDialog(race, DesktopOrganizerCache(file), book) {} } }
            rule.onNodeWithTag("organizer-address").performTextInput(site)
            rule.onNodeWithTag("organizer-token").performTextInput(WordPressTestSite.token)
            rule.onNodeWithText("Load check-in").performClick()
            awaitText("Access denied")
            rule.onNodeWithText("Failed").assertIsDisplayed()
            rule.onNodeWithText("Test Runner").assertDoesNotExist()
            assertFalse(Files.exists(file))
            rule.onNodeWithTag("organizer-token").performTextReplacement(WordPressTestSite.directorToken)
            rule.onNodeWithText("Failed").assertDoesNotExist()
            rule.onNodeWithText("Load check-in").performClick()
            awaitText("Test Runner")
            rule.onNodeWithText("Personal information").assertExists()
            rule.onNodeWithText("Select a participant", substring = true).assertExists()
            rule.onNodeWithText("LAB-301", substring = true).assertDoesNotExist()
            assertFalse(Files.exists(file))
            val search = rule.onNodeWithTag("organizer-search")
            search.performTextReplacement("other")
            rule.onNodeWithText("Test Runner").assertDoesNotExist()
            search.performTextReplacement("lab301")
            rule.onNodeWithText("Test Runner").performScrollTo().performClick()
            rule.onNodeWithText("check@example.invalid", substring = true).assertExists()
            rule.onNodeWithText("LAB-301", substring = true).assertExists()
            rule.onNodeWithText("Refresh").performClick()
            awaitText("No changes")
            rule.onNodeWithText("Success").assertIsDisplayed()
            rule.onNodeWithText("Save offline up to 24 hours").performClick()
            awaitText("Offline copy expires")
            rule.onNodeWithText("Offline copy saved.").assertIsDisplayed()
            assertTrue(Files.exists(file))
            rule.onNodeWithText("Lock").performClick()
            rule.onNodeWithTag("organizer-token").assertTextContains("")
            rule.onNodeWithText("Test Runner").assertDoesNotExist()
            val requests = paths.size
            rule.onNodeWithTag("organizer-token").performTextInput(WordPressTestSite.directorToken)
            rule.onNodeWithText("Open offline").performClick()
            awaitText("Test Runner")
            assertEquals(requests, paths.size)
            rule.onNodeWithText("Purge offline copy").performClick()
            rule.onNodeWithText("Confirm purge").performClick()
            awaitText("Offline copy removed")
            rule.onNodeWithText("Success").assertIsDisplayed()
            assertFalse(Files.exists(file))
            rule.onNodeWithText("Test Runner").assertDoesNotExist()
        }
    }
}
