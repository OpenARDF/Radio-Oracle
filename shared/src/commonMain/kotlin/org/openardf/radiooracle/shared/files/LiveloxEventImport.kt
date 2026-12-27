package org.openardf.radiooracle.shared.files

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.openardf.radiooracle.shared.map.LiveloxRasterMap
import kotlin.time.Instant

/** An organizer-approved time window in the event's explicitly chosen time zone. */
data class LiveloxEventSchedule(
    val start: Instant,
    val end: Instant,
    val publication: Instant,
    val timeZone: String
) {
    init {
        require(end > start) { "The event must end after it starts." }
        require(publication >= end) { "Choose a publication time at or after the event end." }
        require(timeZone.isNotBlank()) { "Enter the event time zone." }
    }
}

data class LiveloxUploadFile(val name: String, val contentType: String, val bytes: ByteArray)

/** Contains only files derived from the reviewed map and selected courses. */
class LiveloxEventUpload(
    val id: String,
    val name: String,
    val schedule: LiveloxEventSchedule,
    val courses: LiveloxCoursePreview,
    val map: LiveloxRasterMap,
    imageBytes: ByteArray,
    worldFileText: String
) {
    private val jpeg = imageBytes.size >= 3 && imageBytes[0] == 0xff.toByte() &&
        imageBytes[1] == 0xd8.toByte() && imageBytes[2] == 0xff.toByte()
    private val imageName = if (jpeg) "map.jpg" else "map.png"
    private val worldFileName = if (jpeg) "map.jgw" else "map.pgw"
    private val courseFileName = "courses.xml"

    init {
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) { "Invalid Livelox import ID." }
        require(jpeg || imageBytes.take(8) == listOf<Byte>(-119, 80, 78, 71, 13, 10, 26, 10)) {
            "The map image must be PNG or JPEG."
        }
    }

    val files = listOf(
        LiveloxUploadFile(imageName, if (jpeg) "image/jpeg" else "image/png", imageBytes),
        LiveloxUploadFile(worldFileName, "text/plain", worldFileText.encodeToByteArray()),
        LiveloxUploadFile(courseFileName, "application/xml", courses.xml.encodeToByteArray())
    )

    internal fun metadata(): ByteArray = liveloxJson.encodeToString(
        ImportMetadata(
            id = id,
            name = name,
            timeInterval = TimeInterval(schedule.start.toString(), schedule.end.toString()),
            timeZone = schedule.timeZone,
            publicationMode = "custom",
            publicationTime = schedule.publication.toString(),
            projectionEpsgCode = map.epsg,
            maps = listOf(ImportMap(imageName, map.scale, Georeference(worldFileName))),
            classes = courses.classes.map { ImportClass(it.name) },
            courseDataFileNames = listOf(courseFileName)
        )
    ).encodeToByteArray()
}

sealed interface LiveloxImportStatus {
    data object Missing : LiveloxImportStatus
    // Only the importer should construct pending links from validated Livelox responses.
    @ConsistentCopyVisibility
    data class Pending internal constructor(
        val importUrl: String,
        val validation: LiveloxImportValidation
    ) : LiveloxImportStatus
    data class Linked(val eventId: String) : LiveloxImportStatus {
        init {
            require(eventId.matches(Regex("[0-9]+"))) { "Invalid Livelox event ID." }
        }

        val replayUrl get() = "https://www.livelox.com/Events/Show/$eventId"
        val editUrl get() = "https://www.livelox.com/Admin/Events/Overview/$eventId"
    }
}

@Serializable
data class LiveloxImportValidation(val errors: List<String>, val warnings: List<String>)

data class LiveloxApiResponse(val status: Int, val body: String)

fun interface LiveloxImportTransport {
    suspend fun request(method: String, path: String, contentType: String?, body: ByteArray?): LiveloxApiResponse
}

/** Livelox's staged event import. An imported event is identified by Livelox after browser review. */
class LiveloxEventImporter(private val transport: LiveloxImportTransport) {
    suspend fun check(id: String): LiveloxImportStatus {
        val resource = find(id) ?: return LiveloxImportStatus.Missing
        resource.linkedEvent()?.let { return it }
        return pending(id, resource.link.liveloxImportEventUrl)
    }

    suspend fun upload(bundle: LiveloxEventUpload): LiveloxImportStatus {
        val issues = bundle.courses.directUploadIssues()
        require(issues.isEmpty()) { issues.joinToString(" ") }
        val id = bundle.id
        // A stable import ID lets retries recover after a partial upload without creating another event.
        find(id)?.linkedEvent()?.let { return it }
        val created = parse<ImportLink>(
            send("POST", "/importableEvents", "creating the import", 200, "application/json", bundle.metadata()).body
        )
        require(created.id == id) { "Livelox returned a different import ID." }
        for (file in bundle.files) {
            send("POST", "/importableEvents/$id/files/${file.name}", "uploading ${file.name}", 201,
                file.contentType, file.bytes)
        }
        return pending(id, created.liveloxImportEventUrl)
    }

    private suspend fun pending(id: String, url: String?): LiveloxImportStatus.Pending {
        val importUrl = requireNotNull(url?.takeIf(importUrlPattern::matches)) {
            "Livelox did not return a valid event import link."
        }
        val validation = parse<LiveloxImportValidation>(
            send("GET", "/importableEvents/$id/validationErrors", "checking upload validation", 200).body
        )
        return LiveloxImportStatus.Pending(importUrl, validation)
    }

    private suspend fun find(id: String): ImportResource? {
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) { "Invalid Livelox import ID." }
        val response = transport.request("GET", "/importableEvents/$id?includeImportedEvent=true", null, null)
        if (response.status == 404) return null
        requireStatus(response, 200, "checking import status")
        return parse<ImportResource>(response.body).also {
            require(it.link.id == id) { "Livelox returned a different import ID." }
        }
    }

    private suspend fun send(
        method: String, path: String, stage: String, expected: Int, contentType: String? = null, body: ByteArray? = null
    ): LiveloxApiResponse = transport.request(method, path, contentType, body).also {
        requireStatus(it, expected, stage)
    }

    private fun requireStatus(response: LiveloxApiResponse, expected: Int, stage: String) {
        check(response.status == expected) {
            when (response.status) {
                401 -> "Livelox authorization expired. Sign in again and retry."
                403 -> "Livelox denied access while $stage. Check the account and its import permission."
                else -> "Livelox returned HTTP ${response.status} while $stage."
            }
        }
    }
}

private val liveloxJson = Json { ignoreUnknownKeys = true }
private val importUrlPattern = Regex("https://www\\.livelox\\.com/Admin/Events/ImportEvent\\?[^\\s#]+")
private val replayUrlPattern = Regex("https://www\\.livelox\\.com/Events/Show/([0-9]+)")

private inline fun <reified T> parse(body: String): T =
    runCatching { liveloxJson.decodeFromString<T>(body) }
        .getOrElse { error("Livelox returned an unexpected response.") }

@Serializable
private data class ImportMetadata(
    val id: String,
    val name: String,
    val timeInterval: TimeInterval,
    val timeZone: String,
    val publicationMode: String,
    val publicationTime: String,
    val projectionEpsgCode: Int,
    val maps: List<ImportMap>,
    val classes: List<ImportClass>,
    val courseDataFileNames: List<String>
)

@Serializable private data class TimeInterval(val start: String, val end: String)
@Serializable private data class ImportMap(val fileName: String, val mapScale: Int, val georeference: Georeference)
@Serializable private data class Georeference(val worldFileName: String)
@Serializable private data class ImportClass(val name: String)

@Serializable
private data class ImportResource(val link: ImportLink, val importedEvent: JsonObject? = null) {
    fun linkedEvent(): LiveloxImportStatus.Linked? {
        // A replay URL ties the pending import to its actual Livelox event, even if importedEvent is empty.
        if (importedEvent == null && link.liveloxShowEventUrl == null && link.liveloxEditEventUrl == null) return null
        val id = link.liveloxShowEventUrl?.let(replayUrlPattern::matchEntire)?.groupValues?.get(1)
        require(id != null && link.liveloxEditEventUrl == "https://www.livelox.com/Admin/Events/Overview/$id") {
            "Livelox returned inconsistent links for the imported event."
        }
        return LiveloxImportStatus.Linked(id)
    }
}

@Serializable
private data class ImportLink(
    val id: String,
    val liveloxImportEventUrl: String? = null,
    val liveloxShowEventUrl: String? = null,
    val liveloxEditEventUrl: String? = null
)
