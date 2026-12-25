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

package org.openardf.radiooracle.shared

import org.openardf.radiooracle.backend.shared.forNativeResultExport
import org.openardf.radiooracle.shared.files.IofXmlImports
import org.openardf.radiooracle.shared.event.EventProjectFactory
import org.openardf.radiooracle.shared.event.EventProjectEditor
import junit.framework.TestCase.assertEquals
import org.openardf.radiooracle.backend.room.entity.Alias
import org.openardf.radiooracle.backend.room.entity.Category
import org.openardf.radiooracle.backend.room.entity.Competitor
import org.openardf.radiooracle.backend.room.entity.ControlPoint
import org.openardf.radiooracle.backend.room.entity.Punch
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.backend.room.entity.Result
import org.openardf.radiooracle.backend.room.entity.embeddeds.AliasPunch
import org.openardf.radiooracle.backend.room.entity.embeddeds.CategoryData
import org.openardf.radiooracle.backend.room.entity.embeddeds.CompetitorCategory
import org.openardf.radiooracle.backend.room.entity.embeddeds.CompetitorData
import org.openardf.radiooracle.backend.room.entity.embeddeds.RaceData
import org.openardf.radiooracle.backend.room.entity.embeddeds.ReadoutData
import org.openardf.radiooracle.backend.room.entity.embeddeds.ResultData
import org.openardf.radiooracle.backend.room.enums.ControlPointType
import org.openardf.radiooracle.backend.room.enums.PunchStatus
import org.openardf.radiooracle.backend.room.enums.RaceBand
import org.openardf.radiooracle.backend.room.enums.RaceLevel
import org.openardf.radiooracle.backend.room.enums.RaceType
import org.openardf.radiooracle.backend.room.enums.ResultStatus
import org.openardf.radiooracle.backend.room.enums.SIRecordType
import org.openardf.radiooracle.backend.shared.toEventRaceData
import org.openardf.radiooracle.backend.shared.toRoomRaceData
import org.openardf.radiooracle.backend.shared.toSharedReadoutDisplayState
import org.openardf.radiooracle.backend.sportident.SITime
import org.openardf.radiooracle.shared.event.EventCategory
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventControl
import org.openardf.radiooracle.shared.event.EventControlPoint
import org.openardf.radiooracle.shared.event.EventRace
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.backend.shared.toEventCategory
import org.openardf.radiooracle.backend.shared.toRoomCategory
import org.openardf.radiooracle.backend.shared.toEventResult
import org.openardf.radiooracle.backend.shared.toRoomResult
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.ScoreBreakdown
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

class EventModelMappersTest {
    @Test
    fun scoredCoursesAndNetScoresRoundTripInRoomModels() {
        val course = Category("Score").toEventCategory().copy(format = CourseFormat.SCORE_O, scoreValues = mapOf(31 to 20))
        val result = Result().toEventResult().copy(score = ScoreBreakdown(20, 10, 10))
        // Reopening a Race File must not silently turn it into a prescribed course.
        assertEquals(course.format, course.toRoomCategory().toEventCategory().format)
        assertEquals(course.scoreValues, course.toRoomCategory().toEventCategory().scoreValues)
        assertEquals(result.score, result.toRoomResult().toEventResult().score)
    }

    @Test
    fun mapsRoomRaceDataToSharedEventRaceData() {
        val raceId = uuid("00000000-0000-0000-0000-000000000001")
        val categoryId = uuid("00000000-0000-0000-0000-000000000002")
        val competitorId = uuid("00000000-0000-0000-0000-000000000003")
        val resultId = uuid("00000000-0000-0000-0000-000000000004")
        val punchId = uuid("00000000-0000-0000-0000-000000000005")

        val race = Race(
            id = raceId,
            name = "Test Race",
            omitMispunchesFromResults = true,
            apiKey = "api-key",
            startDateTime = LocalDateTime.of(2026, 5, 30, 10, 0),
            raceType = RaceType.CLASSIC,
            raceLevel = RaceLevel.PRACTICE,
            raceBand = RaceBand.M80,
            timeLimit = Duration.ofHours(2)
        )
        val category = Category(
            id = categoryId,
            raceId = raceId,
            name = "M21",
            isMan = true,
            maxAge = null,
            length = 5_000,
            climb = 100,
            order = 1,
            differentProperties = true,
            raceType = RaceType.SPRINT,
            categoryBand = RaceBand.M2,
            timeLimit = Duration.ofMinutes(45),
            controlPointsString = "31 32"
        )
        val controlPoint = ControlPoint(
            id = uuid("00000000-0000-0000-0000-000000000006"),
            categoryId = categoryId,
            siCode = 31,
            type = ControlPointType.CONTROL,
            order = 1
        )
        val competitor = Competitor(
            id = competitorId,
            raceId = raceId,
            categoryId = categoryId,
            firstName = "Pavel",
            lastName = "Kolsky",
            club = "OK",
            index = "OK001",
            isMan = true,
            birthYear = 1980,
            siNumber = 123456,
            siRent = false,
            startNumber = 42,
            drawnRelativeStartTime = Duration.ofMinutes(10),
            bibNumber = "B-42",
            corridor = "East2"
        )
        val alias = Alias(
            id = uuid("00000000-0000-0000-0000-000000000007"),
            raceId = raceId,
            siCode = 31,
            name = "F1"
        )
        val result = Result(
            id = resultId,
            raceId = raceId,
            competitorId = competitorId,
            siNumber = 123456,
            cardType = 5,
            checkTime = SITime(LocalTime.of(9, 30)),
            startTime = SITime(LocalTime.of(10, 0)),
            finishTime = SITime(LocalTime.of(10, 45)),
            readoutTime = LocalDateTime.of(2026, 5, 30, 10, 46),
            automaticStatus = true,
            resultStatus = ResultStatus.OK,
            points = 2,
            runTime = Duration.ofMinutes(45),
            modified = false,
            sent = true
        )
        result.place = 1
        val punch = Punch(
            id = punchId,
            raceId = raceId,
            resultId = resultId,
            cardNumber = 123456,
            siCode = 31,
            siTime = SITime(LocalTime.of(10, 15)),
            origSiTime = SITime(LocalTime.of(10, 15)),
            punchType = SIRecordType.CONTROL,
            order = 1,
            punchStatus = PunchStatus.VALID,
            split = Duration.ofMinutes(15)
        )

        val raceData = RaceData(
            race = race,
            categories = listOf(CategoryData(category, listOf(controlPoint), listOf(competitor))),
            aliases = listOf(alias),
            competitorData = listOf(
                CompetitorData(
                    CompetitorCategory(competitor, category),
                    ReadoutData(result, listOf(AliasPunch(punch, alias)))
                )
            ),
            unmatchedReadoutData = emptyList()
        )

        // Android's TXT/HTML and JSON writers must see the same accumulated split as the portable exporters.
        val row = raceData.competitorData.single()
        val recorded = requireNotNull(row.readoutData)
        val outside = punch.copy(id = UUID.randomUUID(), siCode = 45, order = 0, split = Duration.ofMinutes(2))
        val native = raceData.copy(competitorData = listOf(row.copy(
            readoutData = recorded.copy(punches = listOf(AliasPunch(outside, null)) + recorded.punches))))
        val filtered = native.forNativeResultExport(true).competitorData.single().readoutData!!
        assertEquals(31, filtered.punches.single().punch.siCode)
        assertEquals(Duration.ofMinutes(17), filtered.punches.single().punch.split)
        assertEquals(1, filtered.result.place)
        assertEquals(2, native.forNativeResultExport(false).competitorData.single().readoutData!!.punches.size)

        val shared = raceData.toEventRaceData()

        assertEquals(raceId.toString(), shared.race.id)
        assertEquals("2026-05-30T10:00", shared.race.startDateTimeIso)
        assertEquals(true, shared.race.omitMispunchesFromResults)
        assertEquals(7_200L, shared.race.timeLimitSeconds)
        assertEquals(false, shared.categories.single().category.differentProperties)
        assertEquals(null, shared.categories.single().category.raceType)
        assertEquals(null, shared.categories.single().category.raceBand)
        assertEquals(null, shared.categories.single().category.timeLimitSeconds)
        assertEquals("OK001", shared.competitorData.single().competitorCategory.competitor.index)
        assertEquals("B-42", shared.competitorData.single().competitorCategory.competitor.bibNumber)
        assertEquals("East2", shared.competitorData.single().competitorCategory.competitor.corridor)
        assertEquals(600L, shared.competitorData.single().competitorCategory.competitor.drawnStartTimeSeconds)
        assertEquals(900L, shared.competitorData.single().readoutData!!.punches.single().punch.splitSeconds)
        assertEquals("F1", shared.competitorData.single().readoutData!!.punches.single().alias!!.name)
        assertEquals(1, shared.competitorData.single().readoutData!!.result.place)
        assertEquals("F1", shared.controls.single().label)
        assertEquals(shared.controls.single().id, shared.categories.single().controlPoints.single().controlId)
        assertEquals(listOf(shared.controls.single().id), shared.categories.single().publicControlIds)

        val room = shared.toRoomRaceData()
        assertEquals(raceId, room.race.id)
        assertEquals(true, room.race.omitMispunchesFromResults)
        assertEquals(Duration.ofHours(2), room.race.timeLimit)
        assertEquals(null, room.categories.single().category.timeLimit)
        assertEquals("M21,1,99,5000,100,1,,,", room.categories.single().category.toCSVString())
        assertEquals("31", room.categories.single().controlPoints.single().toCsvString())
        assertEquals("123456,31,\"10:15:00,0,0\"", room.competitorData.single().readoutData!!.punches.single().punch.toCsvString())
        assertEquals(
            "123456,09:30:00,10:00:00,10:45:00,1,31,10:15:00",
            ResultData(
                result = room.competitorData.single().readoutData!!.result,
                punches = room.competitorData.single().readoutData!!.punches,
                competitorCategory = room.competitorData.single().competitorCategory
            ).toReadoutCSVString()
        )
        assertEquals(Duration.ofMinutes(10), room.competitorData.single().competitorCategory.competitor.drawnRelativeStartTime)
        assertEquals("B-42", room.competitorData.single().competitorCategory.competitor.bibNumber)
        assertEquals("East2", room.competitorData.single().competitorCategory.competitor.corridor)
        assertEquals(Duration.ofMinutes(15), room.competitorData.single().readoutData!!.punches.single().punch.split)
        assertEquals(1, room.competitorData.single().readoutData!!.result.place)
        assertEquals(listOf("F1"), room.aliases.map { it.name })
    }

    @Test
    fun mapsPortableControlModelToAndroidRoomData() {
        val projectRaceData = EventRaceData(
            race = EventRace(
                id = "desktop-smoke-race",
                name = "Desktop Smoke Race",
                apiKey = "",
                startDateTimeIso = "2026-05-31T10:00",
                raceType = RaceType.CLASSIC,
                raceLevel = RaceLevel.PRACTICE,
                raceBand = RaceBand.M80,
                timeLimitSeconds = 7_200
            ),
            categories = listOf(
                EventCategoryData(
                    category = EventCategory(
                        id = "category-m21",
                        raceId = "desktop-smoke-race",
                        name = "M21",
                        isMan = true,
                        maxAge = null,
                        lengthMeters = 5_000,
                        climbMeters = 100,
                        order = 1,
                        differentProperties = false,
                        raceType = null,
                        raceBand = null,
                        timeLimitSeconds = null,
                        controlPointsString = "",
                        encryptedIdealOrder = "encrypted-order",
                        encryptedCourseInfo = "encrypted-course",
                        idealOrder = "S 1 2 F",
                        courseInfo = ProtectedCourseInfo()
                    ),
                    controlPoints = listOf(
                        EventControlPoint(
                            id = "category-m21-control-1",
                            categoryId = "category-m21",
                            siCode = 0,
                            type = ControlPointType.CONTROL,
                            order = 1,
                            controlId = "control-fox1-31-control"
                        )
                    ),
                    competitors = emptyList(),
                    publicControlIds = listOf("control-fox1-31-control")
                )
            ),
            aliases = emptyList(),
            competitorData = emptyList(),
            unmatchedReadoutData = emptyList(),
            controls = listOf(
                EventControl(
                    id = "control-fox1-31-control",
                    raceId = "desktop-smoke-race",
                    label = "161",
                    siCode = 31,
                    type = ControlPointType.CONTROL,
                    publicLabel = "FOX 1"
                )
            )
        )

        val room = projectRaceData.toRoomRaceData()

        assertEquals("Desktop Smoke Race", room.race.name)
        assertEquals("M21", room.categories.single().category.name)
        assertEquals("31", room.categories.single().category.controlPointsString)
        assertEquals("encrypted-order", room.categories.single().category.encryptedIdealOrder)
        assertEquals("encrypted-course", room.categories.single().category.encryptedCourseInfo)
        assertEquals("S 1 2 F", room.categories.single().category.idealOrder)
        assertEquals(false, room.categories.single().category.courseInfo.isNullOrBlank())
        assertEquals(31, room.categories.single().controlPoints.single().siCode)
        assertEquals(ControlPointType.CONTROL, room.categories.single().controlPoints.single().type)
        assertEquals(listOf("FOX 1"), room.aliases.map { it.name })
        assertEquals(listOf(31), room.aliases.map { it.siCode })
        val roundTripCategory = room.toEventRaceData().categories.single().category
        assertEquals("encrypted-order", roundTripCategory.encryptedIdealOrder)
        assertEquals("encrypted-course", roundTripCategory.encryptedCourseInfo)
        assertEquals("S 1 2 F", roundTripCategory.idealOrder)
        assertEquals(0, roundTripCategory.courseInfo?.controlPoints?.size)
        assertEquals(0, roundTripCategory.courseInfo?.route?.size)
    }

    @Test
    fun preservesOrienteeringVisitIdsAndAnyOrderSectionsThroughRoom() {
        val base = EventProjectFactory.createEmptyProject("race", "Foot-O", "2026-05-31T10:00")
        val project = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val xml = """<CourseData iofVersion="3.0"><Event><Name>Foot-O</Name></Event><RaceCourseData>
            <Course><Name>Blue</Name><CourseControl><Control>80</Control></CourseControl>
            <CourseControl randomOrder="true"><Control>31</Control></CourseControl>
            <CourseControl randomOrder="true"><Control>45</Control></CourseControl>
            <CourseControl><Control>80</Control></CourseControl></Course>
            <ClassCourseAssignment><ClassName>Blue</ClassName><CourseName>Blue</CourseName></ClassCourseAssignment>
            </RaceCourseData></CourseData>"""
        val preview = IofXmlImports.courseData(xml, project.raceData.race).parsedData
        val imported = EventProjectEditor.importIofCourseData(project, preview).projectFile
        val room = imported.raceData.toRoomRaceData()
        val visits = room.categories.single().controlPoints
        assertEquals(4, visits.map { it.id }.distinct().size)
        assertEquals(listOf(80, 31, 45, 80), visits.map { it.siCode })
        val recovered = room.toEventRaceData().categories.single().controlPoints.sortedBy { it.order }
        assertEquals(listOf(false, true, true, false), recovered.map { it.randomOrder })
        assertEquals(recovered.first().controlId, recovered.last().controlId)
    }

    @Test
    fun mapsSprintPublicControlsToTraditionalAndroidOrder() {
        val projectRaceData = EventRaceData(
            race = EventRace(
                id = "sprint-race",
                name = "Sprint Race",
                apiKey = "",
                startDateTimeIso = "2026-05-31T10:00",
                raceType = RaceType.SPRINT,
                raceLevel = RaceLevel.PRACTICE,
                raceBand = RaceBand.M80,
                timeLimitSeconds = 3_600
            ),
            categories = listOf(
                EventCategoryData(
                    category = EventCategory(
                        id = "category-m21",
                        raceId = "sprint-race",
                        name = "M21",
                        isMan = true,
                        maxAge = null,
                        lengthMeters = 0,
                        climbMeters = 0,
                        order = 1,
                        differentProperties = false,
                        raceType = null,
                        raceBand = null,
                        timeLimitSeconds = null,
                        controlPointsString = "137 161 171 162 172 136B"
                    ),
                    controlPoints = listOf(
                        sprintControlPoint("point-s", "control-s", 137, 1),
                        sprintControlPoint("point-1f", "control-1f", 171, 2),
                        sprintControlPoint("point-1", "control-1", 161, 3),
                        sprintControlPoint("point-2f", "control-2f", 172, 4),
                        sprintControlPoint("point-2", "control-2", 162, 5),
                        sprintControlPoint("point-b", "control-b", 136, 6, ControlPointType.BEACON)
                    ),
                    competitors = emptyList(),
                    publicControlIds = listOf("control-s", "control-1", "control-2", "control-1f", "control-2f", "control-b")
                )
            ),
            aliases = emptyList(),
            competitorData = emptyList(),
            unmatchedReadoutData = emptyList(),
            controls = listOf(
                sprintControl("control-s", 137, "S"),
                sprintControl("control-1", 161, "1"),
                sprintControl("control-2", 162, "2"),
                sprintControl("control-1f", 171, "1F"),
                sprintControl("control-2f", 172, "2F"),
                sprintControl("control-b", 136, "B", ControlPointType.BEACON)
            )
        )

        val category = projectRaceData.toRoomRaceData().categories.single()

        assertEquals(listOf(161, 162, 137, 171, 172, 136), category.controlPoints.map { it.siCode })
        assertEquals(listOf(1, 2, 3, 4, 5, 6), category.controlPoints.map { it.order })
        assertEquals("161 162 137 171 172 136B", category.category.controlPointsString)
    }

    @Test
    fun mapsStandardCategoryGenderFromNameWhenStoredFlagIsStale() {
        val projectRaceData = EventRaceData(
            race = EventRace(
                id = "stale-gender-race",
                name = "Stale Gender Race",
                apiKey = "",
                startDateTimeIso = "2026-05-31T10:00",
                raceType = RaceType.CLASSIC,
                raceLevel = RaceLevel.PRACTICE,
                raceBand = RaceBand.M80,
                timeLimitSeconds = 7_200
            ),
            categories = listOf(
                EventCategoryData(
                    category = EventCategory(
                        id = "category-m60",
                        raceId = "stale-gender-race",
                        name = "M60",
                        isMan = false,
                        maxAge = null,
                        lengthMeters = 0,
                        climbMeters = 0,
                        order = 1,
                        differentProperties = false,
                        raceType = null,
                        raceBand = null,
                        timeLimitSeconds = null,
                        controlPointsString = ""
                    ),
                    controlPoints = emptyList(),
                    competitors = emptyList()
                ),
                EventCategoryData(
                    category = EventCategory(
                        id = "category-w21",
                        raceId = "stale-gender-race",
                        name = "W21",
                        isMan = true,
                        maxAge = null,
                        lengthMeters = 0,
                        climbMeters = 0,
                        order = 2,
                        differentProperties = false,
                        raceType = null,
                        raceBand = null,
                        timeLimitSeconds = null,
                        controlPointsString = ""
                    ),
                    controlPoints = emptyList(),
                    competitors = emptyList()
                )
            ),
            aliases = emptyList(),
            competitorData = emptyList(),
            unmatchedReadoutData = emptyList(),
            controls = emptyList()
        )

        val categoriesByName = projectRaceData.toRoomRaceData()
            .categories
            .associate { it.category.name to it.category.isMan }

        assertEquals(true, categoriesByName["M60"])
        assertEquals(false, categoriesByName["W21"])
    }

    @Test
    fun roomCompetitorNameHelpersUseSharedFormatting() {
        val competitor = Competitor(
            id = uuid("00000000-0000-0000-0000-000000000011"),
            raceId = uuid("00000000-0000-0000-0000-000000000001"),
            categoryId = null,
            firstName = "Pavel",
            lastName = "Kolsky",
            club = "OK",
            index = "OK001",
            isMan = true,
            birthYear = null,
            siNumber = null,
            siRent = false,
            startNumber = 42,
            drawnRelativeStartTime = null
        )

        assertEquals("KOLSKY Pavel", competitor.getFullName())
        assertEquals("KOLSKY Pavel (42)", competitor.getNameWithStartNumber())
        assertEquals(",42,Pavel,Kolsky,M21,0,,OK,OK001,,0,,,SWL,,,,", competitor.toSimpleCsvString("M21"))
        assertEquals(
            "42,Kolsky,Pavel,M21,,,OK001,,OK,,",
            competitor.toStartCsvString("M21", LocalDateTime.of(2026, 5, 30, 10, 0))
        )
    }

    @Test
    fun roomResultDataUsesSharedReadoutDisplayState() {
        val raceId = uuid("00000000-0000-0000-0000-000000000001")
        val resultId = uuid("00000000-0000-0000-0000-000000000004")
        val result = Result(
            id = resultId,
            raceId = raceId,
            competitorId = null,
            siNumber = 123456,
            cardType = 10,
            checkTime = null,
            startTime = SITime(LocalTime.of(10, 0)),
            finishTime = SITime(LocalTime.of(9, 59)),
            readoutTime = LocalDateTime.of(2026, 5, 30, 10, 46),
            automaticStatus = true,
            resultStatus = ResultStatus.OK,
            points = 1,
            runTime = Duration.ZERO,
            modified = false,
            sent = false
        )
        val punch = Punch(
            id = uuid("00000000-0000-0000-0000-000000000005"),
            raceId = raceId,
            resultId = resultId,
            cardNumber = 123456,
            siCode = 31,
            siTime = SITime(LocalTime.of(10, 1)),
            origSiTime = SITime(LocalTime.of(10, 1)),
            punchType = SIRecordType.CONTROL,
            order = 1,
            punchStatus = PunchStatus.UNKNOWN,
            split = Duration.ZERO
        )

        val state = ResultData(
            result = result,
            punches = listOf(AliasPunch(punch, alias = null)),
            competitorCategory = null
        ).toSharedReadoutDisplayState()

        assertEquals(true, state.blocksScoreAndRunTime)
        assertEquals(true, state.hasWarning)
        assertEquals("ERR", state.blockedRunTimeStatusCode)
        assertEquals("Finish time is before control punch 1 and Start SI Time.", state.issueExplanation)
    }

    @Test
    fun roomResultDataKeepsFullFinishBeforeControlsExplanation() {
        val raceId = uuid("00000000-0000-0000-0000-000000000001")
        val resultId = uuid("00000000-0000-0000-0000-000000000004")
        val result = Result(
            id = resultId,
            raceId = raceId,
            competitorId = null,
            siNumber = 123456,
            cardType = 10,
            checkTime = null,
            startTime = SITime(LocalTime.of(10, 0)),
            finishTime = SITime(LocalTime.of(9, 59)),
            readoutTime = LocalDateTime.of(2026, 5, 30, 10, 46),
            automaticStatus = true,
            resultStatus = ResultStatus.OK,
            points = 9,
            runTime = Duration.ZERO,
            modified = false,
            sent = false
        )
        val punches = (1..9).map { order ->
            AliasPunch(
                Punch(
                    id = uuid("00000000-0000-0000-0000-00000000010$order"),
                    raceId = raceId,
                    resultId = resultId,
                    cardNumber = 123456,
                    siCode = 30 + order,
                    siTime = SITime(LocalTime.of(10, order)),
                    origSiTime = SITime(LocalTime.of(10, order)),
                    punchType = SIRecordType.CONTROL,
                    order = order,
                    punchStatus = PunchStatus.UNKNOWN,
                    split = Duration.ZERO
                ),
                alias = null
            )
        }.reversed()

        val state = ResultData(
            result = result,
            punches = punches,
            competitorCategory = null
        ).toSharedReadoutDisplayState()

        assertEquals(
            "Finish time is before control punches 1-9 and Start SI Time.",
            state.issueExplanation
        )
    }

    private fun uuid(value: String): UUID = UUID.fromString(value)

    private fun sprintControlPoint(
        id: String,
        controlId: String,
        siCode: Int,
        order: Int,
        type: ControlPointType = ControlPointType.CONTROL
    ): EventControlPoint =
        EventControlPoint(
            id = id,
            categoryId = "category-m21",
            siCode = siCode,
            type = type,
            order = order,
            controlId = controlId
        )

    private fun sprintControl(
        id: String,
        siCode: Int,
        publicLabel: String,
        type: ControlPointType = ControlPointType.CONTROL
    ): EventControl =
        EventControl(
            id = id,
            raceId = "sprint-race",
            label = publicLabel,
            siCode = siCode,
            type = type,
            publicLabel = publicLabel
        )
}
