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

package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.openardf.radiooracle.shared.event.EventAwardDetails
import org.openardf.radiooracle.shared.event.EventAwardDisplayMode
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus
import org.openardf.radiooracle.shared.event.ResultRouteLength
import org.openardf.radiooracle.shared.files.FinalResultJsonExports
import org.openardf.radiooracle.shared.files.HtmlResultExports
import org.openardf.radiooracle.shared.files.IofXmlExports
import org.openardf.radiooracle.shared.files.LiveResultJsonExports
import org.openardf.radiooracle.shared.files.SplitResultExports
import org.openardf.radiooracle.shared.files.SplitResultPdfExports
import org.openardf.radiooracle.shared.files.forResultExport

data class PublicResultsRaceRenderRequest(
    val projectFile: EventProjectFile,
    val protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo> = emptyMap(),
    val awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD,
    val publicationStatus: PublicResultsPublicationStatus = PublicResultsPublicationStatus.PRELIMINARY,
    val includeCourseDiagrams: Boolean = protectedCourseInfoByCategoryId.isNotEmpty(),
    val routeLengths: Map<String, ResultRouteLength> = emptyMap(),
    // Desktop has an AWT course analyzer. The default is the portable SVG renderer.
    val coursePng: ((PublicResultsCourse, String) -> ByteArray)? = null
)

data class RenderedPublicResultsRace(
    val path: String,
    val name: String,
    val start: String,
    val resultCount: Int,
    val unofficialResults: Boolean,
    val publicationStatus: PublicResultsPublicationStatus,
    val publicationId: String,
    val files: Map<String, ByteArray>,
    val courseGraphics: List<String>,
    val publication: PublicResultsDocument
) {
    fun catalogEntry(generatedAtIso: String): PublishedPublicResultsEntry =
        PublishedPublicResultsEntry(
            path = path,
            name = name,
            start = start,
            generatedAt = generatedAtIso,
            resultCount = resultCount,
            unofficialResults = unofficialResults,
            publicationStatus = publicationStatus,
            publicationId = publicationId
        )
}

data class RenderedPublicResultsSeries(
    val path: String,
    val name: String,
    val start: String,
    val resultCount: Int,
    val unofficialResults: Boolean,
    val publicationStatus: PublicResultsPublicationStatus,
    val publicationId: String?,
    val files: Map<String, ByteArray>,
    val races: List<RenderedPublicResultsRace>
) {
    fun catalogEntry(generatedAtIso: String): PublishedPublicResultsEntry =
        PublishedPublicResultsEntry(
            path = path,
            name = name,
            start = start,
            generatedAt = generatedAtIso,
            resultCount = resultCount,
            unofficialResults = unofficialResults,
            publicationStatus = publicationStatus,
            publicationId = publicationId
        )
}

/** Shared, filesystem-neutral static-site renderer. */
object PublicResultsSiteRenderer {
    private val json = Json { prettyPrint = true }

    fun renderRace(
        request: PublicResultsRaceRenderRequest,
        generatedAtIso: String,
        appVersion: String
    ): RenderedPublicResultsRace {
        val original = request.projectFile.raceData
        val status = request.publicationStatus
        // Validate first. Removing pending registrations must never enable official publication.
        PublicResultsPublicationRules.requireReady(original, status)
        val raceData = PublicResultsPrivacy.publishedRows(original.forResultExport())
        val race = raceData.race
        val path = PublicResultsSiteCatalog.eventPath(race.name, race.startDateTimeIso, generatedAtIso)
        val report = SplitResultExports.model(raceData, request.awardDisplayMode, status, request.routeLengths)
            .copy(includePersonalIdentifiers = false)
        val awards = EventAwardDetails.from(raceData, request.awardDisplayMode)
        val standings = PublicResultsDocument.from(raceData, generatedAtIso, report, awards)
        val courses = if (request.includeCourseDiagrams) {
            PublicResultsCourseSelection.resolve(original, request.protectedCourseInfoByCategoryId)
        } else emptyList()
        val diagrams = PublicResultsDiagrams(raceData)
        val publication = diagrams.attach(standings, courses, request.coursePng)
        val summary = PublicResultsEventSummary(
            path, race.name, race.startDateTimeIso, generatedAtIso, publication.resultCount,
            status != PublicResultsPublicationStatus.OFFICIAL, status, "race:${race.id}", diagrams.courseFiles
        )
        val files = buildMap {
            putAll(diagrams.files)
            put("index.html", PublicResultsPage.event(publication, status).encodeToByteArray())
            put("assets/site.css", PublicResultsAssets.style.encodeToByteArray())
            put("assets/site.js", PublicResultsAssets.script.encodeToByteArray())
            put("data/event-summary.json", json.encodeToString(summary).encodeToByteArray())
            put("data/public-results.json", json.encodeToString(publication).encodeToByteArray())
            if (publication.resultCount > 0) {
                val info = courses.takeIf { it.isNotEmpty() }?.associate { it.categoryId to it.courseInfo }
                val finalJson = FinalResultJsonExports.results(raceData, info, request.awardDisplayMode, status)
                val liveJson = LiveResultJsonExports.results(raceData)
                for ((name, export) in listOf("final" to finalJson, "live" to liveJson)) {
                    val publicBytes = PublicResultsPrivacy.downloadJson(export).encodeToByteArray()
                    put("data/$name-results.json", publicBytes)
                    put("downloads/$name-results.json", publicBytes)
                }
                // A retained site can alternate publishers. Identify the build that wrote this race.
                val xml = IofXmlExports.resultList(raceData, creator = "Radio-Oracle $appVersion", publicationStatus = status)
                val printable = HtmlResultExports.results(report, awards, appVersion, info)
                put("downloads/iof-result-list.xml", xml.encodeToByteArray())
                put("downloads/printable-results.html", printable.encodeToByteArray())
                put("downloads/split-results.csv", SplitResultExports.csv(report).encodeToByteArray())
                put("downloads/split-results.pdf", SplitResultPdfExports.pdf(report, info.orEmpty()))
            }
        }
        return RenderedPublicResultsRace(
            path, race.name, summary.start, summary.resultCount, summary.unofficialResults,
            status, summary.publicationId, files, summary.courseGraphics, publication
        )
    }

    fun renderSeries(
        seriesId: String?,
        seriesName: String,
        races: List<RenderedPublicResultsRace>,
        generatedAtIso: String
    ): RenderedPublicResultsSeries {
        require(races.isNotEmpty()) {
            "The Race Series does not contain any races to publish."
        }
        val path = PublicResultsSiteCatalog.seriesPath(
            seriesName = seriesName,
            firstStartDateTimeIso = races.first().start,
            generatedDate = generatedAtIso
        )
        val publicationStatus = if (races.all {
                it.publicationStatus == PublicResultsPublicationStatus.OFFICIAL
            }) {
            PublicResultsPublicationStatus.OFFICIAL
        } else {
            PublicResultsPublicationStatus.PRELIMINARY
        }
        val unofficial = publicationStatus != PublicResultsPublicationStatus.OFFICIAL
        val document = PublicResultsSeriesDocument(
            seriesName = seriesName,
            generatedAt = generatedAtIso,
            unofficialResults = unofficial,
            publicationStatus = publicationStatus,
            races = races.map { race ->
                PublicResultsSeriesRace(
                    name = race.name,
                    start = race.start,
                    resultCount = race.resultCount,
                    unofficialResults = race.unofficialResults,
                    publicationStatus = race.publicationStatus,
                    dataUrl = "../${race.path}/data/public-results.json",
                    downloadsUrl = "../${race.path}/downloads/",
                    eventUrl = "../${race.path}/",
                    courseGraphics = race.courseGraphics.map { "../${race.path}/$it" }
                )
            }
        )
        val files = mapOf(
            "index.html" to PublicResultsPage.series(seriesName, publicationStatus, races).encodeToByteArray(),
            "assets/site.css" to PublicResultsAssets.style.encodeToByteArray(),
            "assets/series-site.js" to PublicResultsAssets.script.encodeToByteArray(),
            "data/series-results.json" to Json.encodeToString(document).encodeToByteArray()
        )
        return RenderedPublicResultsSeries(
            path = path,
            name = seriesName,
            start = races.minOf(RenderedPublicResultsRace::start),
            resultCount = races.sumOf(RenderedPublicResultsRace::resultCount),
            unofficialResults = unofficial,
            publicationStatus = publicationStatus,
            publicationId = seriesId?.let { "series:$it" },
            files = files,
            races = races
        )
    }

    fun headersText(): String =
        """
        /*
          X-Content-Type-Options: nosniff
          Referrer-Policy: strict-origin-when-cross-origin
          X-Frame-Options: SAMEORIGIN
          Cache-Control: no-cache
        """.trimIndent() + "\n"

}

@Serializable
private data class PublicResultsEventSummary(
    val path: String,
    val name: String,
    val start: String,
    val generatedAt: String,
    val resultCount: Int,
    val unofficialResults: Boolean,
    val publicationStatus: PublicResultsPublicationStatus,
    val publicationId: String,
    val courseGraphics: List<String>
)

@Serializable
private data class PublicResultsSeriesDocument(
    val seriesName: String,
    val generatedAt: String,
    val unofficialResults: Boolean,
    val publicationStatus: PublicResultsPublicationStatus,
    val races: List<PublicResultsSeriesRace>
)

@Serializable
private data class PublicResultsSeriesRace(
    val name: String,
    val start: String,
    val resultCount: Int,
    val unofficialResults: Boolean,
    val publicationStatus: PublicResultsPublicationStatus,
    val dataUrl: String,
    val downloadsUrl: String,
    val eventUrl: String,
    val courseGraphics: List<String>
)
