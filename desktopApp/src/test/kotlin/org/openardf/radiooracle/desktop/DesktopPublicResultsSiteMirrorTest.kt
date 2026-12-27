/*
 * MIT License
 *
 * Copyright (c) 2025 Pavel Kolský
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.openardf.radiooracle.desktop

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus

class DesktopPublicResultsSiteMirrorTest {
    private val settings = DesktopCloudflarePagesPublishSettings(
        projectName = "openardf-results",
        branch = "main",
        accountId = "account",
        apiToken = "token"
    )

    @Test
    fun promotionRejectsExternalEditsAndPreservesTheChangedSite() {
        val directory = Files.createTempDirectory("course-publication-conflict-")
        Files.writeString(directory.resolve("keep.txt"), "before")
        val stage = DesktopPublicResultsSiteMirror.stageDirectory(directory)
        Files.writeString(stage.stagingDirectory.resolve("new.txt"), "candidate")
        Files.writeString(directory.resolve("keep.txt"), "external edit")
        try {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { stage.promote() }
            assertEquals("external edit", Files.readString(directory.resolve("keep.txt")))
            assertFalse(Files.exists(directory.resolve("new.txt")))
        } finally { stage.discard() }
        assertFalse(Files.exists(stage.stagingDirectory))
    }

    @Test
    fun usesStableProjectAndBranchSpecificManagedDirectories() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")

        val first = DesktopPublicResultsSiteMirror.directory(settings, appData)
        val second = DesktopPublicResultsSiteMirror.directory(settings, appData)
        val otherBranch = DesktopPublicResultsSiteMirror.directory(
            settings.copy(branch = "preview"),
            appData
        )

        assertEquals(first, second)
        assertEquals(appData.resolve("public-results-sites"), first.parent)
        assertNotEquals(first, otherBranch)
        assertFalse(first.toString().contains("account"))
    }

    @Test
    fun retainModePreservesExistingMirrorContents() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val mirror = DesktopPublicResultsSiteMirror.directory(settings, appData)
        Files.createDirectories(mirror)
        val marker = mirror.resolve("keep.txt")
        Files.writeString(marker, "keep")

        val prepared = DesktopPublicResultsSiteMirror.prepare(settings, appData)

        assertEquals(mirror, prepared)
        assertTrue(Files.exists(marker))
    }

    @Test
    fun selectedOfficialStatusIsConsumedAndSavedAfterGeneration() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")

        val prepared = DesktopPublicResultsSiteMirror.prepare(
            settings = settings,
            appDataDirectory = appData,
            choosePublicationStatus = { PublicResultsPublicationStatus.OFFICIAL }
        )
        val status = DesktopPublicResultsPublicationSelection.consumeForGeneration()
        DesktopPublicResultsPublicationSelection.completeGeneration(status)

        assertEquals(DesktopPublicResultsSiteMirror.directory(settings, appData), prepared)
        assertEquals(PublicResultsPublicationStatus.OFFICIAL, status)
        assertEquals(
            PublicResultsPublicationStatus.OFFICIAL,
            DesktopPublicResultsPublicationSelection.publication("https://example.test", "now").status
        )
    }

    @Test
    fun replaceModeCanBeCanceledBeforeResettingExistingEntries() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val replacementSettings = settings.copy(
            retentionMode = DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS
        )
        val mirror = DesktopPublicResultsSiteMirror.directory(replacementSettings, appData)
        writeRacesJson(mirror, 2)
        val marker = mirror.resolve("keep.txt")
        Files.writeString(marker, "keep")
        var confirmationCount = 0

        val prepared = DesktopPublicResultsSiteMirror.prepare(
            replacementSettings,
            appData
        ) { count ->
            confirmationCount = count
            false
        }

        assertEquals(null, prepared)
        assertEquals(2, confirmationCount)
        assertTrue(Files.exists(marker))
    }

    @Test
    fun replaceModeResetsManagedMirrorAfterConfirmation() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val replacementSettings = settings.copy(
            retentionMode = DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS
        )
        val mirror = DesktopPublicResultsSiteMirror.directory(replacementSettings, appData)
        writeRacesJson(mirror, 2)
        val marker = mirror.resolve("remove.txt")
        Files.writeString(marker, "remove")

        val prepared = DesktopPublicResultsSiteMirror.prepare(
            replacementSettings,
            appData
        ) { count -> count == 2 }

        assertEquals(mirror, prepared)
        assertTrue(Files.isDirectory(mirror))
        assertFalse(Files.exists(marker))
        assertEquals(0, DesktopPublicResultsSiteMirror.publishedEntryCount(mirror))
    }

    @Test
    fun replaceModeRequiresConfirmationWhenRetainedCatalogIsUnreadable() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val replacementSettings = settings.copy(
            retentionMode = DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS
        )
        val mirror = DesktopPublicResultsSiteMirror.directory(replacementSettings, appData)
        val dataDirectory = mirror.resolve("data")
        Files.createDirectories(dataDirectory)
        Files.writeString(dataDirectory.resolve("races.json"), "not-json")
        val marker = mirror.resolve("keep.txt")
        Files.writeString(marker, "keep")
        var confirmationCount = 0

        val prepared = DesktopPublicResultsSiteMirror.prepare(
            replacementSettings,
            appData
        ) { count ->
            confirmationCount = count
            false
        }

        assertEquals(null, prepared)
        assertEquals(1, confirmationCount)
        assertTrue(Files.exists(marker))
    }

    // The immutable snapshot contains a race published on Android since desktop last ran.
    private fun publisher(hasHistory: Boolean = false) = DesktopCloudflarePagesPublisher(
        DesktopCloudflarePagesHttpTransport { request ->
            if (request.uri.host == "api.cloudflare.com") {
                val snapshot = if (hasHistory) """{"id":"old","url":"https://old.openardf-results.pages.dev"}""" else "null"
                DesktopCloudflarePagesHttpResponse(200,
                    """{"success":true,"result":{"production_branch":"main","subdomain":"openardf-results.pages.dev","canonical_deployment":$snapshot}}""")
            } else {
                assertEquals("old.openardf-results.pages.dev", request.uri.host)
                assertFalse(request.headers.containsKey("Authorization"))
                val body = when (request.uri.path) {
                    "/index.html" -> "home"
                    "/data/races.json" -> """{"races":[{"path":"android","name":"Android","start":"now","generatedAt":"now","resultCount":1,"unofficialResults":true}]}"""
                    "/android/index.html" -> "retained race"
                    "/android/data/public-results.json" -> "{}"
                    else -> null
                }
                DesktopCloudflarePagesHttpResponse(if (body == null) 404 else 200, body.orEmpty())
            }
        }
    )

    @Test
    fun staleLocalOnlyRaceIsNeverSeededIntoARetainedPublication() {
        val appData = Files.createTempDirectory("stale-desktop")
        val mirror = DesktopPublicResultsSiteMirror.directory(settings, appData)
        writeRacesJson(mirror, 1)
        val stage = DesktopPublicResultsSiteMirror.stageForPublish(settings, publisher(), appData).candidate
        try {
            // An Android publication can have replaced this catalog since desktop last published.
            assertFalse(Files.exists(stage.stagingDirectory.resolve("data/races.json")))
            assertTrue(Files.exists(mirror.resolve("data/races.json")))
        } finally {
            stage.discard()
        }
    }

    @Test
    fun stagedRetainedPublishDoesNotChangeMirrorUntilPromotion() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val mirror = DesktopPublicResultsSiteMirror.directory(settings, appData)
        Files.createDirectories(mirror)
        Files.writeString(mirror.resolve("existing.txt"), "published")

        val staged = DesktopPublicResultsSiteMirror.stageForPublish(
            settings, publisher(hasHistory = true), appData
        ).candidate
        Files.writeString(staged.stagingDirectory.resolve("candidate.txt"), "candidate")

        assertFalse(Files.exists(staged.stagingDirectory.resolve("existing.txt")))
        assertEquals("retained race", Files.readString(staged.stagingDirectory.resolve("android/index.html")))
        assertFalse(Files.exists(mirror.resolve("candidate.txt")))
        assertTrue(Files.exists(mirror.resolve("existing.txt")))

        val promoted = staged.promote()

        assertEquals(mirror, promoted)
        assertFalse(Files.exists(mirror.resolve("existing.txt")))
        assertEquals("retained race", Files.readString(mirror.resolve("android/index.html")))
        assertTrue(Files.exists(mirror.resolve("candidate.txt")))
        assertFalse(Files.exists(staged.stagingDirectory))
    }

    @Test
    fun discardedPublishCandidatePreservesExistingMirror() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val mirror = DesktopPublicResultsSiteMirror.directory(settings, appData)
        Files.createDirectories(mirror)
        Files.writeString(mirror.resolve("existing.txt"), "published")
        val staged = DesktopPublicResultsSiteMirror.stageForPublish(settings, publisher(), appData).candidate
        Files.writeString(staged.stagingDirectory.resolve("candidate.txt"), "candidate")

        staged.discard()

        assertTrue(Files.exists(mirror.resolve("existing.txt")))
        assertFalse(Files.exists(mirror.resolve("candidate.txt")))
        assertFalse(Files.exists(staged.stagingDirectory))
    }

    @Test
    fun stagedReplacePublishStartsWithoutRetainedFiles() {
        val appData = Files.createTempDirectory("radio-oracle-app-data")
        val replacementSettings = settings.copy(
            retentionMode = DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS
        )
        val mirror = DesktopPublicResultsSiteMirror.directory(replacementSettings, appData)
        Files.createDirectories(mirror)
        Files.writeString(mirror.resolve("existing.txt"), "published")

        val staged = DesktopPublicResultsSiteMirror.stageForPublish(replacementSettings, publisher(hasHistory = true), appData).candidate

        assertFalse(Files.exists(staged.stagingDirectory.resolve("existing.txt")))
        assertFalse(Files.exists(staged.stagingDirectory.resolve("android")))
        assertTrue(Files.exists(mirror.resolve("existing.txt")))
        staged.discard()
    }

    private fun writeRacesJson(mirror: java.nio.file.Path, count: Int) {
        val dataDirectory = mirror.resolve("data")
        Files.createDirectories(dataDirectory)
        val races = (1..count).joinToString(",") { index -> """{"path":"race-$index"}""" }
        Files.writeString(dataDirectory.resolve("races.json"), """{"races":[$races]}""")
    }
}
