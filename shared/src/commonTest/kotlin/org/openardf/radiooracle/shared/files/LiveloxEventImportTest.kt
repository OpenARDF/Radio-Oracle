package org.openardf.radiooracle.shared.files

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.openardf.radiooracle.shared.map.LiveloxRasterMap
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant

class LiveloxEventImportTest {
    private val id = "synthetic-race"
    private val base = "/importableEvents"
    private val statusPath = "$base/$id?includeImportedEvent=true"
    private val validationPath = "$base/$id/validationErrors"
    private val url = "https://www.livelox.com/Admin/Events/ImportEvent?importableEventIdentifier=RadioOracle%3Asynthetic-race"
    private val accepted = """{"id":"$id","liveloxImportEventUrl":"$url"}"""
    private val ok = """{"errors":[],"warnings":["Check class assignment"]}"""
    private val world = "2\n0\n0\n-2\n500000\n4316780"
    private val image = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 11, 12, 13)
    private val fixture = LiveloxEventUpload(
        id, "Synthetic Classic",
        LiveloxEventSchedule(Instant.parse("2027-01-01T16:00:00Z"), Instant.parse("2027-01-01T18:00:00Z"),
            Instant.parse("2027-01-02T02:00:00Z"), "America/New_York"),
        LiveloxCoursePreview("<CourseData/>", LiveloxCourseDataFormat.CONTROLS_ONLY, emptyList(),
            listOf(LiveloxClass("Short", emptyList()))),
        LiveloxRasterMap.fromWorldFile(100, 100, 32617, 10000, world), image, world
    )

    @Test
    fun uploadSendsOnlyReviewedFilesAndReturnsWarningsBeforeBrowserHandoff() = runTest {
        val requests = mutableListOf<String>()
        val importer = LiveloxEventImporter { method, path, type, body ->
            requests += "$method $path"
            when (path) {
                statusPath -> response(404)
                base -> {
                    assertEquals("application/json", type)
                    val json = Json.parseToJsonElement(requireNotNull(body).decodeToString()).jsonObject
                    assertEquals(id, json.getValue("id").jsonPrimitive.content)
                    assertEquals("custom", json.getValue("publicationMode").jsonPrimitive.content)
                    assertEquals("2027-01-02T02:00:00Z", json.getValue("publicationTime").jsonPrimitive.content)
                    assertEquals("32617", json.getValue("projectionEpsgCode").jsonPrimitive.content)
                    assertEquals("Short", json.getValue("classes").jsonArray.single().jsonObject.getValue("name").jsonPrimitive.content)
                    assertEquals("courses.xml", json.getValue("courseDataFileNames").jsonArray.single().jsonPrimitive.content)
                    assertEquals(
                        setOf("id", "name", "timeInterval", "timeZone", "publicationMode", "publicationTime",
                            "projectionEpsgCode", "maps", "classes", "courseDataFileNames"),
                        json.keys
                    )
                    val map = json.getValue("maps").jsonArray.single().jsonObject
                    assertEquals("map.png", map.getValue("fileName").jsonPrimitive.content)
                    assertEquals("map.pgw", map.getValue("georeference").jsonObject.getValue("worldFileName").jsonPrimitive.content)
                    response(200, accepted)
                }
                "$base/$id/files/map.png" -> {
                    assertEquals("image/png", type)
                    assertContentEquals(image, body)
                    response(201)
                }
                "$base/$id/files/map.pgw" -> {
                    assertEquals("text/plain", type)
                    assertContentEquals(world.encodeToByteArray(), body)
                    response(201)
                }
                "$base/$id/files/courses.xml" -> {
                    assertEquals("application/xml", type)
                    assertContentEquals(fixture.courses.xml.encodeToByteArray(), body)
                    response(201)
                }
                validationPath -> response(200, ok)
                else -> error("Unexpected request $path")
            }
        }
        val pending = assertIs<LiveloxImportStatus.Pending>(importer.upload(fixture))
        assertEquals(url, pending.importUrl)
        assertTrue(pending.validation.errors.isEmpty())
        assertEquals(listOf("Check class assignment"), pending.validation.warnings)
        assertEquals(listOf("GET $statusPath", "POST $base", "POST $base/$id/files/map.png", "POST $base/$id/files/map.pgw",
            "POST $base/$id/files/courses.xml", "GET $validationPath"), requests)
    }

    @Test
    fun rejectsAnAlternateOrderCourseBeforeSendingAnyRequest() = runTest {
        val course = LiveloxClass("Long", listOf(LiveloxVisit("31", "Fox 1", true), LiveloxVisit("32", "Fox 2", true)))
        val reviewed = fixture.courses.copy(format = LiveloxCourseDataFormat.FULL_COURSES, classes = listOf(course))
        val upload = LiveloxEventUpload(id, fixture.name, fixture.schedule, reviewed, fixture.map, image, world)
        val importer = LiveloxEventImporter { _, path, _, _ -> error("Unexpected request for $path") }

        val failure = assertFailsWith<IllegalArgumentException> { importer.upload(upload) }
        assertTrue(failure.message.orEmpty().contains("any-order courses in Long"))
    }

    @Test
    fun retryUsesExistingImportIdAfterAPartialUpload() = runTest {
        var staged = false
        var uploadedWorld = false
        var creates = 0
        val importer = LiveloxEventImporter { _, path, _, _ ->
            when (path) {
                statusPath -> if (staged) response(200, """{"link":$accepted}""") else response(404)
                base -> {
                    creates++
                    staged = true
                    response(200, accepted)
                }
                "$base/$id/files/map.pgw" -> if (uploadedWorld) response(201) else {
                    uploadedWorld = true
                    response(502)
                }
                validationPath -> response(200, """{"errors":["Course file rejected"],"warnings":[]}""")
                else -> response(201)
            }
        }
        assertFailsWith<IllegalStateException> { importer.upload(fixture) }
        val retried = assertIs<LiveloxImportStatus.Pending>(importer.upload(fixture))
        assertEquals(listOf("Course file rejected"), retried.validation.errors)
        assertEquals(2, creates)
    }

    @Test
    fun checksAndReturnsTheActuallyImportedEventWithoutUploadingAgain() = runTest {
        val importer = LiveloxEventImporter { method, path, _, _ ->
            assertEquals("GET", method)
            assertEquals(statusPath, path)
            response(200, """{"importedEvent":{},"link":{"id":"$id",
                "liveloxShowEventUrl":"https://www.livelox.com/Events/Show/312",
                "liveloxEditEventUrl":"https://www.livelox.com/Admin/Events/Overview/312"}}""")
        }
        assertEquals(LiveloxImportStatus.Linked("312"), importer.check(id))
        assertEquals(LiveloxImportStatus.Linked("312"), importer.upload(fixture))
    }

    @Test
    fun rejectsAnImportLinkOnAnotherHostAndMismatchedImportIds() = runTest {
        val untrusted = LiveloxEventImporter { _, _, _, _ ->
            response(200, """{"link":${accepted.replace("www.livelox.com", "www.livelox.com.example.org")}}""")
        }
        assertFailsWith<IllegalArgumentException> { untrusted.check(id) }
        val wrongId = LiveloxEventImporter { _, _, _, _ ->
            response(200, """{"link":${accepted.replace(id, "different-id")}}""")
        }
        assertFailsWith<IllegalArgumentException> { wrongId.check(id) }
    }

    private fun response(code: Int, body: String = "") = LiveloxApiResponse(code, body)
}
