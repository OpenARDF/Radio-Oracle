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

package org.openardf.radiooracle.shared.event

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.PunchStatus
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.domain.ResultStatus
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.sportident.SportIdentReadoutTiming

/** Portable race metadata used by shared services and non-Android clients. */
@Serializable
data class EventRace(
    val id: String,
    val name: String,
    val apiKey: String,
    val startDateTimeIso: String,
    val raceType: RaceType,
    val raceLevel: RaceLevel,
    val raceBand: RaceBand,
    val timeLimitSeconds: Long,
    val courseAnalyzerSpeedCompensationFactor: Double = 1.0,
    val combinedNationalRegionalAwards: Boolean = false,
    /** Older Race Files export every recorded punch unless the operator opts in. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val omitMispunchesFromResults: Boolean = false
)

/**
 * Portable category definition.
 *
 * The category race-setting fields are retained for backward compatibility with older Android
 * databases, CSV files, and Race Files. Current Radio-Oracle behavior treats the Race File
 * settings as authoritative: categories do not override race type, band, or time limit.
 */
@Serializable
data class EventCategory(
    val id: String,
    val raceId: String,
    val name: String,
    val isMan: Boolean,
    val maxAge: Int?,
    val lengthMeters: Int,
    val climbMeters: Int,
    val order: Int,
    val differentProperties: Boolean,
    val raceType: RaceType?,
    val raceBand: RaceBand?,
    val timeLimitSeconds: Long?,
    @Deprecated("Use EventCategoryData.controlPoints plus EventRaceData.controls.")
    val controlPointsString: String,
    val encryptedIdealOrder: String? = null,
    val encryptedCourseInfo: String? = null,
    /** Plaintext course order used whenever this Race File is not Race Password protected. */
    val idealOrder: String? = null,
    /** Plaintext route details used whenever this Race File is not Race Password protected. */
    val courseInfo: ProtectedCourseInfo? = null,
    // Older Race Files have only isMan. Omit the new flag unless explicitly Open.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val isOpen: Boolean = false,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val format: CourseFormat? = null,
    // IOF control values belong to a course. Two courses can price the same station differently.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val scoreValues: Map<Int, Int> = emptyMap(),
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val scoreRules: ScoreRules? = null
) {
    val gender: CategoryGender
        get() = CategoryGender.fromFlags(isMan, isOpen)

    /** Only an explicit course format can override the race family. Legacy overrides stay ignored. */
    fun effectiveRaceType(race: EventRace): RaceType =
        format?.family ?: race.raceType

    /** Returns the event frequency band; legacy category-specific band is ignored. */
    fun effectiveRaceBand(race: EventRace): RaceBand =
        race.raceBand

    /** Only an explicit Score-O course can select its own duration. */
    fun effectiveTimeLimitSeconds(race: EventRace): Long =
        if (format == CourseFormat.SCORE_O) scoreRules?.limitSeconds ?: race.timeLimitSeconds else race.timeLimitSeconds

    fun scoringStart(race: EventRace, recorded: Long?, firstObservation: Long? = null): Long? {
        if (format != CourseFormat.SCORE_O || scoreRules?.massStart != true) return recorded
        val clock = raceStartSecondsOfDay(race.startDateTimeIso) ?: return null
        return SportIdentReadoutTiming.scheduledStart(clock, recorded ?: firstObservation)
    }
}

/**
 * Route-derived course data that may be stored as plaintext or password protected.
 *
 * KML/KMZ files may live outside the Race File, but their ideal order and route geometry are
 * sensitive before competition day. A Race File can store the payload as readable
 * EventCategory.courseInfo data or, after the user enables Race Password protection, as
 * EventCategory.encryptedCourseInfo. Inactive imported routes use the same fields in
 * EventRaceData.courseMappings; public category length/climb fields may mirror calculated metrics.
 */
@Serializable
data class ProtectedCourseInfo(
    val idealOrder: String = "",
    val lengthMeters: Int? = null,
    val climbMeters: Int? = null,
    val sourceName: String = "",
    val sourceSha256: String = "",
    val sampledPointCount: Int = 0,
    val route: List<ProtectedCourseRoutePoint> = emptyList(),
    val controlPoints: List<ProtectedCourseControlPoint> = emptyList(),
    val courseObjects: List<ProtectedCourseObjectPoint> = emptyList(),
    /** Field labels before Course Analyzer renumbering, keyed by immutable geometry control ID. */
    val resultControlLabelsById: Map<String, String> = emptyMap(),
    /** Explicit reviewed field bindings; older course payloads have no applied revision. */
    val appliedBindings: AppliedCourseBindings? = null,
    /** Original IOF horizontal distances, attached to endpoints independently of the chosen order. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val suppliedLegLengths: List<ProtectedCourseLegLength> = emptyList()
)

@Serializable
data class ProtectedCourseLegLength(
    val fromId: String,
    val toId: String,
    val lengthMeters: Double,
    /** Destination index disambiguates repeated traversals with different declared distances. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val visitIndex: Int? = null
)

@Serializable
data class ProtectedCourseRoutePoint(
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double? = null
)

@Serializable
data class ProtectedCourseControlPoint(
    val controlId: String,
    val label: String,
    val latitude: Double,
    val longitude: Double,
    val type: ControlPointType = ControlPointType.CONTROL,
    val elevationMeters: Double? = null,
    val speedFactor: Double? = null,
    val description: String? = null
)

@Serializable
data class ProtectedCourseObjectPoint(
    val id: String,
    val label: String,
    val type: ProtectedCourseObjectType,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double? = null,
    val speedFactor: Double? = null,
    val description: String? = null
)

@Serializable
enum class ProtectedCourseObjectType {
    START,
    FINISH,
    CONTROL,
    BEACON,
    SPECTATOR,
    WAYPOINT
}

fun ProtectedCourseInfo.effectiveLengthMeters(): Int? {
    val length = lengthMeters ?: return null
    val climb = climbMeters ?: return null
    return length + 10 * climb
}

/** Portable control-point definition for a category course. */
@Serializable
data class EventControlPoint(
    val id: String,
    val categoryId: String,
    @Deprecated("Use controlId and resolve through EventRaceData.controls.")
    val siCode: Int,
    @Deprecated("Use controlId and resolve through EventRaceData.controls.")
    val type: ControlPointType,
    val order: Int,
    val controlId: String = "",
    /** Consecutive marked visits form one IOF any-order section. Older race files are ordered. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val randomOrder: Boolean = false
)

/** Race-level logical control backed by a physical SportIdent code. */
@Serializable
data class EventControl(
    val id: String,
    val raceId: String,
    val label: String,
    val siCode: Int,
    val type: ControlPointType,
    val scored: Boolean = type.defaultScored(),
    @Deprecated("Use scored; legacy mandatory had inverted and previously unenforced semantics.")
    val mandatory: Boolean = false,
    val publicLabel: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val notes: String? = null
)

/** Default radio-o scoring role for a logical control. */
fun ControlPointType.defaultScored(): Boolean =
    this == ControlPointType.CONTROL

/** Portable display alias for a SportIdent control code. */
@Serializable
data class EventAlias(
    val id: String,
    val raceId: String,
    val siCode: Int,
    val name: String
)

/** Portable competitor record independent of Android Room persistence. */
@Serializable
data class EventCompetitor(
    val id: String,
    val raceId: String,
    val categoryId: String?,
    val firstName: String,
    val lastName: String,
    val club: String,
    val index: String,
    val isMan: Boolean,
    val birthYear: Int?,
    val siNumber: Int?,
    val siRent: Boolean,
    val startNumber: Int? = null,
    val drawnStartTimeSeconds: Long?,
    val preferredStartGroup: Int? = null,
    val bibNumber: String = "",
    val corridor: String = "",
    val callSign: String = "SWL",
    val email: String = "",
    val cellPhone: String = "",
    val usaChampEligible: Boolean? = null,
    val region2ChampEligible: Boolean? = null,
    // Link this race entry without overloading the IOF Person ID or storing access credentials.
    val registrationLink: RegistrationLink? = null
) {
    init {
        require(preferredStartGroup == null || preferredStartGroup in 1..3) {
            "Preferred start group must be 1, 2, or 3."
        }
        require(CompetitorCorridorRules.isValid(corridor)) {
            CompetitorCorridorRules.ERROR_MESSAGE
        }
    }

    /** Formats the competitor name in the app's existing LASTNAME Firstname style. */
    fun fullName(): String = "${lastName.uppercase()} $firstName"

    /** Formats the competitor name with the assigned start number appended when starts have been assigned. */
    fun nameWithStartNumber(): String =
        startNumber?.let { "${fullName()} ($it)" } ?: fullName()
}

/** Validation and normalization rules for optional start-corridor assignments. */
object CompetitorCorridorRules {
    const val MAX_LENGTH = 30
    const val ERROR_MESSAGE = "Corridor must contain only letters and numbers and be at most 30 characters."

    fun normalized(value: String): String = value.trim().also { normalized ->
        require(isValid(normalized)) { ERROR_MESSAGE }
    }

    fun isValid(value: String): Boolean =
        value.length <= MAX_LENGTH && value.all(Char::isLetterOrDigit)
}

/** Portable raw punch record, with SportIdent times represented as absolute seconds. */
@Serializable
data class EventPunch(
    val id: String,
    val raceId: String,
    val resultId: String?,
    val cardNumber: Int?,
    val siCode: Int,
    val siTimeSeconds: Long,
    val originalSiTimeSeconds: Long,
    val punchType: SIRecordType,
    val order: Int,
    val punchStatus: PunchStatus,
    val splitSeconds: Long
)

/** Portable result/readout summary for a competitor or unmatched SI card. */
@Serializable
data class EventResult(
    val id: String,
    val raceId: String,
    val competitorId: String?,
    val siNumber: Int?,
    val cardType: Byte,
    val checkTimeSeconds: Long?,
    val startTimeSeconds: Long?,
    val finishTimeSeconds: Long?,
    val readoutDateTimeIso: String,
    val automaticStatus: Boolean,
    val resultStatus: ResultStatus,
    val points: Int,
    val runTimeSeconds: Long,
    val modified: Boolean,
    val sent: Boolean,
    val cardName: String? = null,
    val place: Int = 0,
    val categoryId: String? = null,
    // Preserve score components separately from the integer ranking key.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val score: ScoreBreakdown? = null,
    // Zero is an unplaced external result. Null selects local placement.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sourcePosition: Int? = null
) {
    // The local ranking key is always numeric, but a ResultList may omit the net entirely.
    val reportedPoints: Int? get() = if (score == null) points else score.net
}

/** Portable punch plus optional alias resolved for display. */
@Serializable
data class EventAliasPunch(
    val punch: EventPunch,
    val alias: EventAlias?
)

/** Portable readout data: result summary plus all recorded punches. */
@Serializable
data class EventReadoutData(
    val result: EventResult,
    val punches: List<EventAliasPunch>
)

/** A Score-O start punch can display a scheduled time while retaining the actual card start. */
internal fun EventReadoutData.recordedStartSeconds(): Long? =
    if (result.score == null) result.startTimeSeconds else
        punches.firstOrNull { it.punch.punchType == SIRecordType.START }?.punch?.originalSiTimeSeconds
            ?: result.startTimeSeconds

/** Portable category aggregate containing course and category competitors. */
@Serializable
data class EventCategoryData(
    val category: EventCategory,
    val controlPoints: List<EventControlPoint>,
    val competitors: List<EventCompetitor>,
    val publicControlIds: List<String> = emptyList()
)

/** Includes legacy storage so compatibility data is not mistaken for an empty course. */
@Suppress("DEPRECATION")
fun EventCategoryData.hasCourseData(): Boolean =
    controlPoints.isNotEmpty() ||
        publicControlIds.isNotEmpty() ||
        category.controlPointsString.isNotBlank() ||
        category.lengthMeters != 0 ||
        category.climbMeters != 0 ||
        category.encryptedIdealOrder?.isNotBlank() == true ||
        category.encryptedCourseInfo?.isNotBlank() == true ||
        category.idealOrder?.isNotBlank() == true ||
        category.courseInfo != null

/** Portable competitor plus optional category aggregate used by result lists. */
@Serializable
data class EventCompetitorCategory(
    val competitor: EventCompetitor,
    val category: EventCategory?
) {
    /** A course assignment from a card or operator must preserve the competitor's personal data. */
    fun withCategory(selected: EventCategory?): EventCompetitorCategory =
        copy(competitor = competitor.copy(categoryId = selected?.id), category = selected)
}

/** Portable competitor aggregate with optional readout data. */
@Serializable
data class EventCompetitorData(
    val competitorCategory: EventCompetitorCategory,
    val readoutData: EventReadoutData?
)

/** Portable complete race aggregate used for project import/export and desktop workflows. */
@Serializable
data class EventRaceData(
    val race: EventRace,
    val categories: List<EventCategoryData>,
    val aliases: List<EventAlias>,
    /** One row per result (or an empty registration); repeated competitor IDs refer to the same person. */
    val competitorData: List<EventCompetitorData>,
    val unmatchedReadoutData: List<EventReadoutData>,
    val controls: List<EventControl> = emptyList(),
    val startDrawSettings: StartDrawSettings? = null,
    val courseMappings: List<EventCategoryData> = emptyList(),
    /** Candidate course edits; results and race exports use the applied fields above. */
    val courseDraft: EventCourseDraft? = null
)

/**
 * Returns category ids that are associated with competitors for operational
 * race surfaces. Course-only categories, such as categories created from KML/KMZ
 * before competitors are imported, are intentionally omitted.
 */
fun EventRaceData.associatedCategoryIds(includeResultCategoryIds: Boolean = true): Set<String> =
    competitorData
        .flatMap { data ->
            buildList {
                data.competitorCategory.category?.id?.let(::add)
                data.competitorCategory.competitor.categoryId?.let(::add)
                if (includeResultCategoryIds) {
                    data.readoutData?.result?.categoryId?.let(::add)
                }
            }
        }
        .toSet()

/**
 * Returns categories that should participate in race operations, start/result
 * exports, and live displays. Setup/course editors should continue to use the
 * raw category list so imported course-only categories remain editable.
 */
fun EventRaceData.competitionCategories(includeResultCategoryIds: Boolean = true): List<EventCategoryData> {
    val categoryIds = associatedCategoryIds(includeResultCategoryIds)
    return categories.filter { it.category.id in categoryIds }
}

/** Returns only categories with a current readout/result, in canonical results display order. */
fun EventRaceData.resultCategories(): List<EventCategoryData> {
    val categoryIds = competitorData.mapNotNull { data ->
        val result = data.readoutData?.result ?: return@mapNotNull null
        result.categoryId
            ?: data.competitorCategory.category?.id
            ?: data.competitorCategory.competitor.categoryId
    }.toSet()
    return categories
        .filter { it.category.id in categoryIds }
        .sortedWith(EventCategorySort.byDisplayName)
}
