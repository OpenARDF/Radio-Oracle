package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.openardf.radiooracle.shared.event.EventProjectFactory
import org.openardf.radiooracle.shared.files.LiveloxApiResponse
import org.openardf.radiooracle.shared.files.LiveloxClass
import org.openardf.radiooracle.shared.files.LiveloxCourseDataFormat
import org.openardf.radiooracle.shared.files.LiveloxCoursePreview
import org.openardf.radiooracle.shared.files.LiveloxEventImporter
import org.openardf.radiooracle.shared.files.LiveloxVisit
import org.openardf.radiooracle.shared.map.LiveloxRasterMap

class DesktopLiveloxUploadControlsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun changingTheReviewReplacesThePendingUploadWithinTheSameDialog() {
        val race = EventProjectFactory.createEmptyProject(
            UUID.randomUUID().toString(), "Synthetic replacement test", "2026-12-16T10:00"
        ).raceData.race
        val importId = liveloxImportId(race.id)
        val first = fixture("First class", "31", 0xBB4411, 500000)
        val second = fixture("Second class", "32", 0x3355BB, 500001)
        val stagedFiles = mutableListOf<MutableMap<String, ByteArray>>()
        val openedUrls = CopyOnWriteArrayList<String>()
        var remoteRevision: Int? = null
        fun importUrl(revision: Int) = "https://www.livelox.com/Admin/Events/ImportEvent?revision=$revision"
        fun link(revision: Int) = """{"id":"$importId","liveloxImportEventUrl":"${importUrl(revision)}"}"""
        val importer = LiveloxEventImporter { method, path, _, body ->
            when {
                method == "GET" && path.endsWith("?includeImportedEvent=true") ->
                    if (stagedFiles.isEmpty()) LiveloxApiResponse(404, "") else
                        LiveloxApiResponse(200, """{"link":${link(remoteRevision ?: stagedFiles.size)}}""")
                method == "POST" && path == "/importableEvents" -> {
                    stagedFiles.add(mutableMapOf("metadata" to requireNotNull(body)))
                    LiveloxApiResponse(200, link(stagedFiles.size))
                }
                method == "POST" && "/files/" in path -> {
                    stagedFiles.last()[path.substringAfterLast('/')] = requireNotNull(body)
                    LiveloxApiResponse(201, "")
                }
                method == "GET" && path.endsWith("/validationErrors") ->
                    LiveloxApiResponse(200, """{"errors":[],"warnings":[]}""")
                else -> error("Unexpected request $method $path")
            }
        }
        var reviewed by mutableStateOf<DesktopLiveloxReview?>(first)
        rule.setContent {
            MaterialTheme {
                DesktopAlertDialog(
                    onDismissRequest = { error("The dialog must stay open") },
                    title = { Text("Preview Livelox Export") },
                    confirmButton = {},
                    text = {
                        Column {
                            LiveloxUploadControls(race, reviewed, { openedUrls += it }, signIn = { _, _ -> importer })
                        }
                    }
                )
            }
        }
        rule.onNodeWithText("Sign in to Livelox…").performScrollTo().performClick()
        rule.onNodeWithText("Sign in again…").assertExists()
        rule.onNodeWithText("Event time zone").performScrollTo().performTextReplacement("America/New_York")
        rule.onNodeWithText("Local event end").performScrollTo().performTextReplacement("2026-12-16 12:00")
        rule.onNodeWithText("Local publication time").performScrollTo().performTextReplacement("2027-12-16 12:00")
        rule.onNodeWithText("Upload reviewed files").performScrollTo().performClick()
        rule.onNodeWithText("Review import in Livelox…").performScrollTo().performClick()
        rule.waitUntil { openedUrls.size == 1 }

        // Changing the inputs clears approval immediately, before the organizer checks the replacement preview.
        rule.runOnIdle { reviewed = null }
        rule.onNodeWithText("Review import in Livelox…").assertDoesNotExist()
        rule.runOnIdle { reviewed = second }
        rule.onNodeWithText("Check import status").performScrollTo().performClick()
        rule.onNodeWithText("Review import in Livelox…").assertDoesNotExist()
        rule.onNodeWithText("Upload reviewed files").performScrollTo().assertIsEnabled().performClick()
        rule.onNodeWithText("Review import in Livelox…").performScrollTo().performClick()
        rule.waitUntil { openedUrls.size == 2 }

        // A different browser handoff returned for the same race has no matching local approval.
        rule.runOnIdle { remoteRevision = 3 }
        rule.onNodeWithText("Check import status").performScrollTo().performClick()
        rule.onNodeWithText("Review import in Livelox…").assertDoesNotExist()
        rule.onNodeWithText("Upload reviewed files").performScrollTo().assertIsEnabled()

        rule.runOnIdle {
            assertEquals(listOf(importUrl(1), importUrl(2)), openedUrls)
            assertEquals(2, stagedFiles.size)
            for ((files, review) in stagedFiles.zip(listOf(first, second))) {
                assertArrayEquals(review.imageBytes, files.getValue("map.png"))
                assertEquals(review.worldFileText, files.getValue("map.pgw").decodeToString())
                assertEquals(review.courses.xml, files.getValue("courses.xml").decodeToString())
                assertTrue(files.getValue("metadata").decodeToString().contains(review.courses.classes.single().name))
            }
        }
    }

    private fun fixture(className: String, station: String, color: Int, easting: Int): DesktopLiveloxReview {
        val worldFile = "1\n0\n0\n-1\n$easting\n3900000\n"
        val map = LiveloxRasterMap.fromWorldFile(2, 2, 32617, 10000, worldFile)
        val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, color) }
        val png = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val courses = LiveloxCoursePreview(
            """<CourseData><Name>$className</Name><Control>$station</Control></CourseData>""",
            LiveloxCourseDataFormat.FULL_COURSES, emptyList(),
            listOf(LiveloxClass(className, listOf(LiveloxVisit(station, station, false))))
        )
        return DesktopLiveloxReview(courses, map, ImageBitmap(2, 2), emptyList(), png, worldFile)
    }
}
