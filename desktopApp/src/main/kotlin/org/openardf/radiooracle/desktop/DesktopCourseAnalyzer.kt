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

import org.openardf.radiooracle.shared.course.ControlPointRules
import org.openardf.radiooracle.shared.event.CourseStationAssignments
import org.openardf.radiooracle.shared.event.withAppliedSiCode

import org.openardf.radiooracle.shared.course.ControlPointDefinition
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.CourseRuleRequirement
import org.openardf.radiooracle.shared.event.CourseSpacingRuleSet
import org.openardf.radiooracle.shared.event.ControlRoleLabelRules
import org.openardf.radiooracle.shared.event.PrescribedCourseGeometry
import org.openardf.radiooracle.shared.event.EventControl
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventControlPoint
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventCourseRuleCatalog
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.ProtectedCourseControlPoint
import org.openardf.radiooracle.shared.event.stableResultControlIdentity
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectPoint
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectType
import org.openardf.radiooracle.shared.event.ProtectedIdealOrderRules
import org.openardf.radiooracle.shared.event.effectiveLengthMeters
import org.openardf.radiooracle.shared.event.toDisplayLabel
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class DesktopCourseAnalysisSummary(
    val eventName: String,
    val eventFileName: String?,
    val eventFormatLabel: String,
    val eventTypeLabel: String,
    val analysisPerformedAtText: String,
    val categoryName: String,
    val sameCourseCategoryNames: List<String>,
    val assignedFoxCount: Int,
    val rulesDocumentLabel: String,
    val speedModel: DesktopCourseSpeedModel,
    val categorySpeedFactors: List<DesktopCourseCategorySpeedFactor>,
    val providedRouteSection: DesktopCourseAnalysisSection?,
    val calculatedRouteSection: DesktopCourseAnalysisSection?,
    val summaryExplanation: String,
    val summaryGroups: List<DesktopCourseAnalysisSummaryGroup>,
    val courseRecommendation: DesktopCourseRecommendation,
    val goodnessMetrics: DesktopCourseGoodnessMetrics,
    val profileComparison: List<DesktopCourseElevationProfileSummary>,
    val elevationCacheNotes: List<String>,
    val routeMaps: List<DesktopCourseRouteMap>,
    val usesExpiredMagneticDeclinationModel: Boolean,
    val kmlFolders: List<DesktopCourseKmlExportFolder>,
    val calculatedRouteApplication: DesktopCourseCalculatedRouteApplication?,
    val missingElements: List<String>,
    val calculatedRouteCount: Int,
    val calculatedIdealOrder: List<String>,
    val providedIdealOrder: List<String>,
    val idealOrderMatches: Boolean?,
    val calculatedStraightLineMeters: Int?,
    val providedStraightLineMeters: Int?,
    val routeLengthMeters: Int?,
    val climbMeters: Int?,
    val effectiveLengthMeters: Int?,
    val estimatedIdealSeconds: Int?,
    val hasMissingElevationData: Boolean,
    val hasMissingCalculatedRouteElevationData: Boolean,
    val calculatedRouteMissingElevationPointCount: Int,
    val calculatedRouteElevationBoundingBox: DesktopVenueElevationBoundingBox?,
    val elevationProfile: List<DesktopCourseElevationProfilePoint>,
    val providedLegRows: List<DesktopCourseLegRow>,
    val calculatedLegRows: List<DesktopCourseLegRow>,
    val waitRows: List<DesktopCourseWaitRow>,
    val waitRenumbering: DesktopCourseWaitRenumbering?,
    val metrics: List<DesktopCourseGoodnessMetric>,
    /** Identifies the course design used for this report, including any resolved elevations. */
    val sourceSnapshotHash: String? = null,
    val routeSource: DesktopCourseRouteSource = DesktopCourseRouteSource.Applied,
    val calculatedGeometryMatchesSource: Boolean = false
)

data class DesktopCourseAnalysisSummaryGroup(
    val title: String,
    val rows: List<DesktopCourseAnalysisSummaryRow>
)

data class DesktopCourseAnalysisSummaryRow(
    val label: String,
    val value: String
)

data class DesktopCourseRecommendation(
    val actionLabel: String,
    val paragraph: String
)

data class DesktopCourseGoodnessMetrics(
    val sharedMetrics: List<DesktopCourseGoodnessMetric>,
    val groups: List<DesktopCourseGoodnessMetricGroup>
)

data class DesktopCourseGoodnessMetricGroup(
    val title: String,
    val metrics: List<DesktopCourseGoodnessMetric>
)

data class DesktopCourseAnalysisSection(
    val title: String,
    val explanation: String,
    val routeOrder: List<String>,
    val routeOrderLabel: String = "Route order",
    val summaryOnly: Boolean = false,
    val secondaryRouteOrder: List<String> = emptyList(),
    val secondaryRouteOrderLabel: String? = null,
    val comparisonLengthMeters: Int?,
    val comparisonLengthLabel: String,
    val straightLineMeters: Int?,
    val routeLengthMeters: Int?,
    val climbMeters: Int?,
    val effectiveLengthMeters: Int?,
    val estimatedIdealSeconds: Int?,
    val speedModel: DesktopCourseSpeedModel? = null,
    val includeWaitAnalysis: Boolean = true,
    val legRows: List<DesktopCourseLegRow>,
    val waitRows: List<DesktopCourseWaitRow>,
    val waitRenumbering: DesktopCourseWaitRenumbering?,
    val ruleChecks: List<DesktopCourseGoodnessMetric> = emptyList(),
    val elevationProfile: List<DesktopCourseElevationProfilePoint>,
    val routeMap: DesktopCourseRouteMap?,
    val elevationMarkers: List<DesktopCourseElevationProfileMarker> = emptyList(),
    /** The displayed sequence matches the selected optimum, before any Practice direction exception. */
    val isIdealOrder: Boolean = false
)

data class DesktopCourseElevationProfileSummary(
    val title: String,
    val profile: List<DesktopCourseElevationProfilePoint>,
    val markers: List<DesktopCourseElevationProfileMarker> = emptyList()
)

data class DesktopCourseElevationProfilePoint(
    val distanceMeters: Int,
    val elevationMeters: Double
)

data class DesktopCourseElevationProfileMarker(
    val label: String,
    val distanceMeters: Int,
    val elevationMeters: Double
)

data class DesktopCourseRouteMap(
    val title: String,
    val points: List<DesktopCourseRouteMapPoint>,
    val routeLabels: List<String>,
    val routePointIndexes: List<Int> = emptyList(),
    val polygons: List<DesktopCourseRouteMapPolygon> = emptyList(),
    val lineStrings: List<DesktopCourseRouteMapLine> = emptyList(),
    val xRangeMeters: Double? = null,
    val yRangeMeters: Double? = null,
    val magneticDeclinationDegrees: Double? = null,
    val magneticDeclinationUsesExpiredModel: Boolean = false
)

data class DesktopCourseRouteMapPoint(
    val label: String,
    val xFraction: Double,
    val yFraction: Double,
    val type: DesktopCourseRouteMapPointType
)

/** Exact route vertices. Renderers must connect them in order without curve smoothing. */
data class DesktopCourseRouteMapLine(
    val label: String,
    val points: List<DesktopCourseRouteMapLinePoint>,
    val strokeColorArgb: Long? = null,
    val strokeWidthPixels: Float? = null,
    val dashed: Boolean = true
)

data class DesktopCourseRouteMapLinePoint(
    val xFraction: Double,
    val yFraction: Double
)

data class DesktopCourseRouteMapPolygon(
    val label: String,
    val points: List<DesktopCourseRouteMapLinePoint>
)

data class DesktopCourseKmlExportFolder(
    val title: String,
    val routeName: String,
    val categoryNames: List<String>,
    val warningLines: List<String>,
    val routeLengthMeters: Int?,
    val climbMeters: Int?,
    val effectiveLengthMeters: Int?,
    val routePoints: List<CourseGeoPoint>,
    val routeStops: List<DesktopCourseKmlRouteStop>,
    val courseObjects: List<DesktopCourseKmlExportPoint>,
    val prescribedVisits: String? = null
)

data class DesktopCourseKmlRouteStop(
    val label: String,
    val point: CourseGeoPoint
)

data class DesktopCourseKmlExportPoint(
    val label: String,
    val originalLabel: String?,
    val point: CourseGeoPoint,
    val type: DesktopCourseKmlExportPointType,
    val siCode: Int? = null,
    val description: String? = null
)

enum class DesktopCourseKmlExportPointType {
    START,
    FINISH,
    CONTROL,
    BEACON,
    SPECTATOR,
    WAYPOINT
}

data class DesktopCourseCalculatedRouteApplication(
    val categoryId: String,
    val idealOrderText: String,
    val routePoints: List<CourseGeoPoint>,
    val routeLengthMeters: Int?,
    val climbMeters: Int?,
    val foxAssignments: List<DesktopCourseCalculatedFoxAssignment>,
    val orderedPlacementIds: List<String> = emptyList(),
    val courseObjects: List<ProtectedCourseObjectPoint> = emptyList(),
    val sourceSnapshotHash: String? = null,
    val idealOrderWithoutRenumbering: String = idealOrderText
)

data class DesktopCourseCalculatedFoxAssignment(
    val controlId: String,
    val originalLabel: String,
    val calculatedLabel: String
)

/** Selects whether a route map describes planning-time numbering or result-record identities. */
enum class DesktopCourseControlIdentityMode {
    ANALYZER_SAVED_NUMBERING,
    RESULT_CONTROLS
}

data class DesktopCourseSpeedModel(
    val formatSpeedMetersPerSecond: Double,
    val categorySpeedMultiplier: Double,
    val compensationFactor: Double,
    val effectiveSpeedMetersPerSecond: Double,
    val categoryModelLabel: String,
    val categoryFactorSourceLabel: String,
    val categoryFactorExplanation: String
)

enum class DesktopCourseRouteMapPointType {
    Start,
    Finish,
    Control,
    Beacon,
    Spectator,
    Waypoint
}

internal fun DesktopCourseRouteMap.northOrientationText(): String =
    magneticDeclinationDegrees?.let { declination ->
        val expirationText = if (magneticDeclinationUsesExpiredModel) ", expired WMM2025 coefficients" else ""
        "Magnetic north (${magneticDeclinationText(declination)} declination$expirationText)"
    } ?: "True north"

internal fun expiredMagneticDeclinationModelWarningText(): String =
    "Warning: WMM2025 magnetic declination coefficients expired on December 31, 2029; " +
        "2D route depictions still use the expired model for magnetic-north orientation."

internal fun magneticDeclinationText(degrees: Double): String {
    val absoluteDegrees = String.format(Locale.US, "%.1f°", abs(degrees))
    return when {
        degrees > 0.05 -> "$absoluteDegrees E"
        degrees < -0.05 -> "$absoluteDegrees W"
        else -> "0.0°"
    }
}

data class DesktopCourseWaitRow(
    val controlId: String?,
    val controlLabel: String,
    val arrivalSeconds: Int,
    val waitSeconds: Int,
    val slotLabel: String? = null
)

data class DesktopCourseLegRow(
    val fromLabel: String,
    val toLabel: String,
    val lengthMeters: Int?,
    val splitSeconds: Int?,
    val arrivalSeconds: Int?,
    val departureSeconds: Int?,
    val waitSeconds: Int? = null,
    val findPunchSeconds: Int? = null,
    val speedFactorOverride: Double? = null
)

data class DesktopCourseWaitRenumbering(
    val currentTotalWaitSeconds: Int,
    val bestTotalWaitSeconds: Int,
    val improvesWait: Boolean,
    val assignments: List<DesktopCourseWaitRenumberingAssignment>,
    val suggestedWaitRows: List<DesktopCourseWaitRow> = emptyList(),
    val sourceSnapshotHash: String? = null
)

data class DesktopCourseWaitRenumberingAssignment(
    val controlId: String,
    val controlLabel: String,
    val currentSlotLabel: String,
    val suggestedSlotLabel: String
)

data class DesktopCourseGoodnessMetric(
    val label: String,
    val value: String,
    val status: DesktopCourseMetricStatus
)

enum class DesktopCourseMetricStatus {
    Good,
    Warning,
    Unknown
}

/**
 * Builds the desktop Course Analyzer report from stored course geometry and category controls.
 *
 * The analyzer intentionally separates the saved route from the ideal route determined from
 * the course points. The ideal route is the route from start to finish through the required
 * controls that has the shortest effective length; it is not chosen by preference. Both imported
 * and calculated routes use the same measurement policy: effective length when complete elevation
 * data is available, otherwise horizontal distance. Classic-style wait-time checks replay the timed
 * route to identify whether a different fox numbering can reduce waiting. A Classic fox stop is
 * modeled as arrival near the fox, wait until transmission if needed, then a fixed 30-second
 * find-and-punch allowance only when waiting was required. If the fox is already transmitting,
 * the competitor is assumed to run straight to it and punch without extra delay.
 *
 * Elevation Cache resolution is local sample-grid spacing, not a guarantee of source DEM
 * resolution. USGS 3DEP is a multi-resolution source; a dense cache may still sample coarser
 * terrain data where 3-meter or better DEM coverage is unavailable.
 *
 * The analyzer does not currently import map passability. Out-of-bounds areas, dense vegetation,
 * lakes, uncrossable watercourses, fences, cliffs, and other navigation barriers are not modeled,
 * so map data can nullify a calculated route and wait-time estimates remain advisory.
 *
 * Estimated times use an elite-competitor baseline pace by race format, category age/gender speed
 * adjustments, and the race-wide compensation factor, then convert each leg to effective length
 * when elevation is available. Fatigue is not part of ideal-route selection; it can affect ideal
 * time, but the current estimate does not apply a separate accumulated-fatigue adjustment.
 */
object DesktopCourseAnalyzer {
    private const val USA_RULES_DOCUMENT_LABEL = "USA Rules for Radio Orienteering, Effective Date: 1 Jan 2026"
    private const val CLASSIC_TRANSMIT_CYCLE_SECONDS = 300
    private const val CLASSIC_TRANSMIT_SLOT_SECONDS = 60
    private const val CLASSIC_CONTROL_FIND_PUNCH_SECONDS = 30
    private const val CLASSIC_TARGET_SECONDS = 60 * 60
    private const val SPRINT_TARGET_SECONDS = DesktopCourseSpeedFactors.SPRINT_TARGET_SECONDS
    private const val FOXORING_TARGET_SECONDS = 45 * 60
    private const val CLASSIC_FLAT_SPEED_MPS = 3.6
    private const val SPRINT_FLAT_SPEED_MPS = DesktopCourseSpeedFactors.SPRINT_FLAT_SPEED_METERS_PER_SECOND
    private const val FOXORING_FLAT_SPEED_MPS = 3.4
    private const val MIN_EFFECTIVE_SPEED_MPS = 0.25
    private const val MAX_PERMUTATION_CONTROLS = 8
    private const val FOXORING_EXHAUSTIVE_CONTROLS = 6
    private const val FOXORING_ROLLING_WINDOW_CONTROLS = 5
    private const val MAX_SPRINT_LOOP_PERMUTATIONS = 120
    private const val ROUTE_ENDPOINT_EXACT_TOLERANCE_METERS = 0.5
    private const val ROUTE_STOP_TOLERANCE_METERS = 5.0
    private const val COURSE_RECOMMENDATION_WAIT_SECONDS = 30
    private const val ELEVATION_CACHE_RESOLUTION_NOTE =
        "Elevation Cache resolution is the local sample-grid spacing; USGS 3DEP source DEM resolution varies, so a 3 m cache does not guarantee 3 m source terrain data everywhere."
    private const val MAP_KNOWLEDGE_LIMITATION_NOTE =
        "The analyzer does not currently know map passability, so out-of-bounds areas, dense vegetation, water, uncrossable features, and other impediments can make the true on-foot route and wait timing differ from this estimate."
    private const val MAP_KNOWLEDGE_NO_WAIT_LIMITATION_NOTE =
        "The analyzer does not currently know map passability, so out-of-bounds areas, dense vegetation, water, uncrossable features, and other impediments can make the true on-foot route and timing differ from this estimate."
    private const val MANDATORY_LEG_LIMITATION_NOTE =
        "Mandatory points constrain only legs with the same endpoint pair as the imported route, including reverse traversal. Other legs may need the same detour in practice, but the analyzer cannot infer that requirement. Those alternatives can therefore appear too short and change the calculated ideal order, effective length, and timing. The calculated ideal route is conditional on the known leg constraints, not a guarantee of the best feasible on-foot route. Map-aware routing using suitable vector map data is future work; the app does not currently analyze that data."
    private const val SPEED_MODEL_NOTE =
        "Estimated times use an elite-competitor baseline pace by race format, then apply a category age/gender multiplier and the race-wide Course Analyzer speed factor. Imported KML/KMZ SS=#.## speed specifiers on route objects replace the race-wide factor for the following leg only. When elevation is available, movement time uses effective length for each leg: horizontal length plus ten times positive climb. If elevation is incomplete, movement time falls back to horizontal distance. Fatigue is not part of ideal-route selection; it can affect ideal time, but this estimate does not apply a separate accumulated-fatigue adjustment."
    private const val CLASSIC_WAIT_TIMING_NOTE =
        "For Classic-style fox controls, timing assumes the competitor waits if the fox is off the air, then spends 30 seconds finding and punching before departing for the next leg; if the fox is already transmitting at arrival, timing assumes the competitor runs straight to it and punches without extra delay. Any service delay affects later arrival phases."
    private val CATEGORY_SPEED_FACTOR_TABLE = DesktopCourseSpeedFactors.provisionalCategoryTable
    /**
     * Mirrors the analyzer's Section 1/Section 2 prerequisites without running the route search.
     * A stored route polyline alone can still produce only Section 3, which should not make the
     * desktop Analyze button look actionable.
     */
    fun analysisUnavailableReason(
        projectFile: EventProjectFile,
        categoryId: String?,
        protectedCourseInfo: ProtectedCourseInfo?,
        protectedIdealOrderText: String?
    ): String? {
        if (categoryId == null) {
            return "Import controls/route KML/KMZ or GPX data for a category before running analysis."
        }
        // Imported route-only course mappings are valid analyzer targets even before start-list
        // import creates active competitor categories.
        val categoryData = protectedCourseStateCategories(projectFile.raceData).firstOrNull { it.category.id == categoryId }
            ?: return "Select a category before running analysis."
        val courseInfo = protectedCourseInfo?.withFiniteCourseGeometry()
        if (courseInfo == null || !courseInfo.hasCourseAnalysisGeometry()) {
            return "Stored course route data is unavailable for the selected category. Import course KML/KMZ or GPX data before running analysis."
        }

        val idealOrderText = protectedIdealOrderText?.takeIf { it.isNotBlank() }
            ?: courseInfo.idealOrder.takeIf { it.isNotBlank() }
        val categoryAssignedControls = assignedControls(projectFile, categoryId)
        val raceType = categoryData.category.effectiveRaceType(projectFile.raceData.race)
        val allProtectedControls = protectedAssignedControls(
            projectFile,
            courseInfo,
            null,
            raceType,
            categoryAssignedControls
        )
        val terminalBeaconControl = allProtectedControls.firstOrNull { it.type == ControlPointType.BEACON }
            ?: categoryAssignedControls.firstOrNull { it.type == ControlPointType.BEACON }
        val protectedRouteControls = protectedAssignedControls(
            projectFile,
            courseInfo,
            idealOrderText,
            raceType,
            categoryAssignedControls
        )
            .withTerminalBeacon(terminalBeaconControl)
        val assignedControls = if (raceType == RaceType.ORIENTEERING) categoryAssignedControls else
            protectedRouteControls.ifEmpty { categoryAssignedControls.withTerminalBeacon(terminalBeaconControl) }
        val providedControls = idealOrderText
            ?.let { idealOrder ->
                runCatching {
                    val ids = resolveProtectedIdealOrderControlIds(idealOrder, assignedControls, courseInfo, raceType)
                    ids.mapNotNull { id -> assignedControls.firstOrNull { it.id == id } }
                }.getOrNull()
            }
            .orEmpty()
            .withTerminalBeacon(terminalBeaconControl)
        val canBuildImportedRouteSection = providedControls.isNotEmpty() || (raceType == RaceType.ORIENTEERING && assignedControls.isNotEmpty())

        val courseObjectPoints = courseInfo.effectiveCourseObjectPoints(raceType == RaceType.ORIENTEERING)
        val geometry = PrescribedCourseGeometry.forCategory(projectFile.raceData, categoryData, courseInfo)
        val route = normalizedImportedRoute(courseInfo, courseObjectPoints, geometry)
        val protectedControlPointsById = courseInfo.controlPoints.associateBy { it.controlId }
        val protectedCoordinateLookup = protectedCoordinateLookup(courseInfo)
        val controlsWithPoints = assignedControls.map { control ->
            ControlAnalysisPoint(
                control = control,
                point = protectedControlPointsById[control.id]?.toGeoPoint()
                    ?: protectedPointForControl(control, protectedCoordinateLookup)
            )
        }
        val start = route.firstOrNull() ?: courseObjectPoints
            .firstOrNull { it.type == ProtectedCourseObjectType.START }
            ?.toGeoPoint()
        val finish = route.lastOrNull() ?: courseObjectPoints
            .firstOrNull { it.type == ProtectedCourseObjectType.FINISH }
            ?.toGeoPoint()
        val foxes = controlsWithPoints.filter { it.control.type == ControlPointType.CONTROL && it.point != null }
        val spectator = controlsWithPoints.firstOrNull { it.control.type == ControlPointType.SEPARATOR && it.point != null }
        val canBuildCalculatedRouteSection = canAttemptCalculatedRoute(
            raceType = raceType,
            start = start,
            finish = finish,
            foxes = foxes,
            spectator = spectator
        )

        return if (canBuildImportedRouteSection || canBuildCalculatedRouteSection) {
            null
        } else {
            "The selected category has route geometry, but no usable control order or located controls. Import route data with control assignments/locations before running analysis."
        }
    }

    fun analyze(
        projectFile: EventProjectFile,
        categoryId: String,
        protectedCourseInfo: ProtectedCourseInfo?,
        protectedIdealOrderText: String?,
        eventFileName: String? = null,
        analysisPerformedAtText: String = DesktopDateTimeText.displayText(LocalDateTime.now().withNano(0)),
        elevationLookup: (CourseGeoPoint) -> Double? = { null },
        elevationCacheNotes: (List<CourseGeoPoint>) -> List<String> = { emptyList() },
        magneticDeclinationProvider: (CourseGeoPoint) -> DesktopMagneticDeclinationResult? = DesktopMagneticDeclination::result,
        controlIdentityMode: DesktopCourseControlIdentityMode =
            DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING,
        allowFoxRenumbering: Boolean = true,
        prepareApplication: Boolean = false,
        routeSource: DesktopCourseRouteSource = DesktopCourseRouteSource.Applied
    ): DesktopCourseAnalysisSummary {
        val rawProtectedCourseInfo = if (controlIdentityMode == DesktopCourseControlIdentityMode.RESULT_CONTROLS && protectedCourseInfo != null) {
            org.openardf.radiooracle.shared.event.ResolvedCourseProjection.courseInfo(projectFile.raceData, categoryId, protectedCourseInfo)
        } else protectedCourseInfo
        val courseInfo = rawProtectedCourseInfo?.withFiniteCourseGeometry()
        // Analyze the same active-or-inactive category set shown by the Course Analyzer picker.
        val categoryData = protectedCourseStateCategories(projectFile.raceData).first { it.category.id == categoryId }
        val category = categoryData.category
        val raceType = category.effectiveRaceType(projectFile.raceData.race)
        val includeWaitAnalysis = raceType.includesClassicWaitAnalysis()
        val speedModel = speedModel(
            raceType = raceType,
            categoryName = category.name,
            compensationFactor = projectFile.raceData.race.courseAnalyzerSpeedCompensationFactor
        )
        val idealOrderText = courseInfo?.takeIf { it.appliedBindings != null && controlIdentityMode == DesktopCourseControlIdentityMode.RESULT_CONTROLS }?.idealOrder
            ?: protectedIdealOrderText?.takeIf { it.isNotBlank() }
            ?: courseInfo?.idealOrder?.takeIf { it.isNotBlank() }
        val categoryAssignedControls = assignedControls(projectFile, categoryId)
        val allProtectedControls = courseInfo
            ?.let {
                protectedAssignedControls(
                    projectFile,
                    it,
                    null,
                    raceType,
                    categoryAssignedControls,
                    controlIdentityMode
                )
            }
            .orEmpty()
        val terminalBeaconControl = allProtectedControls.firstOrNull { it.type == ControlPointType.BEACON }
            ?: categoryAssignedControls.firstOrNull { it.type == ControlPointType.BEACON }
        val protectedRouteControls = courseInfo
            ?.let {
                protectedAssignedControls(
                    projectFile,
                    it,
                    idealOrderText,
                    raceType,
                    categoryAssignedControls,
                    controlIdentityMode
                )
            }
            .orEmpty()
            .withTerminalBeacon(terminalBeaconControl)
        val assignedControls = if (raceType == RaceType.ORIENTEERING) categoryAssignedControls else
            protectedRouteControls.ifEmpty { categoryAssignedControls.withTerminalBeacon(terminalBeaconControl) }
        val sameCourseCategoryNames = sameCourseCategoryNames(projectFile, categoryId)
        val protectedControlPointsById = courseInfo?.controlPoints.orEmpty().associateBy { it.controlId }
        val protectedCoordinateLookup = protectedCoordinateLookup(courseInfo)
        val missing = mutableListOf<String>()

        if (courseInfo == null) {
            missing += "Route data is locked by the Race Password or has not been imported for ${category.name}."
        }
        if (rawProtectedCourseInfo != null && rawProtectedCourseInfo != courseInfo) {
            missing += "Stored course route data contains invalid latitude/longitude values; invalid points were ignored. Re-import the GPX/KML course data when practical."
        }
        val courseObjectPoints = courseInfo?.effectiveCourseObjectPoints(raceType == RaceType.ORIENTEERING).orEmpty()
        val legSpeedFactors = courseInfo?.legSpeedFactors() ?: CourseLegSpeedFactors.Empty
        val geometry = courseInfo?.let { PrescribedCourseGeometry.forCategory(projectFile.raceData, categoryData, it) }
        val storedRoute = normalizedImportedRoute(courseInfo, courseObjectPoints, geometry)
        val sampling = DesktopCourseAnalysisSampling(storedRoute, elevationLookup)
        val analysisElevationLookup: (CourseGeoPoint) -> Double? = sampling::elevation
        val route = sampling.appliedRoute((geometry?.stops?.filterNotNull() ?: courseObjectPoints).map { it.toGeoPoint() })
        val hasMissingRouteElevations = route.any { it.elevationMeters == null } ||
            storedRoute.any { it.elevationMeters == null && elevationLookup(it) == null }
        if (hasMissingRouteElevations) {
            missing += "Route elevation samples are missing or incomplete."
        }
        var hasMissingCourseObjectElevations = false
        var hasMissingProtectedControlElevations = false
        courseInfo?.let { info ->
            when {
                info.courseObjects.isEmpty() -> {
                    missing += "Course object points are missing for start, finish, controls, beacon, or spectator if assigned."
                }
                info.courseObjects.any { it.elevationMeters == null } -> {
                    hasMissingCourseObjectElevations = true
                    missing += "Course object elevations are missing or incomplete."
                }
            }
            if (info.controlPoints.any { it.elevationMeters == null }) {
                hasMissingProtectedControlElevations = true
                missing += "Control location elevations are missing or incomplete."
            }
        }
        val hasMissingElevationData = route.size >= 2 &&
            (hasMissingRouteElevations || hasMissingCourseObjectElevations || hasMissingProtectedControlElevations)

        val controlsWithPoints = assignedControls.map { control ->
            ControlAnalysisPoint(
                control = control,
                point = protectedControlPointsById[control.id]?.toGeoPoint()
                    ?: protectedPointForControl(control, protectedCoordinateLookup, controlIdentityMode)
            )
        }
        val displayControlsWithPoints = if (geometry != null) controlsWithPoints else displayControlsWithPoints(
            projectFile,
            protectedControlPointsById,
            protectedCoordinateLookup,
            controlIdentityMode
        )
            .ifEmpty { controlsWithPoints }
        val missingCoordinateControls = controlsWithPoints.filter { it.point == null }
        if (missingCoordinateControls.isNotEmpty()) {
            DesktopDebugLog.warn(
                "CourseAnalysis",
                    "Missing coordinates category=${category.name}: " +
                    "controls=${missingCoordinateControls.joinToString { it.control.publicDisplayLabel() }}; " +
                    "assigned=${assignedControls.size} controlLocationPoints=${protectedCourseInfo?.controlPoints?.size ?: 0} " +
                    "courseObjects=${courseInfo?.courseObjects?.size ?: 0} " +
                    "tokenMatches=${protectedCoordinateLookup.pointsByToken.size} " +
                    "singleBeacon=${protectedCoordinateLookup.singleBeaconPoint != null} " +
                    "singleSpectator=${protectedCoordinateLookup.singleSpectatorPoint != null}"
            )
        }
        missingCoordinateControls.forEach {
            missing += "Location latitude/longitude is missing for control ${it.control.publicDisplayLabel()}."
        }

        // A role edit clears the saved route but retains its control and endpoint locations.
        // Diagnose missing endpoints only after trying those locations; a single route point
        // cannot supply both Start and Finish on its own.
        val savedEndpoints = route.takeIf { it.size >= 2 }
        val start = savedEndpoints?.first() ?: courseObjectPoints
            .firstOrNull { it.type == ProtectedCourseObjectType.START }
            ?.toGeoPoint()
        val finish = savedEndpoints?.last() ?: courseObjectPoints
            .firstOrNull { it.type == ProtectedCourseObjectType.FINISH }
            ?.toGeoPoint()
        if (start == null) missing += "Start coordinates are missing."
        if (finish == null) missing += "Finish coordinates are missing."
        val foxes = controlsWithPoints
            .filter { it.control.type == ControlPointType.CONTROL && it.point != null }
        val spectator = controlsWithPoints
            .firstOrNull { it.control.type == ControlPointType.SEPARATOR && it.point != null }
        val beacon = controlsWithPoints
            .firstOrNull { it.control.type == ControlPointType.BEACON && it.point != null }
        val mandatoryWaypoints = DesktopMandatoryCourseLegs.from(courseObjectPoints)
        val providedControlsFromOrder = if (raceType == RaceType.ORIENTEERING) categoryAssignedControls else idealOrderText
            ?.let { idealOrder ->
                runCatching {
                    val ids = resolveProtectedIdealOrderControlIds(
                        idealOrder,
                        assignedControls,
                        courseInfo,
                        raceType,
                        controlIdentityMode
                    )
                    ids.mapNotNull { id -> assignedControls.firstOrNull { it.id == id } }
                }.getOrElse { error ->
                    missing += "${routeSource.routeLabel} order could not be resolved: ${error.message ?: error::class.simpleName}."
                    emptyList()
                }
            }
            .orEmpty()
        val providedControls = if (raceType == RaceType.ORIENTEERING) providedControlsFromOrder else providedControlsFromOrder.withTerminalBeacon(terminalBeaconControl)
        // An ordered course has one prescribed sequence; analyze the supplied route directly.
        val calculatedRoute = if (raceType == RaceType.ORIENTEERING) null else calculatedRouteCandidate(
            raceType = raceType,
            start = start,
            finish = finish,
            foxes = foxes,
            spectator = spectator,
            beacon = beacon,
            elevationLookup = analysisElevationLookup,
            waypoints = mandatoryWaypoints,
            missing = missing
        )?.let { candidate ->
            preservePracticeRouteDirection(
                candidate, start, finish, beacon, analysisElevationLookup, mandatoryWaypoints,
                DesktopPracticeRouteDirection(projectFile.raceData.race.raceLevel, raceType, category.name,
                    providedControls.map { it.id })
            )
        }
        val practiceDirectionNote = calculatedRoute?.practiceDirectionNote
        val calculatedRouteStops = calculatedRoute
            ?.let { routeCandidate -> calculatedRouteStops(routeCandidate.controls, mandatoryWaypoints, start = start, finish = finish) }
            .orEmpty()
        val routeMapMagneticDeclination = routeMapReferencePoint(
            route = route,
            start = start,
            finish = finish,
            controls = displayControlsWithPoints,
            courseObjects = courseObjectPoints
        )?.let { point ->
            runCatching { magneticDeclinationProvider(point) }
                .onFailure { error ->
                    DesktopDebugLog.warn(
                        "CourseAnalysis",
                        "Magnetic declination lookup failed: ${error.message ?: error::class.simpleName}"
                    )
                }
                .getOrNull()
                ?.takeIf { it.degrees.isFinite() }
        }
        val routeMapMagneticDeclinationDegrees = routeMapMagneticDeclination?.degrees
        val routeMapMagneticDeclinationUsesExpiredModel =
            routeMapMagneticDeclination?.usesExpiredCoefficients == true

        val providedFoxIds = providedControls
            .filter { it.type == ControlPointType.CONTROL }
            .map { it.id }
        val calculatedFoxIds = calculatedRoute
            ?.controls
            ?.filter { it.control.type == ControlPointType.CONTROL }
            ?.map { it.control.id }
            .orEmpty()
        val idealOrderMatches = calculatedRoute?.let {
            providedFoxIds.isNotEmpty() && providedFoxIds == calculatedFoxIds
        }
        val calculatedGeometryMatchesStored = idealOrderMatches == true && start != null && finish != null &&
            DesktopCourseAnalysisSampling.followsVertices(route, listOf(start) + calculatedRouteStops.map { it.point } + finish)
        val calculatedRouteElevationSamplePoints = if (
            start != null &&
            finish != null &&
            calculatedRoute != null
        ) {
            sampledCalculatedRouteStopPoints(
                start = start,
                stops = calculatedRouteStops,
                finish = finish,
                elevationLookup = analysisElevationLookup
            )
        } else {
            emptyList()
        }
        val calculatedRouteMissingElevationPointCount = calculatedRouteElevationSamplePoints.count { point ->
            elevationLookup(point) == null
        }
        val hasMissingCalculatedRouteElevationData = calculatedRouteElevationSamplePoints.size >= 2 &&
            calculatedRouteMissingElevationPointCount > 0
        if (hasMissingCalculatedRouteElevationData) {
            missing += "Calculated route elevation samples are missing from the local elevation cache; calculated route climb, effective length, timing, and comparison may use stored route elevations, endpoint interpolation, or horizontal route distance instead of downloaded elevations along the route."
        }

        val providedRoutePoints = buildList {
            start?.let(::add)
            providedControls.mapNotNull { control ->
                controlsWithPoints.firstOrNull { it.control.id == control.id }?.point
            }.forEach(::add)
            finish?.let(::add)
        }
        val providedStraightLineMeters = providedRoutePoints
            .takeIf { it.size >= 2 }
            ?.straightLineMeters()
            ?.roundToInt()
        val providedTiming = routeGeometryTiming(
            route = route,
            controls = providedControls,
            controlsWithPoints = controlsWithPoints,
            raceType = raceType,
            speedModel = speedModel,
            speedFactors = legSpeedFactors
        )
        val providedLegRows = providedTiming.legRows
        val waitRows = providedTiming.waitRows
        if (includeWaitAnalysis) {
            providedControls
                .filter { it.type == ControlPointType.CONTROL && classicSlotIndex(it) == null }
                .forEach { control ->
                    missing += "Transmit slot could not be determined for control ${control.publicDisplayLabel()}."
                }
        }
        val waitRenumbering = (if (includeWaitAnalysis && allowFoxRenumbering) {
            waitRenumbering(providedControls) { slotOverrides ->
                routeGeometryTiming(
                    route = route,
                    controls = providedControls,
                    controlsWithPoints = controlsWithPoints,
                    raceType = raceType,
                    speedModel = speedModel,
                    slotOverrides = slotOverrides,
                    speedFactors = legSpeedFactors
                )
            }
        } else {
            null
        })?.copy(sourceSnapshotHash = org.openardf.radiooracle.shared.event.EventCourseDrafts.snapshotHash(projectFile))

        val estimatedIdealSeconds = providedTiming.totalSeconds?.roundToInt()
        val elevationProfile = elevationProfile(route)
        val providedRouteAnalysis = if (providedControls.isNotEmpty() && route.size >= 2) {
            providedRouteAnalysis(
                route = route,
                providedRoutePoints = providedRoutePoints,
                protectedCourseInfo = courseInfo,
                timing = providedTiming
            )
        } else {
            null
        }
        val calculatedWaitRenumbering = if (includeWaitAnalysis && allowFoxRenumbering) {
            calculatedRoute?.let { routeCandidate ->
                waitRenumbering(routeCandidate.controls.map { it.control }) { slotOverrides ->
                    routeGeometryTiming(
                        route = calculatedRouteElevationSamplePoints,
                        controls = routeCandidate.controls.map { it.control },
                        controlsWithPoints = routeCandidate.controls,
                        raceType = raceType,
                        speedModel = speedModel,
                        slotOverrides = slotOverrides,
                        speedFactors = legSpeedFactors
                    )
                }
            }
        } else {
            null
        }
        val calculatedSlotOverrides = calculatedRoute
            ?.let { routeCandidate -> slotOverridesFromAssignments(routeCandidate.controls.map { it.control }, calculatedWaitRenumbering) }
            .orEmpty()
        val calculatedLabelOverrides = calculatedRoute
            ?.let { routeCandidate -> calculatedLabelOverrides(routeCandidate.controls, calculatedWaitRenumbering) }
            .orEmpty()
        val labeledCalculatedRouteStops = calculatedRoute
            ?.let { routeCandidate -> calculatedRouteStops(routeCandidate.controls, mandatoryWaypoints, calculatedLabelOverrides, start, finish) }
            .orEmpty()
        val calculatedIdealOrder = calculatedRoute
            ?.let { routeCandidate -> calculatedRouteLabels(routeCandidate.controls, calculatedLabelOverrides, includeFinish = true) }
            .orEmpty()
        val calculatedTiming = calculatedRoute?.let { routeCandidate ->
            routeGeometryTiming(
                route = calculatedRouteElevationSamplePoints,
                controls = routeCandidate.controls.map { it.control },
                controlsWithPoints = routeCandidate.controls,
                raceType = raceType,
                speedModel = speedModel,
                slotOverrides = calculatedSlotOverrides,
                labelOverrides = calculatedLabelOverrides,
                speedFactors = legSpeedFactors
            )
        } ?: RouteTimingAnalysis.Empty
        val calculatedLegRows = calculatedTiming.legRows
        val calculatedWaitRows = calculatedTiming.waitRows
        val calculatedRouteAnalysis = calculatedRoute?.let { routeCandidate ->
            calculatedRouteAnalysis(
                start = start,
                finish = finish,
                calculatedRoute = routeCandidate,
                stops = labeledCalculatedRouteStops,
                timing = calculatedTiming,
                elevationLookup = analysisElevationLookup
            )
        }
        val calculatedRouteMatchesStored = calculatedGeometryMatchesStored && calculatedWaitRenumbering?.improvesWait != true
        val calculatedRouteAnalysisForChecks = if (calculatedRouteMatchesStored) {
            providedRouteAnalysis
        } else {
            calculatedRouteAnalysis
        }
        val spacingRuleChecks = coursePointRuleChecks(
            raceType = raceType,
            categoryName = category.name,
            start = start,
            foxes = foxes,
            spectator = spectator,
            beacon = beacon
        )
        val providedRuleChecks = providedRouteAnalysis?.takeUnless { raceType == RaceType.ORIENTEERING }?.let { analysis ->
            routeRuleChecks(
                routeLabel = routeSource.routeLabel,
                raceType = raceType,
                categoryName = category.name,
                foxCount = foxes.size,
                comparisonLengthMeters = analysis.comparisonLengthMeters.roundToInt(),
                measurementLabel = analysis.measurementLabel,
                estimatedSeconds = analysis.estimatedSeconds?.roundToInt()
            ) + spacingRuleChecks
        }.orEmpty()
        val calculatedRuleChecks = calculatedRouteAnalysisForChecks?.let { analysis ->
            routeRuleChecks(
                routeLabel = "Calculated route",
                raceType = raceType,
                categoryName = category.name,
                foxCount = foxes.size,
                comparisonLengthMeters = analysis.comparisonLengthMeters.roundToInt(),
                measurementLabel = analysis.measurementLabel,
                estimatedSeconds = analysis.estimatedSeconds?.roundToInt()
            ) + spacingRuleChecks
        }.orEmpty()
        val calculatedSection = calculatedRoute?.let { routeCandidate ->
            val optimizedAssignments = calculatedWaitRenumbering
                ?.takeIf { includeWaitAnalysis }
                ?.assignments
                .orEmpty()
            if (calculatedRouteMatchesStored) {
                DesktopCourseAnalysisSection(
                    title = "Section 2: Calculated ideal route",
                    explanation = calculatedRouteMatchesStoredExplanation(routeSource, includeWaitAnalysis, practiceDirectionNote),
                    routeOrder = listOf("Calculated ideal route matches ${routeSource.lowerRouteLabel}"),
                    routeOrderLabel = "Result",
                    summaryOnly = true,
                    isIdealOrder = practiceDirectionNote == null,
                    comparisonLengthMeters = null,
                    comparisonLengthLabel = "Comparison length",
                    straightLineMeters = null,
                    routeLengthMeters = null,
                    climbMeters = null,
                    effectiveLengthMeters = null,
                    estimatedIdealSeconds = null,
                    speedModel = null,
                    includeWaitAnalysis = includeWaitAnalysis,
                    legRows = emptyList(),
                    waitRows = emptyList(),
                    waitRenumbering = null,
                    ruleChecks = calculatedRuleChecks,
                    elevationProfile = emptyList(),
                    routeMap = null
                )
            } else {
                DesktopCourseAnalysisSection(
                    title = if (practiceDirectionNote != null) "Section 2: Calculated route (Practice retained direction)"
                        else "Section 2: Calculated ideal route",
                    explanation = calculatedSectionExplanation(
                        routeSource = routeSource,
                        analysis = calculatedRouteAnalysis,
                        routeCount = routeCandidate.routeCount,
                        routeCalculationNote = routeCandidate.calculationNote,
                        practiceDirectionNote = practiceDirectionNote,
                        providedAssignments = waitRenumbering?.assignments.orEmpty(),
                        calculatedAssignments = optimizedAssignments,
                        includeWaitAnalysis = includeWaitAnalysis
                    ),
                    routeOrder = calculatedRouteStopLabels(calculatedRouteStops, includeFinish = true),
                    isIdealOrder = practiceDirectionNote == null,
                    routeOrderLabel = "Route order (${routeSource.lowerLabel} fox numbering)",
                    secondaryRouteOrder = calculatedRouteStopLabels(labeledCalculatedRouteStops, includeFinish = true),
                    secondaryRouteOrderLabel = "Route order (calculated fox numbering)",
                    comparisonLengthMeters = calculatedRouteAnalysis?.comparisonLengthMeters?.roundToInt(),
                    comparisonLengthLabel = calculatedRouteAnalysis?.measurementLabel ?: "Unknown",
                    straightLineMeters = calculatedRouteAnalysis?.straightLineMeters?.roundToInt()
                        ?: routeCandidate.distanceMeters.roundToInt(),
                    routeLengthMeters = calculatedRouteAnalysis?.routeLengthMeters?.roundToInt(),
                    climbMeters = calculatedRouteAnalysis?.climbMeters?.roundToInt(),
                    effectiveLengthMeters = calculatedRouteAnalysis?.effectiveLengthMeters?.roundToInt(),
                    estimatedIdealSeconds = calculatedRouteAnalysis?.estimatedSeconds?.roundToInt(),
                    speedModel = speedModel,
                    includeWaitAnalysis = includeWaitAnalysis,
                    legRows = calculatedLegRows,
                    waitRows = calculatedWaitRows,
                    waitRenumbering = calculatedWaitRenumbering,
                    ruleChecks = calculatedRuleChecks,
                    elevationProfile = calculatedRouteAnalysis?.elevationProfile.orEmpty(),
                    elevationMarkers = elevationMarkers(
                        calculatedRouteAnalysis?.routePoints.orEmpty(),
                        calculatedRouteAnalysis?.elevationProfile.orEmpty(),
                        routeCandidate.controls.map { it.control }, routeCandidate.controls,
                        calculatedLabelOverrides
                    ),
                    routeMap = routeMap(
                        title = "Calculated route (calculated fox numbering)",
                        start = start,
                        finish = finish,
                        controls = displayControlsWithPoints,
                        routeControls = routeCandidate.controls,
                        labelOverrides = calculatedLabelOverrides,
                        waypoints = labeledCalculatedRouteStops.filter { it.type == DesktopCourseKmlExportPointType.WAYPOINT }.mapIndexed { index, waypoint ->
                            ProtectedCourseObjectPoint(
                                id = "calculated-waypoint-${index + 1}",
                                label = waypoint.label,
                                type = ProtectedCourseObjectType.WAYPOINT,
                                latitude = waypoint.point.latitude,
                                longitude = waypoint.point.longitude,
                                elevationMeters = waypoint.point.elevationMeters
                            )
                        },
                        routePoints = listOfNotNull(start) + labeledCalculatedRouteStops.map { it.point } + listOfNotNull(finish),
                        magneticDeclinationDegrees = routeMapMagneticDeclinationDegrees,
                        magneticDeclinationUsesExpiredModel = routeMapMagneticDeclinationUsesExpiredModel
                    )
                )
            }
        }
        val prescribed = raceType == RaceType.ORIENTEERING
        val providedOrder = if (prescribed) {
            listOf("S") + prescribedVisitLabels(categoryData, projectFile.raceData.controls) + "F"
        } else eventControlRouteLabels(providedControls, includeFinish = true)
        val providedSection = providedRouteAnalysis?.let { analysis ->
            DesktopCourseAnalysisSection(
                title = "Section 1: ${routeSource.routeLabel} analysis",
                explanation = if (raceType == RaceType.ORIENTEERING) "Course legs follow the required visits. Any-order sections are drawn in file order."
                    else providedSectionExplanation(routeSource, analysis, includeWaitAnalysis),
                routeOrderLabel = if (raceType == RaceType.ORIENTEERING) "Required control order" else "Route order",
                routeOrder = providedOrder,
                // Compare physical controls, including the spectator and beacon, independently of map labels.
                isIdealOrder = practiceDirectionNote == null && calculatedRoute != null &&
                    providedControls.map { it.id } == calculatedRoute.controls.map { it.control.id },
                comparisonLengthMeters = analysis.comparisonLengthMeters.roundToInt(),
                comparisonLengthLabel = analysis.measurementLabel,
                straightLineMeters = providedStraightLineMeters,
                routeLengthMeters = analysis.routeLengthMeters.roundToInt(),
                climbMeters = analysis.climbMeters?.roundToInt(),
                effectiveLengthMeters = analysis.effectiveLengthMeters?.roundToInt(),
                estimatedIdealSeconds = analysis.estimatedSeconds?.roundToInt(),
                speedModel = speedModel,
                includeWaitAnalysis = includeWaitAnalysis,
                legRows = providedLegRows,
                waitRows = waitRows,
                waitRenumbering = waitRenumbering,
                ruleChecks = providedRuleChecks,
                elevationProfile = analysis.elevationProfile,
                elevationMarkers = elevationMarkers(route, analysis.elevationProfile, providedControls, controlsWithPoints, prescribed = raceType == RaceType.ORIENTEERING),
                routeMap = if (geometry != null) geometry.routeMap(routeSource.routeLabel, routeMapMagneticDeclinationDegrees,
                    routeMapMagneticDeclinationUsesExpiredModel) else routeMap(
                    title = routeSource.routeLabel,
                    start = start,
                    finish = finish,
                    controls = displayControlsWithPoints,
                    routeControls = providedControls.mapNotNull { control ->
                        controlsWithPoints.firstOrNull { it.control.id == control.id }
                    },
                    waypoints = courseObjectPoints.filter { it.type == ProtectedCourseObjectType.WAYPOINT },
                    routePoints = route,
                    magneticDeclinationDegrees = routeMapMagneticDeclinationDegrees,
                    magneticDeclinationUsesExpiredModel = routeMapMagneticDeclinationUsesExpiredModel
                )
            )
        }
        val metrics = if (raceType == RaceType.ORIENTEERING) emptyList() else goodnessMetrics(
            routeSource = routeSource,
            raceType = raceType,
            categoryName = category.name,
            routeLengthMeters = providedRouteAnalysis?.routeLengthMeters?.roundToInt(),
            climbMeters = providedRouteAnalysis?.climbMeters?.roundToInt(),
            calculatedRouteLengthMeters = calculatedRouteAnalysis?.routeLengthMeters?.roundToInt(),
            calculatedRouteClimbMeters = calculatedRouteClimbMeters(
                start = start,
                stops = labeledCalculatedRouteStops,
                finish = finish,
                elevationLookup = analysisElevationLookup
            ),
            importedComparisonLengthMeters = providedRouteAnalysis?.comparisonLengthMeters?.roundToInt(),
            calculatedComparisonLengthMeters = calculatedRouteAnalysisForChecks?.comparisonLengthMeters?.roundToInt(),
            effectiveLengthMeters = providedRouteAnalysis?.effectiveLengthMeters?.roundToInt(),
            estimatedIdealSeconds = estimatedIdealSeconds,
            waitRows = waitRows,
            waitRenumbering = waitRenumbering,
            idealOrderMatches = idealOrderMatches,
            practiceDirectionNote = practiceDirectionNote
        ) + (providedRuleChecks + calculatedRuleChecks)
            .distinctBy { "${it.label}:${it.value}" }
        val profileComparison = buildList {
            providedSection?.let {
                add(
                    DesktopCourseElevationProfileSummary(
                        title = routeSource.routeLabel,
                        profile = it.elevationProfile,
                        markers = it.elevationMarkers
                    )
                )
            }
            calculatedSection?.takeUnless { it.summaryOnly }?.let {
                add(
                    DesktopCourseElevationProfileSummary(
                        title = "Calculated route (calculated fox numbering)",
                        profile = it.elevationProfile,
                        markers = it.elevationMarkers
                    )
                )
            }
        }
        val routeMaps = buildList {
            providedSection?.routeMap?.let(::add)
            calculatedSection?.routeMap?.let(::add)
        }
        val kmlFolders = buildList {
            if (providedSection != null) {
                add(
                    DesktopCourseKmlExportFolder(
                        title = if (raceType == RaceType.ORIENTEERING) "Course controls and route" else "${routeSource.label} foxes and route",
                        routeName = routeSource.routeLabel,
                        categoryNames = sameCourseCategoryNames,
                        warningLines = providedSection.routeWarningLines(),
                        routeLengthMeters = providedSection.routeLengthMeters,
                        climbMeters = providedSection.climbMeters,
                        effectiveLengthMeters = providedSection.effectiveLengthMeters,
                        routePoints = route,
                        prescribedVisits = if (raceType == RaceType.ORIENTEERING) {
                            ControlPointRules.formatControlPoints(EventControlCatalog.assignedControlDefinitions(categoryData, projectFile.raceData.controls))
                        } else null,
                        routeStops = providedKmlRouteStops(
                            route = route,
                            controls = providedControls,
                            controlsWithPoints = controlsWithPoints,
                            courseObjectPoints = courseObjectPoints,
                            prescribed = raceType == RaceType.ORIENTEERING
                        ),
                        courseObjects = providedKmlCourseObjects(
                            prescribed = prescribed,
                            route = route,
                            controls = providedControls,
                            controlsWithPoints = controlsWithPoints,
                            courseObjectPoints = courseObjectPoints
                        )
                    )
                )
            }
            calculatedRoute?.takeUnless { calculatedRouteMatchesStored }?.let { routeCandidate ->
                if (calculatedSection != null && start != null && finish != null) {
                    add(
                        DesktopCourseKmlExportFolder(
                            title = "Calculated foxes and route",
                            routeName = "Calculated route",
                            categoryNames = sameCourseCategoryNames,
                            warningLines = calculatedSection.routeWarningLines(),
                            routeLengthMeters = calculatedSection.routeLengthMeters,
                            climbMeters = calculatedSection.climbMeters,
                            effectiveLengthMeters = calculatedSection.effectiveLengthMeters,
                            routePoints = sampledCalculatedRouteStopPoints(
                                start = start,
                                stops = labeledCalculatedRouteStops,
                                finish = finish,
                                elevationLookup = analysisElevationLookup
                            ),
                            routeStops = calculatedKmlRouteStops(
                                start = start,
                                stops = labeledCalculatedRouteStops,
                                finish = finish,
                                labelOverrides = calculatedLabelOverrides
                            ),
                            courseObjects = calculatedKmlCourseObjects(
                                start = start,
                                stops = labeledCalculatedRouteStops,
                                finish = finish,
                                renumbering = calculatedWaitRenumbering,
                                configuredControls = projectFile.raceData.controls,
                                courseObjectPoints = courseObjectPoints
                            )
                        )
                    )
                }
            }
        }
        val calculatedRouteApplication = calculatedRoute?.takeIf { prepareApplication || !calculatedRouteMatchesStored }?.let { routeCandidate ->
            calculatedRouteApplication(
                categoryId = categoryId,
                controls = routeCandidate.controls,
                stops = labeledCalculatedRouteStops,
                courseObjects = courseObjectPoints,
                labelOverrides = calculatedLabelOverrides,
                routePoints = if (start != null && finish != null) {
                    sampledCalculatedRouteStopPoints(
                        start = start,
                        stops = labeledCalculatedRouteStops,
                        finish = finish,
                        elevationLookup = analysisElevationLookup
                    )
                } else {
                    emptyList()
                },
                routeLengthMeters = calculatedRouteAnalysis?.routeLengthMeters?.roundToInt(),
                climbMeters = calculatedRouteAnalysis?.climbMeters?.roundToInt()
            ).copy(sourceSnapshotHash = org.openardf.radiooracle.shared.event.EventCourseDrafts.snapshotHash(projectFile))
        }
        val profileRoutePoints = if (profileComparison.any { it.profile.isNotEmpty() }) {
            kmlFolders
                .flatMap { it.routePoints }
                .distinctBy { it.coordinateKey() }
        } else {
            emptyList()
        }
        val summaryGroups = summaryGroups(
            routeSource = routeSource,
            providedSection = providedSection,
            calculatedSection = calculatedSection,
            calculatedRouteCount = calculatedRoute?.routeCount ?: 0,
            calculatedIdealOrder = calculatedIdealOrder,
            providedIdealOrder = providedOrder,
            idealOrderMatches = idealOrderMatches,
            waitRenumbering = waitRenumbering
        )
        val courseRecommendation = if (prescribed) {
            DesktopCourseRecommendation("Follow the prescribed course", "Complete every visit. Marked any-order visits may be taken in any order within their section.")
        } else if (practiceDirectionNote != null && waitRenumbering?.improvesWait != true) {
            DesktopCourseRecommendation("Keep ${routeSource.lowerRouteLabel} direction", practiceDirectionNote +
                " Known mandatory points remain on matching legs in calculations, diagrams, and exports. " +
                MANDATORY_LEG_LIMITATION_NOTE)
        } else courseRecommendation(
            routeSource = routeSource,
            calculatedRouteApplication = calculatedRouteApplication.takeUnless { calculatedGeometryMatchesStored },
            providedSection = providedSection,
            calculatedSection = calculatedSection,
            lengthRequirement = routeLengthRequirement(category.name, raceType),
            categoryName = category.name,
            calculatedIdealOrder = calculatedIdealOrder,
            idealOrderMatches = idealOrderMatches,
            waitRenumbering = waitRenumbering
        )
        val goodnessMetrics = if (raceType == RaceType.ORIENTEERING) DesktopCourseGoodnessMetrics(emptyList(), emptyList()) else goodnessMetrics(
            routeSource = routeSource,
            metrics = metrics,
            providedSection = providedSection,
            calculatedSection = calculatedSection,
            raceType = raceType,
            categoryName = category.name,
            practiceDirectionNote = practiceDirectionNote
        )

        return DesktopCourseAnalysisSummary(
            calculatedGeometryMatchesSource = calculatedGeometryMatchesStored,
            routeSource = routeSource,
            sourceSnapshotHash = org.openardf.radiooracle.shared.event.EventCourseDrafts.snapshotHash(projectFile),
            eventName = projectFile.raceData.race.name,
            eventFileName = eventFileName,
            eventFormatLabel = projectFile.raceData.race.raceType.toDisplayLabel(),
            eventTypeLabel = projectFile.raceData.race.raceLevel.toDisplayLabel(),
            analysisPerformedAtText = analysisPerformedAtText,
            categoryName = category.name,
            sameCourseCategoryNames = sameCourseCategoryNames,
            assignedFoxCount = assignedControls.count { it.type == ControlPointType.CONTROL },
            rulesDocumentLabel = if (prescribed) "Prescribed Orienteering course visits" else USA_RULES_DOCUMENT_LABEL,
            speedModel = speedModel,
            categorySpeedFactors = CATEGORY_SPEED_FACTOR_TABLE.categoryFactors,
            providedRouteSection = providedSection,
            calculatedRouteSection = calculatedSection,
            summaryExplanation = listOfNotNull(practiceDirectionNote,
                summaryExplanation(routeSource, providedSection, calculatedSection, waitRenumbering, speedModel, includeWaitAnalysis)
            ).joinToString(" "),
            summaryGroups = summaryGroups,
            courseRecommendation = courseRecommendation,
            goodnessMetrics = goodnessMetrics,
            profileComparison = profileComparison,
            elevationCacheNotes = elevationCacheNotes(profileRoutePoints),
            routeMaps = routeMaps,
            usesExpiredMagneticDeclinationModel = routeMapMagneticDeclinationUsesExpiredModel,
            kmlFolders = kmlFolders,
            calculatedRouteApplication = calculatedRouteApplication,
            missingElements = missing.distinct(),
            calculatedRouteCount = calculatedRoute?.routeCount ?: 0,
            calculatedIdealOrder = calculatedIdealOrder,
            providedIdealOrder = providedOrder,
            idealOrderMatches = idealOrderMatches,
            calculatedStraightLineMeters = calculatedRoute?.distanceMeters?.roundToInt(),
            providedStraightLineMeters = providedStraightLineMeters,
            routeLengthMeters = providedRouteAnalysis?.routeLengthMeters?.roundToInt(),
            climbMeters = providedRouteAnalysis?.climbMeters?.roundToInt(),
            effectiveLengthMeters = providedRouteAnalysis?.effectiveLengthMeters?.roundToInt(),
            estimatedIdealSeconds = estimatedIdealSeconds,
            hasMissingElevationData = hasMissingElevationData,
            hasMissingCalculatedRouteElevationData = hasMissingCalculatedRouteElevationData,
            calculatedRouteMissingElevationPointCount = calculatedRouteMissingElevationPointCount,
            calculatedRouteElevationBoundingBox = calculatedRouteElevationSamplePoints.analysisBoundingBoxOrNull(),
            elevationProfile = elevationProfile,
            providedLegRows = providedLegRows,
            calculatedLegRows = if (calculatedRouteMatchesStored) emptyList() else calculatedLegRows,
            waitRows = waitRows,
            waitRenumbering = waitRenumbering,
            metrics = metrics
        )
    }

    private fun RaceType.includesClassicWaitAnalysis(): Boolean =
        this == RaceType.CLASSIC || this == RaceType.SHORT

    @Suppress("DEPRECATION")
    private fun assignedControls(projectFile: EventProjectFile, categoryId: String): List<EventControl> {
        // Inactive course mappings usually have no public assigned controls; their imported
        // ProtectedCourseInfo control records still provide enough data for saved-route analysis.
        val categoryData = protectedCourseStateCategories(projectFile.raceData).firstOrNull { it.category.id == categoryId } ?: return emptyList()
        val controlsById = projectFile.raceData.controls.associateBy { it.id }
        val categoryControlPoints = if (categoryData.controlPoints.isNotEmpty()) {
            categoryData.controlPoints
        } else {
            categoryData.publicControlIds.mapIndexedNotNull { index, controlId ->
                val control = controlsById[controlId] ?: return@mapIndexedNotNull null
                EventControlPoint(
                    id = "public-$controlId",
                    categoryId = categoryId,
                    siCode = control.siCode,
                    type = control.type,
                    order = index + 1,
                    controlId = control.id
                )
            }
        }
        val prescribed = categoryData.category.effectiveRaceType(projectFile.raceData.race) == RaceType.ORIENTEERING
        return (if (prescribed) categoryControlPoints.sortedBy { it.order } else categoryControlPoints)
            .map { controlPoint ->
                controlsById[controlPoint.controlId]
                    ?: EventControlCatalog.controlForDefinition(
                        projectFile.raceData.race.id,
                        ControlPointDefinition(
                            siCode = controlPoint.siCode,
                            type = controlPoint.type,
                            order = controlPoint.order
                        )
                    )
            }
            .filter {
                it.type == ControlPointType.CONTROL ||
                    it.type == ControlPointType.SEPARATOR ||
                    it.type == ControlPointType.BEACON
            }
            .let { if (prescribed) it else it.distinctBy { control -> control.id } }
    }

    private fun displayControlsWithPoints(
        projectFile: EventProjectFile,
        protectedControlPointsById: Map<String, ProtectedCourseControlPoint>,
        protectedCoordinateLookup: ProtectedCoordinateLookup,
        controlIdentityMode: DesktopCourseControlIdentityMode
    ): List<ControlAnalysisPoint> =
        projectFile.raceData.controls
            .filter {
                it.type == ControlPointType.CONTROL ||
                    it.type == ControlPointType.SEPARATOR ||
                    it.type == ControlPointType.BEACON
            }
            .map { control ->
                ControlAnalysisPoint(
                    control = control,
                    point = protectedControlPointsById[control.id]?.toGeoPoint()
                        ?: protectedPointForControl(control, protectedCoordinateLookup, controlIdentityMode)
                )
            }
            .filter { it.point != null }
            .distinctBy { it.control.id }

    private fun protectedAssignedControls(
        projectFile: EventProjectFile,
        courseInfo: ProtectedCourseInfo,
        idealOrderText: String?,
        raceType: RaceType,
        categoryAssignedControls: List<EventControl>,
        controlIdentityMode: DesktopCourseControlIdentityMode =
            DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING
    ): List<EventControl> {
        val controlsById = projectFile.raceData.controls.associateBy { it.id }
        val assignedControlsById = categoryAssignedControls.associateBy { it.id }
        val projectControls = projectFile.raceData.controls
            .filter {
                it.type == ControlPointType.CONTROL ||
                    it.type == ControlPointType.SEPARATOR ||
                    it.type == ControlPointType.BEACON
            }
        val protectedControls = courseInfo.controlPoints
            .map { protectedControl ->
                assignedControlsById[protectedControl.controlId]
                    ?: categoryAssignedControls.resultControlFor(protectedControl, controlIdentityMode, courseInfo)
                    ?: categoryAssignedControls.foxoringControlFor(protectedControl, raceType)
                    ?: controlsById[protectedControl.controlId]
                    ?: projectControls.resultControlFor(protectedControl, controlIdentityMode, courseInfo)
                    ?: projectControls.firstOrNull { it.matchesProtectedControl(protectedControl) }
                    ?: protectedControl.toEventControl(projectFile.raceData.race.id)
            }
            .zip(courseInfo.controlPoints)
            .map { (resolvedControl, protectedControl) ->
                // A draft location can still need a station assignment. Keep its placement identity
                // in the application; matching a display label must not silently choose its station.
                val control = if (controlIdentityMode == DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING) {
                    resolvedControl.copy(id = protectedControl.controlId)
                } else resolvedControl
                if (
                    controlIdentityMode == DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING &&
                    courseInfo.usesAnalyzerSavedNumbering() &&
                    raceType != RaceType.FOXORING
                ) {
                    // Keep placement identity for geometry, but obtain the station from the
                    // configured fox pair when draft numbering differs from the applied design.
                    control.copy(
                        label = protectedControl.label,
                        publicLabel = protectedControl.label,
                        siCode = (if (control.type == ControlPointType.CONTROL) CourseStationAssignments.foxForLabel(projectControls, protectedControl.label) else null)?.siCode ?: control.siCode
                    )
                } else {
                    control
                }
            }
            .filter {
                it.type == ControlPointType.CONTROL ||
                    it.type == ControlPointType.SEPARATOR ||
                    it.type == ControlPointType.BEACON
            }
            .distinctBy { it.id }
        return idealOrderText
            ?.let { idealOrder ->
                runCatching {
                    val controlsByProtectedOrder = protectedControls.associateBy { it.id }
                    resolveProtectedIdealOrderControlIds(
                        idealOrder,
                        protectedControls,
                        courseInfo,
                        raceType,
                        controlIdentityMode
                    )
                        .mapNotNull { controlsByProtectedOrder[it] }
                        .distinctBy { it.id }
                }.getOrNull()
            }
            ?.takeIf { it.isNotEmpty() }
            ?: protectedControls
    }

    internal fun resolveProtectedIdealOrderControlIds(
        idealOrderText: String,
        controls: List<EventControl>,
        courseInfo: ProtectedCourseInfo?,
        raceType: RaceType,
        controlIdentityMode: DesktopCourseControlIdentityMode =
            DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING
    ): List<String> {
        if (courseInfo.usesAnalyzerSavedNumbering()) {
            val analyzerLabelControls = protectedCourseInfoAliasControls(
                controls,
                courseInfo,
                raceType,
                controlIdentityMode
            )
            if (analyzerLabelControls.isNotEmpty()) {
                runCatching {
                    return ProtectedIdealOrderRules.resolveControlIds(idealOrderText, analyzerLabelControls)
                }
            }
        }
        return runCatching {
            ProtectedIdealOrderRules.resolveControlIds(idealOrderText, controls)
        }.getOrElse { originalError ->
            val controlsWithStoredImportLabels =
                controls + protectedCourseInfoAliasControls(controls, courseInfo, raceType, controlIdentityMode)
            if (controlsWithStoredImportLabels.size == controls.size) {
                throw originalError
            }
            runCatching {
                ProtectedIdealOrderRules.resolveControlIds(idealOrderText, controlsWithStoredImportLabels)
            }.getOrElse {
                throw originalError
            }
        }
    }

    private fun protectedCourseInfoAliasControls(
        controls: List<EventControl>,
        courseInfo: ProtectedCourseInfo?,
        raceType: RaceType,
        controlIdentityMode: DesktopCourseControlIdentityMode =
            DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING
    ): List<EventControl> {
        if (courseInfo == null) {
            return emptyList()
        }
        val controlsById = controls.associateBy { it.id }
        // Imported course data stores the labels that were present in the source file. Keep those
        // labels available for resolving older protected ideal orders after a user edits a control's
        // current public label.
        return courseInfo.controlPoints.map { protectedControl ->
            val currentControl = controlsById[protectedControl.controlId]
                ?: controls.resultControlFor(protectedControl, controlIdentityMode, courseInfo)
                ?: controls.foxoringControlFor(protectedControl, raceType)
            if (currentControl != null) {
                currentControl.copy(
                    label = protectedControl.label,
                    publicLabel = protectedControl.label
                )
            } else {
                protectedControl.toEventControl("")
            }
        }
    }

    private fun List<EventControl>.resultControlFor(
        protectedControl: ProtectedCourseControlPoint,
        controlIdentityMode: DesktopCourseControlIdentityMode,
        courseInfo: ProtectedCourseInfo
    ): EventControl? {
        // Fresh imports can intentionally replace the numbering embedded in old control IDs.
        // Only Analyzer-renumbered data needs those IDs to recover original field identities.
        if (controlIdentityMode != DesktopCourseControlIdentityMode.RESULT_CONTROLS ||
            !courseInfo.usesAnalyzerSavedNumbering()
        ) {
            return null
        }
        val protectedIdentity = protectedControl.controlId.stableResultControlIdentity(protectedControl.type)
            ?: return null
        return filter { control ->
            control.type == protectedControl.type &&
                control.id.stableResultControlIdentity(control.type) == protectedIdentity
        }.singleOrNull()
    }

    private fun List<EventControl>.foxoringControlFor(
        protectedControl: ProtectedCourseControlPoint,
        raceType: RaceType
    ): EventControl? {
        if (raceType != RaceType.FOXORING) {
            return null
        }
        return filter { control -> control.matchesProtectedControl(protectedControl) }
            .singleOrNull()
    }

    private fun EventControl.matchesProtectedControl(protectedControl: ProtectedCourseControlPoint): Boolean {
        if (type != protectedControl.type) {
            return false
        }
        val protectedLabel = protectedControl.label.normalizedAnalysisControlName()
        val protectedCompactLabel = protectedControl.label.compactAnalysisControlName()
        val protectedNumber = protectedControl.label.singleAnalysisControlNumber()
        if (type == ControlPointType.BEACON && protectedCompactLabel in setOf("m", "beacon")) {
            return listOf(label, publicLabel.orEmpty()).any { it.compactAnalysisControlName() in setOf("m", "beacon") }
        }
        if (type == ControlPointType.SEPARATOR && protectedCompactLabel in setOf("s", "sp", "spectator", "separator")) {
            return listOf(label, publicLabel.orEmpty()).any { it.compactAnalysisControlName() in setOf("s", "sp", "spectator", "separator") }
        }
        return listOf(label, publicLabel.orEmpty(), siCode.toString()).any { token ->
            token.normalizedAnalysisControlName() == protectedLabel ||
                token.compactAnalysisControlName() == protectedCompactLabel ||
                (protectedNumber != null && token.singleAnalysisControlNumber() == protectedNumber)
        }
    }

    private fun String.normalizedAnalysisControlName(): String =
        trim().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun String.compactAnalysisControlName(): String =
        normalizedAnalysisControlName().replace(" ", "")

    private fun String.singleAnalysisControlNumber(): Int? {
        val matches = Regex("""\d+""").findAll(this).map { it.value.toInt() }.toList()
        return matches.singleOrNull()
    }

    private fun ProtectedCourseControlPoint.toEventControl(raceId: String): EventControl =
        EventControl(
            id = controlId,
            raceId = raceId,
            label = label,
            siCode = label.filter(Char::isDigit).toIntOrNull() ?: 0,
            type = type,
            publicLabel = label
        )

    private fun ProtectedCourseInfo?.usesAnalyzerSavedNumbering(): Boolean =
        this?.sourceName?.startsWith("Course Analyzer", ignoreCase = true) == true

    private fun canAttemptCalculatedRoute(
        raceType: RaceType,
        start: CourseGeoPoint?,
        finish: CourseGeoPoint?,
        foxes: List<ControlAnalysisPoint>,
        spectator: ControlAnalysisPoint?
    ): Boolean {
        if (start == null || finish == null || foxes.isEmpty()) {
            return false
        }
        return when (raceType) {
            RaceType.ORIENTEERING -> false
            RaceType.SPRINT,
            RaceType.FOXORING -> true
            else -> foxes.size + listOfNotNull(spectator).size <= MAX_PERMUTATION_CONTROLS
        }
    }

    /**
     * Section 1 analyzes the saved route. The saved route geometry is used for
     * actual length, climb, profile, and split estimates; if every route sample has elevation, the
     * comparison metric becomes effective length, defined by the referenced course-design guide as
     * horizontal length plus ten times total climb. If elevations are incomplete, the analyzer still
     * runs and falls back to horizontal length.
     */
    private fun providedRouteAnalysis(
        route: List<CourseGeoPoint>,
        providedRoutePoints: List<CourseGeoPoint>,
        protectedCourseInfo: ProtectedCourseInfo?,
        timing: RouteTimingAnalysis
    ): RouteAnalysis {
        val routeLengthMeters = route.straightLineMeters()
        val climbMeters = climbMetersOrNull(route)
        val hasCompleteElevation = route.all { it.elevationMeters != null } && climbMeters != null
        val effectiveLengthMeters = if (hasCompleteElevation) routeLengthMeters + 10.0 * requireNotNull(climbMeters) else null
        return RouteAnalysis(
            comparisonLengthMeters = effectiveLengthMeters ?: routeLengthMeters,
            measurementLabel = if (effectiveLengthMeters != null) "Effective length" else "Horizontal length",
            routeLengthMeters = routeLengthMeters,
            straightLineMeters = providedRoutePoints.takeIf { it.size >= 2 }?.straightLineMeters(),
            climbMeters = climbMeters,
            effectiveLengthMeters = effectiveLengthMeters,
            estimatedSeconds = timing.totalSeconds,
            routePoints = route,
            elevationProfile = elevationProfile(route),
            arrivalSecondsByControlId = timing.arrivalSecondsByControlId
        )
    }

    /**
     * Section 2 determines the ideal route from the known course points when the route search is
     * exhaustive. Scored controls and an optional spectator are permuted, the beacon is kept as the
     * last radio point before the finish, and the shortest effective length defines the ideal route.
     * Complete point elevations use effective length; otherwise horizontal length is
     * used as a fallback comparison metric.
     */
    private fun calculatedRouteAnalysis(
        start: CourseGeoPoint?,
        finish: CourseGeoPoint?,
        calculatedRoute: CalculatedRoute,
        stops: List<CalculatedRouteStop>,
        timing: RouteTimingAnalysis,
        elevationLookup: (CourseGeoPoint) -> Double?
    ): RouteAnalysis? {
        if (start == null || finish == null) {
            return null
        }
        val points = sampledCalculatedRouteStopPoints(
            start = start,
            stops = stops,
            finish = finish,
            elevationLookup = elevationLookup
        )
        if (points.size < 2) {
            return null
        }
        val routeLengthMeters = points.straightLineMeters()
        val climbMeters = climbMetersOrNull(points)
        val effectiveLengthMeters = climbMeters?.let { routeLengthMeters + 10.0 * it }
        return RouteAnalysis(
            comparisonLengthMeters = effectiveLengthMeters ?: routeLengthMeters,
            measurementLabel = if (effectiveLengthMeters != null) "Effective length" else "Horizontal length",
            routeLengthMeters = routeLengthMeters,
            straightLineMeters = routeLengthMeters,
            climbMeters = climbMeters,
            effectiveLengthMeters = effectiveLengthMeters,
            estimatedSeconds = timing.totalSeconds,
            routePoints = points,
            elevationProfile = elevationProfile(points),
            arrivalSecondsByControlId = timing.arrivalSecondsByControlId
        )
    }

    private fun providedSectionExplanation(routeSource: DesktopCourseRouteSource, analysis: RouteAnalysis, includeWaitAnalysis: Boolean): String {
        val splitText = if (includeWaitAnalysis) {
            "Estimated splits combine movement time with any Classic fox wait and any post-wait find/punch time."
        } else {
            "Estimated splits use movement time only for this competition format."
        }
        val waitTimingNote = if (includeWaitAnalysis) "$CLASSIC_WAIT_TIMING_NOTE " else ""
        val mapKnowledgeNote = mapKnowledgeLimitationNote(includeWaitAnalysis)
        return "${routeSource.description} Leg lengths are taken from the ${routeSource.lowerRouteLabel} geometry, and $splitText " +
            "The primary comparison value is ${analysis.measurementLabel.lowercase()}; " +
            if (analysis.effectiveLengthMeters != null) {
                "the Elevation Cache data is complete, so effective length is calculated as horizontal length plus ten times total climb. $SPEED_MODEL_NOTE $waitTimingNote$ELEVATION_CACHE_RESOLUTION_NOTE $mapKnowledgeNote"
            } else {
                "local elevation data is incomplete, so horizontal length is used instead of effective length. $SPEED_MODEL_NOTE $waitTimingNote$ELEVATION_CACHE_RESOLUTION_NOTE $mapKnowledgeNote"
            }
    }

    private fun mapKnowledgeLimitationNote(includeWaitAnalysis: Boolean): String =
        (if (includeWaitAnalysis) MAP_KNOWLEDGE_LIMITATION_NOTE else MAP_KNOWLEDGE_NO_WAIT_LIMITATION_NOTE) +
            " $MANDATORY_LEG_LIMITATION_NOTE"

    private fun calculatedRouteMatchesStoredExplanation(routeSource: DesktopCourseRouteSource, includeWaitAnalysis: Boolean, practiceDirectionNote: String?): String {
        val omittedDetails = if (includeWaitAnalysis) {
            "leg, wait, elevation-profile, or map analysis"
        } else {
            "leg, elevation-profile, or map analysis"
        }
        return "The calculated route matches the ${routeSource.lowerRouteLabel} geometry, control order, and numbering. No separate calculated-route $omittedDetails is repeated. " +
            (practiceDirectionNote?.let { "$it " } ?: "") +
            "Section 3 still summarizes the route comparison. $MANDATORY_LEG_LIMITATION_NOTE"
    }

    private fun calculatedSectionExplanation(
        routeSource: DesktopCourseRouteSource,
        analysis: RouteAnalysis?,
        routeCount: Int,
        routeCalculationNote: String?,
        practiceDirectionNote: String?,
        providedAssignments: List<DesktopCourseWaitRenumberingAssignment>,
        calculatedAssignments: List<DesktopCourseWaitRenumberingAssignment>,
        includeWaitAnalysis: Boolean
    ): String {
        val measurement = analysis?.measurementLabel?.lowercase() ?: "the available distance metric"
        val elevationText = if (analysis?.effectiveLengthMeters != null) {
            "Elevation samples were available along the calculated route legs, so effective length was used. $ELEVATION_CACHE_RESOLUTION_NOTE"
        } else {
            "Elevation data was incomplete along the calculated route legs, so horizontal length was used. $ELEVATION_CACHE_RESOLUTION_NOTE"
        }
        val assignmentText = if (includeWaitAnalysis) {
            " " + assignmentDifferenceText(routeSource, providedAssignments, calculatedAssignments)
        } else {
            ""
        }
        val waitTimingText = if (includeWaitAnalysis) {
            " $CLASSIC_WAIT_TIMING_NOTE Large differences in estimated ideal time can come from fox wait-time optimization as well as horizontal length; compare the movement, wait, and find/punch timing breakdown rows."
        } else {
            ""
        }
        val routeCalculationText = routeCalculationNote?.let { " $it" }.orEmpty()
        val isNonExhaustiveSearch = routeCalculationNote?.contains("non-exhaustive", ignoreCase = true) == true
        if (practiceDirectionNote != null) {
            return "$practiceDirectionNote $routeCount route candidate order(s) were evaluated or generated. " +
                "$elevationText $SPEED_MODEL_NOTE$waitTimingText ${mapKnowledgeLimitationNote(includeWaitAnalysis)}$assignmentText"
        }
        val opening = if (routeCalculationNote == null) {
            "This section determines the ideal route by comparing all $routeCount possible orders of the foxes and any spectator point, with the beacon last before the finish."
        } else {
            "This section determines a route using the format-specific route search noted below; $routeCount route candidate order(s) were evaluated or generated."
        }
        val routeDefinitionText = when {
            routeCalculationNote == null ->
                "The route with the shortest $measurement is ideal within the modeled leg constraints. Missing constraints on alternative legs can change the real-world optimum."
            isNonExhaustiveSearch ->
                "Because this search is non-exhaustive, the calculated route is advisory rather than a definitive ideal route."
            else ->
                "Within the stated format-specific route model and known leg constraints, the route with the shortest $measurement is the calculated ideal route."
        }
        return "$opening $routeDefinitionText$routeCalculationText $elevationText $SPEED_MODEL_NOTE$waitTimingText ${mapKnowledgeLimitationNote(includeWaitAnalysis)}$assignmentText"
    }

    private fun assignmentDifferenceText(
        routeSource: DesktopCourseRouteSource,
        providedAssignments: List<DesktopCourseWaitRenumberingAssignment>,
        calculatedAssignments: List<DesktopCourseWaitRenumberingAssignment>
    ): String {
        if (calculatedAssignments.isEmpty()) {
            return "Classic fox-assignment optimization was not applicable to this category."
        }
        val providedByControl = providedAssignments.associateBy { it.controlLabel }
        val differences = calculatedAssignments.filter { calculated ->
            providedByControl[calculated.controlLabel]?.suggestedSlotLabel != calculated.suggestedSlotLabel
        }
        return if (differences.isEmpty()) {
            "The optimized fox assignments match the ${routeSource.lowerLabel}-route assignment check."
        } else {
            "Compared with Section 1, the calculated route changes optimized assignments for " +
                differences.joinToString { "${it.controlLabel} -> ${it.suggestedSlotLabel}" } + "."
        }
    }

    private fun summaryExplanation(
        routeSource: DesktopCourseRouteSource,
        providedSection: DesktopCourseAnalysisSection?,
        calculatedSection: DesktopCourseAnalysisSection?,
        waitRenumbering: DesktopCourseWaitRenumbering?,
        speedModel: DesktopCourseSpeedModel,
        includeWaitAnalysis: Boolean
    ): String {
        val speedText =
            " Assumed running speed is ${twoDecimals(speedModel.effectiveSpeedMetersPerSecond)} m/s: " +
                "${twoDecimals(speedModel.formatSpeedMetersPerSecond)} m/s race-format baseline x " +
                "${speedModel.categoryModelLabel} category multiplier ${twoDecimals(speedModel.categorySpeedMultiplier)} x " +
                "race speed factor ${twoDecimals(speedModel.compensationFactor)}. The race speed factor is the default race-wide adjustment for terrain, weather, or other conditions; below 1.00 slows category estimates, and above 1.00 speeds them. Imported KML/KMZ SS=#.## speed specifiers replace the race factor for the following leg only."
        val waitImprovementText = if (includeWaitAnalysis) {
            waitRenumbering
            ?.takeIf { it.improvesWait }
            ?.let { renumbering ->
                val improvementSeconds = (renumbering.currentTotalWaitSeconds - renumbering.bestTotalWaitSeconds)
                    .coerceAtLeast(0)
                " Section 1 identifies a fox-renumbering option that may reduce ${routeSource.lowerLabel}-route wait time by ${compactDurationText(improvementSeconds)}; see Section 1 for the assignment details."
            }
            .orEmpty()
        } else {
            ""
        }
        val baseText = if (providedSection != null && calculatedSection != null) {
            val comparisonDetails = if (includeWaitAnalysis) {
                "estimated time, wait-time optimization, elevation profiles, and 2D point depictions"
            } else {
                "estimated time, elevation profiles, and 2D point depictions"
            }
            "This summary compares the ${routeSource.lowerRouteLabel} with the independently calculated candidate, including checks against the cited USA rules document, their primary distance metric, route order, $comparisonDetails."
        } else {
            "This summary reports checks against the cited USA rules document and the independently calculated route candidate because no ${routeSource.lowerRouteLabel} was available for Section 1."
        }
        return baseText + speedText + waitImprovementText
    }

    private fun summaryGroups(
        routeSource: DesktopCourseRouteSource,
        providedSection: DesktopCourseAnalysisSection?,
        calculatedSection: DesktopCourseAnalysisSection?,
        calculatedRouteCount: Int,
        calculatedIdealOrder: List<String>,
        providedIdealOrder: List<String>,
        idealOrderMatches: Boolean?,
        waitRenumbering: DesktopCourseWaitRenumbering?
    ): List<DesktopCourseAnalysisSummaryGroup> =
        listOf(
            DesktopCourseAnalysisSummaryGroup(
                title = routeSource.label,
                rows = buildList {
                    if (providedSection == null) {
                        add(DesktopCourseAnalysisSummaryRow(routeSource.routeLabel, "Unavailable"))
                    } else {
                        add(DesktopCourseAnalysisSummaryRow(routeSource.routeLabel, providedIdealOrder.joinToString(" -> ").ifBlank { "Unknown" }))
                        add(DesktopCourseAnalysisSummaryRow("Horizontal length", summaryLengthText(providedSection.routeLengthMeters)))
                        add(DesktopCourseAnalysisSummaryRow("Climb", summaryClimbText(providedSection.climbMeters)))
                        add(DesktopCourseAnalysisSummaryRow("Effective length", summaryLengthText(providedSection.effectiveLengthMeters)))
                        add(DesktopCourseAnalysisSummaryRow("Estimated ideal time", summaryDurationText(providedSection.estimatedIdealSeconds)))
                        val currentWaitSeconds = providedSection.waitRows.sumOf { it.waitSeconds }
                        if (providedSection.waitRows.isNotEmpty()) {
                            add(DesktopCourseAnalysisSummaryRow("${routeSource.label} numbering wait", summaryDurationText(currentWaitSeconds)))
                        }
                        waitRenumbering?.takeIf { it.improvesWait }?.let { renumbering ->
                            add(DesktopCourseAnalysisSummaryRow("Best renumbered wait", summaryDurationText(renumbering.bestTotalWaitSeconds)))
                            add(
                                DesktopCourseAnalysisSummaryRow(
                                    "Renumbering improvement",
                                    summaryDurationText(
                                        (renumbering.currentTotalWaitSeconds - renumbering.bestTotalWaitSeconds)
                                            .coerceAtLeast(0)
                                    )
                                )
                            )
                        }
                    }
                }
            ),
            DesktopCourseAnalysisSummaryGroup(
                title = "Calculated",
                rows = buildList {
                    add(DesktopCourseAnalysisSummaryRow("Routes compared", calculatedRouteCount.toString()))
                    if (calculatedSection == null) {
                        add(DesktopCourseAnalysisSummaryRow("Calculated route", "Unavailable"))
                    } else {
                        add(
                            DesktopCourseAnalysisSummaryRow(
                                "Order comparison",
                                when (idealOrderMatches) {
                                    true -> "${routeSource.label} and calculated routes match"
                                    false -> "Calculated route differs from ${routeSource.lowerRouteLabel}"
                                    null -> "Unknown"
                                }
                            )
                        )
                        if (calculatedSection.summaryOnly) {
                            add(DesktopCourseAnalysisSummaryRow("Result", calculatedSection.routeOrder.joinToString(" -> ").ifBlank { "Unknown" }))
                        } else {
                            add(DesktopCourseAnalysisSummaryRow("Ideal route", calculatedIdealOrder.joinToString(" -> ").ifBlank { "Unknown" }))
                            add(DesktopCourseAnalysisSummaryRow("Horizontal length", summaryLengthText(calculatedSection.routeLengthMeters)))
                            add(DesktopCourseAnalysisSummaryRow("Climb", summaryClimbText(calculatedSection.climbMeters)))
                            add(DesktopCourseAnalysisSummaryRow("Effective length", summaryLengthText(calculatedSection.effectiveLengthMeters)))
                            add(DesktopCourseAnalysisSummaryRow("Estimated ideal time", summaryDurationText(calculatedSection.estimatedIdealSeconds)))
                            val calculatedWaitSeconds = calculatedSection.waitRows.sumOf { it.waitSeconds }
                            if (calculatedSection.waitRows.isNotEmpty()) {
                                add(DesktopCourseAnalysisSummaryRow("Optimized wait", summaryDurationText(calculatedWaitSeconds)))
                            }
                        }
                    }
                }
            )
        )

    private fun courseRecommendation(
        routeSource: DesktopCourseRouteSource,
        calculatedRouteApplication: DesktopCourseCalculatedRouteApplication?,
        providedSection: DesktopCourseAnalysisSection?,
        calculatedSection: DesktopCourseAnalysisSection?,
        lengthRequirement: CourseRuleRequirement?,
        categoryName: String,
        calculatedIdealOrder: List<String>,
        idealOrderMatches: Boolean?,
        waitRenumbering: DesktopCourseWaitRenumbering?
    ): DesktopCourseRecommendation {
        if (calculatedRouteApplication != null) {
            val storedLength = providedSection?.comparisonLengthMeters
            val calculatedLength = calculatedSection?.comparisonLengthMeters
            val shorterByMeters = if (storedLength != null && calculatedLength != null && calculatedLength < storedLength) {
                storedLength - calculatedLength
            } else {
                null
            }
            val reason = if (shorterByMeters != null && calculatedLength != null) {
                val percentLonger = if (calculatedLength > 0) {
                    (shorterByMeters.toDouble() / calculatedLength.toDouble() * 100.0).roundToInt()
                } else {
                    null
                }
                val percentText = percentLonger?.let { " ($it%)" }.orEmpty()
                val routeOrderText = calculatedIdealOrder.joinToString(" -> ").ifBlank { "Unknown" }
                "The ${routeSource.lowerRouteLabel} is ${summaryLengthText(shorterByMeters)}$percentText longer than the ideal route. The calculated ideal route effective length (${summaryLengthText(calculatedLength)}) should therefore be used as the course's effective length for $categoryName, and the ideal route order is $routeOrderText with calculated fox numbering as shown in the 2D route depiction graphic below."
            } else {
                "The calculated solution differs from the ${routeSource.lowerRouteLabel} under the current model, so Apply Calculated Course can make the calculated candidate active for the race."
            }
            val caveats = recommendationCaveats(
                calculatedRouteApplication = calculatedRouteApplication,
                providedSection = providedSection,
                calculatedSection = calculatedSection,
                lengthRequirement = lengthRequirement,
                idealOrderMatches = idealOrderMatches,
                waitRenumbering = waitRenumbering
            )
            return DesktopCourseRecommendation(
                actionLabel = "Apply Calculated Course",
                paragraph = "If map information or other data do not impact the analysis results, Radio-Oracle recommends Apply Calculated Course. $reason Apply Calculated Course keeps the existing fox numbering. Use Review Fox Renumbering to inspect and confirm any proposed number changes separately.$caveats"
            )
        }
        val renumbering = waitRenumbering?.takeIf { it.improvesWait }
        if (idealOrderMatches == true && renumbering != null) {
            val improvementSeconds = (renumbering.currentTotalWaitSeconds - renumbering.bestTotalWaitSeconds)
                .coerceAtLeast(0)
            val caveats = recommendationCaveats(
                calculatedRouteApplication = calculatedRouteApplication,
                providedSection = providedSection,
                calculatedSection = calculatedSection,
                lengthRequirement = lengthRequirement,
                idealOrderMatches = idealOrderMatches,
                waitRenumbering = waitRenumbering
            )
            return DesktopCourseRecommendation(
                actionLabel = "Review Fox Renumbering",
                paragraph = "If map information or other data do not impact the analysis results, Radio-Oracle recommends Review Fox Renumbering. The calculated route matches the ${routeSource.lowerRouteLabel}, but renumbering the foxes reduces modeled wait time by ${compactDurationText(improvementSeconds)}. Review the proposed fox and SI station changes and affected courses before confirming them. Apply Calculated Course keeps the existing numbering.$caveats"
            )
        }
        val caveats = recommendationCaveats(
            calculatedRouteApplication = calculatedRouteApplication,
            providedSection = providedSection,
            calculatedSection = calculatedSection,
            lengthRequirement = lengthRequirement,
            idealOrderMatches = idealOrderMatches,
            waitRenumbering = waitRenumbering
        )
        return DesktopCourseRecommendation(
            actionLabel = "Keep the ${routeSource.lowerRouteLabel}",
            paragraph = "If map information or other data do not impact the analysis results, Radio-Oracle recommends Keep the ${routeSource.lowerRouteLabel}. The current analysis did not identify a calculated route or fox-renumbering change. ${routeSource.description}$caveats"
        )
    }

    private fun recommendationCaveats(
        calculatedRouteApplication: DesktopCourseCalculatedRouteApplication?,
        providedSection: DesktopCourseAnalysisSection?,
        calculatedSection: DesktopCourseAnalysisSection?,
        lengthRequirement: CourseRuleRequirement?,
        idealOrderMatches: Boolean?,
        waitRenumbering: DesktopCourseWaitRenumbering?
    ): String =
        listOfNotNull(
            calculatedLengthRangeCaveat(
                calculatedSection = calculatedSection,
                providedSection = providedSection,
                lengthRequirement = lengthRequirement,
                idealOrderMatches = idealOrderMatches
            ),
            waitTimeRecommendationCaveat(
                calculatedRouteApplication = calculatedRouteApplication,
                providedSection = providedSection,
                calculatedSection = calculatedSection,
                waitRenumbering = waitRenumbering
            ),
            MANDATORY_LEG_LIMITATION_NOTE.takeIf {
                calculatedRouteApplication?.courseObjects.orEmpty().any { it.type == ProtectedCourseObjectType.WAYPOINT } ||
                    listOfNotNull(providedSection?.routeMap, calculatedSection?.routeMap)
                        .any { map -> map.points.any { it.type == DesktopCourseRouteMapPointType.Waypoint } }
            }
        )
            .takeIf { it.isNotEmpty() }
            ?.joinToString(separator = " ", prefix = " ")
            .orEmpty()

    private fun calculatedLengthRangeCaveat(
        calculatedSection: DesktopCourseAnalysisSection?,
        providedSection: DesktopCourseAnalysisSection?,
        idealOrderMatches: Boolean?,
        lengthRequirement: CourseRuleRequirement?
    ): String? {
        val calculatedLength = calculatedSection?.comparisonLengthMeters
            ?: providedSection?.comparisonLengthMeters?.takeIf { idealOrderMatches == true }
            ?: return null
        val requirement = lengthRequirement ?: return null
        if (calculatedLength in requirement.minLengthMeters..requirement.maxLengthMeters) {
            return null
        }
        val measurement = (
            calculatedSection?.comparisonLengthLabel
                ?: providedSection?.comparisonLengthLabel
                ?: "comparison length"
            ).lowercase()
        return "Caveat: the calculated ideal route's $measurement is ${summaryLengthText(calculatedLength)}, outside the ${requirement.lengthRangeText()} rules range. The calculated ideal route is still the honest representation of the course's overall difficulty and should be used when describing the course length. The better course-design action is to redesign the course by moving the start, finish, or foxes until the calculated ideal route effective length falls inside the rules range for the category."
    }

    private fun waitTimeRecommendationCaveat(
        calculatedRouteApplication: DesktopCourseCalculatedRouteApplication?,
        providedSection: DesktopCourseAnalysisSection?,
        calculatedSection: DesktopCourseAnalysisSection?,
        waitRenumbering: DesktopCourseWaitRenumbering?
    ): String? {
        val caveats = mutableListOf<String>()
        val currentLongWaits = providedSection?.waitRows.orEmpty().filter { it.waitSeconds > COURSE_RECOMMENDATION_WAIT_SECONDS }
        if (calculatedRouteApplication == null && waitRenumbering?.improvesWait == true && currentLongWaits.isNotEmpty()) {
            caveats += "One or more waits with the current fox numbering exceed $COURSE_RECOMMENDATION_WAIT_SECONDS seconds; use the suggested fox numbering to reduce avoidable waiting."
        }
        val bestCaseWaitRows = when {
            calculatedRouteApplication != null -> calculatedSection?.waitRows.orEmpty()
            waitRenumbering?.suggestedWaitRows?.isNotEmpty() == true -> waitRenumbering.suggestedWaitRows
            calculatedSection?.waitRows?.isNotEmpty() == true -> calculatedSection.waitRows
            else -> providedSection?.waitRows.orEmpty()
        }
        val bestLongWaits = bestCaseWaitRows.filter { it.waitSeconds > COURSE_RECOMMENDATION_WAIT_SECONDS }
        if (bestLongWaits.isNotEmpty()) {
            val longestWait = bestLongWaits.maxOf { it.waitSeconds }
            val waitContext = if (calculatedRouteApplication != null) {
                "The calculated ideal route, with calculated fox numbering, still has"
            } else {
                "Even with the best-case fox numbering, the ideal route still has"
            }
            caveats += "$waitContext a fox wait longer than $COURSE_RECOMMENDATION_WAIT_SECONDS seconds (longest modeled wait ${compactDurationText(longestWait)}). Explore course modifications, such as moving the locations of some foxes, to reduce wait time at the affected foxes."
        }
        return caveats.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    private fun goodnessMetrics(
        routeSource: DesktopCourseRouteSource,
        metrics: List<DesktopCourseGoodnessMetric>,
        providedSection: DesktopCourseAnalysisSection?,
        calculatedSection: DesktopCourseAnalysisSection?,
        raceType: RaceType,
        categoryName: String,
        practiceDirectionNote: String? = null
    ): DesktopCourseGoodnessMetrics {
        val sharedMetrics = metrics.filter { it.isSharedGoodnessMetric() }
        val comparisonSection = calculatedSection
            ?.takeUnless { it.summaryOnly }
            ?: providedSection
        val targetSeconds = targetSecondsFor(raceType)
        val appliesClimbLimit = raceType.hasCourseAnalyzerClimbLimit()
        val importedMetrics = providedSection?.let { section ->
            routeGoodnessMetrics(
                title = routeSource.label,
                section = section,
                shortestRouteMetric = shortestRouteMetric(
                    label = "${routeSource.routeLabel} is shortest possible route",
                    routeLabel = "imported",
                    routeComparisonLengthMeters = section.comparisonLengthMeters,
                    shortestComparisonLengthMeters = comparisonSection?.comparisonLengthMeters,
                    practiceDirectionNote = practiceDirectionNote
                ),
                targetSeconds = targetSeconds,
                appliesClimbLimit = appliesClimbLimit,
                includeWaitAnalysis = section.includeWaitAnalysis
            )
        }.orEmpty()
        val calculatedMetricSection = calculatedSection
            ?.takeUnless { it.summaryOnly }
            ?: providedSection
        val calculatedMetrics = calculatedMetricSection?.let { section ->
            routeGoodnessMetrics(
                title = "Calculated",
                section = section,
                shortestRouteMetric = shortestRouteMetric(
                    label = "Calculated route is shortest possible route",
                    routeLabel = "calculated",
                    routeComparisonLengthMeters = section.comparisonLengthMeters,
                    shortestComparisonLengthMeters = comparisonSection?.comparisonLengthMeters,
                    practiceDirectionNote = practiceDirectionNote
                ),
                targetSeconds = targetSeconds,
                appliesClimbLimit = appliesClimbLimit,
                includeWaitAnalysis = section.includeWaitAnalysis
            )
        }.orEmpty()
        return DesktopCourseGoodnessMetrics(
            sharedMetrics = sharedMetrics,
            groups = listOf(
                DesktopCourseGoodnessMetricGroup(routeSource.label, importedMetrics),
                DesktopCourseGoodnessMetricGroup("Calculated", calculatedMetrics)
            ).filter { it.metrics.isNotEmpty() }
        )
    }

    private fun routeGoodnessMetrics(
        title: String,
        section: DesktopCourseAnalysisSection,
        shortestRouteMetric: DesktopCourseGoodnessMetric,
        targetSeconds: Int,
        appliesClimbLimit: Boolean,
        includeWaitAnalysis: Boolean
    ): List<DesktopCourseGoodnessMetric> =
        buildList {
            add(shortestRouteMetric)
            add(climbPercentMetric(section, appliesClimbLimit))
            if (includeWaitAnalysis) {
                add(waitTotalMetric(section.waitRows))
                section.waitRenumbering
                    ?.takeIf { it.improvesWait }
                    ?.let { renumbering ->
                        add(
                            DesktopCourseGoodnessMetric(
                                "Total ideal-route wait time with renumbering",
                                compactDurationText(renumbering.bestTotalWaitSeconds),
                                if (renumbering.bestTotalWaitSeconds == 0) {
                                    DesktopCourseMetricStatus.Good
                                } else {
                                    DesktopCourseMetricStatus.Warning
                                }
                            )
                        )
                    }
            }
            add(challengeMetric(section.estimatedIdealSeconds, targetSeconds))
            if (includeWaitAnalysis) {
                section.waitRenumbering
                    ?.takeIf { it.improvesWait && section.estimatedIdealSeconds != null }
                    ?.let { renumbering ->
                        val improvementSeconds = (renumbering.currentTotalWaitSeconds - renumbering.bestTotalWaitSeconds)
                            .coerceAtLeast(0)
                        val renumberedIdealSeconds = (requireNotNull(section.estimatedIdealSeconds) - improvementSeconds)
                            .coerceAtLeast(0)
                        add(
                            DesktopCourseGoodnessMetric(
                                "$title route finish time with renumbering",
                                "${compactDurationText(renumberedIdealSeconds)} / ${compactDurationText(targetSeconds)}",
                                if (abs(renumberedIdealSeconds - targetSeconds) <= targetSeconds * 0.15) {
                                    DesktopCourseMetricStatus.Good
                                } else {
                                    DesktopCourseMetricStatus.Warning
                                }
                            )
                        )
                    }
            }
            section.ruleChecks
                .filterNot { it.isSharedGoodnessMetric() }
                .forEach(::add)
        }

    private fun climbPercentMetric(section: DesktopCourseAnalysisSection, appliesClimbLimit: Boolean): DesktopCourseGoodnessMetric {
        val routeLengthMeters = section.routeLengthMeters
        val climbMeters = section.climbMeters
        val percent = if (routeLengthMeters != null && routeLengthMeters > 0 && climbMeters != null) {
            climbMeters.toDouble() / routeLengthMeters.toDouble() * 100.0
        } else {
            null
        }
        return DesktopCourseGoodnessMetric(
            "Climb percent of horizontal length",
            if (percent == null || routeLengthMeters == null || climbMeters == null) {
                if (appliesClimbLimit) "Unknown (limit 6.0%)" else "Unknown"
            } else {
                val lengthKm = routeLengthMeters.toDouble() / 1000.0
                val result = "$climbMeters m / ${twoDecimals(lengthKm)} km = ${oneDecimal(percent)}%"
                if (appliesClimbLimit) "$result (limit 6.0%)" else result
            },
            when {
                percent == null -> DesktopCourseMetricStatus.Unknown
                percent > 6.0 -> DesktopCourseMetricStatus.Warning
                else -> DesktopCourseMetricStatus.Good
            }
        )
    }

    private fun waitTotalMetric(waitRows: List<DesktopCourseWaitRow>): DesktopCourseGoodnessMetric {
        val totalWait = waitRows.sumOf { it.waitSeconds }
        return DesktopCourseGoodnessMetric(
            "Total ideal-route wait time",
            if (waitRows.isEmpty()) "Unknown" else compactDurationText(totalWait),
            when {
                waitRows.isEmpty() -> DesktopCourseMetricStatus.Unknown
                totalWait == 0 -> DesktopCourseMetricStatus.Good
                else -> DesktopCourseMetricStatus.Warning
            }
        )
    }

    private fun challengeMetric(estimatedIdealSeconds: Int?, targetSeconds: Int): DesktopCourseGoodnessMetric =
        DesktopCourseGoodnessMetric(
            "Challenge vs target winning time",
            estimatedIdealSeconds?.let {
                "${compactDurationText(it)} / ${compactDurationText(targetSeconds)}"
            } ?: "Unknown",
            if (estimatedIdealSeconds == null) {
                DesktopCourseMetricStatus.Unknown
            } else if (abs(estimatedIdealSeconds - targetSeconds) <= targetSeconds * 0.15) {
                DesktopCourseMetricStatus.Good
            } else {
                DesktopCourseMetricStatus.Warning
            }
        )

    private fun targetSecondsFor(raceType: RaceType): Int =
        when (raceType) {
            RaceType.SPRINT -> SPRINT_TARGET_SECONDS
            RaceType.FOXORING -> FOXORING_TARGET_SECONDS
            else -> CLASSIC_TARGET_SECONDS
        }

    private fun DesktopCourseGoodnessMetric.isSharedGoodnessMetric(): Boolean =
        label.startsWith("Calculated route agrees with ") ||
            label.startsWith("Classic ") ||
            label.startsWith("Youth Classic ") ||
            label.startsWith("Sprint ") ||
            label.startsWith("Foxoring ")

    internal fun summaryLengthText(value: Int?): String =
        value?.let { "${twoDecimals(it / 1000.0)} km" } ?: "Unknown"

    internal fun summaryClimbText(value: Int?): String =
        value?.let { "$it m" } ?: "Unknown"

    internal fun summaryDurationText(value: Int?): String =
        value?.let(::compactDurationText) ?: "Unknown"

    private fun calculatedRouteCandidate(
        raceType: RaceType,
        start: CourseGeoPoint?,
        finish: CourseGeoPoint?,
        foxes: List<ControlAnalysisPoint>,
        spectator: ControlAnalysisPoint?,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        missing: MutableList<String>,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute? {
        if (start == null || finish == null || foxes.isEmpty()) {
            return null
        }
        return when (raceType) {
            RaceType.SPRINT -> sprintCalculatedRoute(start, finish, foxes, spectator, beacon, elevationLookup, missing, waypoints = waypoints)
            RaceType.FOXORING -> foxoringCalculatedRoute(start, finish, foxes, beacon, elevationLookup, waypoints = waypoints)
            else -> {
                val controlsToPermute = foxes + listOfNotNull(spectator)
                if (controlsToPermute.size <= MAX_PERMUTATION_CONTROLS) {
                    shortestPermutation(start, finish, controlsToPermute, beacon, elevationLookup, waypoints = waypoints)
                } else {
                    missing += "Too many course controls for exhaustive route calculation: ${controlsToPermute.size}."
                    null
                }
            }
        }
    }

    private fun sprintCalculatedRoute(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        foxes: List<ControlAnalysisPoint>,
        spectator: ControlAnalysisPoint?,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        missing: MutableList<String>,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute? {
        if (beacon == null || beacon.point == null) {
            missing += "Sprint loop route calculation requires a beacon control; a spectator cannot replace the beacon."
            return null
        }
        val transitionControl = spectator ?: beacon
        val transitionPoint = transitionControl.point
        if (transitionPoint == null) {
            missing += "Sprint loop route calculation requires a spectator or the beacon as the transition control."
            return null
        }
        val slowFoxes = foxes.filterNot { isSprintFastFox(it.control) }
        val fastFoxes = foxes.filter { isSprintFastFox(it.control) }
        val firstLoop = boundedLoopRoute(
            start = start,
            finish = transitionPoint,
            controls = slowFoxes,
            elevationLookup = elevationLookup,
            note = "Sprint first loop",
            waypoints = waypoints
        )
        val secondLoop = boundedLoopRoute(
            start = transitionPoint,
            finish = finish,
            controls = fastFoxes,
            beacon = beacon,
            elevationLookup = elevationLookup,
            note = "Sprint fast loop",
            waypoints = waypoints
        )
        val controls = firstLoop.controls + transitionControl + secondLoop.controls
        val routePoints = calculatedRoutePoints(start, controls, finish, waypoints)
        val transitionText = if (spectator != null) {
            "the assigned spectator"
        } else {
            "the beacon as the slow-to-fast transition"
        }
        return CalculatedRoute(
            controls = controls,
            distanceMeters = routePoints.straightLineMeters(),
            routeCount = firstLoop.routeCount + secondLoop.routeCount,
            calculationNote = "Sprint route calculated as separate first and fast loops using $transitionText; each loop used no more than $MAX_SPRINT_LOOP_PERMUTATIONS permutations."
        )
    }

    private fun foxoringCalculatedRoute(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        foxes: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute {
        return if (foxes.size <= FOXORING_EXHAUSTIVE_CONTROLS) {
            shortestPermutation(start, finish, foxes, beacon, elevationLookup, waypoints = waypoints)
        } else {
            /*
             * Larger Foxoring courses cannot be exhaustively searched: 10 foxes would require
             * 10! route orders, and 12 foxes would require 12! route orders. Instead, build two
             * practical candidates and keep whichever is shorter under the same comparison metric
             * used everywhere else in the analyzer:
             *
             * 1. Nearest-neighbor plus 2-opt: fast, broad, and good at removing obvious
             *    crossings or backtracking.
             * 2. Rolling five-control exhaustive windows plus final 2-opt: slower, but it gives
             *    each local group a true exhaustive ordering before the whole route is cleaned up.
             *
             * The beacon is not part of the fox permutation. It remains a terminal control after
             * all foxes and before finish, matching Foxoring course structure and the general rule
             * that the beacon should be near the finish.
             */
            val nearestNeighborCandidate = heuristicRoute(
                start = start,
                finish = finish,
                controlsToPermute = foxes,
                beacon = beacon,
                elevationLookup = elevationLookup,
                calculationNote = null,
                waypoints = waypoints
            )
            val rollingWindowCandidate = rollingWindowFoxoringRoute(
                start = start,
                finish = finish,
                controlsToPermute = foxes,
                beacon = beacon,
                elevationLookup = elevationLookup,
                waypoints = waypoints
            )
            // Compare the two full candidates by effective length when every sampled point has
            // elevation; otherwise compare horizontal length. This keeps Foxoring behavior aligned
            // with Classic and Sprint route selection.
            val best = listOf(nearestNeighborCandidate, rollingWindowCandidate)
                .minBy { calculatedRouteComparisonLength(start, finish, it, elevationLookup, waypoints = waypoints) }
            best.copy(
                routeCount = nearestNeighborCandidate.routeCount + rollingWindowCandidate.routeCount,
                calculationNote = "Foxoring route uses a non-exhaustive hybrid search because more than $FOXORING_EXHAUSTIVE_CONTROLS foxes are assigned: nearest-neighbor plus 2-opt is compared with a rolling $FOXORING_ROLLING_WINDOW_CONTROLS-control exhaustive-window route followed by full-route 2-opt."
            )
        }
    }

    private fun boundedLoopRoute(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint? = null,
        elevationLookup: (CourseGeoPoint) -> Double?,
        note: String,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute {
        val exactCount = factorial(controls.size)
        // Sprint loops are optimized separately to keep the search bounded. Above the permutation
        // cap, fall back to the same effective-length-aware heuristic used for larger foxoring
        // control sets.
        return if (exactCount <= MAX_SPRINT_LOOP_PERMUTATIONS) {
            shortestPermutation(start, finish, controls, beacon, elevationLookup, waypoints = waypoints).copy(calculationNote = "$note exact")
        } else {
            heuristicRoute(start, finish, controls, beacon, elevationLookup, "$note non-exhaustive fallback", waypoints = waypoints)
        }
    }

    private fun preservePracticeRouteDirection(
        candidate: CalculatedRoute,
        start: CourseGeoPoint?,
        finish: CourseGeoPoint?,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint>,
        direction: DesktopPracticeRouteDirection?
    ): CalculatedRoute {
        if (direction == null || start == null || finish == null) return candidate
        val controlsById = candidate.controls.associateBy { it.control.id }
        val legSampleCache = mutableMapOf<Pair<CourseGeoPoint, CourseGeoPoint>, List<CourseGeoPoint>>()
        val note = direction.retentionNote(start, beacon?.point, candidate.controls.map { it.control }) { ids ->
            effectiveLengthMetersOrNull(sampledCalculatedRoutePoints(
                start, ids.map(controlsById::getValue), finish, elevationLookup, legSampleCache, waypoints
            ))
        } ?: return candidate
        val savedControls = direction.savedControlIds.map(controlsById::getValue)
        return candidate.copy(
            controls = savedControls,
            distanceMeters = calculatedRoutePoints(start, savedControls, finish, waypoints).straightLineMeters(),
            practiceDirectionNote = note
        )
    }

    /** Reuses Classic route search and the Practice direction policy without timing or renumbering. */
    internal fun classicRouteSelection(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controls: List<Pair<EventControl, CourseGeoPoint>>,
        beacon: Pair<EventControl, CourseGeoPoint>?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        checkCancelled: () -> Unit = {},
        waypoints: List<MandatoryRouteWaypoint> = emptyList(),
        practiceDirection: DesktopPracticeRouteDirection? = null
    ): DesktopCourseOrderSelection {
        require(controls.size <= MAX_PERMUTATION_CONTROLS) { "Too many controls for exhaustive Classic analysis." }
        val candidate = shortestPermutation(
            start, finish, controls.map { ControlAnalysisPoint(it.first, it.second) },
            beacon?.let { ControlAnalysisPoint(it.first, it.second) }, elevationLookup, checkCancelled, waypoints
        )
        val selected = preservePracticeRouteDirection(candidate, start, finish,
            beacon?.let { ControlAnalysisPoint(it.first, it.second) }, elevationLookup, waypoints, practiceDirection
        )
        return DesktopCourseOrderSelection(selected.controls.map { it.control.id }, selected.practiceDirectionNote != null)
    }

    private fun shortestPermutation(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controlsToPermute: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        checkCancelled: () -> Unit = {},
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute {
        var bestControls = emptyList<ControlAnalysisPoint>()
        var bestComparisonLength = Double.POSITIVE_INFINITY
        var bestHorizontalDistance = Double.POSITIVE_INFINITY
        var routeCount = 0
        val legSampleCache = mutableMapOf<Pair<CourseGeoPoint, CourseGeoPoint>, List<CourseGeoPoint>>()
        controlsToPermute.permutations().forEach { permutation ->
            checkCancelled()
            routeCount++
            val controls = if (beacon != null) permutation + beacon else permutation
            val points = calculatedRoutePoints(start, controls, finish, waypoints)
            val horizontalDistance = points.straightLineMeters()
            val sampledPoints = sampledCalculatedRoutePoints(
                start = start,
                controls = controls,
                finish = finish,
                elevationLookup = elevationLookup,
                legSampleCache = legSampleCache,
                waypoints = waypoints
            )
            // Effective length decides the winner only when every sampled point has elevation.
            // Otherwise the calculated-route search intentionally falls back to horizontal length.
            val comparisonLength = effectiveLengthMetersOrNull(sampledPoints) ?: horizontalDistance
            if (comparisonLength < bestComparisonLength) {
                bestComparisonLength = comparisonLength
                bestHorizontalDistance = horizontalDistance
                bestControls = controls
            }
        }
        return CalculatedRoute(bestControls, bestHorizontalDistance, routeCount)
    }

    private fun heuristicRoute(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controlsToPermute: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        calculationNote: String?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute {
        // The nearest-neighbor seed is fast, and 2-opt then removes obvious crossing/ordering
        // mistakes using the same effective-length comparison as the exhaustive search.
        val ordered = nearestNeighborOrder(start, controlsToPermute)
        val improved = twoOptOrder(start, finish, ordered, beacon, elevationLookup, waypoints = waypoints)
        val controls = if (beacon != null) improved + beacon else improved
        val points = calculatedRoutePoints(start, controls, finish, waypoints)
        return CalculatedRoute(
            controls = controls,
            distanceMeters = points.straightLineMeters(),
            routeCount = 1,
            calculationNote = calculationNote
        )
    }

    /**
     * Builds the slower Foxoring candidate using a moving five-fox window.
     *
     * The goal is to get more local ordering quality than nearest-neighbor alone without trying all
     * N! fox orders. Each five-fox window is exhaustively optimized from the current route anchor
     * toward the terminal point. After the best local order is found, the first fox is committed to
     * the route, the window slides forward by one, and the next remaining fox nearest to the last
     * window fox is added. When all foxes have entered the rolling window, a full-route 2-opt pass
     * is applied so earlier local decisions can still be improved by segment reversals.
     */
    private fun rollingWindowFoxoringRoute(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controlsToPermute: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute {
        if (controlsToPermute.size <= FOXORING_ROLLING_WINDOW_CONTROLS) {
            return shortestPermutation(start, finish, controlsToPermute, beacon, elevationLookup, waypoints = waypoints)
        }
        // Use the beacon as the planning target when it exists because the final route must pass
        // through it before finish. If there is no beacon data, fall back to finish so the heuristic
        // still produces a candidate for partial analyses.
        val terminalPoint = beacon?.point ?: finish
        val remaining = controlsToPermute.toMutableList()
        var window = initialFoxoringRollingWindow(start, finish, remaining)
        remaining.removeAll(window.toSet())

        var routeCount = 0
        var anchor = start
        val lockedControls = mutableListOf<ControlAnalysisPoint>()
        var optimizedWindow = optimizedControlWindow(anchor, terminalPoint, window, elevationLookup, waypoints = waypoints).also {
            routeCount += it.routeCount
        }.controls

        // Each pass locks the first control from the optimized window, slides the next four
        // controls forward, adds the nearest remaining fox to the previous window end, and
        // re-optimizes that five-control segment toward the beacon/finish terminal.
        while (remaining.isNotEmpty()) {
            val locked = optimizedWindow.firstOrNull() ?: break
            lockedControls += locked
            anchor = locked.point ?: anchor
            // Greedily choose the next fox from the end of the currently optimized window, not
            // from the just-locked fox. This makes the look-ahead window advance in the direction
            // the local optimizer is already favoring.
            val lastWindowPoint = optimizedWindow.lastOrNull()?.point ?: anchor
            val next = remaining.minBy { control ->
                control.point?.distanceMetersTo(lastWindowPoint) ?: Double.POSITIVE_INFINITY
            }
            remaining -= next
            window = optimizedWindow.drop(1) + next
            optimizedWindow = optimizedControlWindow(anchor, terminalPoint, window, elevationLookup, waypoints = waypoints).also {
                routeCount += it.routeCount
            }.controls
        }

        val rollingControls = lockedControls + optimizedWindow
        // The rolling windows optimize local neighborhoods. A final 2-opt pass over the entire
        // route lets the candidate remove larger backtracking/crossing patterns introduced by
        // earlier window locks.
        val improved = twoOptOrder(start, finish, rollingControls.distinctBy { it.control.id }, beacon, elevationLookup, waypoints = waypoints)
        val controls = if (beacon != null) improved + beacon else improved
        val points = calculatedRoutePoints(start, controls, finish, waypoints)
        return CalculatedRoute(
            controls = controls,
            distanceMeters = points.straightLineMeters(),
            routeCount = routeCount,
            calculationNote = null
        )
    }

    private fun initialFoxoringRollingWindow(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>
    ): List<ControlAnalysisPoint> {
        val byStartDistance = controls.sortedBy { control ->
            control.point?.distanceMetersTo(start) ?: Double.POSITIVE_INFINITY
        }
        // Avoid seeding the first window with foxes that are already closer to finish than start.
        // Those controls are more likely to belong late in a Foxoring route, and including them in
        // the first local group can lock the rolling heuristic into a finish-side detour too early.
        val startSideControls = byStartDistance.filter { control ->
            val point = control.point ?: return@filter false
            point.distanceMetersTo(start) <= point.distanceMetersTo(finish)
        }
        val fillControls = byStartDistance.filterNot { control -> control in startSideControls }
        // Prefer foxes that are on the start side of the course for the first rolling window. If
        // there are fewer than five, fill from the remaining nearest foxes so sparse layouts still
        // produce a complete optimization window.
        return (startSideControls + fillControls)
            .take(FOXORING_ROLLING_WINDOW_CONTROLS)
    }

    private fun optimizedControlWindow(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): CalculatedRoute {
        var bestControls = controls
        var bestComparisonLength = Double.POSITIVE_INFINITY
        var routeCount = 0
        // A five-control window is only 5! = 120 permutations, so each local segment can be solved
        // exactly while keeping a 10-12 fox course practical. The finish parameter is the look-ahead
        // anchor for this window, normally the beacon location.
        controls.permutations().forEach { permutation ->
            routeCount++
            val comparisonLength = routeComparisonLength(start, finish, permutation, null, elevationLookup, waypoints = waypoints)
            if (comparisonLength < bestComparisonLength) {
                bestComparisonLength = comparisonLength
                bestControls = permutation
            }
        }
        val points = calculatedRoutePoints(start, bestControls, finish, waypoints)
        return CalculatedRoute(
            controls = bestControls,
            distanceMeters = points.straightLineMeters(),
            routeCount = routeCount,
            calculationNote = null
        )
    }

    private fun nearestNeighborOrder(start: CourseGeoPoint, controls: List<ControlAnalysisPoint>): List<ControlAnalysisPoint> {
        val remaining = controls.toMutableList()
        val ordered = mutableListOf<ControlAnalysisPoint>()
        var current = start
        while (remaining.isNotEmpty()) {
            val next = remaining.minBy { it.point?.distanceMetersTo(current) ?: Double.POSITIVE_INFINITY }
            ordered += next
            remaining -= next
            current = next.point ?: current
        }
        return ordered
    }

    private fun twoOptOrder(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): List<ControlAnalysisPoint> {
        if (controls.size < 4) return controls
        return improveCourseOrder(controls) { order ->
            routeComparisonLength(start, finish, order, beacon, elevationLookup, waypoints = waypoints)
        }
    }

    /** The import path supplies a cost that includes declared IOF leg distances. */
    internal fun <T> minimumCostCourseOrder(controls: List<T>, cost: (List<T>) -> Double,
                                          checkCancelled: () -> Unit = {}): List<T> {
        if (controls.size <= 8) return controls.permutations().minBy { checkCancelled(); cost(it) }
        val remaining = controls.toMutableList()
        val greedy = mutableListOf<T>()
        while (remaining.isNotEmpty()) {
            checkCancelled()
            val next = remaining.minBy { cost(greedy + it) }
            greedy += next
            remaining.remove(next)
        }
        return listOf(controls, greedy).map { improveCourseOrder(it, checkCancelled, cost) }.minBy(cost)
    }

    private fun <T> improveCourseOrder(controls: List<T>, checkCancelled: () -> Unit = {},
                                      cost: (List<T>) -> Double): List<T> {
        var best = controls
        var bestCost = cost(best)
        var improved = true
        while (improved) {
            improved = false
            for (i in 0 until best.lastIndex) {
                for (k in i + 1..best.lastIndex) {
                    checkCancelled()
                    val candidate = best.take(i) + best.subList(i, k + 1).asReversed() + best.drop(k + 1)
                    val candidateCost = cost(candidate)
                    if (candidateCost < bestCost) {
                        best = candidate
                        bestCost = candidateCost
                        improved = true
                    }
                }
            }
        }
        return best
    }

    private fun routeComparisonLength(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): Double {
        val allControls = if (beacon != null) controls + beacon else controls
        val sampled = sampledCalculatedRoutePoints(start, allControls, finish, elevationLookup, waypoints = waypoints)
        return effectiveLengthMetersOrNull(sampled) ?: sampled.straightLineMeters()
    }

    private fun calculatedRouteComparisonLength(
        start: CourseGeoPoint,
        finish: CourseGeoPoint,
        route: CalculatedRoute,
        elevationLookup: (CourseGeoPoint) -> Double?,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): Double {
        val sampled = sampledCalculatedRoutePoints(start, route.controls, finish, elevationLookup, waypoints = waypoints)
        return effectiveLengthMetersOrNull(sampled) ?: sampled.straightLineMeters()
    }

    private fun routeGeometryTiming(
        route: List<CourseGeoPoint>,
        controls: List<EventControl>,
        controlsWithPoints: List<ControlAnalysisPoint>,
        raceType: RaceType,
        speedModel: DesktopCourseSpeedModel,
        slotOverrides: Map<String, RenumberingSlot> = emptyMap(),
        speedFactors: CourseLegSpeedFactors = CourseLegSpeedFactors.Empty,
        labelOverrides: Map<String, String> = emptyMap()
    ): RouteTimingAnalysis {
        if (route.size < 2) {
            return RouteTimingAnalysis.Empty
        }
        val stops = buildList {
            var previousIndex = 0
            add(RouteStop("S", route.first(), 0, null, speedFactors.startSpeedFactor))
            controls.mapIndexedNotNull { index, control ->
                val point = controlsWithPoints.firstOrNull { it.control.id == control.id }?.point ?: return@mapIndexedNotNull null
                // A later visit to the same station belongs to its later leg.
                val nearestIndex = route.visitIndex(point, if (raceType == RaceType.ORIENTEERING) previousIndex else 0) ?: return@mapIndexedNotNull null
                previousIndex = nearestIndex
                RouteStop(if (raceType == RaceType.ORIENTEERING) (index + 1).toString() else labelOverrides[control.id] ?: control.analysisRouteLabel(), point, nearestIndex, control, speedFactors.forControl(control))
            }
                .forEach(::add)
            add(RouteStop("F", route.last(), route.lastIndex, null, null))
        }.sortedBy { it.routeIndex }
        if (stops.size < 2) {
            return RouteTimingAnalysis.Empty
        }
        val legRows = mutableListOf<DesktopCourseLegRow>()
        val waitRows = mutableListOf<DesktopCourseWaitRow>()
        val arrivalSecondsByControlId = mutableMapOf<String, Int>()
        var cumulativeSeconds: Double? = 0.0
        stops.zipWithNext().forEach { (from, to) ->
            val segment = route.subList(from.routeIndex, to.routeIndex + 1)
            val lengthMeters = segment.straightLineMeters().roundToInt()
            val movementSeconds = if (from.routeIndex == to.routeIndex) {
                0.0
            } else {
                estimatedIdealSecondsDouble(segment, speedModel, from.speedFactorOverride)
            }
            val startSeconds = cumulativeSeconds
            val arrivalSeconds = if (startSeconds != null && movementSeconds != null) {
                startSeconds + movementSeconds
            } else {
                null
            }
            val service = to.control?.let { control ->
                controlServiceTiming(control, arrivalSeconds, raceType, slotOverrides[control.id], labelOverrides[control.id])
            } ?: ControlServiceTiming.None
            // Service time is part of the course clock. If a Classic fox is off the air, waiting
            // and any post-wait find/punch allowance delay all later legs and may change later waits.
            if (arrivalSeconds != null && to.control != null) {
                arrivalSecondsByControlId[to.control.id] = arrivalSeconds.roundToInt()
            }
            service.waitRow?.let(waitRows::add)
            cumulativeSeconds = if (arrivalSeconds != null && service.totalSeconds != null) {
                arrivalSeconds + service.totalSeconds
            } else {
                null
            }
            val splitSeconds = if (movementSeconds != null && service.totalSeconds != null) {
                movementSeconds + service.totalSeconds
            } else {
                null
            }
            legRows += DesktopCourseLegRow(
                fromLabel = from.label,
                toLabel = to.label,
                lengthMeters = lengthMeters,
                splitSeconds = splitSeconds?.roundToInt(),
                arrivalSeconds = arrivalSeconds?.roundToInt(),
                departureSeconds = cumulativeSeconds?.roundToInt(),
                waitSeconds = service.waitSeconds,
                findPunchSeconds = service.findPunchSeconds,
                speedFactorOverride = from.speedFactorOverride
            )
        }
        return RouteTimingAnalysis(
            legRows = legRows,
            waitRows = waitRows,
            arrivalSecondsByControlId = arrivalSecondsByControlId,
            totalSeconds = cumulativeSeconds
        )
    }

    private fun calculatedRouteClimbMeters(
        start: CourseGeoPoint?,
        stops: List<CalculatedRouteStop>,
        finish: CourseGeoPoint?,
        elevationLookup: (CourseGeoPoint) -> Double?
    ): Int? {
        if (start == null || finish == null) {
            return null
        }
        val points = sampledCalculatedRouteStopPoints(
            start = start,
            stops = stops,
            finish = finish,
            elevationLookup = elevationLookup
        )
        if (points.size < 2 || points.any { it.elevationMeters == null }) {
            return null
        }
        return points.zipWithNext()
            .sumOf { (from, to) -> max(0.0, requireNotNull(to.elevationMeters) - requireNotNull(from.elevationMeters)) }
            .roundToInt()
    }

    /**
     * The calculated route retains mandatory vertices on matching imported legs, then samples each
     * resulting segment at fixed spacing using the local Elevation Data cache. Endpoint
     * elevation interpolation is retained as a fallback when cache data is absent.
     */
    private fun sampledCalculatedRoutePoints(
        start: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>,
        finish: CourseGeoPoint,
        elevationLookup: (CourseGeoPoint) -> Double?,
        legSampleCache: MutableMap<Pair<CourseGeoPoint, CourseGeoPoint>, List<CourseGeoPoint>>? = null,
        waypoints: List<MandatoryRouteWaypoint> = emptyList()
    ): List<CourseGeoPoint> =
        sampledCalculatedRouteStopPoints(
            start = start,
            stops = calculatedRouteStops(controls, waypoints, start = start, finish = finish),
            finish = finish,
            elevationLookup = elevationLookup,
            legSampleCache = legSampleCache
        )

    private fun calculatedRoutePoints(
        start: CourseGeoPoint,
        controls: List<ControlAnalysisPoint>,
        finish: CourseGeoPoint,
        waypoints: List<MandatoryRouteWaypoint>
    ): List<CourseGeoPoint> =
        listOf(start) + calculatedRouteStops(controls, waypoints, start = start, finish = finish).map { it.point } + finish

    private fun sampledCalculatedRouteStopPoints(
        start: CourseGeoPoint,
        stops: List<CalculatedRouteStop>,
        finish: CourseGeoPoint,
        elevationLookup: (CourseGeoPoint) -> Double?,
        legSampleCache: MutableMap<Pair<CourseGeoPoint, CourseGeoPoint>, List<CourseGeoPoint>>? = null
    ): List<CourseGeoPoint> {
        val routePoints = buildList {
            add(start)
            stops.map { it.point }.forEach(::add)
            add(finish)
        }
        return DesktopCourseRouteSampler.sampledStraightRoutePoints(
            routePoints = routePoints,
            elevationLookup = elevationLookup,
            legSampleCache = legSampleCache
        )
    }

    private fun calculatedRouteLabels(
        controls: List<ControlAnalysisPoint>,
        labelOverrides: Map<String, String> = emptyMap(),
        includeFinish: Boolean = false
    ): List<String> =
        routeLabelsWithFinish(
            listOf("S") + controls.map { labelOverrides[it.control.id] ?: it.control.analysisRouteLabel() },
            includeFinish
        )

    private fun calculatedRouteStopLabels(
        stops: List<CalculatedRouteStop>,
        includeFinish: Boolean = false
    ): List<String> =
        routeLabelsWithFinish(
            listOf("S") + stops
                .filterNot { it.type == DesktopCourseKmlExportPointType.WAYPOINT }
                .map { it.label },
            includeFinish
        )

    /** Report each visit alongside its station code so the operator can verify repeat punches. */
    internal fun prescribedVisitLabels(data: EventCategoryData, controls: List<EventControl>): List<String> =
        ControlPointRules.prescribedVisitLabels(EventControlCatalog.assignedControlDefinitions(data, controls))

    private fun eventControlRouteLabels(controls: List<EventControl>, includeFinish: Boolean = false): List<String> =
        routeLabelsWithFinish(listOf("S") + controls.map { it.analysisRouteLabel() }, includeFinish)

    private fun routeLabelsWithFinish(labels: List<String>, includeFinish: Boolean): List<String> =
        if (includeFinish && labels.lastOrNull() != "F") {
            labels + "F"
        } else {
            labels
        }

    private fun estimatedIdealSecondsDouble(
        route: List<CourseGeoPoint>,
        speedModel: DesktopCourseSpeedModel,
        speedFactorOverride: Double? = null
    ): Double? {
        if (route.size < 2) {
            return null
        }
        return route.zipWithNext()
            .sumOf { (start, end) -> segmentSeconds(start, end, speedModel, speedFactorOverride) }
    }

    private fun elevationProfile(route: List<CourseGeoPoint>): List<DesktopCourseElevationProfilePoint> {
        if (route.size < 2 || route.any { it.elevationMeters == null }) {
            return emptyList()
        }
        var distanceMeters = 0.0
        return route.mapIndexed { index, point ->
            if (index > 0) {
                distanceMeters += route[index - 1].distanceMetersTo(point)
            }
            DesktopCourseElevationProfilePoint(
                distanceMeters = distanceMeters.roundToInt(),
                elevationMeters = requireNotNull(point.elevationMeters)
            )
        }
    }

    // Read both coordinates from the samples used by the plotted profile. Reconstructing direct
    // control-to-control legs here omits mandatory bends and shifts markers along the distance axis.
    private fun elevationMarkers(
        route: List<CourseGeoPoint>,
        profile: List<DesktopCourseElevationProfilePoint>,
        controls: List<EventControl>,
        controlsWithPoints: List<ControlAnalysisPoint>,
        labelOverrides: Map<String, String> = emptyMap(),
        prescribed: Boolean = false
    ): List<DesktopCourseElevationProfileMarker> {
        if (profile.isEmpty()) {
            return emptyList()
        }
        var previousIndex = 0
        return controls
            .filter { it.type == ControlPointType.CONTROL }
            .mapIndexedNotNull { index, control ->
                val point = controlsWithPoints.firstOrNull { it.control.id == control.id }?.point ?: return@mapIndexedNotNull null
                val nearestIndex = route.visitIndex(point, if (prescribed) previousIndex else 0) ?: return@mapIndexedNotNull null
                previousIndex = nearestIndex
                val profilePoint = profile.getOrNull(nearestIndex) ?: return@mapIndexedNotNull null
                DesktopCourseElevationProfileMarker(
                    label = if (prescribed) (index + 1).toString() else labelOverrides[control.id] ?: control.analysisRouteLabel(),
                    distanceMeters = profilePoint.distanceMeters,
                    elevationMeters = profilePoint.elevationMeters
                )
            }
    }

    private fun sameCourseCategoryNames(projectFile: EventProjectFile, categoryId: String): List<String> {
        return sameCourseCategories(projectFile, categoryId)
            .sortedBy { it.category.order }
            .map { it.category.name }
    }

    /** Groups radio courses by membership and prescribed courses by their ordered visits and sections. */
    internal fun sameCourseCategories(projectFile: EventProjectFile, categoryId: String): List<EventCategoryData> {
        val categoryData = protectedCourseStateCategories(projectFile.raceData).firstOrNull { it.category.id == categoryId }
            ?: return emptyList()
        if (projectFile.raceData.race.raceType == RaceType.ORIENTEERING) {
            fun visits(data: EventCategoryData) = data.controlPoints.sortedBy { it.order }.map { it.controlId to it.randomOrder }
            val required = visits(categoryData)
            return if (required.isEmpty()) listOf(categoryData) else protectedCourseStateCategories(projectFile.raceData).filter { visits(it) == required }
        }
        val targetControlIds = assignedControlIds(categoryData)
        if (targetControlIds.isEmpty()) {
            return listOf(categoryData)
        }
        return protectedCourseStateCategories(projectFile.raceData)
            .filter { assignedControlIds(it) == targetControlIds }
            .ifEmpty { listOf(categoryData) }
    }

    private fun assignedControlIds(categoryData: EventCategoryData): Set<String> =
        if (categoryData.controlPoints.isNotEmpty()) {
            categoryData.controlPoints
                .mapTo(linkedSetOf()) { it.controlId }
        } else {
            categoryData.publicControlIds.toSet()
        }

    private fun List<EventControl>.withTerminalBeacon(beacon: EventControl?): List<EventControl> =
        if (beacon == null || any { it.id == beacon.id }) {
            this
        } else {
            this + beacon
        }

    private fun ProtectedCourseInfo.effectiveCourseObjectPoints(prescribed: Boolean = false): List<ProtectedCourseObjectPoint> =
        buildList {
            val order = appliedBindings?.orderedPlacementIds
            if (order == null) addAll(courseObjects)
            else if (prescribed) {
                val locations = courseObjects.associateBy { it.id }
                addAll(order.mapNotNull(locations::get))
            } else {
                val indices = order.withIndex().associate { it.value to it.index }
                addAll(courseObjects.sortedBy { indices[it.id] ?: Int.MAX_VALUE })
            }
            val existingIds = courseObjects.mapTo(mutableSetOf()) { it.id }
            controlPoints.forEach { controlPoint ->
                if (controlPoint.controlId in existingIds) {
                    return@forEach
                }
                add(
                    ProtectedCourseObjectPoint(
                        id = controlPoint.controlId,
                        label = controlPoint.label,
                        type = controlPoint.type.toProtectedCourseObjectType(),
                        latitude = controlPoint.latitude,
                        longitude = controlPoint.longitude,
                        elevationMeters = controlPoint.elevationMeters,
                        speedFactor = controlPoint.speedFactor,
                        description = controlPoint.description
                    )
                )
            }
        }

    private fun ProtectedCourseInfo.legSpeedFactors(): CourseLegSpeedFactors {
        val startSpeedFactor = courseObjects
            .firstOrNull { it.type == ProtectedCourseObjectType.START }
            ?.speedFactor
        val byControlId = buildMap {
            controlPoints.forEach { controlPoint ->
                controlPoint.speedFactor?.let { speedFactor -> put(controlPoint.controlId, speedFactor) }
            }
            courseObjects.forEach { courseObject ->
                if (courseObject.type != ProtectedCourseObjectType.START && courseObject.type != ProtectedCourseObjectType.FINISH) {
                    courseObject.speedFactor?.let { speedFactor -> put(courseObject.id, speedFactor) }
                }
            }
        }
        return CourseLegSpeedFactors(startSpeedFactor = startSpeedFactor, controlSpeedFactorsById = byControlId)
    }

    /** Analyzer and event coverage use the same oriented track and mandatory endpoints. */
    internal fun normalizedImportedRoute(
        info: ProtectedCourseInfo?,
        courseObjects: List<ProtectedCourseObjectPoint> = info?.effectiveCourseObjectPoints().orEmpty(),
        prescribed: PrescribedCourseGeometry? = null
    ): List<CourseGeoPoint> {
        val route = info?.route.orEmpty().map { CourseGeoPoint(it.latitude, it.longitude, it.elevationMeters) }
        if (prescribed != null) {
            if (prescribed.stops.any { it == null }) return emptyList()
            val vertices = prescribed.stops.filterNotNull().map { it.toGeoPoint() }
            // Keep terrain samples and bends only on a trace that visits every stop in the supplied direction.
            fun followsVisits(trace: List<CourseGeoPoint>): Boolean {
                if (trace.isEmpty() || !trace.first().sameRouteStop(vertices.first()) || !trace.last().sameRouteStop(vertices.last())) return false
                var cursor = 0
                return vertices.all { stop ->
                    while (cursor < trace.size && !trace[cursor].sameRouteStop(stop)) cursor++
                    cursor < trace.size
                }
            }
            return when {
                followsVisits(route) -> route
                // Older Race Files may store the track backwards. The visit list still determines direction.
                followsVisits(route.asReversed()) -> route.asReversed()
                else -> vertices
            }
        }
        if (route.isEmpty()) {
            return route
        }
        val start = courseObjects
            .firstOrNull { it.type == ProtectedCourseObjectType.START }
            ?.toGeoPoint()
            // A bad or ambiguous import must not let the spectator masquerade as the course start.
            // When that happens, trust the route LineString endpoint instead of prepending spectator.
            ?.takeUnless { it.matchesCourseObjectType(ProtectedCourseObjectType.SPECTATOR, courseObjects) }
        val finish = courseObjects.firstOrNull { it.type == ProtectedCourseObjectType.FINISH }?.toGeoPoint()
        val beacon = courseObjects.firstOrNull { it.type == ProtectedCourseObjectType.BEACON }?.toGeoPoint()
        val orientedRoute = when {
            start != null &&
                route.last().matchesCourseEndpoint(start, ProtectedCourseObjectType.START, courseObjects) &&
                !route.first().matchesCourseEndpoint(start, ProtectedCourseObjectType.START, courseObjects) ->
                route.asReversed()
            finish != null &&
                route.first().matchesCourseEndpoint(finish, ProtectedCourseObjectType.FINISH, courseObjects) &&
                !route.last().matchesCourseEndpoint(finish, ProtectedCourseObjectType.FINISH, courseObjects) ->
                route.asReversed()
            else -> route
        }
        val routeStartingAtStart = if (start == null) {
            orientedRoute
        } else if (orientedRoute.first().matchesCourseEndpoint(start, ProtectedCourseObjectType.START, courseObjects)) {
            listOf(start) + orientedRoute.drop(1)
        } else {
            listOf(start) + orientedRoute
        }
        val routeEndingAtFinish = if (finish == null) {
            routeStartingAtStart
        } else if (routeStartingAtStart.last().matchesCourseEndpoint(finish, ProtectedCourseObjectType.FINISH, courseObjects)) {
            routeStartingAtStart.dropLast(1) + finish
        } else {
            routeStartingAtStart + finish
        }
        if (beacon == null || routeEndingAtFinish.any { it.sameRouteStop(beacon) }) {
            return routeEndingAtFinish
        }
        // A provided beacon is a mandatory course point even if the imported route LineString
        // omitted it, so force it into the measured route immediately before the finish.
        return if (routeEndingAtFinish.size == 1) {
            listOf(beacon, routeEndingAtFinish.last())
        } else {
            routeEndingAtFinish.dropLast(1) + beacon + routeEndingAtFinish.last()
        }
    }

    private fun CourseGeoPoint.matchesCourseEndpoint(
        endpoint: CourseGeoPoint,
        endpointType: ProtectedCourseObjectType,
        courseObjects: List<ProtectedCourseObjectPoint>
    ): Boolean {
        val endpointDistance = distanceMetersTo(endpoint)
        if (endpointDistance > ROUTE_STOP_TOLERANCE_METERS) {
            return false
        }
        val closerCourseObjectDistance = courseObjects
            .asSequence()
            .filterNot { it.type == endpointType }
            .map { distanceMetersTo(it.toGeoPoint()) }
            .minOrNull()
        return endpointDistance <= ROUTE_ENDPOINT_EXACT_TOLERANCE_METERS ||
            closerCourseObjectDistance == null ||
            endpointDistance < closerCourseObjectDistance
    }

    private fun CourseGeoPoint.sameRouteStop(other: CourseGeoPoint): Boolean =
        distanceMetersTo(other) <= ROUTE_STOP_TOLERANCE_METERS

    private fun CourseGeoPoint.matchesCourseObjectType(
        type: ProtectedCourseObjectType,
        courseObjects: List<ProtectedCourseObjectPoint>
    ): Boolean =
        courseObjects.any { it.type == type && distanceMetersTo(it.toGeoPoint()) <= ROUTE_STOP_TOLERANCE_METERS }

    private fun providedKmlCourseObjects(
        route: List<CourseGeoPoint>,
        controls: List<EventControl>,
        controlsWithPoints: List<ControlAnalysisPoint>,
        prescribed: Boolean,
        courseObjectPoints: List<ProtectedCourseObjectPoint>
    ): List<DesktopCourseKmlExportPoint> =
        buildList {
            val descriptionsById = courseObjectPoints.associate { it.id to it.description }
            route.firstOrNull()?.let { start ->
                add(
                    DesktopCourseKmlExportPoint(
                        "Start",
                        null,
                        start,
                        DesktopCourseKmlExportPointType.START,
                        description = descriptionsById["start"]
                    )
                )
            }
            controls
                .filter {
                    it.type == ControlPointType.CONTROL ||
                        it.type == ControlPointType.BEACON ||
                        it.type == ControlPointType.SEPARATOR
                }
                .mapIndexedNotNull { index, control ->
                    val point = controlsWithPoints.firstOrNull { it.control.id == control.id }?.point ?: return@mapIndexedNotNull null
                    DesktopCourseKmlExportPoint(
                        label = if (prescribed) (index + 1).toString() else control.analysisRouteLabel(),
                        originalLabel = null,
                        point = point,
                        type = control.kmlExportPointType(),
                        siCode = control.siCode,
                        description = descriptionsById[control.id].withAppliedSiCode(control.siCode)
                    )
                }
                .forEach(::add)
            courseObjectPoints
                .filter { it.type == ProtectedCourseObjectType.WAYPOINT }
                .mapNotNull { waypoint ->
                    val point = waypoint.toGeoPoint()
                    val routeIndex = route.indices.minByOrNull { route[it].distanceMetersTo(point) } ?: return@mapNotNull null
                    routeIndex to DesktopCourseKmlExportPoint(
                        label = waypoint.label,
                        originalLabel = null,
                        point = point,
                        type = DesktopCourseKmlExportPointType.WAYPOINT,
                        description = waypoint.description
                    )
                }
                .sortedBy { it.first }
                .map { it.second }
                .forEach(::add)
            route.lastOrNull()?.let { finish ->
                add(
                    DesktopCourseKmlExportPoint(
                        "Finish",
                        null,
                        finish,
                        DesktopCourseKmlExportPointType.FINISH,
                        description = descriptionsById["finish"]
                    )
                )
            }
        }

    /** Match a visit against the remaining route so a later lap cannot resolve to the first lap. */
    private fun List<CourseGeoPoint>.visitIndex(point: CourseGeoPoint, from: Int): Int? =
        (from..lastIndex).minByOrNull { this[it].distanceMetersTo(point) }

    private fun providedKmlRouteStops(
        route: List<CourseGeoPoint>,
        controls: List<EventControl>,
        controlsWithPoints: List<ControlAnalysisPoint>,
        courseObjectPoints: List<ProtectedCourseObjectPoint>,
        prescribed: Boolean
    ): List<DesktopCourseKmlRouteStop> =
        buildList {
            route.firstOrNull()?.let { start ->
                add(DesktopCourseKmlRouteStop("S", start))
            }
            var previousIndex = 0
            val routeObjects = controls.mapIndexedNotNull { index, control ->
                val point = controlsWithPoints.firstOrNull { it.control.id == control.id }?.point ?: return@mapIndexedNotNull null
                val routeIndex = route.visitIndex(point, if (prescribed) previousIndex else 0) ?: return@mapIndexedNotNull null
                previousIndex = routeIndex
                routeIndex to DesktopCourseKmlRouteStop(if (prescribed) (index + 1).toString() else control.analysisRouteLabel(), point)
            } + courseObjectPoints
                .filter { it.type == ProtectedCourseObjectType.WAYPOINT }
                .mapNotNull { waypoint ->
                    val point = waypoint.toGeoPoint()
                    val routeIndex = route.indices.minByOrNull { route[it].distanceMetersTo(point) } ?: return@mapNotNull null
                    routeIndex to DesktopCourseKmlRouteStop(waypoint.label, point)
                }
            routeObjects
                .sortedBy { it.first }
                .map { it.second }
                .forEach(::add)
            route.lastOrNull()?.let { finish ->
                add(DesktopCourseKmlRouteStop("F", finish))
            }
        }

    private fun calculatedKmlRouteStops(
        start: CourseGeoPoint,
        stops: List<CalculatedRouteStop>,
        finish: CourseGeoPoint,
        labelOverrides: Map<String, String>
    ): List<DesktopCourseKmlRouteStop> =
        buildList {
            add(DesktopCourseKmlRouteStop("S", start))
            stops.map { stop ->
                DesktopCourseKmlRouteStop(
                    label = stop.control?.let { labelOverrides[it.id] } ?: stop.label,
                    point = stop.point
                )
            }.forEach(::add)
            add(DesktopCourseKmlRouteStop("F", finish))
        }

    private fun calculatedKmlCourseObjects(
        start: CourseGeoPoint,
        stops: List<CalculatedRouteStop>,
        finish: CourseGeoPoint,
        renumbering: DesktopCourseWaitRenumbering?,
        configuredControls: List<EventControl>,
        courseObjectPoints: List<ProtectedCourseObjectPoint>
    ): List<DesktopCourseKmlExportPoint> {
        val assignmentsByControlId = renumbering
            ?.takeIf { it.improvesWait }
            ?.assignments
            .orEmpty()
            .associateBy { it.controlId }
        val descriptionsByControlNumber = courseObjectPoints
            .map { it.label to it.description }
            .unambiguousCourseDescriptionsByIdentity()
        val descriptionsById = courseObjectPoints.associate { it.id to it.description }
        return buildList {
            add(
                DesktopCourseKmlExportPoint(
                    "Start",
                    null,
                    start,
                    DesktopCourseKmlExportPointType.START,
                    description = descriptionsById["start"]
                )
            )
            stops
                .mapNotNull { stop ->
                    val type = stop.type ?: return@mapNotNull null
                    val control = stop.control
                    val originalLabel = control?.analysisRouteLabel() ?: stop.label
                    val suggestedLabel = if (control?.type == ControlPointType.CONTROL) {
                        assignmentsByControlId[control.id]?.suggestedSlotLabel
                            ?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                    val calculatedLabel = suggestedLabel ?: originalLabel
                    val description = descriptionsByControlNumber[calculatedLabel.courseDescriptionIdentityKey()]
                        ?: control?.id?.let(descriptionsById::get)
                    val station = if (control?.type == ControlPointType.CONTROL) {
                        CourseStationAssignments.foxForLabel(configuredControls, calculatedLabel)
                            ?: control.takeIf { suggestedLabel == null || suggestedLabel == originalLabel }
                    } else control
                    DesktopCourseKmlExportPoint(
                        label = calculatedLabel,
                        originalLabel = originalLabel.takeIf { suggestedLabel != null && suggestedLabel != originalLabel },
                        point = stop.point,
                        type = type,
                        siCode = station?.siCode,
                        description = station?.let { description.withAppliedSiCode(it.siCode) } ?: description
                    )
                }
                .forEach(::add)
            add(
                DesktopCourseKmlExportPoint(
                    "Finish",
                    null,
                    finish,
                    DesktopCourseKmlExportPointType.FINISH,
                    description = descriptionsById["finish"]
                )
            )
        }
    }

    private fun calculatedLabelOverrides(
        controls: List<ControlAnalysisPoint>,
        renumbering: DesktopCourseWaitRenumbering?
    ): Map<String, String> {
        val assignmentsByControlId = renumbering
            ?.takeIf { it.improvesWait }
            ?.assignments
            .orEmpty()
            .associateBy { it.controlId }
        return controls.mapNotNull { controlPoint ->
            if (controlPoint.control.type != ControlPointType.CONTROL) {
                return@mapNotNull null
            }
            val suggestedLabel = assignmentsByControlId[controlPoint.control.id]?.suggestedSlotLabel
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            controlPoint.control.id to suggestedLabel
        }.toMap()
    }

    private fun calculatedRouteApplication(
        categoryId: String,
        controls: List<ControlAnalysisPoint>,
        stops: List<CalculatedRouteStop>,
        courseObjects: List<ProtectedCourseObjectPoint>,
        labelOverrides: Map<String, String>,
        routePoints: List<CourseGeoPoint>,
        routeLengthMeters: Int?,
        climbMeters: Int?
    ): DesktopCourseCalculatedRouteApplication {
        val idealOrderTokens = controls.map { controlPoint ->
            controlPoint.control.idealOrderToken(labelOverrides[controlPoint.control.id])
        }
        return DesktopCourseCalculatedRouteApplication(
            categoryId = categoryId,
            idealOrderText = idealOrderTokens.joinToString(" "),
            idealOrderWithoutRenumbering = controls.joinToString(" ") { it.control.idealOrderToken(null) },
            routePoints = routePoints,
            routeLengthMeters = routeLengthMeters,
            climbMeters = climbMeters,
            courseObjects = courseObjects,
            orderedPlacementIds = listOfNotNull(courseObjects.singleOrNull { it.type == ProtectedCourseObjectType.START }?.id) +
                stops.mapNotNull { stop -> stop.control?.id ?: courseObjects.singleOrNull {
                    it.type == ProtectedCourseObjectType.WAYPOINT && it.label == stop.label &&
                        it.latitude == stop.point.latitude && it.longitude == stop.point.longitude
                }?.id } + listOfNotNull(courseObjects.singleOrNull { it.type == ProtectedCourseObjectType.FINISH }?.id),
            foxAssignments = controls
                .filter { it.control.type == ControlPointType.CONTROL }
                .map { controlPoint ->
                    DesktopCourseCalculatedFoxAssignment(
                        controlId = controlPoint.control.id,
                        originalLabel = controlPoint.control.analysisRouteLabel(),
                        calculatedLabel = labelOverrides[controlPoint.control.id] ?: controlPoint.control.analysisRouteLabel()
                    )
                }
        )
    }

    private fun DesktopCourseAnalysisSection.routeWarningLines(): List<String> =
        ruleChecks
            .filter { it.status == DesktopCourseMetricStatus.Warning }
            .map { "Warning: ${it.label}: ${it.value}" }

    private fun climbMetersOrNull(route: List<CourseGeoPoint>): Double? =
        DesktopCourseRouteMetricsCalculator.climbMetersOrNull(route)

    private fun effectiveLengthMetersOrNull(route: List<CourseGeoPoint>): Double? =
        DesktopCourseRouteMetricsCalculator.effectiveLengthMetersOrNull(route)

    private fun routeMap(
        title: String,
        start: CourseGeoPoint?,
        finish: CourseGeoPoint?,
        controls: List<ControlAnalysisPoint>,
        routeControls: List<ControlAnalysisPoint> = controls,
        labelOverrides: Map<String, String> = emptyMap(),
        waypoints: List<ProtectedCourseObjectPoint> = emptyList(),
        routePoints: List<CourseGeoPoint> = emptyList(),
        magneticDeclinationDegrees: Double? = null,
        magneticDeclinationUsesExpiredModel: Boolean = false
    ): DesktopCourseRouteMap? {
        fun labelFor(controlPoint: ControlAnalysisPoint): String =
            labelOverrides[controlPoint.control.id] ?: controlPoint.control.analysisRouteLabel()
        // Route controls may carry analyzer-saved labels that intentionally differ from the
        // Setup > Controls public labels. Put them first so the map point labels match the route
        // line labels and the drawn path does not drop renumbered controls.
        val routeControlIds = routeControls.map { it.control.id }.toSet()
        val controlsToDisplay = (routeControls + controls.filterNot { it.control.id in routeControlIds })
            .distinctBy { it.control.id }
            .distinctBy { controlPoint -> controlPoint.point?.coordinateKey() ?: controlPoint.control.id }
        val labeledPoints = buildList {
            start?.let { add(DesktopCourseRouteMapSourcePoint("S", it, DesktopCourseRouteMapPointType.Start)) }
            controlsToDisplay.forEach { controlPoint ->
                val point = controlPoint.point ?: return@forEach
                add(
                    DesktopCourseRouteMapSourcePoint(
                        labelFor(controlPoint),
                        point,
                        controlPoint.control.routeMapType()
                    )
                )
            }
            waypoints.forEach { waypoint ->
                add(
                    DesktopCourseRouteMapSourcePoint(
                        waypoint.label,
                        waypoint.toGeoPoint(),
                        DesktopCourseRouteMapPointType.Waypoint
                    )
                )
            }
            finish?.let { add(DesktopCourseRouteMapSourcePoint("F", it, DesktopCourseRouteMapPointType.Finish)) }
        }
        val routeIntermediateSources = routeIntermediateSources(
            routePoints = routePoints,
            routeControls = routeControls,
            waypoints = waypoints,
            labelFor = ::labelFor
        )
        val routeLabels = buildList {
            if (start != null) {
                add("S")
            }
            routeIntermediateSources
                .filterNot { it.type == DesktopCourseRouteMapPointType.Waypoint }
                .map { it.label }
                .forEach(::add)
            if (finish != null) {
                add("F")
            }
        }
        val routeSources = buildList {
            start?.let { add(DesktopCourseRouteMapSourcePoint("S", it, DesktopCourseRouteMapPointType.Start)) }
            addAll(routeIntermediateSources)
            finish?.let { add(DesktopCourseRouteMapSourcePoint("F", it, DesktopCourseRouteMapPointType.Finish)) }
        }
        val routePointIndexes = routeSources.mapNotNull { routeSource ->
            labeledPoints.indexOfFirst { labeledPoint ->
                labeledPoint.label == routeSource.label &&
                    labeledPoint.type == routeSource.type &&
                    labeledPoint.point.sameRouteStop(routeSource.point)
            }.takeUnless { it < 0 }
        }
        if (labeledPoints.size < 2) {
            return null
        }
        val routeLineSources = routePoints
            .takeIf { it.size >= 2 }
            ?.mapIndexed { index, point ->
                DesktopCourseRouteMapSourcePoint(
                    label = "Route point ${index + 1}",
                    point = point,
                    type = DesktopCourseRouteMapPointType.Waypoint
                )
            }
            .orEmpty()
        val projected = DesktopCourseRouteMapProjection.project(
            labeledPoints + routeLineSources,
            magneticDeclinationDegrees
        )
        val bounds = DesktopCourseRouteMapProjection.bounds(projected)
        val projectedPoints = projected.take(labeledPoints.size)
        val routeLine = projected
            .drop(labeledPoints.size)
            .map { projectedPoint ->
                DesktopCourseRouteMapLinePoint(
                    xFraction = bounds.xFraction(projectedPoint.xMeters),
                    yFraction = bounds.yFraction(projectedPoint.yMeters)
                )
            }
            .takeIf { it.size >= 2 }
            ?.let { points ->
                DesktopCourseRouteMapLine(
                    label = "",
                    points = points,
                    dashed = false
                )
            }
        return DesktopCourseRouteMap(
            title = title,
            points = projectedPoints.map { projected ->
                DesktopCourseRouteMapPoint(
                    label = projected.source.label,
                    xFraction = bounds.xFraction(projected.xMeters),
                    yFraction = bounds.yFraction(projected.yMeters),
                    type = projected.source.type
                )
            },
            routeLabels = routeLabels,
            routePointIndexes = routePointIndexes,
            lineStrings = listOfNotNull(routeLine),
            xRangeMeters = bounds.xRange,
            yRangeMeters = bounds.yRange,
            magneticDeclinationDegrees = magneticDeclinationDegrees,
            magneticDeclinationUsesExpiredModel = magneticDeclinationUsesExpiredModel
        )
    }

    private fun routeMapReferencePoint(
        route: List<CourseGeoPoint>,
        start: CourseGeoPoint?,
        finish: CourseGeoPoint?,
        controls: List<ControlAnalysisPoint>,
        courseObjects: List<ProtectedCourseObjectPoint>
    ): CourseGeoPoint? {
        val points = buildList {
            addAll(route)
            start?.let(::add)
            finish?.let(::add)
            controls.mapNotNull { it.point }.forEach(::add)
            courseObjects.map { it.toGeoPoint() }.forEach(::add)
        }
        if (points.isEmpty()) {
            return null
        }
        return CourseGeoPoint(
            latitude = points.map { it.latitude }.average(),
            longitude = points.map { it.longitude }.average()
        )
    }

    private fun routeIntermediateSources(
        routePoints: List<CourseGeoPoint>,
        routeControls: List<ControlAnalysisPoint>,
        waypoints: List<ProtectedCourseObjectPoint>,
        labelFor: (ControlAnalysisPoint) -> String
    ): List<DesktopCourseRouteMapSourcePoint> {
        val sources = routeControls.mapNotNull { controlPoint ->
            val point = controlPoint.point ?: return@mapNotNull null
            DesktopCourseRouteMapSourcePoint(labelFor(controlPoint), point, controlPoint.control.routeMapType())
        } + waypoints.map { waypoint ->
            DesktopCourseRouteMapSourcePoint(
                waypoint.label,
                waypoint.toGeoPoint(),
                DesktopCourseRouteMapPointType.Waypoint
            )
        }
        if (routePoints.isEmpty()) {
            return sources
        }
        return sources.sortedBy { source ->
            routePoints.indices.minByOrNull { index -> routePoints[index].distanceMetersTo(source.point) } ?: Int.MAX_VALUE
        }
    }

    private fun calculatedRouteStops(
        controls: List<ControlAnalysisPoint>,
        waypoints: List<MandatoryRouteWaypoint>,
        labelOverrides: Map<String, String> = emptyMap(),
        start: CourseGeoPoint? = null,
        finish: CourseGeoPoint? = null
    ): List<CalculatedRouteStop> {
        val controlsStops = controls.mapNotNull { controlPoint ->
            val point = controlPoint.point ?: return@mapNotNull null
            CalculatedRouteStop(
                label = labelOverrides[controlPoint.control.id] ?: controlPoint.control.analysisRouteLabel(),
                point = point,
                control = controlPoint.control,
                type = controlPoint.control.kmlExportPointType()
            )
        }
        if (waypoints.isEmpty() || start == null || finish == null) return controlsStops
        val endpoints = listOf(CalculatedRouteStop("S", start, null, DesktopCourseKmlExportPointType.START)) +
            controlsStops + CalculatedRouteStop("F", finish, null, DesktopCourseKmlExportPointType.FINISH)
        return buildList {
            endpoints.zipWithNext().forEachIndexed { index, (from, to) ->
                val legWaypoints = DesktopMandatoryCourseLegs.between(from.point, to.point, waypoints)
                legWaypoints.forEach { waypoint ->
                    add(CalculatedRouteStop(waypoint.label, waypoint.point, null, DesktopCourseKmlExportPointType.WAYPOINT))
                }
                if (index < endpoints.size - 2) add(to)
            }
        }
    }

    private fun segmentSeconds(
        start: CourseGeoPoint,
        end: CourseGeoPoint,
        speedModel: DesktopCourseSpeedModel,
        speedFactorOverride: Double? = null
    ): Double {
        val horizontal = max(1.0, start.distanceMetersTo(end))
        val climb = if (start.elevationMeters != null && end.elevationMeters != null) {
            max(0.0, requireNotNull(end.elevationMeters) - requireNotNull(start.elevationMeters))
        } else {
            0.0
        }
        // Do not also apply a separate gradient-speed model here. Effective length is the elevation
        // compensation: horizontal distance plus ten times positive climb, divided by format pace.
        // KML/KMZ SS values replace only the race-wide speed factor on the leg that follows the
        // annotated route object; they do not add a second elevation-gradient adjustment.
        val movementMeters = horizontal + 10.0 * climb
        return movementMeters / speedModel.speedMetersPerSecond(speedFactorOverride)
    }

    private fun DesktopCourseSpeedModel.speedMetersPerSecond(speedFactorOverride: Double?): Double {
        val factor = speedFactorOverride
            ?.takeIf { it.isFinite() }
            ?.coerceIn(0.01, 4.99)
            ?: compensationFactor
        return (formatSpeedMetersPerSecond * categorySpeedMultiplier * factor)
            .coerceAtLeast(MIN_EFFECTIVE_SPEED_MPS)
    }

    private fun controlServiceTiming(
        control: EventControl,
        arrivalSeconds: Double?,
        raceType: RaceType,
        slotOverride: RenumberingSlot?,
        labelOverride: String? = null
    ): ControlServiceTiming {
        if (!isClassicStyle(raceType) || control.type != ControlPointType.CONTROL) {
            return ControlServiceTiming.None
        }
        if (arrivalSeconds == null) return ControlServiceTiming.Unknown
        val slotIndex = slotOverride?.slotIndex ?: classicSlotIndex(control) ?: return ControlServiceTiming.Unknown
        val slotLabel = slotOverride?.slotLabel ?: classicSlotLabel(control)
        val roundedArrival = arrivalSeconds.roundToInt()
        val waitSeconds = waitSecondsForClassicSlot(slotIndex, roundedArrival)
        val findPunchSeconds = if (waitSeconds > 0) CLASSIC_CONTROL_FIND_PUNCH_SECONDS else 0
        // The competitor can reach the vicinity before a fox transmits, but the next leg starts
        // only after the fox is on the air and any post-wait Classic find/punch allowance is complete.
        // If the fox is already transmitting, assume the competitor runs straight to it and punches.
        return ControlServiceTiming(
            waitSeconds = waitSeconds,
            findPunchSeconds = findPunchSeconds,
            totalSeconds = waitSeconds + findPunchSeconds.toDouble(),
            waitRow = DesktopCourseWaitRow(
                controlId = control.id,
                controlLabel = labelOverride ?: control.publicDisplayLabel(),
                arrivalSeconds = roundedArrival,
                waitSeconds = waitSeconds,
                slotLabel = slotLabel
            )
        )
    }

    private fun isClassicStyle(raceType: RaceType): Boolean =
        raceType == RaceType.CLASSIC || raceType == RaceType.SHORT

    private fun waitSecondsForClassicSlot(slotIndex: Int, arrivalSeconds: Int): Int {
        val slotStart = slotIndex * CLASSIC_TRANSMIT_SLOT_SECONDS
        val phase = arrivalSeconds.floorMod(CLASSIC_TRANSMIT_CYCLE_SECONDS)
        return when {
            phase < slotStart -> slotStart - phase
            phase < slotStart + CLASSIC_TRANSMIT_SLOT_SECONDS -> 0
            else -> CLASSIC_TRANSMIT_CYCLE_SECONDS - phase + slotStart
        }
    }

    private fun classicSlotIndex(control: EventControl): Int? {
        listOfNotNull(control.publicLabel, control.label)
            .firstNotNullOfOrNull(::classicSlotIndexForLabel)
            ?.let { return it }
        return when (control.siCode) {
            in 31..35 -> control.siCode - 31
            in 41..45 -> control.siCode - 41
            else -> null
        }
    }

    private fun classicSlotLabel(control: EventControl): String? {
        classicSlotIndex(control) ?: return null
        return listOfNotNull(control.publicLabel, control.label)
            .firstOrNull { classicSlotIndexForLabel(it) != null }
    }

    private fun classicSlotIndexForLabel(label: String): Int? {
        val number = ControlRoleLabelRules.foxNumber(label)
            ?: label.filter(Char::isDigit).takeIf { it.isNotBlank() }?.toIntOrNull()
            ?: return null
        return when (number) {
            in 1..5 -> number - 1
            in 31..35 -> number - 31
            in 41..45 -> number - 41
            else -> null
        }
    }

    internal fun isSprintFastFox(control: EventControl): Boolean = with(control) {
        type == ControlPointType.CONTROL &&
            (
                siCode in 41..45 ||
                    DesktopCoursePointLabelClassifier.sprintFastFoxNumber(label) != null ||
                    DesktopCoursePointLabelClassifier.sprintFastFoxNumber(publicLabel.orEmpty()) != null
            )
    }

    private fun factorial(value: Int): Int =
        if (value <= 1) 1 else (2..value).fold(1) { acc, next -> acc * next }

    private fun waitRenumbering(
        providedControls: List<EventControl>,
        timingForSlots: (Map<String, RenumberingSlot>) -> RouteTimingAnalysis
    ): DesktopCourseWaitRenumbering? {
        val foxes = providedControls
            .filter { it.type == ControlPointType.CONTROL }
            .mapNotNull { control ->
                val slotIndex = classicSlotIndex(control) ?: return@mapNotNull null
                RenumberingFox(control, slotIndex, classicSlotLabel(control) ?: control.publicDisplayLabel())
            }
        if (foxes.size < 2 || foxes.size > MAX_PERMUTATION_CONTROLS) {
            return null
        }
        val currentTiming = timingForSlots(emptyMap())
        val currentTotal = currentTiming.waitTotalFor(foxes)
        val currentSlots = foxes.map { RenumberingSlot(it.currentSlotIndex, it.currentSlotLabel) }
        var bestTotal = currentTotal
        var bestSlots = currentSlots
        var bestTiming = currentTiming
        currentSlots.permutations().forEach { candidateSlots ->
            val slotOverrides = foxes.zip(candidateSlots).associate { (fox, slot) -> fox.control.id to slot }
            val timing = timingForSlots(slotOverrides)
            val total = timing.waitTotalFor(foxes)
            if (total < bestTotal) {
                bestTotal = total
                bestSlots = candidateSlots
                bestTiming = timing
            }
        }
        if (bestSlots.isEmpty()) {
            return null
        }
        return DesktopCourseWaitRenumbering(
            currentTotalWaitSeconds = currentTotal,
            bestTotalWaitSeconds = bestTotal,
            improvesWait = bestTotal < currentTotal,
            assignments = foxes.zip(bestSlots).map { (fox, slot) ->
                DesktopCourseWaitRenumberingAssignment(
                    controlId = fox.control.id,
                    controlLabel = fox.control.publicDisplayLabel(),
                    currentSlotLabel = fox.currentSlotLabel,
                    suggestedSlotLabel = slot.slotLabel
                )
            },
            suggestedWaitRows = bestTiming.waitRows
        )
    }

    private fun slotOverridesFromAssignments(
        controls: List<EventControl>,
        renumbering: DesktopCourseWaitRenumbering?
    ): Map<String, RenumberingSlot> {
        val assignmentById = renumbering?.takeIf { it.improvesWait }?.assignments.orEmpty().associateBy { it.controlId }
        return controls.mapNotNull { control ->
            val assignment = assignmentById[control.id] ?: return@mapNotNull null
            val slotIndex = classicSlotIndexForLabel(assignment.suggestedSlotLabel) ?: return@mapNotNull null
            control.id to RenumberingSlot(slotIndex, assignment.suggestedSlotLabel)
        }.toMap()
    }

    private fun RouteTimingAnalysis.waitTotalFor(foxes: List<RenumberingFox>): Int {
        val foxIds = foxes.map { it.control.id }.toSet()
        return waitRows
            .filter { it.controlId in foxIds }
            .sumOf { it.waitSeconds }
    }

    private fun routeRuleChecks(
        routeLabel: String,
        raceType: RaceType,
        categoryName: String,
        foxCount: Int,
        comparisonLengthMeters: Int?,
        measurementLabel: String,
        estimatedSeconds: Int?
    ): List<DesktopCourseGoodnessMetric> {
        val requirement = categoryRequirement(categoryName, raceType)
        val categoryKey = categoryRuleKey(categoryName)
        return buildList {
            if (requirement == null) {
                add(
                    DesktopCourseGoodnessMetric(
                        "$routeLabel USA category requirements",
                        "Unknown (category ${categoryKey ?: categoryName} is not in the cited USA rules table)",
                        DesktopCourseMetricStatus.Unknown
                    )
                )
            } else {
                if (categoryKey != null && !categoryNameContainsRuleKey(categoryName, categoryKey)) {
                    add(
                        DesktopCourseGoodnessMetric(
                            "$routeLabel USA category name",
                            "Using $categoryKey rules for category \"$categoryName\" (USA rules table names this category $categoryKey)",
                            DesktopCourseMetricStatus.Warning
                        )
                    )
                }
                add(
                    DesktopCourseGoodnessMetric(
                        "$routeLabel fox count",
                        "$foxCount foxes (required ${requirement.controlRangeText()} for ${categoryKey ?: categoryName})",
                        if (foxCount in requirement.minControls..requirement.maxControls) DesktopCourseMetricStatus.Good else DesktopCourseMetricStatus.Warning
                    )
                )
                when (raceType) {
                    RaceType.SPRINT -> add(
                        DesktopCourseGoodnessMetric(
                            "$routeLabel Sprint target time",
                            estimatedSeconds?.let { "${compactDurationText(it)} (target approximately ${compactDurationText(SPRINT_TARGET_SECONDS)})" }
                                ?: "Unknown (target approximately ${compactDurationText(SPRINT_TARGET_SECONDS)})",
                            when {
                                estimatedSeconds == null -> DesktopCourseMetricStatus.Unknown
                                DesktopCourseSpeedFactors.isWithinSprintTargetTime(estimatedSeconds.toDouble()) ->
                                    DesktopCourseMetricStatus.Good
                                else -> DesktopCourseMetricStatus.Warning
                            }
                        )
                    )
                    RaceType.CLASSIC, RaceType.SHORT, RaceType.FOXORING -> add(
                        DesktopCourseGoodnessMetric(
                            "$routeLabel course length",
                            comparisonLengthMeters?.let {
                                "${twoDecimals(it / 1000.0)} km $measurementLabel (required ${requirement.lengthRangeText()})"
                            } ?: "Unknown (required ${requirement.lengthRangeText()})",
                            when {
                                comparisonLengthMeters == null -> DesktopCourseMetricStatus.Unknown
                                comparisonLengthMeters in requirement.minLengthMeters..requirement.maxLengthMeters -> DesktopCourseMetricStatus.Good
                                else -> DesktopCourseMetricStatus.Warning
                            }
                        )
                    )
                    RaceType.ORIENTEERING -> Unit
                }
            }
        }
    }

    private fun coursePointRuleChecks(
        raceType: RaceType,
        categoryName: String,
        start: CourseGeoPoint?,
        foxes: List<ControlAnalysisPoint>,
        spectator: ControlAnalysisPoint?,
        beacon: ControlAnalysisPoint?
    ): List<DesktopCourseGoodnessMetric> {
        val spacing = spacingRuleSet(raceType, categoryName) ?: return emptyList()
        val startChecks = spacing.startCheckedPoints(foxes, beacon)
        val pairChecks = spacing.pairCheckedPoints(foxes, spectator, beacon)
        return listOf(
            spacingMetric(
                label = "${spacing.formatLabel} start exclusion zone",
                requiredMeters = spacing.startMinMeters,
                distances = startChecks.mapNotNull { point ->
                    val startPoint = start ?: return@mapNotNull null
                    point.label to startPoint.distanceMetersTo(point.point)
                }
            ),
            spacingMetric(
                label = "${spacing.formatLabel} minimum transmitter spacing",
                requiredMeters = spacing.pairMinMeters,
                distances = pairChecks.flatMapIndexed { index, first ->
                    pairChecks.drop(index + 1).map { second ->
                        "${first.label}-${second.label}" to first.point.distanceMetersTo(second.point)
                    }
                }
            )
        )
    }

    private fun spacingMetric(
        label: String,
        requiredMeters: Int,
        distances: List<Pair<String, Double>>
    ): DesktopCourseGoodnessMetric {
        if (distances.isEmpty()) {
            return DesktopCourseGoodnessMetric(label, "Unknown (required at least $requiredMeters m)", DesktopCourseMetricStatus.Unknown)
        }
        val shortest = distances.minBy { it.second }
        val status = if (shortest.second + 0.5 >= requiredMeters) DesktopCourseMetricStatus.Good else DesktopCourseMetricStatus.Warning
        val prefix = if (status == DesktopCourseMetricStatus.Good) "OK" else "Violation"
        val comparedItem = if (label.contains("transmitter", ignoreCase = true)) {
            "closest pair"
        } else if (label.contains("start exclusion zone", ignoreCase = true)) {
            "nearest transmitter"
        } else {
            "nearest checked point"
        }
        return DesktopCourseGoodnessMetric(
            label = label,
            value = "$prefix: $comparedItem ${shortest.first} ${shortest.second.roundToInt()} m (required at least $requiredMeters m)",
            status = status
        )
    }

    private fun categoryRequirement(categoryName: String, raceType: RaceType): CourseRuleRequirement? =
        EventCourseRuleCatalog.categoryRequirement(categoryName, raceType)

    private fun routeLengthRequirement(categoryName: String, raceType: RaceType): CourseRuleRequirement? =
        EventCourseRuleCatalog.routeLengthRequirement(categoryName, raceType)

    private fun RaceType.hasCourseAnalyzerClimbLimit(): Boolean =
        EventCourseRuleCatalog.hasClimbLimit(this)

    private fun spacingRuleSet(raceType: RaceType, categoryName: String): CourseSpacingRuleSet? =
        EventCourseRuleCatalog.spacingRuleSet(raceType, categoryName)

    private fun CourseSpacingRuleSet.startCheckedPoints(
        foxes: List<ControlAnalysisPoint>,
        beacon: ControlAnalysisPoint?
    ): List<LabeledCoursePoint> =
        buildList {
            foxes.mapNotNullTo(this) { it.labeledPoint() }
            if (includeBeaconInStartCheck) {
                beacon?.labeledPoint()?.let(::add)
            }
        }

    private fun CourseSpacingRuleSet.pairCheckedPoints(
        foxes: List<ControlAnalysisPoint>,
        spectator: ControlAnalysisPoint?,
        beacon: ControlAnalysisPoint?
    ): List<LabeledCoursePoint> =
        buildList {
            foxes.mapNotNullTo(this) { it.labeledPoint() }
            if (includeSpectatorInPairCheck) {
                spectator?.labeledPoint()?.let(::add)
            }
            if (includeBeaconInPairCheck) {
                beacon?.labeledPoint()?.let(::add)
            }
        }

    private fun ControlAnalysisPoint.labeledPoint(): LabeledCoursePoint? =
        point?.let { LabeledCoursePoint(control.analysisRouteLabel(), it) }

    private fun categoryRuleKey(categoryName: String): String? =
        EventCourseRuleCatalog.categoryRuleKey(categoryName)

    private fun speedModel(
        raceType: RaceType,
        categoryName: String,
        compensationFactor: Double
    ): DesktopCourseSpeedModel {
        val formatSpeed = when (raceType) {
            RaceType.SPRINT -> SPRINT_FLAT_SPEED_MPS
            RaceType.FOXORING -> FOXORING_FLAT_SPEED_MPS
            else -> CLASSIC_FLAT_SPEED_MPS
        }
        val categoryKey = categoryRuleKey(categoryName)
        val categoryMultiplier = CATEGORY_SPEED_FACTOR_TABLE.categoryMultiplier(categoryKey)
        val boundedFactor = compensationFactor
            .takeIf { it.isFinite() }
            ?.coerceIn(0.25, 2.0)
            ?: 1.0
        val effectiveSpeed = (formatSpeed * categoryMultiplier * boundedFactor)
            .coerceAtLeast(MIN_EFFECTIVE_SPEED_MPS)
        return DesktopCourseSpeedModel(
            formatSpeedMetersPerSecond = formatSpeed,
            categorySpeedMultiplier = categoryMultiplier,
            compensationFactor = boundedFactor,
            effectiveSpeedMetersPerSecond = effectiveSpeed,
            categoryModelLabel = categoryKey ?: "unmatched category",
            categoryFactorSourceLabel = CATEGORY_SPEED_FACTOR_TABLE.sourceLabel,
            categoryFactorExplanation = CATEGORY_SPEED_FACTOR_TABLE.explanation
        )
    }

    private fun categoryNameContainsRuleKey(categoryName: String, categoryKey: String): Boolean =
        Regex("""\b${Regex.escape(categoryKey)}\b""")
            .containsMatchIn(categoryName.uppercase())

    private fun goodnessMetrics(
        routeSource: DesktopCourseRouteSource,
        raceType: RaceType,
        categoryName: String,
        routeLengthMeters: Int?,
        climbMeters: Int?,
        calculatedRouteLengthMeters: Int?,
        calculatedRouteClimbMeters: Int?,
        importedComparisonLengthMeters: Int?,
        calculatedComparisonLengthMeters: Int?,
        effectiveLengthMeters: Int?,
        estimatedIdealSeconds: Int?,
        waitRows: List<DesktopCourseWaitRow>,
        waitRenumbering: DesktopCourseWaitRenumbering?,
        idealOrderMatches: Boolean?,
        practiceDirectionNote: String? = null
    ): List<DesktopCourseGoodnessMetric> {
        val targetSeconds = when (raceType) {
            RaceType.SPRINT -> SPRINT_TARGET_SECONDS
            RaceType.FOXORING -> FOXORING_TARGET_SECONDS
            else -> CLASSIC_TARGET_SECONDS
        }
        val lengthRequirement = categoryRequirement(categoryName, raceType)
            ?.takeIf { raceType == RaceType.CLASSIC || raceType == RaceType.SHORT || raceType == RaceType.FOXORING }
        return buildList {
            add(
                DesktopCourseGoodnessMetric(
                    "Calculated route agrees with ${routeSource.lowerRouteLabel} order",
                    idealOrderMatches?.let { if (it) "Yes" else "No" } ?: "Unknown",
                    when (idealOrderMatches) {
                        true -> DesktopCourseMetricStatus.Good
                        false -> DesktopCourseMetricStatus.Warning
                        null -> DesktopCourseMetricStatus.Unknown
                    }
                )
            )
            add(
                shortestRouteMetric(
                    label = "${routeSource.routeLabel} is shortest possible route",
                    routeLabel = "imported",
                    routeComparisonLengthMeters = importedComparisonLengthMeters,
                    shortestComparisonLengthMeters = calculatedComparisonLengthMeters,
                    practiceDirectionNote = practiceDirectionNote
                )
            )
            val calculatedClimbPercent = if (
                calculatedRouteLengthMeters != null &&
                calculatedRouteLengthMeters > 0 &&
                calculatedRouteClimbMeters != null
            ) {
                calculatedRouteClimbMeters.toDouble() / calculatedRouteLengthMeters.toDouble() * 100.0
            } else {
                null
            }
            val storedClimbPercent = if (routeLengthMeters != null && routeLengthMeters > 0 && climbMeters != null) {
                climbMeters.toDouble() / routeLengthMeters.toDouble() * 100.0
            } else {
                null
            }
            val climbMetric = if (idealOrderMatches == true && storedClimbPercent != null && routeLengthMeters != null && climbMeters != null) {
                Triple(storedClimbPercent, routeLengthMeters, climbMeters)
            } else if (calculatedClimbPercent != null && calculatedRouteLengthMeters != null && calculatedRouteClimbMeters != null) {
                Triple(calculatedClimbPercent, calculatedRouteLengthMeters, calculatedRouteClimbMeters)
            } else if (storedClimbPercent != null && routeLengthMeters != null && climbMeters != null) {
                Triple(storedClimbPercent, routeLengthMeters, climbMeters)
            } else {
                null
            }
            val appliesClimbLimit = raceType.hasCourseAnalyzerClimbLimit()
            add(
                DesktopCourseGoodnessMetric(
                    "Climb percent of horizontal length",
                    climbMetric?.let { (percent, lengthMeters, climbValueMeters) ->
                        val lengthKm = lengthMeters.toDouble() / 1000.0
                        val result = "$climbValueMeters m / ${twoDecimals(lengthKm)} km = ${oneDecimal(percent)}%"
                        if (appliesClimbLimit) "$result (limit 6.0%)" else result
                    } ?: if (appliesClimbLimit) "Unknown (limit 6.0%)" else "Unknown",
                    when {
                        climbMetric == null -> DesktopCourseMetricStatus.Unknown
                        appliesClimbLimit && climbMetric.first > 6.0 -> DesktopCourseMetricStatus.Warning
                        else -> DesktopCourseMetricStatus.Good
                    }
                )
            )
            add(
                DesktopCourseGoodnessMetric(
                    "Effective length",
                    effectiveLengthMeters?.let { effectiveLength ->
                        val measured = "${twoDecimals(effectiveLength / 1000.0)} km"
                        if (lengthRequirement == null) {
                            measured
                        } else {
                            "$measured (required ${lengthRequirement.lengthRangeText()})"
                        }
                    } ?: lengthRequirement?.let { "Unknown (required ${it.lengthRangeText()})" } ?: "Unknown",
                    when {
                        effectiveLengthMeters == null -> DesktopCourseMetricStatus.Unknown
                        lengthRequirement == null -> DesktopCourseMetricStatus.Good
                        effectiveLengthMeters in lengthRequirement.minLengthMeters..lengthRequirement.maxLengthMeters -> DesktopCourseMetricStatus.Good
                        else -> DesktopCourseMetricStatus.Warning
                    }
                )
            )
            val totalWait = waitRows.sumOf { it.waitSeconds }
            add(
                DesktopCourseGoodnessMetric(
                    "Total ideal-route wait time",
                    if (waitRows.isEmpty()) "Unknown" else compactDurationText(totalWait),
                    when {
                        waitRows.isEmpty() -> DesktopCourseMetricStatus.Unknown
                        totalWait == 0 -> DesktopCourseMetricStatus.Good
                        else -> DesktopCourseMetricStatus.Warning
                    }
                )
            )
            waitRenumbering
                ?.takeIf { it.improvesWait }
                ?.let { renumbering ->
                    add(
                        DesktopCourseGoodnessMetric(
                            "Total ideal-route wait time with renumbering",
                            compactDurationText(renumbering.bestTotalWaitSeconds),
                            if (renumbering.bestTotalWaitSeconds == 0) {
                                DesktopCourseMetricStatus.Good
                            } else {
                                DesktopCourseMetricStatus.Warning
                            }
                        )
                    )
                }
            add(
                DesktopCourseGoodnessMetric(
                    "Challenge vs target winning time",
                    estimatedIdealSeconds?.let {
                        "${compactDurationText(it)} / ${compactDurationText(targetSeconds)}"
                    } ?: "Unknown",
                    if (estimatedIdealSeconds == null) {
                        DesktopCourseMetricStatus.Unknown
                    } else if (
                        raceType == RaceType.SPRINT &&
                        DesktopCourseSpeedFactors.isWithinSprintTargetTime(estimatedIdealSeconds.toDouble())
                    ) {
                        DesktopCourseMetricStatus.Good
                    } else if (
                        raceType != RaceType.SPRINT &&
                        abs(estimatedIdealSeconds - targetSeconds) <= targetSeconds * 0.15
                    ) {
                        DesktopCourseMetricStatus.Good
                    } else {
                        DesktopCourseMetricStatus.Warning
                    }
                )
            )
            waitRenumbering
                ?.takeIf { it.improvesWait && estimatedIdealSeconds != null }
                ?.let { renumbering ->
                    val improvementSeconds = (renumbering.currentTotalWaitSeconds - renumbering.bestTotalWaitSeconds)
                        .coerceAtLeast(0)
                    val renumberedIdealSeconds = (requireNotNull(estimatedIdealSeconds) - improvementSeconds)
                        .coerceAtLeast(0)
                    add(
                        DesktopCourseGoodnessMetric(
                            "${routeSource.routeLabel} finish time with renumbering",
                            "${compactDurationText(renumberedIdealSeconds)} / ${compactDurationText(targetSeconds)}",
                            if (
                                raceType == RaceType.SPRINT &&
                                DesktopCourseSpeedFactors.isWithinSprintTargetTime(renumberedIdealSeconds.toDouble())
                            ) {
                                DesktopCourseMetricStatus.Good
                            } else if (
                                raceType != RaceType.SPRINT &&
                                abs(renumberedIdealSeconds - targetSeconds) <= targetSeconds * 0.15
                            ) {
                                DesktopCourseMetricStatus.Good
                            } else {
                                DesktopCourseMetricStatus.Warning
                            }
                        )
                    )
                }
        }
    }

    private fun shortestRouteMetric(
        label: String,
        routeLabel: String,
        routeComparisonLengthMeters: Int?,
        shortestComparisonLengthMeters: Int?,
        practiceDirectionNote: String? = null
    ): DesktopCourseGoodnessMetric =
        when {
            practiceDirectionNote != null -> DesktopCourseGoodnessMetric(
                label, "No: original direction retained by the Practice exception; a shorter reversed route was found.",
                DesktopCourseMetricStatus.Warning
            )
            routeComparisonLengthMeters == null || shortestComparisonLengthMeters == null ->
                DesktopCourseGoodnessMetric(
                    label,
                    "Unknown",
                    DesktopCourseMetricStatus.Unknown
                )
            routeComparisonLengthMeters <= shortestComparisonLengthMeters + 1 ->
                DesktopCourseGoodnessMetric(
                    label,
                    "Yes: $routeLabel ${twoDecimals(routeComparisonLengthMeters / 1000.0)} km; shortest ${twoDecimals(shortestComparisonLengthMeters / 1000.0)} km",
                    DesktopCourseMetricStatus.Good
                )
            else ->
                DesktopCourseGoodnessMetric(
                    label,
                    "No: $routeLabel ${twoDecimals(routeComparisonLengthMeters / 1000.0)} km; shortest ${twoDecimals(shortestComparisonLengthMeters / 1000.0)} km",
                    DesktopCourseMetricStatus.Warning
                )
        }

    private fun List<CourseGeoPoint>.straightLineMeters(): Double =
        DesktopCourseRouteMetricsCalculator.horizontalLengthMeters(this)

    private fun List<CourseGeoPoint>.analysisBoundingBoxOrNull(): DesktopVenueElevationBoundingBox? =
        takeIf { it.isNotEmpty() }?.let { points ->
            DesktopVenueElevationBoundingBox(
                minLatitude = points.minOf { it.latitude },
                maxLatitude = points.maxOf { it.latitude },
                minLongitude = points.minOf { it.longitude },
                maxLongitude = points.maxOf { it.longitude }
            )
        }

    private fun <T> List<T>.permutations(): Sequence<List<T>> =
        sequence {
            if (size <= 1) {
                yield(this@permutations)
            } else {
                for (index in indices) {
                    val item = this@permutations[index]
                    val rest = this@permutations.filterIndexed { restIndex, _ -> restIndex != index }
                    rest.permutations().forEach { yield(listOf(item) + it) }
                }
            }
        }

    private fun Int.floorMod(divisor: Int): Int =
        ((this % divisor) + divisor) % divisor

    private fun ProtectedCourseControlPoint.toGeoPoint(): CourseGeoPoint =
        CourseGeoPoint(latitude, longitude, elevationMeters)

    private fun ProtectedCourseObjectPoint.toGeoPoint(): CourseGeoPoint =
        CourseGeoPoint(latitude, longitude, elevationMeters)

    private fun EventControl.publicDisplayLabel(): String =
        publicLabel?.trim()?.takeIf { it.isNotEmpty() } ?: label

    private fun EventControl.analysisRouteLabel(): String =
        when (type) {
            ControlPointType.BEACON -> "B"
            ControlPointType.SEPARATOR -> publicDisplayLabel().takeIf { it.isNotBlank() } ?: "Spectator"
            else -> publicDisplayLabel()
        }

    private fun EventControl.kmlExportPointType(): DesktopCourseKmlExportPointType =
        when (type) {
            ControlPointType.BEACON -> DesktopCourseKmlExportPointType.BEACON
            ControlPointType.SEPARATOR -> DesktopCourseKmlExportPointType.SPECTATOR
            ControlPointType.CONTROL -> DesktopCourseKmlExportPointType.CONTROL
        }

    private fun EventControl.idealOrderToken(labelOverride: String?): String =
        quoteIdealOrderToken(labelOverride?.takeIf { it.isNotBlank() } ?: publicDisplayLabel())

    private fun quoteIdealOrderToken(token: String): String {
        val trimmedToken = token.trim()
        val needsQuoting = trimmedToken.any { it.isWhitespace() || it == ',' || it == ';' }
        if (!needsQuoting) {
            return trimmedToken
        }
        return when {
            '\'' !in trimmedToken -> "'$trimmedToken'"
            '"' !in trimmedToken -> "\"$trimmedToken\""
            else -> trimmedToken
        }
    }

    private fun EventControl.routeMapType(): DesktopCourseRouteMapPointType =
        when (type) {
            ControlPointType.CONTROL -> DesktopCourseRouteMapPointType.Control
            ControlPointType.BEACON -> DesktopCourseRouteMapPointType.Beacon
            ControlPointType.SEPARATOR -> DesktopCourseRouteMapPointType.Spectator
        }

    private fun protectedCoordinateLookup(courseInfo: ProtectedCourseInfo?): ProtectedCoordinateLookup {
        if (courseInfo == null) {
            return ProtectedCoordinateLookup(
                pointsByToken = emptyMap(),
                pointsByStableIdentity = emptyMap(),
                singleBeaconPoint = null,
                singleSpectatorPoint = null
            )
        }
        val typedPoints = buildList {
            courseInfo.controlPoints.forEach { controlPoint ->
                add(
                    ProtectedCoordinateCandidate(
                        label = controlPoint.label,
                        type = controlPoint.type.toProtectedCourseObjectType(),
                        stableIdentity = controlPoint.controlId.takeIf { courseInfo.usesAnalyzerSavedNumbering() }
                            ?.stableResultControlIdentity(controlPoint.type),
                        point = controlPoint.toGeoPoint()
                    )
                )
            }
            courseInfo.courseObjects
                .filter {
                    it.type == ProtectedCourseObjectType.CONTROL ||
                        it.type == ProtectedCourseObjectType.BEACON ||
                        it.type == ProtectedCourseObjectType.SPECTATOR
                }
                .forEach { courseObject ->
                    add(
                        ProtectedCoordinateCandidate(
                            label = courseObject.label,
                            type = courseObject.type,
                            stableIdentity = courseObject.type.controlPointTypeOrNull()?.let { controlType ->
                                courseObject.id.takeIf { courseInfo.usesAnalyzerSavedNumbering() }
                                    ?.stableResultControlIdentity(controlType)
                            },
                            point = courseObject.toGeoPoint()
                        )
                    )
                }
        }
        fun uniquePointsByToken(candidates: List<Pair<String, CourseGeoPoint>>): Map<String, CourseGeoPoint> =
            candidates
                .groupBy { it.first }
                .mapNotNull { (token, matches) ->
                    matches.map { it.second.coordinateKey() }.distinct().singleOrNull()?.let {
                        token to matches.first().second
                    }
                }
                .toMap()

        val aliasPointsByToken = uniquePointsByToken(
            typedPoints.flatMap { candidate ->
                candidate.label.expandedProtectedCoordinateTokens().map { token -> token to candidate.point }
            }
        )
        val exactPointsByToken = uniquePointsByToken(
            typedPoints.mapNotNull { candidate ->
                candidate.label.normalizedProtectedCoordinateToken()?.let { token -> token to candidate.point }
            }
        )
        // Foxoring legitimately uses paired labels such as 1 and 1F. Their expanded fox-number
        // aliases overlap, but their exact public labels still identify two different locations.
        // Keep broad alias matching for legacy imports while giving exact labels precedence.
        val pointsByToken = aliasPointsByToken + exactPointsByToken
        val pointsByStableIdentity = uniquePointsByToken(
            typedPoints.mapNotNull { candidate ->
                candidate.stableIdentity?.let { identity -> identity to candidate.point }
            }
        )
        return ProtectedCoordinateLookup(
            pointsByToken = pointsByToken,
            pointsByStableIdentity = pointsByStableIdentity,
            singleBeaconPoint = typedPoints.singleUniquePoint(ProtectedCourseObjectType.BEACON),
            singleSpectatorPoint = typedPoints.singleUniquePoint(ProtectedCourseObjectType.SPECTATOR)
        )
    }

    private fun protectedPointForControl(
        control: EventControl,
        protectedCoordinateLookup: ProtectedCoordinateLookup,
        controlIdentityMode: DesktopCourseControlIdentityMode =
            DesktopCourseControlIdentityMode.ANALYZER_SAVED_NUMBERING
    ): CourseGeoPoint? =
        if (controlIdentityMode == DesktopCourseControlIdentityMode.RESULT_CONTROLS) {
            control.id.stableResultControlIdentity(control.type)
                ?.let { identity -> protectedCoordinateLookup.pointsByStableIdentity[identity] }
        } else {
            null
        } ?: control.protectedCoordinateTokens()
            .firstNotNullOfOrNull { token -> protectedCoordinateLookup.pointsByToken[token] }
            ?: when (control.type) {
                ControlPointType.BEACON -> protectedCoordinateLookup.singleBeaconPoint
                ControlPointType.SEPARATOR -> protectedCoordinateLookup.singleSpectatorPoint
                ControlPointType.CONTROL -> null
            }

    private fun EventControl.protectedCoordinateTokens(): List<String> =
        buildList {
            publicLabel?.let(::add)
            add(label)
            add(siCode.toString())
            publicDisplayLabel().filter(Char::isDigit).takeIf { it.isNotBlank() }?.let(::add)
        }
            .flatMap { it.expandedProtectedCoordinateTokens() }
            .distinct()

    private fun String.expandedProtectedCoordinateTokens(): List<String> {
        val normalized = normalizedProtectedCoordinateToken() ?: return emptyList()
        val digits = normalized.filter(Char::isDigit).takeIf { it.isNotBlank() }
        val foxNumber = ControlRoleLabelRules.foxNumber(normalized)
        return buildList {
            add(normalized)
            foxNumber?.let { number ->
                add(number.toString())
                addAll(ControlRoleLabelRules.foxAliasTokens(number))
                when (number) {
                    in 1..5 -> {
                        add((30 + number).toString())
                        add((40 + number).toString())
                    }
                }
            }
            digits?.toIntOrNull()?.let { number ->
                add(number.toString())
                when (number) {
                    in 1..5 -> {
                        add((30 + number).toString())
                        add((40 + number).toString())
                    }
                    in 31..35 -> add((number - 30).toString())
                    in 41..45 -> add((number - 40).toString())
                }
            }
        }
            .mapNotNull { it.normalizedProtectedCoordinateToken() }
            .distinct()
    }

    private fun String.normalizedProtectedCoordinateToken(): String? {
        val trimmed = trim()
            .removeSurrounding("'")
            .removeSurrounding("\"")
            .trim()
        return trimmed
            .takeIf { it.isNotBlank() }
            ?.lowercase()
            ?.replace(Regex("\\s+"), " ")
    }

    private fun CourseGeoPoint.coordinateKey(): Pair<Int, Int> =
        (latitude * 10_000_000).roundToInt() to (longitude * 10_000_000).roundToInt()

    private fun List<ProtectedCoordinateCandidate>.singleUniquePoint(type: ProtectedCourseObjectType): CourseGeoPoint? {
        val matches = filter { it.type == type }
        val uniqueKeys = matches.map { it.point.coordinateKey() }.distinct()
        return uniqueKeys.singleOrNull()?.let { matches.first().point }
    }

    private fun ControlPointType.toProtectedCourseObjectType(): ProtectedCourseObjectType =
        when (this) {
            ControlPointType.CONTROL -> ProtectedCourseObjectType.CONTROL
            ControlPointType.BEACON -> ProtectedCourseObjectType.BEACON
            ControlPointType.SEPARATOR -> ProtectedCourseObjectType.SPECTATOR
        }

    private fun ProtectedCourseObjectType.controlPointTypeOrNull(): ControlPointType? =
        when (this) {
            ProtectedCourseObjectType.CONTROL -> ControlPointType.CONTROL
            ProtectedCourseObjectType.BEACON -> ControlPointType.BEACON
            ProtectedCourseObjectType.SPECTATOR -> ControlPointType.SEPARATOR
            ProtectedCourseObjectType.START,
            ProtectedCourseObjectType.FINISH,
            ProtectedCourseObjectType.WAYPOINT -> null
        }

    private fun oneDecimal(value: Double): String =
        (value * 10.0).roundToInt().let { "${it / 10}.${abs(it % 10)}" }

    private fun twoDecimals(value: Double): String =
        (value * 100.0).roundToInt().let { "${it / 100}.${(abs(it % 100)).toString().padStart(2, '0')}" }

    private fun compactDurationText(value: Int): String {
        val sign = if (value < 0) "-" else ""
        val absoluteSeconds = abs(value)
        val hours = absoluteSeconds / 3600
        val minutes = (absoluteSeconds % 3600) / 60
        val seconds = absoluteSeconds % 60
        return if (hours == 0) {
            "$sign$minutes:${seconds.toString().padStart(2, '0')}"
        } else {
            "$sign$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        }
    }
}

private data class ProtectedCoordinateLookup(
    val pointsByToken: Map<String, CourseGeoPoint>,
    val pointsByStableIdentity: Map<String, CourseGeoPoint>,
    val singleBeaconPoint: CourseGeoPoint?,
    val singleSpectatorPoint: CourseGeoPoint?
)

private data class ProtectedCoordinateCandidate(
    val label: String,
    val type: ProtectedCourseObjectType,
    val stableIdentity: String?,
    val point: CourseGeoPoint
)

private data class ControlAnalysisPoint(
    val control: EventControl,
    val point: CourseGeoPoint?
)

private data class CalculatedRouteStop(
    val label: String,
    val point: CourseGeoPoint,
    val control: EventControl?,
    val type: DesktopCourseKmlExportPointType?
)

private data class RouteStop(
    val label: String,
    val point: CourseGeoPoint,
    val routeIndex: Int,
    val control: EventControl?,
    val speedFactorOverride: Double?
)

private data class CourseLegSpeedFactors(
    val startSpeedFactor: Double? = null,
    val controlSpeedFactorsById: Map<String, Double> = emptyMap()
) {
    fun forControl(control: EventControl?): Double? =
        control?.let { controlSpeedFactorsById[it.id] }

    companion object {
        val Empty = CourseLegSpeedFactors()
    }
}

private data class RouteTimingAnalysis(
    val legRows: List<DesktopCourseLegRow>,
    val waitRows: List<DesktopCourseWaitRow>,
    val arrivalSecondsByControlId: Map<String, Int>,
    val totalSeconds: Double?
) {
    companion object {
        val Empty = RouteTimingAnalysis(
            legRows = emptyList(),
            waitRows = emptyList(),
            arrivalSecondsByControlId = emptyMap(),
            totalSeconds = null
        )
    }
}

private data class ControlServiceTiming(
    val waitSeconds: Int?,
    val findPunchSeconds: Int?,
    val totalSeconds: Double?,
    val waitRow: DesktopCourseWaitRow?
) {
    companion object {
        val None = ControlServiceTiming(0, 0, 0.0, null)
        val Unknown = ControlServiceTiming(null, null, null, null)
    }
}

private data class RouteAnalysis(
    val comparisonLengthMeters: Double,
    val measurementLabel: String,
    val routeLengthMeters: Double,
    val straightLineMeters: Double?,
    val climbMeters: Double?,
    val effectiveLengthMeters: Double?,
    val estimatedSeconds: Double?,
    val routePoints: List<CourseGeoPoint>,
    val elevationProfile: List<DesktopCourseElevationProfilePoint>,
    val arrivalSecondsByControlId: Map<String, Int>
)

private data class RouteMapSourcePoint(
    val label: String,
    val point: CourseGeoPoint,
    val type: DesktopCourseRouteMapPointType
)

private data class ProjectedRouteMapPoint(
    val source: RouteMapSourcePoint,
    val xMeters: Double,
    val yMeters: Double
)

private data class CalculatedRoute(
    val controls: List<ControlAnalysisPoint>,
    val distanceMeters: Double,
    val routeCount: Int,
    val calculationNote: String? = null,
    val practiceDirectionNote: String? = null
)

private data class LabeledCoursePoint(
    val label: String,
    val point: CourseGeoPoint
)

private data class RenumberingFox(
    val control: EventControl,
    val currentSlotIndex: Int,
    val currentSlotLabel: String
)

private data class RenumberingSlot(
    val slotIndex: Int,
    val slotLabel: String
)
