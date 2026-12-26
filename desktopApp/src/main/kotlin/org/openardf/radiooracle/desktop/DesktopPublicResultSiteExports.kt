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

import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.EventAwardDisplayMode
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus
import org.openardf.radiooracle.shared.publicresults.PublicResultsCourse
import org.openardf.radiooracle.shared.publicresults.PublicResultsRaceRenderRequest
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteCatalog
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteRenderer
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteWriter
import java.nio.file.Path
import java.time.Instant

data class DesktopPublicResultSiteExportPaths(
    val directory: Path,
    val eventDirectory: Path,
    val eventPath: String,
    val rootIndexHtml: Path,
    val indexHtml: Path,
    val publicResultsJson: Path,
    val finalResultsJson: Path,
    val liveResultsJson: Path,
    val iofResultListXml: Path,
    val printableResultsHtml: Path,
    val splitResultsCsv: Path,
    val splitResultsPdf: Path
)

data class DesktopPublicResultSeriesRace(
    val projectFile: EventProjectFile,
    val protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo> = emptyMap(),
    val awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD,
    val publicationStatus: PublicResultsPublicationStatus = PublicResultsPublicationStatus.PRELIMINARY,
    val includeCourseDiagrams: Boolean = protectedCourseInfoByCategoryId.isNotEmpty()
)

/** Writes the static public-results site that can be uploaded to Cloudflare Pages. */
object DesktopPublicResultSiteExports {
    fun export(
        directory: Path,
        projectFile: EventProjectFile,
        appVersion: String = "Desktop",
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD,
        publicationStatus: PublicResultsPublicationStatus = PublicResultsPublicationStatus.PRELIMINARY,
        generatedAt: Instant = Instant.now(),
        includeCourseDiagrams: Boolean = !protectedCourseInfoByCategoryId.isNullOrEmpty()
    ): DesktopPublicResultSiteExportPaths = stagedExport(directory) { stage ->
        val race = DesktopPublicResultSeriesRace(projectFile, protectedCourseInfoByCategoryId.orEmpty(),
            awardDisplayMode, publicationStatus, includeCourseDiagrams)
        val rendered = render(race, generatedAt, appVersion)
        writer(stage).writeRace(rendered, generatedAt.toString())
        paths(stage, rendered.path)
    }

    fun exportSeries(
        directory: Path,
        seriesName: String,
        races: List<DesktopPublicResultSeriesRace>,
        seriesId: String? = null,
        appVersion: String = "Desktop",
        generatedAt: Instant = Instant.now()
    ): DesktopPublicResultSiteExportPaths = stagedExport(directory) { stage ->
        val members = races.map { render(it, generatedAt, appVersion) }
        val series = PublicResultsSiteRenderer.renderSeries(seriesId, seriesName, members, generatedAt.toString())
        writer(stage).writeSeries(series, generatedAt.toString())
        paths(stage, series.path, members.first().path)
    }

    private fun writer(stage: Path) = PublicResultsSiteWriter(stage.toFile()) { path ->
        DesktopPublicResultsSiteMirror.deleteGeneratedSiteDirectory(stage, path)
    }

    private fun render(race: DesktopPublicResultSeriesRace, generatedAt: Instant, appVersion: String) =
        PublicResultsSiteRenderer.renderRace(
            PublicResultsRaceRenderRequest(
                projectFile = race.projectFile,
                protectedCourseInfoByCategoryId = race.protectedCourseInfoByCategoryId,
                awardDisplayMode = race.awardDisplayMode,
                publicationStatus = race.publicationStatus,
                includeCourseDiagrams = race.includeCourseDiagrams,
                // Stored estimates must be checked against the original, unfiltered card fingerprint.
                routeLengths = DesktopClassicRouteAnalysis.projection(race.projectFile),
                coursePng = { course, title -> coursePng(race.projectFile, course, title) }
            ),
            generatedAt.toString(), appVersion
        )

    private fun paths(root: Path, path: String, member: String? = null): DesktopPublicResultSiteExportPaths {
        val event = root.resolve(path)
        val downloads = root.resolve(member ?: path).resolve("downloads")
        return DesktopPublicResultSiteExportPaths(
            directory = root, eventDirectory = event, eventPath = path,
            rootIndexHtml = root.resolve("index.html"), indexHtml = event.resolve("index.html"),
            publicResultsJson = event.resolve(if (member == null) "data/public-results.json" else "data/series-results.json"),
            finalResultsJson = downloads.resolve("final-results.json"),
            liveResultsJson = downloads.resolve("live-results.json"),
            iofResultListXml = downloads.resolve("iof-result-list.xml"),
            printableResultsHtml = downloads.resolve("printable-results.html"),
            splitResultsCsv = downloads.resolve("split-results.csv"),
            splitResultsPdf = downloads.resolve("split-results.pdf")
        )
    }

    private fun coursePng(project: EventProjectFile, course: PublicResultsCourse, title: String): ByteArray {
        val (id, name, info, geometry) = course
        val map = if (geometry != null) {
            requireNotNull(geometry.routeMap(name)) { "No course locations are available for $name." }
        } else {
            val reason = DesktopCourseAnalyzer.analysisUnavailableReason(project, id, info, info.idealOrder)
            require(reason == null) { "Course diagram for $name is incomplete: $reason" }
            val summary = DesktopCourseAnalyzer.analyze(
                projectFile = project,
                categoryId = id,
                protectedCourseInfo = info,
                protectedIdealOrderText = info.idealOrder,
                magneticDeclinationProvider = DesktopMagneticDeclination::result,
                // A planning renumbering must never change the labels shown with race punches.
                controlIdentityMode = DesktopCourseControlIdentityMode.RESULT_CONTROLS
            )
            requireNotNull(summary.routeMaps.firstOrNull()) { "No course diagram was produced for $name." }
        }
        // A projected map already has ordered legs. Simplifying it again can reorder foxes or bridge gaps.
        val simplify = geometry == null && project.raceData.race.raceType == RaceType.FOXORING
        return DesktopCourseGraphic.webPng(map.copy(title = title), simplify)
    }

    private fun stagedExport(directory: Path, generate: (Path) -> DesktopPublicResultSiteExportPaths): DesktopPublicResultSiteExportPaths {
        val stage = DesktopPublicResultsSiteMirror.stageDirectory(directory)
        try {
            val generated = generate(stage.stagingDirectory)
            org.openardf.radiooracle.shared.publicresults.PublicResultsArtifactVerification.manifest(
                DesktopCloudflarePagesSiteReader.read(stage.stagingDirectory).readFrozenSite())
            fun relocated(path: Path) = directory.resolve(stage.stagingDirectory.relativize(path))
            val result = generated.copy(directory = directory, eventDirectory = relocated(generated.eventDirectory),
                rootIndexHtml = relocated(generated.rootIndexHtml), indexHtml = relocated(generated.indexHtml),
                publicResultsJson = relocated(generated.publicResultsJson), finalResultsJson = relocated(generated.finalResultsJson),
                liveResultsJson = relocated(generated.liveResultsJson), iofResultListXml = relocated(generated.iofResultListXml),
                printableResultsHtml = relocated(generated.printableResultsHtml), splitResultsCsv = relocated(generated.splitResultsCsv),
                splitResultsPdf = relocated(generated.splitResultsPdf))
            stage.promote()
            return result
        } finally {
            stage.discard()
        }
    }

    internal fun seriesPath(seriesName: String, firstRace: EventProjectFile, generatedAt: Instant): String {
        return seriesPath(seriesName, firstRace.raceData.race.startDateTimeIso, generatedAt)
    }

    internal fun seriesPath(seriesName: String, firstStartDateTimeIso: String, generatedAt: Instant): String {
        return PublicResultsSiteCatalog.seriesPath(
            seriesName = seriesName,
            firstStartDateTimeIso = firstStartDateTimeIso,
            generatedDate = generatedAt.toString()
        )
    }

    internal fun eventPath(projectFile: EventProjectFile, generatedAt: Instant): String {
        return PublicResultsSiteCatalog.eventPath(
            eventName = projectFile.raceData.race.name,
            startDateTimeIso = projectFile.raceData.race.startDateTimeIso,
            generatedDate = generatedAt.toString()
        )
    }
}
