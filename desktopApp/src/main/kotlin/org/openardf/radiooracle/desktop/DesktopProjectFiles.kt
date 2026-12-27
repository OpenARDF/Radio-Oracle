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

import org.openardf.radiooracle.shared.files.forResultExport
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.EventProjectFileJson
import org.openardf.radiooracle.shared.event.EventAwardDisplayMode
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus
import org.openardf.radiooracle.shared.files.ArdfJsonExports
import org.openardf.radiooracle.shared.files.EventCsvExports
import org.openardf.radiooracle.shared.files.FinalResultJsonExports
import org.openardf.radiooracle.shared.files.HtmlResultExports
import org.openardf.radiooracle.shared.files.LiveloxCoursePreview
import org.openardf.radiooracle.shared.files.IofXmlExports
import org.openardf.radiooracle.shared.files.LiveResultJsonExports
import org.openardf.radiooracle.shared.files.ResultReportExports
import org.openardf.radiooracle.shared.files.SplitResultExports
import org.openardf.radiooracle.shared.files.TextResultExports
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** Desktop filesystem adapter for shared `.rom.json` Race Files. */
object DesktopProjectFiles : ProjectFileStore {
    /** Reads and decodes a Race File from the supplied desktop filesystem path. */
    override fun read(path: Path): EventProjectFile =
        DesktopEventSeriesArchiveWorkspaces.workspaceFor(path)
            ?.takeIf { it.seriesEventIdForPath(path) != null }
            ?.readMember(path)
            ?: EventProjectFileJson.decode(Files.readString(path, StandardCharsets.UTF_8))

    /** Encodes and writes a Race File, creating parent directories when needed. */
    override fun write(path: Path, projectFile: EventProjectFile) {
        DesktopEventSeriesArchiveWorkspaces.workspaceFor(path)
            ?.takeIf { it.seriesEventIdForPath(path) != null }
            ?.let { workspace ->
                workspace.writeMember(path, projectFile)
                return
            }
        path.parent?.let { Files.createDirectories(it) }
        writeDesktopTextAtomically(path, EventProjectFileJson.encode(projectFile))
    }

    fun importAndroidRaceBackupJson(path: Path): EventProjectFile =
        EventProjectFileJson.decode(Files.readString(path, StandardCharsets.UTF_8))

    fun exportCategoriesCsv(path: Path, projectFile: EventProjectFile, includeEncryptedIdealOrder: Boolean = false) {
        writeText(path, EventCsvExports.categories(projectFile.raceData, includeEncryptedIdealOrder))
    }

    fun exportCourseReportCsv(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>
    ) {
        writeText(
            path,
            DesktopCourseReportCsv.generate(
                projectFile = projectFile,
                protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId
            )
        )
    }

    fun exportCompetitorsCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.competitors(projectFile.raceData))
    }

    fun exportControlsCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.controls(projectFile.raceData))
    }

    fun exportCompetitorStartsCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.competitorStarts(projectFile.raceData))
    }

    fun exportCompetitorStartsByCategoryCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.competitorStartsByCategory(projectFile.raceData))
    }

    fun exportCompetitorStartsByMinuteCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.competitorStartsByMinute(projectFile.raceData))
    }

    fun exportRobisStartListCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.robisStartList(projectFile.raceData))
    }

    fun exportPrintableStartListPdf(path: Path, projectFile: EventProjectFile) {
        DesktopPrintableStartListPdf.exportPdf(path, projectFile)
    }

    fun exportReadoutsCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.readouts(projectFile.raceData))
    }

    fun exportResultsCsv(
        path: Path,
        projectFile: EventProjectFile,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(path, EventCsvExports.results(projectFile.raceData.forResultExport(), awardDisplayMode, DesktopClassicRouteAnalysis.projection(projectFile)))
    }

    fun exportSplitResultsCsv(
        path: Path,
        projectFile: EventProjectFile,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(path, SplitResultExports.csv(projectFile.raceData.forResultExport(), awardDisplayMode, routeLengths = DesktopClassicRouteAnalysis.projection(projectFile)))
    }

    fun exportSplitResultsPdf(
        path: Path,
        projectFile: EventProjectFile,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD,
        courses: Map<String, ProtectedCourseInfo> = emptyMap()
    ) {
        DesktopSplitResultReportPdf.exportPdf(path, projectFile, awardDisplayMode, courses)
    }

    fun exportArdfEventResultsCsv(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventCsvExports.ardfEventResults(projectFile.raceData.forResultExport()))
    }

    fun exportArdfJson(path: Path, projectFile: EventProjectFile) {
        writeText(path, ArdfJsonExports.event(projectFile.raceData.race.name, projectFile.raceData.forResultExport(), emptyMap()))
    }

    fun exportAndroidRaceBackupJson(path: Path, projectFile: EventProjectFile) {
        writeText(path, EventProjectFileJson.encode(projectFile))
    }

    fun exportLiveResultsJson(path: Path, projectFile: EventProjectFile) {
        writeText(path, LiveResultJsonExports.results(projectFile.raceData.forResultExport()))
    }

    fun exportFinalResultsJson(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(path, FinalResultJsonExports.results(projectFile.raceData.forResultExport(), protectedCourseInfoByCategoryId, awardDisplayMode))
    }

    fun exportIofStartListXml(path: Path, projectFile: EventProjectFile) {
        writeText(path, IofXmlExports.startList(projectFile.raceData, protectedCourseInfoByCategoryId = emptyMap()))
    }

    /** Save the reviewed XML verbatim so the file cannot disagree with the map and class preview. */
    fun exportReviewedLiveloxCourseData(path: Path, preview: LiveloxCoursePreview) {
        writeText(path, preview.xml)
    }

    fun exportIofCourseDataXml(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null
    ) {
        writeText(
            path,
            IofXmlExports.courseData(
                raceData = projectFile.raceData,
                protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId
            )
        )
    }

    fun exportIofEntryListXml(path: Path, projectFile: EventProjectFile) {
        writeText(path, IofXmlExports.entryList(projectFile.raceData))
    }

    fun exportIofResultListXml(path: Path, projectFile: EventProjectFile) {
        writeText(path, IofXmlExports.resultList(projectFile.raceData.forResultExport()))
    }

    fun exportResultsHtml(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(
            path,
            HtmlResultExports.results(
                projectFile.raceData.forResultExport(),
                protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId,
                awardDisplayMode = awardDisplayMode,
                routeLengths = DesktopClassicRouteAnalysis.projection(projectFile)
            )
        )
    }

    fun exportResultReportHtml(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(
            path,
            ResultReportExports.html(
                projectFile.raceData.forResultExport(),
                protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId,
                awardDisplayMode = awardDisplayMode,
                routeLengths = DesktopClassicRouteAnalysis.projection(projectFile)
            )
        )
    }

    fun exportResultReportXml(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(
            path,
            ResultReportExports.xml(
                projectFile.raceData.forResultExport(),
                protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId,
                awardDisplayMode = awardDisplayMode,
                routeLengths = DesktopClassicRouteAnalysis.projection(projectFile)
            )
        )
    }

    fun exportResultReportPdf(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        DesktopResultReportPdf.exportPdf(path, projectFile, protectedCourseInfoByCategoryId, awardDisplayMode)
    }

    fun exportResultsText(
        path: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD
    ) {
        writeText(
            path,
            TextResultExports.results(
                projectFile.raceData.forResultExport(),
                protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId,
                awardDisplayMode = awardDisplayMode,
                routeLengths = DesktopClassicRouteAnalysis.projection(projectFile)
            )
        )
    }

    fun exportPublicResultsSite(
        directory: Path,
        projectFile: EventProjectFile,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD,
        publicationStatus: PublicResultsPublicationStatus =
            DesktopPublicResultsPublicationSelection.consumeForGeneration(),
        includeCourseDiagrams: Boolean = !protectedCourseInfoByCategoryId.isNullOrEmpty()
    ): DesktopPublicResultSiteExportPaths {
        val paths = DesktopPublicResultSiteExports.export(
            directory = directory,
            projectFile = projectFile,
            protectedCourseInfoByCategoryId = protectedCourseInfoByCategoryId,
            awardDisplayMode = awardDisplayMode,
            publicationStatus = publicationStatus,
            includeCourseDiagrams = includeCourseDiagrams
        )
        DesktopPublicResultsPublicationSelection.completeGeneration(publicationStatus)
        return paths
    }

    fun exportPublicResultsSeriesSite(
        directory: Path,
        seriesName: String,
        races: List<DesktopPublicResultSeriesRace>,
        seriesId: String? = null,
        publicationStatus: PublicResultsPublicationStatus =
            DesktopPublicResultsPublicationSelection.consumeForGeneration(),
        generatedAt: java.time.Instant = java.time.Instant.now()
    ): DesktopPublicResultSiteExportPaths {
        val paths = DesktopPublicResultSiteExports.exportSeries(
            directory = directory,
            seriesName = seriesName,
            races = races.map { it.copy(publicationStatus = publicationStatus) },
            seriesId = seriesId,
            generatedAt = generatedAt
        )
        DesktopPublicResultsPublicationSelection.completeGeneration(publicationStatus)
        return paths
    }

    private fun writeText(path: Path, text: String) {
        path.parent?.let { Files.createDirectories(it) }
        Files.writeString(path, text, StandardCharsets.UTF_8)
    }
}
