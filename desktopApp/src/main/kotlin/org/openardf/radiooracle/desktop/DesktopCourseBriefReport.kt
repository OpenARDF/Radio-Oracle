package org.openardf.radiooracle.desktop

import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.PrescribedCourseGeometry
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.effectiveLengthMeters

internal enum class CourseReportOrder(val label: String) {
    REQUIRED("Required control order"), IDEAL("Ideal order"), SPECIFIED("Specified order")
}

internal data class DesktopCourseBriefReport(
    val categoryId: String,
    val courseName: String,
    val horizontalLengthMeters: Int? = null,
    val climbMeters: Int? = null,
    val effectiveLengthMeters: Int? = null,
    val idealOrder: List<String> = emptyList(),
    val estimatedIdealSeconds: Int? = null,
    val routeMap: DesktopCourseRouteMap? = null,
    val notice: String? = null,
    val isLocked: Boolean = false,
    val legWarnings: List<String> = emptyList(),
    val assumedPaceMinutesPerKm: Double? = null,
    val elevationProfile: DesktopCourseElevationProfileSummary? = null,
    val idealRouteLegs: List<DesktopCourseBriefLeg> = emptyList(),
    val orderKind: CourseReportOrder = CourseReportOrder.IDEAL,
    // An imported track may visit controls in ideal order while taking a different path between them.
    val followsIdealRoute: Boolean = orderKind == CourseReportOrder.IDEAL
) {
    val prescribed get() = orderKind == CourseReportOrder.REQUIRED
    val timeLabel get() = if (followsIdealRoute) "Estimated ideal time" else "Estimated time"
    val legsTitle get() = if (followsIdealRoute) "Ideal route legs" else "Course legs"
    val legLabel get() = if (followsIdealRoute) "Ideal-order leg" else "Course leg"
    val estimatedTimeText get() = estimatedIdealSeconds?.let { seconds ->
        val pace = assumedPaceMinutesPerKm?.let { " (${String.format(Locale.ROOT, "%.1f", it)} min/km)" }.orEmpty()
        "$timeLabel: ${DesktopCourseAnalyzer.summaryDurationText(seconds)}$pace"
    }
}

/** A displayed course-object leg; mandatory waypoints shape its distance but never become table rows. */
internal data class DesktopCourseBriefLeg(
    val fromLabel: String,
    val toLabel: String,
    val distanceMeters: Int?
) {
    /** Leg tables use compact meter values while whole-course lengths remain in kilometers. */
    val distanceText: String
        get() = distanceMeters?.let { "$it m" } ?: "Unknown"
}

/** A read-only summary of active courses, independent of the CSV's control-set grouping. */
internal object DesktopCourseBriefReports {
    fun imported(project: EventProjectFile, categoryIds: Set<String>, password: String?, checkCancelled: () -> Unit = {}): List<DesktopCourseBriefReport> =
        (project.raceData.categories + project.raceData.courseMappings).filter { it.category.id in categoryIds }.map { data ->
            checkCancelled()
            report(project, data, data.category.storedCourseInfo(password), data.category.storedIdealOrder(password),
                DesktopVenueElevationCache::elevationMeters, importedRoute = true, checkCancelled = checkCancelled)
        }

    fun build(
        project: EventProjectFile,
        courseInfos: Map<String, ProtectedCourseInfo>,
        idealOrders: Map<String, String> = emptyMap(),
        elevationLookup: (CourseGeoPoint) -> Double? = { null },
        checkCancelled: () -> Unit = {},
        includeUnassigned: Boolean = false
    ): List<DesktopCourseBriefReport> = (project.raceData.categories +
        if (includeUnassigned) project.raceData.courseMappings else emptyList()).sortedBy { it.category.order }.map { data ->
        checkCancelled()
        val category = data.category
        val info = courseInfos[category.id] ?: category.courseInfo.takeIf { category.encryptedCourseInfo == null }
        val order = idealOrders[category.id] ?: category.idealOrder.takeIf { category.encryptedIdealOrder == null }
        report(project, data, info, order, elevationLookup, checkCancelled = checkCancelled)
    }

    private fun report(
        project: EventProjectFile, data: EventCategoryData, info: ProtectedCourseInfo?, order: String?,
        elevationLookup: (CourseGeoPoint) -> Double?, importedRoute: Boolean = false, checkCancelled: () -> Unit = {}
    ): DesktopCourseBriefReport {
        val category = data.category
        val prescribed = project.raceData.race.raceType == RaceType.ORIENTEERING
        val geometry = info?.let { PrescribedCourseGeometry.forCategory(project.raceData, data, it) }
        val fallback = DesktopCourseBriefReport(
            category.id, category.name,
            routeMap = geometry?.routeMap("Course route"),
            orderKind = when {
                prescribed -> CourseReportOrder.REQUIRED
                importedRoute -> CourseReportOrder.SPECIFIED
                else -> CourseReportOrder.IDEAL
            },
            idealOrder = if (prescribed) DesktopCourseAnalyzer.prescribedVisitLabels(data, project.raceData.controls) else emptyList(),
            horizontalLengthMeters = category.lengthMeters.takeIf { it > 0 },
            climbMeters = category.climbMeters.takeIf { category.lengthMeters > 0 || it > 0 }
        )
        if (info == null || (info.route.isEmpty() && info.courseObjects.isEmpty())) return fallback.copy(
            isLocked = category.encryptedCourseInfo != null,
            notice = if (category.encryptedCourseInfo != null) "Unlock course data to calculate this report."
                else if (importedRoute) "This import supplies assignments and course facts without geographic route data."
                else if (prescribed) "Import course locations to measure the legs and draw the course."
                else "Import course locations and route data to calculate the ideal order and graphic."
        )
        if (geometry != null && geometry.stops.any { it == null }) return fallback.copy(
            notice = "Some coordinates are missing. The map shows only legs with both endpoints located.")
        val reviewedIof = info.sourceName.startsWith("IOF CourseData:") && info.appliedBindings != null
        return try {
            if (reviewedIof && info.route.isEmpty()) {
                val calculated = DesktopIofCourseAnalysis.recalculateForReport(project, data, info, elevationLookup, checkCancelled)
                return report(project, data, calculated.info, calculated.info.idealOrder, elevationLookup,
                    importedRoute, checkCancelled).let { refreshed ->
                    refreshed.copy(notice = listOfNotNull(calculated.notice,
                        refreshed.notice.takeIf { refreshed.routeMap == null }).joinToString(" "),
                        routeMap = refreshed.routeMap?.copy(title = if (prescribed) "Course route" else "Calculated ideal route"))
                }
            }
            val summary = DesktopCourseAnalyzer.analyze(
                project, category.id, info, order,
                elevationLookup = elevationLookup,
                controlIdentityMode = DesktopCourseControlIdentityMode.RESULT_CONTROLS,
                allowFoxRenumbering = false
            )
            // A matching calculated section contains only a note. Its measurements live in the provided section.
            val calculated = summary.calculatedRouteSection
            val section = calculated?.takeUnless { importedRoute || reviewedIof || it.summaryOnly }
                ?: summary.providedRouteSection
                ?: return fallback.copy(notice = if (importedRoute) "The import does not contain enough geographic data to draw a route."
                    else "Course geometry is incomplete. Review this course in Course Analyzer.")
            // IOF review selects the radio route using the XML leg distances, which can differ from drawn geometry.
            val orderKind = when {
                prescribed -> CourseReportOrder.REQUIRED
                reviewedIof || section.isIdealOrder -> CourseReportOrder.IDEAL
                else -> CourseReportOrder.SPECIFIED
            }
            val followsIdealRoute = orderKind == CourseReportOrder.IDEAL &&
                (reviewedIof || section === calculated || summary.calculatedGeometryMatchesSource)
            val legWarnings = if (reviewedIof) DesktopIofCourseAnalysis.legWarnings(info) else emptyList()
            DesktopCourseBriefReport(
                category.id, category.name,
                if (reviewedIof) info.lengthMeters else section.routeLengthMeters,
                if (reviewedIof) info.climbMeters else section.climbMeters,
                if (reviewedIof) info.effectiveLengthMeters() else section.effectiveLengthMeters,
                if (prescribed) fallback.idealOrder else section.routeOrder.takeIf { importedRoute || reviewedIof || calculated != null }.orEmpty(),
                section.estimatedIdealSeconds.takeIf { (prescribed || importedRoute || calculated != null) && legWarnings.isEmpty() },
                section.routeMap?.copy(title = when {
                    prescribed -> "Course route"
                    importedRoute -> "Imported route"
                    followsIdealRoute -> "Ideal order"
                    else -> "Specified route"
                }),
                notice = when {
                    prescribed -> "Distance and climb follow the prescribed visits. Any-order sections are drawn in file order."
                    reviewedIof -> "Showing the accepted IOF route and retained XML leg distances. " +
                        if (legWarnings.isEmpty()) "Legs differing from straight lines by 3 m or less are treated as straight lines."
                        else "Terrain detours have unknown geometry; climb is estimated where elevations are available."
                    importedRoute -> if (section.effectiveLengthMeters == null) "Elevation data is incomplete." else null
                    calculated == null -> "Showing the stored route; an ideal route could not be calculated."
                    section.effectiveLengthMeters == null -> "Elevation data is incomplete; the time estimate uses horizontal distance."
                    summary.hasMissingCalculatedRouteElevationData -> "Some route elevations are estimated between known points."
                    else -> null
                },
                orderKind = orderKind,
                followsIdealRoute = followsIdealRoute,
                legWarnings = legWarnings,
                assumedPaceMinutesPerKm = 1000.0 / (60.0 * summary.speedModel.effectiveSpeedMetersPerSecond),
                elevationProfile = section.elevationProfile.takeIf { it.isNotEmpty() }?.let {
                    DesktopCourseElevationProfileSummary("Elevation profile", it, section.elevationMarkers)
                },
                // Analyzer leg rows already collapse mandatory bends into their surrounding course-object leg.
                idealRouteLegs = section.legRows.map { leg ->
                    DesktopCourseBriefLeg(leg.fromLabel, leg.toLabel, leg.lengthMeters)
                }
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            fallback.copy(notice = "Course report unavailable: ${error.message ?: error::class.simpleName}")
        }
    }
}
