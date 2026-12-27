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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.openardf.radiooracle.shared.printing.FinishTicketRenderer
import org.openardf.radiooracle.shared.files.FinalResultJsonExports
import org.openardf.radiooracle.shared.files.HtmlResultExports
import org.openardf.radiooracle.shared.files.SplitResultExports
import org.openardf.radiooracle.shared.files.SplitResultPdfExports
import org.openardf.radiooracle.shared.domain.PunchStatus
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.domain.ResultStatus
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.event.EventAliasPunch
import org.openardf.radiooracle.shared.event.EventCategory
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventCompetitor
import org.openardf.radiooracle.shared.event.EventCompetitorCategory
import org.openardf.radiooracle.shared.event.EventCompetitorData
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.EventPunch
import org.openardf.radiooracle.shared.event.EventRace
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.EventReadoutData
import org.openardf.radiooracle.shared.event.EventResult
import org.openardf.radiooracle.shared.event.ProtectedCourseControlPoint
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.ProtectedCourseRoutePoint
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.event.EventControl
import org.openardf.radiooracle.shared.event.EventControlPoint
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectPoint
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectType
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.EventProjectEditor
import org.openardf.radiooracle.shared.event.ScoreBreakdown
import org.openardf.radiooracle.shared.files.IOF_COURSE_DATA_SOURCE_PREFIX
import org.openardf.radiooracle.shared.files.IofXmlImports
import org.openardf.radiooracle.shared.files.ResultReportExports
import org.openardf.radiooracle.shared.files.IofXmlSchemaResource
import org.openardf.radiooracle.shared.event.courseDistanceMeters
import org.openardf.radiooracle.shared.event.effectiveLengthMeters
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PublicResultsSupportTest {
    @Test
    fun publicFilesExcludePrivateFieldsAndRegistrationsWithoutResults() {
        val base = raceData(RaceLevel.NATIONAL, true)
        val row = base.competitorData.single()
        val entrant = row.competitorCategory.competitor.copy(
            index = "privatePerson", birthYear = 1983, email = "private@example.org",
            cellPhone = "555-0109", callSign = "PRIVATE99", usaChampEligible = true
        )
        val waiting = entrant.copy(id = "waiting", firstName = "PendingName", bibNumber = "102")
        val race = base.copy(
            competitorData = listOf(
                row.copy(competitorCategory = row.competitorCategory.copy(competitor = entrant)),
                row.copy(competitorCategory = row.competitorCategory.copy(competitor = waiting), readoutData = null)
            ),
            categories = listOf(base.categories.single().copy(competitors = listOf(entrant, waiting)))
        )
        val files = renderForWeb(race).files
        // Check every copy, including downloads with no link in the visible standings.
        val privateValues = listOf("privatePerson", "1983", "private@example.org", "555-0109",
            "PRIVATE99", "123456", "pendingname", "si_number", "competitor_id", "person_id", "usa_champ_eligible")
        files.forEach { (path, bytes) ->
            val text = bytes.decodeToString()
            privateValues.forEach { value -> assertFalse(text.contains(value, ignoreCase = true), "$path exposed $value") }
        }
        assertTrue(files.getValue("downloads/iof-result-list.xml").decodeToString().contains("Alice"))
        assertTrue(FinalResultJsonExports.results(race).contains(entrant.email))
        assertTrue(FinalResultJsonExports.results(race).contains("PendingName"))
        assertFalse(PublicResultsPublicationRules.review(race, PublicResultsPublicationStatus.OFFICIAL).isReady)
        val empty = renderForWeb(raceData(RaceLevel.PRACTICE, false)).files
        assertFalse(empty.values.any { it.decodeToString().contains("Alice") })
        assertFalse(empty.keys.any { it.startsWith("downloads/") })
    }

    @Test
    fun publicPracticeFilesDoNotExposeTheCardInAnAutomaticName() {
        val base = raceData(RaceLevel.PRACTICE, true)
        val row = base.competitorData.single()
        val entry = row.competitorCategory
        val runner = entry.competitor.copy(firstName = "SI 123456", lastName = "Practice")
        val race = base.copy(competitorData = listOf(row.copy(competitorCategory = entry.copy(competitor = runner))),
            categories = listOf(base.categories.single().copy(competitors = listOf(runner))))
        val files = renderForWeb(race).files
        files.forEach { (path, bytes) ->
            assertFalse(bytes.decodeToString().contains("123456"), "Card number published in $path")
        }
        assertTrue(files.getValue("downloads/iof-result-list.xml").decodeToString().contains("Practice"))
        assertEquals("SI 123456", race.competitorData.single().competitorCategory.competitor.firstName)
    }

    @Test
    fun unknownNetNeverBecomesZeroInAwardsOrLegacyPublicDownloads() {
        val event = raceData(RaceLevel.NATIONAL, true)
        val row = event.competitorData.single()
        val entry = row.competitorCategory
        val readout = requireNotNull(row.readoutData)
        fun render(net: Int?) = renderForWeb(event.copy(competitorData = listOf(row.copy(
            competitorCategory = entry.copy(competitor = entry.competitor.copy(usaChampEligible = true)),
            readoutData = readout.copy(result = readout.result.copy(points = 0, score = ScoreBreakdown(10, null, net),
                sourcePosition = 1))))))
        val unknown = render(null)
        val zero = render(0)
        assertEquals("", unknown.publication.awards.usaAwards.single().winners.single().points)
        assertEquals("0", zero.publication.awards.usaAwards.single().winners.single().points)
        for (file in listOf("downloads/live-results.json", "downloads/final-results.json")) {
            assertFalse("punch_count" in unknown.files.getValue(file).decodeToString())
            assertTrue("\"punch_count\": 0" in zero.files.getValue(file).decodeToString())
        }
    }

    @Test
    fun publicReportsOmitPrivateColumnsButOrganizerCopiesRetainThem() {
        val race = raceData(RaceLevel.NATIONAL, true)
        val files = renderForWeb(race).files
        val csv = files.getValue("downloads/split-results.csv").decodeToString()
        assertFalse(csv.contains("Person ID") || csv.contains(",SI,"))
        assertTrue(csv.contains("SI Code")) // Station codes are public, personal chip numbers are not.
        assertFalse(files.getValue("downloads/printable-results.html").decodeToString().contains("Person ID"))
        assertFalse(files.getValue("downloads/split-results.pdf").decodeToString().contains("(SI)"))
        assertTrue(HtmlResultExports.results(race).contains("Person ID"))
        assertTrue(SplitResultExports.csv(race).contains("123456"))
        assertTrue(SplitResultPdfExports.pdf(race).decodeToString().contains("123456"))
    }

    @Test
    fun pdfPrivacyCheckDistinguishesCardHeadersFromPublicNames() {
        val source = raceData(RaceLevel.NATIONAL, true)
        val row = source.competitorData.single()
        val runner = row.competitorCategory.competitor.copy(club = "SI")
        val race = source.copy(
            race = source.race.copy(name = "SI"),
            categories = listOf(source.categories.single().copy(competitors = listOf(runner))),
            competitorData = listOf(row.copy(competitorCategory = row.competitorCategory.copy(competitor = runner)))
        )
        fun checkPdf(bytes: ByteArray) {
            val pdf = CloudflarePagesAsset("downloads/split-results.pdf", bytes, "application/pdf")
            PublicResultsPrivacy.requireSafeUpload(CloudflarePagesSite(listOf(pdf)),
                CloudflarePagesPublishRequest("fixture", "main", "test-account", "test-token"))
        }
        val publicPdf = renderForWeb(race).files.getValue("downloads/split-results.pdf")
        assertTrue("(SI) Tj" in publicPdf.decodeToString())
        assertFailsWith<IllegalArgumentException> { checkPdf(SplitResultPdfExports.pdf(race)) }
        checkPdf(publicPdf)
    }

    @Test
    fun elevationFollowsTheUnlockedCourseOnlyAndNeverInventsMissingHeights() {
        val race = raceData(RaceLevel.PRACTICE, true)
        val points = listOf(0.0, 0.001, 0.002, 0.003).mapIndexed { i, lon ->
            ProtectedCourseRoutePoint(0.0, lon, listOf(10.0, 30.0, 20.0, 25.0)[i])
        }
        fun render(route: List<ProtectedCourseRoutePoint>, include: Boolean = true) =
            PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(EventProjectFile(raceData = race),
                mapOf("category" to ProtectedCourseInfo(route = route, sourceName = "private_dem.tif")),
                includeCourseDiagrams = include), "2026-07-27T12:00:00Z", "test").files
        val files = render(points)
        val chart = files.filterKeys { it.endsWith("-elevation.svg") }
        assertEquals(1, chart.size)
        val svg = chart.values.single().decodeToString()
        assertTrue("Elevation (m)" in svg && "Distance (m)" in svg && "334" in svg && "30" in svg)
        assertFalse("private_dem" in svg || "0.001" in svg)
        assertTrue(chart.keys.single() in files.getValue("index.html").decodeToString())
        assertTrue(chart.keys.single() in files.getValue("data/public-results.json").decodeToString())
        assertTrue("<svg" in files.getValue("downloads/printable-results.html").decodeToString())
        assertTrue("Elevation profile" in files.getValue("downloads/split-results.pdf").decodeToString())
        val hidden = render(points, false)
        assertTrue(hidden.keys.none { "elevation" in it })
        assertTrue(hidden.values.none { "Elevation profile" in it.decodeToString() })
        for (missing in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE)) {
            val incomplete = render(points.mapIndexed { i, pt -> if (i == 2) pt.copy(elevationMeters = missing) else pt })
            assertTrue("Elevation profile unavailable" in incomplete.getValue("index.html").decodeToString())
            assertTrue(incomplete.keys.none { "elevation" in it })
        }
        assertTrue(render(points.map { it.copy(elevationMeters = 0.0) }).keys.any { "elevation" in it })
    }

    @Test
    fun expandedRadioSplitsUseCompactTimesAndPreserveDownloadPrecision() {
        val race = raceData(RaceLevel.PRACTICE, true)
        val files = renderForWeb(race).files
        val page = files.getValue("index.html").decodeToString()
        assertTrue(page.contains("<caption>Splits for RUNNER Alice</caption>"))
        assertTrue(page.contains("Leg time</th>") && page.contains(">10:00</td>"))
        assertTrue(files.getValue("data/public-results.json").decodeToString().contains("\"legTime\": \"00:10:00\""))
    }

    @Test
    fun searchablePagesIncludeReadableStandingsAndPluginPublication() {
        val race = raceData(RaceLevel.PRACTICE, true)
        val rendered = renderForWeb(race.copy(race = race.race.copy(name = "<Test & Race>")))
        val files = rendered.files
        val page = files.getValue("index.html").decodeToString()
        assertTrue(page.contains("Filter results") && page.contains("Clear filter"))
        assertTrue(page.contains("&lt;Test &amp; Race&gt;"))
        assertTrue(page.contains("RUNNER Alice") && page.contains("Leg place"))
        assertTrue(page.contains("aria-controls=") && page.contains("Published results"))
        assertTrue(files.containsKey("assets/site.js") && files.containsKey("assets/site.css"))
        val publication = Json.parseToJsonElement(files.getValue("data/public-results.json").decodeToString()).jsonObject
        assertEquals("<Test & Race>", publication.getValue("event").jsonObject.getValue("name").jsonPrimitive.content)
        val category = publication.getValue("categories").jsonArray.single().jsonObject
        val result = category.getValue("results").jsonArray.single().jsonObject
        assertEquals("RUNNER Alice", result.getValue("competitor").jsonPrimitive.content)
        assertEquals("Start", result.getValue("splits").jsonArray.first().jsonObject.getValue("from").jsonPrimitive.content)
        val series = PublicResultsSiteRenderer.renderSeries("id", "Weekend", listOf(rendered), "2026-07-27T12:00:00Z")
        val seriesPage = series.files.getValue("index.html").decodeToString()
        assertTrue(seriesPage.contains("RUNNER Alice") && seriesPage.contains("Clear filter"))
        assertTrue(seriesPage.contains("../${rendered.path}/downloads/split-results.pdf"))
    }

    private fun visits(type: RaceType, codes: List<Int>, vararg times: List<Long>): EventRaceData {
        val base = raceData(RaceLevel.PRACTICE, true)
        val controls = codes.distinct().map { code ->
            val beacon = code == 99
            EventControl("c$code", "race", if (beacon) "M" else "$code", code,
                if (beacon) ControlPointType.BEACON else ControlPointType.CONTROL)
        }
        val category = base.categories.single().copy(controlPoints = codes.mapIndexed { i, code ->
            EventControlPoint("v$i", "category", code, controls.single { it.siCode == code }.type, i + 1, "c$code")
        })
        val rows = times.mapIndexed { i, legs ->
            val row = base.competitorData.single()
            val person = row.competitorCategory.competitor.copy(id = "p$i", firstName = "Test$i", bibNumber = "$i")
            val result = readout().result.copy(id = "r$i", competitorId = person.id, runTimeSeconds = legs.sum(),
                finishTimeSeconds = 36000 + legs.sum(), points = codes.size)
            val punches = legs.mapIndexed { j, seconds ->
                val pu = readout().punches.single().punch
                EventAliasPunch(pu.copy(id = "p$i-$j", order = j + 1, resultId = result.id, splitSeconds = seconds,
                    siCode = codes.getOrNull(j) ?: 0, siTimeSeconds = 36000 + legs.take(j + 1).sum(),
                    punchType = if (j == codes.size) SIRecordType.FINISH else SIRecordType.CONTROL), null)
            }
            EventCompetitorData(EventCompetitorCategory(person, category.category), EventReadoutData(result, punches))
        }
        return base.copy(race = base.race.copy(raceType = type), controls = controls,
            categories = listOf(category.copy(competitors = rows.map { it.competitorCategory.competitor })), competitorData = rows)
    }

    @Test
    fun fixedVisitsCompareByOccurrenceAndIncludeFinish() {
        val race = visits(RaceType.ORIENTEERING, listOf(31, 32, 31, 32),
            listOf(20, 30, 30, 10, 20), listOf(25, 10, 35, 30, 15))
        val site = renderForWeb(race)
        // Keep a synthetic browser fixture for exercising the exact published assets.
        writeFixture(site, "ordered")
        val page = site.files.getValue("index.html").decodeToString()
        assertTrue(">Behind<" in page && "+0:05" in page)
        assertTrue("Ideal time" in page && "1:25" in page && "Hide cumulative times" in page)
        assertTrue("4 (32)" in page && "data-leg=" in page && "data-order=\"31,32,31,32\"" in page)
        assertTrue("Compare leg times" in site.files.getValue("assets/site.js").decodeToString())
    }

    @Test
    fun repeatedVisitsAreIndividualControlsInPublicXml() {
        val race = visits(RaceType.ORIENTEERING, listOf(31, 32, 31, 32), listOf(20, 30, 30, 10, 20))
        val xml = renderForWeb(race).files.getValue("downloads/iof-result-list.xml").decodeToString()
        // Both publishers use this XML. The writer's desktop default would misidentify Android.
        assertTrue("creator=\"Radio-Oracle test\"" in xml)
        assertFalse("Additional" in xml || "Missing" in xml)
        assertEquals(4, xml.split("<SplitTime").size - 1)
    }

    @Test
    fun sharedSprintStationUsesOccurrenceAndKeepsTheStoredLabels() {
        val race = visits(RaceType.SPRINT, listOf(31, 99, 41, 99), listOf(20, 30, 30, 10, 20))
        val runner = renderForWeb(race).publication.categories.single().results.single()
        assertEquals("1, Sp, 1F, B", runner.punches)
        assertEquals(listOf("Sp", "B"), listOf(runner.splits[1].control, runner.splits[3].control))
        assertEquals("Sp", runner.splits[2].from)
        assertEquals("M", race.controls.single { it.siCode == 99 }.label)
    }

    private fun checkRadioDownloads(race: EventRaceData, expected: List<String>) {
        val route = expected.joinToString(", ")
        val report = SplitResultExports.model(race).categories.single().results.single()
        // The paper ticket must name the same visit even if one station has two roles.
        val ticket = FinishTicketRenderer.render(race, report.resultId)
        val labels = ticket.lines().filter { it.startsWith("[L]") && " (" in it }
            .map { it.substringAfter(" (").substringBefore(")") }
        assertEquals(expected, labels)
        assertEquals(route, report.transmittersText)
        assertEquals(expected + "Finish", report.splits.map { it.control.label })
        assertEquals(listOf("Start") + expected, report.splits.map { it.from.label })
        val rendered = renderForWeb(race)
        val runner = rendered.publication.categories.single().results.single()
        assertEquals(route, runner.punches)
        assertEquals(expected + "Finish", runner.splits.map { it.control })
        val html = rendered.files.getValue("downloads/printable-results.html").decodeToString()
        val csv = rendered.files.getValue("downloads/split-results.csv").decodeToString()
        val pdf = rendered.files.getValue("downloads/split-results.pdf").decodeToString()
        assertTrue(">$route<" in html && ">M<" !in html)
        assertTrue("\"$route\"" in csv && ",M," !in csv)
        assertTrue("($route)" in pdf && "(M)" !in pdf)
    }

    @Test
    fun sharedBeaconChangesRoleByVisitInAllSplitExports() {
        val race = visits(RaceType.SPRINT, listOf(31, 99, 41, 99), listOf(20, 30, 30, 10, 20))
        checkRadioDownloads(race, listOf("1", "Sp", "1F", "B"))
        val csv = SplitResultExports.csv(race)
        assertTrue(",1,Sp,99," in csv && ",Sp,1F,41," in csv && ",1F,B,99," in csv)
        assertEquals("M", race.controls.single { it.siCode == 99 }.label)
    }

    @Test
    fun sprintTicketInMixedEventUsesCategoryRolesUnlessRawCodesAreRequested() {
        val base = visits(RaceType.ORIENTEERING, listOf(31, 99, 41, 99), List(5) { 20L })
        val course = base.categories.single()
        val sprint = course.category.copy(format = CourseFormat.RADIO_SPRINT)
        val runner = base.competitorData.single()
        val race = base.copy(categories = listOf(course.copy(category = sprint)),
            competitorData = listOf(runner.copy(competitorCategory = runner.competitorCategory.copy(category = sprint))))
        checkRadioDownloads(race, listOf("1", "Sp", "1F", "B"))
        val raw = FinishTicketRenderer.render(race, "r0", useAliases = false)
        assertEquals(2, raw.lines().count { it.startsWith("[L]99 ") })
    }

    @Test
    fun separateSprintRolesFollowTheCourseEvenWithNonstandardStationCodes() {
        val base = visits(RaceType.SPRINT, listOf(181, 182, 183, 99), List(5) { 20L })
        val controls = base.controls.map {
            when (it.siCode) {
                181 -> it.copy(publicLabel = "Fox3")
                182 -> it.copy(label = "S", type = ControlPointType.SEPARATOR, scored = false)
                183 -> it.copy(label = "F5")
                else -> it
            }
        }
        checkRadioDownloads(base.copy(controls = controls), listOf("3", "Sp", "5F", "B"))
    }

    @Test
    fun nonSprintRadioExportsKeepTheConfiguredFoxNamesAndUseBeaconRole() {
        for (type in listOf(RaceType.CLASSIC, RaceType.FOXORING)) {
            val base = visits(type, listOf(31, 41, 99), List(4) { 10L })
            val race = base.copy(controls = base.controls.map {
                it.copy(publicLabel = when (it.siCode) { 31 -> "Fox3"; 41 -> "Pine"; else -> null })
            })
            checkRadioDownloads(race, listOf("Fox3", "Pine", "B"))
        }
    }

    @Test
    fun radioRouteOmitsExtraFoxesButTheExpandedSplitsRetainThem() {
        val race = visits(RaceType.CLASSIC, listOf(31, 32, 32, 999, 99), listOf(20, 30, 5, 10, 10, 20))
        val row = race.competitorData.single()
        val data = requireNotNull(row.readoutData)
        val statuses = listOf(PunchStatus.VALID, PunchStatus.VALID, PunchStatus.DUPLICATE,
            PunchStatus.UNKNOWN, PunchStatus.VALID, PunchStatus.VALID)
        val punches = data.punches.mapIndexed { i, entry -> entry.copy(punch = entry.punch.copy(punchStatus = statuses[i])) }
        val site = renderForWeb(race.copy(competitorData = listOf(row.copy(readoutData = data.copy(punches = punches)))))
        val runner = site.publication.categories.single().results.single()
        assertEquals("31, 32, B", runner.punches)
        assertEquals(listOf("OK", "OK", "DP", "AP", "OK", "OK"), runner.splits.map { it.status })
    }

    @Test
    fun wrongLoopPunchRemainsInRouteWithoutAComparison() {
        val race = visits(RaceType.SPRINT, listOf(31, 41, 99, 41, 99), listOf(20, 5, 30, 30, 10, 20))
        val runner = renderForWeb(race).publication.categories.single().results.single()
        assertEquals("1, 1F, Sp, 1F, B", runner.punches)
        assertEquals("Wrong loop", runner.splits[1].status)
        assertEquals("", runner.splits[1].legPlace)
        assertEquals("Fast", runner.splits[3].loop)
    }

    @Test
    fun mixedCourseHeadingsAndScoresStayWithTheirOwnCategory() {
        val base = visits(RaceType.ORIENTEERING, listOf(31, 32), listOf(10, 20, 30))
        // Read the optional interchange fields exactly as a Race File would supply them.
        val json = Json { ignoreUnknownKeys = true }
        val courses = listOf("FOOT_SPRINT", "SCORE_O").mapIndexed { i, format ->
            val cat = base.categories.single()
            val copy = cat.category.copy(id = "c$i", name = "Course $i")
            val text = json.encodeToString(EventCategory.serializer(), copy)
            cat.copy(category = json.decodeFromString<EventCategory>(text.dropLast(1) + ""","format":"$format"}"""))
        }
        val rows = courses.mapIndexed { i, course ->
            val row = base.competitorData.single()
            val person = row.competitorCategory.competitor.copy(id = "person$i", categoryId = course.category.id)
            val data = requireNotNull(row.readoutData)
            val copy = data.result.copy(id = "result$i", competitorId = person.id, categoryId = course.category.id)
            val text = json.encodeToString(EventResult.serializer(), copy)
            val result = if (i == 0) copy else json.decodeFromString<EventResult>(text.dropLast(1) +
                ""","score":{"gross":70,"penalty":10,"net":60}}""")
            EventCompetitorData(EventCompetitorCategory(person, course.category), data.copy(result = result))
        }
        val page = renderForWeb(base.copy(categories = courses, competitorData = rows)).files.getValue("index.html").decodeToString()
        assertTrue("Orienteering Sprint" in page && "Orienteering Score-O" in page)
        assertTrue("Net 60" in page && "Points 70" in page && "Penalty 10" in page && ">31, 32<" in page)
    }

    // A compact, entirely synthetic course keeps the preview usable without reference files.
    private fun exampleGeometry(race: EventRaceData): ProtectedCourseInfo {
        val start = ProtectedCourseObjectPoint("start", "Start", ProtectedCourseObjectType.START, 35.750, -78.703)
        val finish = ProtectedCourseObjectPoint("finish", "Finish", ProtectedCourseObjectType.FINISH, 35.752, -78.695)
        val controls = race.controls.map { control ->
            val (lat, lon) = when (control.siCode) {
                31 -> 35.757 to -78.702
                32 -> 35.759 to -78.700
                33 -> 35.758 to -78.696
                34 -> 35.756 to -78.698
                35 -> 35.753 to -78.700
                41 -> 35.756 to -78.693
                42 -> 35.754 to -78.690
                43 -> 35.751 to -78.690
                44 -> 35.749 to -78.694
                45 -> 35.750 to -78.698
                99 -> 35.754 to -78.696
                else -> 35.756 to -78.691
            }
            ProtectedCourseControlPoint(control.id, control.label, lat, lon, control.type)
        }
        val objects = listOf(start) + controls.map { point ->
            val type = if (point.type == ControlPointType.BEACON) ProtectedCourseObjectType.BEACON else ProtectedCourseObjectType.CONTROL
            ProtectedCourseObjectPoint(point.controlId, point.label, type, point.latitude, point.longitude)
        } + finish
        val route = race.categories.single().controlPoints.map { visit -> objects.single { it.id == visit.controlId } }
        return ProtectedCourseInfo(sourceName = "Example", courseObjects = objects, controlPoints = controls,
            // Only the synthetic staging fixtures supply invented heights.
            route = (listOf(start) + route + finish).mapIndexed { i, point ->
                ProtectedCourseRoutePoint(point.latitude, point.longitude,
                    115.0 + 12 * kotlin.math.sin(1.7 * i) + 2 * i)
            })
    }

    @Test
    fun crowdedControlsRetainTheirValuesAndSeparateLabels() {
        val course = protectedCourse().copy(controlPoints = (31..45).map {
            ProtectedCourseControlPoint("c$it", "$it (10)", 35.755, -78.695 + (it - 38) * 0.00007)
        })
        val svg = CourseDiagramSvg.render("Cluster", course)
        val labels = Regex("""class="course-label" x="([0-9.]+)" y="([0-9.]+)" """).findAll(svg).map {
            it.groupValues[1].toDouble() to it.groupValues[2].toDouble()
        }.toList()
        assertEquals(15, labels.size)
        labels.forEachIndexed { i, (x, y) ->
            assertTrue(">${31+i} (10)<" in svg)
            assertFalse(labels.take(i).any { (otherX, otherY) ->
                kotlin.math.abs(x - otherX) < 60 && kotlin.math.abs(y - otherY) < 20
            })
        }
    }

    private val slowFoxes = (31..35).associateWith { (it - 30).toString() }
    private val fastFoxes = (41..45).associateWith { "${it - 40}F" }

    // The examples use the same ten names for Sprint and Foxoring. A Foxoring organizer
    // is free to supply a different set, even on exactly the same stations.
    private fun namedFoxes(race: EventRaceData): List<EventControl> {
        val names = when (race.race.raceType) {
            RaceType.SPRINT, RaceType.FOXORING -> slowFoxes + fastFoxes
            else -> mapOf(31 to "Fox1", 32 to "Fox2")
        }
        return race.controls.map { it.copy(publicLabel = names[it.siCode]) }
    }

    @Test
    fun radioOverviewUsesPublicNamesForControlPointsAndObjects() {
        val base = visits(RaceType.CLASSIC, listOf(31, 32), listOf(10, 20, 30))
        // Fox2 is stored directly on the control. The older map still has both SI labels.
        val race = base.copy(controls = namedFoxes(base).map {
            if (it.siCode == 32) it.copy(label = "Fox2", publicLabel = " ") else it
        })
        val info = exampleGeometry(base)
        for (geometry in listOf(info.copy(courseObjects = emptyList()), info.copy(controlPoints = emptyList()))) {
            val request = PublicResultsRaceRenderRequest(EventProjectFile(raceData = race), mapOf("category" to geometry))
            val event = PublicResultsSiteRenderer.renderRace(request, "2026-07-27T12:00:00Z", "test")
            val map = event.files.getValue("course-graphics/course-category.svg").decodeToString()
            assertTrue(">Fox1<" in map && ">Fox2<" in map, "Missing fox names in radio overview")
            assertFalse(">31<" in map || ">32<" in map)
        }
    }

    // The same two SI stations serve different purposes for the foot and radio classes.
    private fun mixedExample(
        format: CourseFormat, at: String, first: CourseFormat = CourseFormat.FOOT_CLASSIC
    ) = PublicResultsSiteRenderer.renderRace(mixedRequest(format, first), at, "test")

    private fun mixedRequest(format: CourseFormat, first: CourseFormat): PublicResultsRaceRenderRequest {
        val base = visits(first.family, listOf(31, 32), listOf(10, 20, 30), listOf(20, 30, 40))
        val original = base.categories.single()
        val courses = listOf(first, format).mapIndexed { i, kind ->
            val category = original.category.copy(id = "class$i", format = kind, name = kind.title)
            val person = original.competitors[i].copy(categoryId = category.id)
            original.copy(category = category, competitors = listOf(person),
                controlPoints = original.controlPoints.map {
                    it.copy(id = "$i-${it.id}", categoryId = category.id, randomOrder = kind.radio)
                })
        }
        val rows = courses.mapIndexed { i, course ->
            val data = requireNotNull(base.competitorData[i].readoutData)
            EventCompetitorData(EventCompetitorCategory(course.competitors.single(), course.category),
                data.copy(result = data.result.copy(categoryId = course.category.id)))
        }
        val race = base.copy(race = base.race.copy(name = "Mixed courses", id = "mixed"),
            controls = base.controls.mapIndexed { i, control -> control.copy(publicLabel = "Fox${i + 1}") }, categories = courses, competitorData = rows)
        val geometry = exampleGeometry(base)
        return PublicResultsRaceRenderRequest(EventProjectFile(raceData = race), courses.associate { it.category.id to geometry })
    }

    @Test
    fun replacingMixedRaceDropsRemovedCategoryThenAllCourseGraphics() {
        val root = java.nio.file.Files.createTempDirectory("replace-results").toFile()
        try {
            val writer = PublicResultsSiteWriter(root) { root.resolve(it).deleteRecursively() }
            val at = "2026-07-27T12:00:00Z"
            // Compare disk contents as well as links. A forgotten split or route can remain
            // reachable even when the replacement page no longer advertises it.
            fun publish(input: PublicResultsRaceRenderRequest): Set<String> {
                val race = PublicResultsSiteRenderer.renderRace(input, at, "test")
                writer.writeRace(race, at)
                val dir = root.resolve(race.path)
                val files = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toSet()
                assertEquals(race.files.keys, files)
                if (input.projectFile.raceData.categories.size == 1) {
                    race.files.forEach { (name, bytes) -> assertFalse("Radio-O Classic" in bytes.decodeToString(), name) }
                }
                return files.filter { it.startsWith("course-graphics/") }.toSet()
            }
            val both = mixedRequest(CourseFormat.RADIO_CLASSIC, CourseFormat.FOOT_CLASSIC)
            assertTrue("course-graphics/course-class1.svg" in publish(both))
            val data = both.projectFile.raceData
            val single = both.copy(projectFile = both.projectFile.copy(raceData = data.copy(
                categories = data.categories.take(1), competitorData = data.competitorData.take(1))))
            val remaining = publish(single)
            assertTrue(remaining.none { "class1" in it || "route-2-" in it })
            assertTrue("course-graphics/course-class0-elevation.svg" in remaining)
            assertTrue(publish(single.copy(includeCourseDiagrams = false)).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun mixedOverviewKeepsVisitNumbersForFootAndFoxNamesForRadio() {
        for (format in listOf(CourseFormat.RADIO_CLASSIC, CourseFormat.FOXORING, CourseFormat.RADIO_SPRINT)) {
            val event = mixedExample(format, "2026-07-27T12:00:00Z")
            val foot = event.files.getValue("course-graphics/course-class0.svg").decodeToString()
            val radio = event.files.getValue("course-graphics/course-class1.svg").decodeToString()
            assertTrue(">1<" in foot && ">2<" in foot && "Fox1" !in foot)
            val prefix = if (format == CourseFormat.RADIO_SPRINT) "" else "Fox"
            assertTrue(">${prefix}1<" in radio && ">${prefix}2<" in radio, "Missing fox names for $format in mixed overview")
            assertFalse(">31<" in radio || ">32<" in radio)
            // Free punch order does not suppress the organizer's saved ideal route.
            assertTrue("<polyline" in radio && "Ideal route" in radio, "Missing ideal route for $format")
        }
    }

    @Test
    fun radioIdealOrderConnectsTheCourseIndependentlyOfRunnerPunchesAndAssignmentOrder() {
        for (format in listOf(CourseFormat.RADIO_CLASSIC, CourseFormat.FOXORING, CourseFormat.RADIO_SPRINT)) {
            val base = visits(format.family, listOf(31, 32, 99), listOf(10, 20, 30, 40))
            val race = base.copy(controls = namedFoxes(base))
            val info = exampleGeometry(race).copy(route = emptyList(), idealOrder = "32 31")
            val selected = PublicResultsCourseSelection.resolve(race, mapOf("category" to info)).single()
            // The terminal beacon can be implicit in a stored order.
            assertEquals(listOf("start", "c32", "c31", "c99", "finish"),
                selected.prescribed?.stops?.map { it?.id }, "Ideal order for $format")
            val request = PublicResultsRaceRenderRequest(EventProjectFile(raceData = race), mapOf("category" to info))
            val event = PublicResultsSiteRenderer.renderRace(request, "2026-07-27T12:00:00Z", "test")
            val map = event.files.getValue("course-graphics/course-category.svg").decodeToString()
            assertEquals(4, map.split("<polyline").size - 1)
            assertTrue("Ideal route" in map && ">B<" in map)
            val runner = event.files.getValue("course-graphics/route-1-1.svg").decodeToString()
            assertTrue("Ideal route" !in runner && "Route order" in runner)
        }
    }

    @Test
    fun radioCoordinatesWithoutAnIdealOrderUseDistanceAndRespectSprintRoles() {
        val base = visits(RaceType.SPRINT, listOf(31, 32, 99, 41, 42, 99), List(7) { 10L })
        val race = base.copy(controls = namedFoxes(base))
        // The shorter first loop reverses the assigned list. Either direction on the return
        // loop has the same distance because the spectator and beacon share one station.
        val positions = mapOf("start" to 0, "c31" to 2, "c32" to 1, "c99" to 3, "c41" to 5, "c42" to 4, "finish" to 6)
        val info = exampleGeometry(race).let { course -> course.copy(route = emptyList(), controlPoints = emptyList(),
            courseObjects = course.courseObjects.map { it.copy(latitude = 0.0, longitude = positions.getValue(it.id) / 1000.0) }) }
        val geometry = PublicResultsCourseSelection.resolve(race, mapOf("category" to info)).single().prescribed
        val ids = requireNotNull(geometry).stops.map { it?.id }
        assertEquals(listOf("start", "c32", "c31", "c99"), ids.take(4))
        assertEquals(listOf("c41", "c42"), ids.slice(4..5).filterNotNull().sorted())
        assertEquals(listOf("c99", "finish"), ids.drop(6))
        val svg = PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(EventProjectFile(raceData = race),
            mapOf("category" to info)), "2026-07-27T12:00:00Z", "test").files.getValue("course-graphics/course-category.svg").decodeToString()
        assertTrue("Sp, B" in svg && "Fast loop" in svg && "Estimated" in svg)
    }

    @Test
    fun sampledSprintRetainsBendsAndFastLegsBetweenTheTwoBeaconVisits() {
        val race = visits(RaceType.SPRINT, listOf(31, 99, 41, 99), List(5) { 10L })
        val info = exampleGeometry(race)
        val sample = ProtectedCourseRoutePoint(35.760, -78.689, 140.0)
        val route = info.route.toMutableList().apply { add(3, sample) }
        val course = info.copy(idealOrder = "31 99 41 99", route = route, sampledPointCount = route.size,
            sourceName = "$IOF_COURSE_DATA_SOURCE_PREFIX Sprint")
        val files = PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(EventProjectFile(raceData = race),
            mapOf("category" to course)), "2026-07-27T12:00:00Z", "test").files
        val svg = files.getValue("course-graphics/course-category.svg").decodeToString()
        val lines = Regex("<polyline [^>]+>").findAll(svg).map { it.value }.toList()
        assertTrue("Fast loop" in svg && ">Sp, B<" in svg)
        assertEquals(listOf(false, false, true, true, false), lines.map { "stroke-dasharray" in it })
        // The off-axis terrain sample belongs to the first fast leg, never to the marker list.
        assertEquals(3, lines[2].substringAfter("points=\"").substringBefore('"').split(' ').size)
        assertTrue(files.keys.any { it.endsWith("-elevation.svg") })
    }

    @Test
    fun unorderedIofLocationsWithHeightsAreNotASavedElevationProfile() {
        val base = visits(RaceType.ORIENTEERING, listOf(31, 32), listOf(10, 20, 30))
        val info = exampleGeometry(base).copy(sourceName = "$IOF_COURSE_DATA_SOURCE_PREFIX Free")
        val original = base.categories.single()
        for (format in listOf(CourseFormat.SCORE_O, CourseFormat.RADIO_CLASSIC, CourseFormat.FOOT_CLASSIC)) {
            val category = original.copy(category = original.category.copy(format = format),
                controlPoints = original.controlPoints.map { it.copy(randomOrder = true) })
            val race = base.copy(categories = listOf(category))
            val courses = mapOf("category" to info)
            val files = PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(
                EventProjectFile(raceData = race), courses), "2026-07-27T12:00:00Z", "test").files
            assertFalse(files.keys.any { it.endsWith("-elevation.svg") }, format.name)
            for (file in listOf("index.html", "downloads/printable-results.html", "downloads/split-results.pdf")) {
                assertTrue("Elevation profile unavailable" in files.getValue(file).decodeToString(), file)
            }
            assertTrue("Elevation profile unavailable" in HtmlResultExports.results(race, protectedCourseInfoByCategoryId = courses))
            assertTrue("Elevation profile unavailable" in ResultReportExports.html(race, protectedCourseInfoByCategoryId = courses))
        }
        // The very same IOF positions describe a route when the visits are prescribed.
        assertTrue("Elevation (m)" in HtmlResultExports.results(base, protectedCourseInfoByCategoryId = mapOf("category" to info)))
    }

    @Test
    fun sprintOrderWithOneBeaconBetweenLoopsStillReturnsToTheBeacon() {
        val base = visits(RaceType.SPRINT, listOf(31, 99, 41, 99), List(5) { 10L })
        val info = exampleGeometry(base).copy(route = emptyList(), idealOrder = "31 99 41")
        val course = PublicResultsCourseSelection.resolve(base, mapOf("category" to info)).single()
        assertEquals(listOf("start", "c31", "c99", "c41", "c99", "finish"), course.prescribed?.stops?.map { it?.id })
        assertEquals("Sp, B", course.prescribed?.markers?.single { it.id == "c99" }?.label)
    }

    @Test
    fun savedRadioRoutesRespectTheirDirectionAndBreakAtMissingLocations() {
        val race = visits(RaceType.CLASSIC, listOf(31, 32, 99), listOf(10, 20, 30, 40))
        val info = exampleGeometry(race)
        fun resolve(course: ProtectedCourseInfo) =
            PublicResultsCourseSelection.resolve(race, mapOf("category" to course)).single().prescribed
        val route = info.route.toMutableList().apply { add(1, removeAt(2)) }
        val saved = requireNotNull(resolve(info.copy(route = route)))
        assertEquals(listOf("start", "c32", "c31", "c99", "finish"), saved.stops.map { it?.id })
        val missing = info.copy(route = emptyList(), idealOrder = "32 31",
            controlPoints = info.controlPoints.filterNot { it.controlId == "c31" },
            courseObjects = info.courseObjects.filterNot { it.id == "c31" })
        assertEquals(listOf("start" to "c32", "c99" to "finish"),
            requireNotNull(resolve(missing)).legs.map { (a, b) -> a.id to b.id })
    }

    @Test
    fun sharedGeometryKeepsFoxoringNamesSeparateFromSprintNumbers() {
        val event = mixedExample(CourseFormat.RADIO_SPRINT, "2026-07-27T12:00:00Z", CourseFormat.FOXORING)
        val categories = event.publication.categories.associateBy { it.format }
        for ((format, first) in mapOf(CourseFormat.FOXORING to "Fox1", CourseFormat.RADIO_SPRINT to "1")) {
            val group = categories.getValue(format)
            val map = event.files.getValue(requireNotNull(group.diagram)).decodeToString()
            assertTrue(">$first<" in map, "Wrong label on shared $format overview")
            assertEquals(first, group.results.single().splits.first().control)
        }
    }

    // The same fixtures drive the downloadable six-format site and the publication regressions.
    // Only the turns have high terrain, so a shortcut changes both horizontal distance and climb.
    private fun steeredExample(race: EventRaceData, format: CourseFormat): ProtectedCourseInfo {
        val base = exampleGeometry(race)
        fun turn(name: String, lat: Double, lon: Double, height: Double) =
            ProtectedCourseObjectPoint(name, name, ProtectedCourseObjectType.WAYPOINT, lat, lon, height)
        val (before, turns) = when (format) {
            CourseFormat.RADIO_CLASSIC -> "c32" to listOf(turn("Private detour", 35.7589, -78.7032, 145.0))
            CourseFormat.FOXORING -> "c33" to listOf(turn("Private trail entry", 35.7602, -78.6991, 130.0),
                turn("Private trail exit", 35.7601, -78.6945, 122.0))
            CourseFormat.RADIO_SPRINT -> "c42" to listOf(turn("Private fast bend", 35.7542, -78.6926, 128.0))
            else -> return base
        }
        val visits = race.categories.single().controlPoints.map { it.controlId }
        val stations = base.courseObjects.associateBy { it.id }
        val objects = (listOf("start") + visits + "finish").flatMap { id ->
            (if (id == before) turns else emptyList()) + stations.getValue(id).copy(elevationMeters = 110.0)
        }
        val route = objects.map { ProtectedCourseRoutePoint(it.latitude, it.longitude, it.elevationMeters) }
        val length = route.zipWithNext().sumOf { (a, b) -> courseDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude) }
        return base.copy(courseObjects = objects, controlPoints = base.controlPoints.map { it.copy(elevationMeters = 110.0) },
            idealOrder = visits.joinToString(" ") { stations.getValue(it).label },
            route = route, sampledPointCount = route.size, lengthMeters = length.roundToInt(),
            climbMeters = (turns.first().elevationMeters!! - 110).roundToInt())
    }

    @Test
    fun runnerDiagramsFollowOnlyMatchingMandatoryLegsInTravelOrder() {
        val race = visits(RaceType.FOXORING, listOf(31, 32, 33, 99), List(5) { 30L })
        val course = steeredExample(race, CourseFormat.FOXORING)
        fun paths(codes: List<Int>): List<List<String>> {
            val row = race.competitorData.single()
            val data = requireNotNull(row.readoutData)
            val punches = data.punches.mapIndexed { i, p -> p.copy(punch = p.punch.copy(siCode = codes.getOrNull(i) ?: 0)) }
            val event = race.copy(competitorData = listOf(row.copy(readoutData = data.copy(punches = punches))))
            val rendered = PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(
                EventProjectFile(raceData = event), mapOf("category" to course)), "2026-07-27T12:00:00Z", "test")
            val image = rendered.files.getValue("course-graphics/route-1-1.svg").decodeToString()
            return Regex("<polyline points=\"([^\"]+)").findAll(image).map { it.groupValues[1].split(' ') }.toList()
        }
        val forward = paths(listOf(31, 32, 33, 99))
        val reverse = paths(listOf(31, 33, 32, 99))
        assertEquals(4, forward[2].size)
        assertEquals(forward[2].asReversed(), reverse[2])
        assertTrue(paths(listOf(32, 31, 33, 99)).all { it.size == 2 })
    }

    private fun checkSteeredExample(event: RenderedPublicResultsRace, format: CourseFormat, course: ProtectedCourseInfo) {
        // Independent reference lengths include every bend. The direct alternatives are
        // 1973 m, 5033 m and 5047 m respectively.
        val (distance, ascent, leg) = when (format) {
            CourseFormat.RADIO_CLASSIC -> Triple(2213, 35, 1)
            CourseFormat.FOXORING -> Triple(5497, 20, 2)
            CourseFormat.RADIO_SPRINT -> Triple(5136, 18, 7)
            else -> return
        }
        assertEquals(distance, course.lengthMeters)
        assertEquals(distance + 10 * ascent, course.effectiveLengthMeters())
        val chart = event.files.getValue("course-graphics/course-category-elevation.svg").decodeToString()
        assertTrue("over $distance m, scale 110 to ${110 + ascent} m" in chart)
        for (file in listOf("downloads/printable-results.html", "downloads/split-results.pdf")) {
            assertTrue(distance.toString() in event.files.getValue(file).decodeToString())
        }
        val group = event.publication.categories.single()
        for (image in listOf(group.diagram) + group.results.map { it.route }) {
            val svg = event.files.getValue(requireNotNull(image)).decodeToString()
            val paths = Regex("<polyline [^>]+>").findAll(svg).map { it.value }.toList()
            val vertices = paths.map { it.substringAfter("points=\"").substringBefore('"').split(' ').size }
            assertEquals(if (format == CourseFormat.FOXORING) 4 else 3, vertices[leg], "$format $image")
            assertEquals(course.route.size, 1 + vertices.sumOf { it - 1 })
            assertEquals(format == CourseFormat.RADIO_SPRINT, "stroke-dasharray" in paths[leg])
            assertTrue("Private" !in svg && "width=\"28\"" !in svg)
            assertEquals(group.results.first().splits.size, paths.size)
        }
    }

    @Test
    fun publishSixFormatsAndCheckOptionalAnonymizedReferenceEvents() {
        val formats = listOf(CourseFormat.FOOT_CLASSIC, CourseFormat.FOOT_SPRINT, CourseFormat.SCORE_O,
            CourseFormat.RADIO_CLASSIC, CourseFormat.FOXORING, CourseFormat.RADIO_SPRINT)
        val at = "2026-07-27T12:00:00Z"
        val events = formats.map { format ->
            val codes = when {
                format.ordered -> listOf(31, 32, 31)
                format == CourseFormat.RADIO_SPRINT -> slowFoxes.keys.toList() + 99 + fastFoxes.keys + 99
                format == CourseFormat.FOXORING -> slowFoxes.keys.toList() + fastFoxes.keys + 99
                format.radio -> listOf(31, 32, 99)
                else -> listOf(32, 31)
            }
            val base = visits(format.family, codes, List(codes.size + 1) { 100L }, List(codes.size + 1) { 110L })
            val course = base.categories.single()
            val category = course.category.copy(name = "Open", format = format,
                scoreValues = if (format == CourseFormat.SCORE_O) mapOf(31 to 20, 32 to 50) else emptyMap())
            val foxCount = base.controls.count { it.scored }
            val rows = base.competitorData.mapIndexed { index, row ->
                val data = requireNotNull(row.readoutData)
                val score = if (format == CourseFormat.SCORE_O) ScoreBreakdown(70, 5 * index, 70 - 5 * index) else null
                row.copy(competitorCategory = row.competitorCategory.copy(category = category),
                    readoutData = data.copy(result = data.result.copy(score = score, points = score?.net ?: foxCount)))
            }
            val race = base.copy(race = base.race.copy(name = format.title, id = format.name),
                controls = if (format.radio) namedFoxes(base) else base.controls,
                categories = listOf(course.copy(category = category)), competitorData = rows)
            val geometry = steeredExample(race, format)
            val request = PublicResultsRaceRenderRequest(EventProjectFile(raceData = race), mapOf("category" to geometry))
            PublicResultsSiteRenderer.renderRace(request, at, "test").also { event ->
                checkSteeredExample(event, format, geometry)
                assertEquals(format, event.publication.categories.single().format)
                assertTrue(event.publication.categories.single().elevationProfile in event.files.keys, "Missing profile for $format")
                val route = event.files.getValue("course-graphics/route-1-1.svg").decodeToString()
                if (format == CourseFormat.RADIO_SPRINT) {
                    assertTrue("Sp, B" in route)
                    assertTrue("stroke-dasharray" in route && "Fast loop" in route)
                }
                if (format == CourseFormat.RADIO_SPRINT || format == CourseFormat.FOXORING) {
                    val expected = if (format == CourseFormat.RADIO_SPRINT) "1, 2, 3, 4, 5, Sp, 1F, 2F, 3F, 4F, 5F, B"
                        else "1, 2, 3, 4, 5, 1F, 2F, 3F, 4F, 5F, B"
                    assertTrue(event.publication.categories.single().results.all { it.punches == expected && it.points == "10" })
                    assertTrue("($expected)" in event.files.getValue("downloads/split-results.pdf").decodeToString())
                }
                if (format.radio) {
                    val map = event.files.getValue("course-graphics/course-category.svg").decodeToString()
                    assertTrue("Ideal route" in map && "<polyline" in map && ">M<" !in map)
                    if (format == CourseFormat.RADIO_SPRINT) {
                        // Both loops use the same physical station in the saved route.
                        assertTrue(">Sp, B<" in map && "Fast loop" in map && "stroke-dasharray" in map)
                    } else assertTrue(">B<" in map)
                    val splits = event.publication.categories.single().results.first().splits
                    for (control in race.controls.filter { it.type == ControlPointType.CONTROL }) {
                        val label = ">${requireNotNull(control.publicLabel)}<"
                        assertTrue(label in map && label in route, "Missing $label in $format diagrams")
                        assertFalse(">${control.siCode}<" in map)
                        assertEquals(control.publicLabel, splits.single { it.station == control.siCode }.control)
                    }
                }
                val xml = event.files.getValue("downloads/iof-result-list.xml").decodeToString()
                IofXmlImports.validatedResultList(xml, IofXmlSchemaResource.loadBundledSchema())
            }
        }
        val series = PublicResultsSiteRenderer.renderSeries("sample", "Six event formats", events, at)
        val folder = java.io.File("build/reports/cloudflare/examples")
        val writer = PublicResultsSiteWriter(folder) { }
        writer.writeSeries(series, at)
        writer.writeRace(mixedExample(CourseFormat.RADIO_CLASSIC, at), at)
        checkRemoteRoundTrip(folder)
        val html = series.files.getValue("index.html").decodeToString()
        formats.forEach { assertTrue(it.title in html) }

        // The plugin's public synthetic event pairs live outside Radio-Oracle. Never bundle them.
        val source = System.getenv("RADIO_ORACLE_PLUGIN_FIXTURES") ?: return
        for (name in listOf("eno-2m", "eno-score", "gray-owl")) checkReference(source, name)
    }

    // Rehearse a second device retaining the full generated site, including series members
    // outside the root catalog and binary downloads. Pages serves _headers as policy, not a file.
    private fun checkRemoteRoundTrip(folder: java.io.File) {
        fun files(root: java.io.File) = root.walkTopDown().filter { it.isFile && it.name != "_headers" }
            .associateBy { it.relativeTo(root).invariantSeparatorsPath }
        val source = files(folder)
        val site = CloudflarePagesSite(source.map { (path, file) ->
            CloudflarePagesAsset(path, file.readBytes(), CloudflarePagesProtocol.contentType(path))
        }, headersFile = folder.resolve("_headers").readBytes())
        PublicResultsPrivacy.requireSafeUpload(site, CloudflarePagesPublishRequest(
            "fixture", "main", "synthetic-account-id", "private-canary-42"))
        PublicResultsArtifactVerification.manifest(site)
        val destination = java.nio.file.Files.createTempDirectory("remote-results").toFile()
        try {
            val reader = PublicResultsRemoteSynchronizer { request ->
                val uri = java.net.URI(request.url)
                assertEquals("snapshot.fixture.pages.dev", uri.host)
                assertFalse("Authorization" in request.headers)
                val file = source[uri.path.removePrefix("/")]
                if (file == null) CloudflarePagesHttpResponse(404, "")
                else CloudflarePagesHttpResponse(200, "", file.readBytes())
            }
            reader.synchronize("https://snapshot.fixture.pages.dev", destination)
            val retained = files(destination)
            assertEquals(source.keys, retained.keys)
            source.forEach { (path, file) ->
                assertTrue(file.readBytes().contentEquals(retained.getValue(path).readBytes()), path)
            }
        } finally {
            destination.deleteRecursively()
        }
    }

    private fun checkReference(source: String, name: String) {
        val type = if (name == "eno-2m") RaceType.CLASSIC else RaceType.ORIENTEERING
        val base = raceData(RaceLevel.PRACTICE, false)
        val schema = IofXmlSchemaResource.loadBundledSchema()
        val preview = IofXmlImports.validatedResultList(java.io.File(source, "$name-results.xml").readText(), schema).parsedData
        val event = base.race.copy(raceType = type, name = requireNotNull(preview.eventName))
        val courses = IofXmlImports.validatedCourseData(java.io.File(source, "$name-courses.xml").readText(), schema, event).parsedData
        val people = preview.entries.mapIndexed { i, row ->
            val course = courses.categories.single { it.category.name == row.className }
            val runner = base.competitorData.single().competitorCategory.competitor.copy(id = "test$i", index = "",
                categoryId = course.category.id, firstName = row.person.givenName, lastName = row.person.familyName,
                bibNumber = "$i", siNumber = null)
            EventCompetitorData(EventCompetitorCategory(runner, course.category), null)
        }
        val project = EventProjectFile(raceData = base.copy(race = event, categories = courses.categories,
            controls = courses.controls, competitorData = people))
        val imported = EventProjectEditor.importIofResultList(project, preview, { "r$it" }, { id, i, _ -> "$id-$i" })
        val info = courses.categories.associate { it.category.id to requireNotNull(it.category.courseInfo) }
        val site = PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(imported.projectFile, info),
            "2026-12-12T15:00:00Z", "test")
        writeFixture(site, name)
        val groups = site.publication.categories
        val rows = groups.flatMap { it.results }
        assertEquals(preview.entries.size, rows.size)
        assertTrue(rows.flatMap { it.splits }.none { it.legTime.contains("-") }, name)
        when (name) {
            "eno-2m" -> assertEquals(8, rows.size)
            "eno-score" -> {
                assertEquals(4750, rows.sumOf { requireNotNull(it.score?.gross) })
                assertEquals(226, rows.sumOf { requireNotNull(it.score?.penalty) })
                assertEquals(4524, rows.sumOf { requireNotNull(it.score?.net) })
            }
            else -> {
                assertEquals(5, groups.count { it.format.ordered })
                assertEquals(3, groups.count { it.format == CourseFormat.RADIO_CLASSIC })
                assertEquals(1, groups.count { it.format == CourseFormat.RADIO_SPRINT })
                assertEquals(listOf(3,4,4,5,10,10,10,10), groups.filter { it.format.radio }
                    .flatMap { it.results }.map { it.points.toInt() }.sorted())
            }
        }
    }

    private fun writeFixture(site: RenderedPublicResultsRace, name: String) {
        site.files.forEach { (path, bytes) ->
            val file = java.io.File("build/reports/cloudflare/$name", path)
            requireNotNull(file.parentFile).mkdirs()
            file.writeBytes(bytes)
        }
    }

    private fun renderForWeb(race: EventRaceData) = PublicResultsSiteRenderer.renderRace(
        PublicResultsRaceRenderRequest(EventProjectFile(raceData = race)), "2026-07-27T12:00:00Z", "test"
    )

    @Test
    fun protectedCourseCipherRoundTripsSharedDesktopAndroidFormat() {
        val course = protectedCourse()
        val encrypted = ProtectedCourseCipher.encryptCourseInfo(course, "race-password")

        assertNotEquals(course.sourceName, encrypted)
        assertEquals(course, ProtectedCourseCipher.decryptCourseInfo(encrypted, "race-password"))
        assertTrue(
            runCatching {
                ProtectedCourseCipher.decryptCourseInfo(encrypted, "wrong-password")
            }.isFailure
        )
    }

    @Test
    fun catalogReplacesMatchingPublicationAndRetainsOtherEvents() {
        val oldCurrent = entry(
            path = "2026-01-01-old",
            publicationId = "race:current"
        )
        val other = entry(
            path = "2025-12-01-other",
            publicationId = "race:other"
        )
        val current = entry(
            path = "2026-01-02-current",
            publicationId = "race:current"
        )

        val merge = PublicResultsSiteCatalog.merge(listOf(oldCurrent, other), current)
        val encoded = PublicResultsSiteCatalog.encode(merge.entries)

        assertEquals(setOf("2026-01-01-old"), merge.replacedPaths)
        assertEquals(
            setOf("2026-01-02-current", "2025-12-01-other"),
            merge.entries.map { it.path }.toSet()
        )
        assertEquals(merge.entries, PublicResultsSiteCatalog.parse(encoded))
    }

    @Test
    fun rendererLabelsChampionshipComingSoonAsPreliminary() {
        val rendered = PublicResultsSiteRenderer.renderRace(
            request = PublicResultsRaceRenderRequest(
                projectFile = EventProjectFile(raceData = raceData(RaceLevel.NATIONAL, false))
            ),
            generatedAtIso = "2026-07-27T12:00:00Z",
            appVersion = "test"
        )
        val html = rendered.files.getValue("index.html").decodeToString()

        assertTrue(html.contains("Preliminary Results Coming Soon"))
        assertTrue(html.contains("All published results"))
        assertEquals(0, rendered.resultCount)
    }

    @Test
    fun rendererDefaultsPracticeComingSoonToPreliminary() {
        val rendered = PublicResultsSiteRenderer.renderRace(
            request = PublicResultsRaceRenderRequest(
                projectFile = EventProjectFile(raceData = raceData(RaceLevel.PRACTICE, false))
            ),
            generatedAtIso = "2026-07-27T12:00:00Z",
            appVersion = "test"
        )
        val html = rendered.files.getValue("index.html").decodeToString()

        assertTrue(html.contains(">Preliminary Results Coming Soon<"))
        assertFalse(html.contains("Unofficial"))
    }

    @Test
    fun diagramsUseRealVisitsWithoutConnectingAcrossMissingLocations() {
        val race = visits(RaceType.ORIENTEERING, listOf(31, 32, 31, 32),
            listOf(20, 30, 30, 10, 20), listOf(25, 10, 35, 30, 15))
        val course = protectedCourse().copy(lengthMeters = 5000, climbMeters = 100,
            controlPoints = listOf(ProtectedCourseControlPoint("c31", "31", 35.754, -78.696),
                ProtectedCourseControlPoint("c32", "32", 35.756, -78.693)),
            courseObjects = listOf(
                ProtectedCourseObjectPoint("s", "Start", ProtectedCourseObjectType.START, 35.75, -78.70),
                ProtectedCourseObjectPoint("f", "Finish", ProtectedCourseObjectType.FINISH, 35.76, -78.69)))
        fun render(info: ProtectedCourseInfo) = PublicResultsSiteRenderer.renderRace(
            PublicResultsRaceRenderRequest(EventProjectFile(raceData = race), mapOf("category" to info)),
            "2026-07-27T12:00:00Z", "test")
        val site = render(course)
        val html = site.files.getValue("index.html").decodeToString()
        assertTrue("runner-route" in html && html.indexOf("course-diagram") > html.indexOf("M21"))
        val route = site.files.getValue("course-graphics/route-1-1.svg").decodeToString()
        assertTrue("True north" in route && "1, 3" in route && "2, 4" in route)
        assertEquals(5, route.split("<polyline").size - 1)
        val partial = render(course.copy(controlPoints = course.controlPoints.take(1)))
        assertEquals(1, partial.files.getValue("course-graphics/route-1-1.svg").decodeToString().split("<polyline").size - 1)
        assertTrue(renderForWeb(race).files.keys.none { it.startsWith("course-graphics/") })
        val series = PublicResultsSiteRenderer.renderSeries("s", "Series", listOf(site), "2026-07-27T12:00:00Z")
        assertTrue("../${site.path}/course-graphics/route-1-1.svg" in series.files.getValue("index.html").decodeToString())
        writeFixture(site, "diagrams")
    }

    @Test
    fun freeOrderCourseShowsValuesWithoutAnInventedRoute() {
        val race = visits(RaceType.ORIENTEERING, listOf(31, 32), listOf(20, 30, 10))
        val cat = race.categories.single()
        val category = cat.category.copy(format = CourseFormat.SCORE_O, scoreValues = mapOf(31 to 20, 32 to 30))
        val course = protectedCourse().copy(controlPoints = listOf(
            ProtectedCourseControlPoint("c31", "31", 35.754, -78.696),
            ProtectedCourseControlPoint("c32", "32", 35.756, -78.693)))
        val score = race.copy(categories = listOf(cat.copy(category = category)))
        val site = PublicResultsSiteRenderer.renderRace(
            PublicResultsRaceRenderRequest(EventProjectFile(raceData = score), mapOf("category" to course)),
            "2026-07-27T12:00:00Z", "test")
        val svg = site.files.getValue("course-graphics/course-category.svg").decodeToString()
        assertTrue("31 (20)" in svg && "32 (30)" in svg && "<polyline" !in svg)
    }

    @Test
    fun rendererPublishesPartialResultsAndSvgCourseDiagram() {
        val rendered = PublicResultsSiteRenderer.renderRace(
            request = PublicResultsRaceRenderRequest(
                projectFile = EventProjectFile(raceData = raceData(RaceLevel.PRACTICE, true)),
                protectedCourseInfoByCategoryId = mapOf("category" to protectedCourse())
            ),
            generatedAtIso = "2026-07-27T12:00:00Z",
            appVersion = "test"
        )
        val html = rendered.files.getValue("index.html").decodeToString()
        val svgPath = rendered.files.keys.single { it.endsWith(".svg") }
        val svg = rendered.files.getValue(svgPath).decodeToString()

        assertEquals(1, rendered.resultCount)
        assertTrue(html.contains("2D Course Diagrams"))
        assertTrue(html.contains(svgPath))
        assertTrue(svg.contains("<polyline"))
        assertTrue(svg.contains("Fox 1"))
        assertTrue(svg.contains("class=\"course-control\""))
        assertTrue(svg.contains("class=\"course-label\""))
        assertTrue(svg.contains("font-size=\"26\""))
        assertTrue("downloads/live-results.json" in rendered.files)
        assertTrue("downloads/iof-result-list.xml" in rendered.files)
        assertTrue(
            rendered.files.getValue("downloads/iof-result-list.xml").decodeToString()
                .contains("status=\"Snapshot\"")
        )
        assertTrue("downloads/split-results.csv" in rendered.files)
        assertTrue("downloads/split-results.pdf" in rendered.files)
        assertTrue(rendered.files.getValue("downloads/split-results.csv").decodeToString().contains("Leg Place"))
        assertTrue(rendered.files.getValue("downloads/split-results.pdf").decodeToString().startsWith("%PDF-1.4"))
    }

    @Test
    fun officialRendererLabelsAndExportsCompleteResults() {
        val rendered = PublicResultsSiteRenderer.renderRace(
            request = PublicResultsRaceRenderRequest(
                projectFile = EventProjectFile(raceData = raceData(RaceLevel.NATIONAL, true)),
                publicationStatus = PublicResultsPublicationStatus.OFFICIAL
            ),
            generatedAtIso = "2026-07-27T12:00:00Z",
            appVersion = "test"
        )

        val html = rendered.files.getValue("index.html").decodeToString()
        val printable = rendered.files.getValue("downloads/printable-results.html").decodeToString()
        val iof = rendered.files.getValue("downloads/iof-result-list.xml").decodeToString()
        assertTrue(html.contains("Official Results"))
        assertTrue(printable.contains("<th>Bib #</th>"))
        assertTrue(printable.contains("<td>101</td>"))
        assertTrue(iof.contains("status=\"Complete\""))
        assertTrue(iof.contains("<BibNumber>101</BibNumber>"))
        assertFalse(printable.contains("Preliminary"))
    }

    @Test
    fun officialRendererRefusesCompetitorsWithoutResults() {
        val error = assertFailsWith<IllegalArgumentException> {
            PublicResultsSiteRenderer.renderRace(
                request = PublicResultsRaceRenderRequest(
                    projectFile = EventProjectFile(raceData = raceData(RaceLevel.NATIONAL, false)),
                    publicationStatus = PublicResultsPublicationStatus.OFFICIAL
                ),
                generatedAtIso = "2026-07-27T12:00:00Z",
                appVersion = "test"
            )
        }

        assertTrue(error.message.orEmpty().contains("mark non-starters DNS"))
        assertTrue(error.message.orEmpty().contains("publish Preliminary Results instead"))
    }

    @Test
    fun officialReviewReportsBibResultAndReadoutProblemsTogether() {
        val base = raceData(RaceLevel.NATIONAL, true)
        val firstData = base.competitorData.single()
        val firstCompetitor = firstData.competitorCategory.competitor
        val secondCompetitor = firstCompetitor.copy(
            id = "competitor-2",
            firstName = "Bob",
            lastName = "Second"
        )
        val secondReadout = requireNotNull(firstData.readoutData).copy(
            result = firstData.readoutData.result.copy(
                id = "result-2",
                competitorId = secondCompetitor.id,
                resultStatus = ResultStatus.ERROR
            )
        )
        val review = PublicResultsPublicationRules.review(
            raceData = base.copy(
                competitorData = listOf(
                    firstData,
                    EventCompetitorData(
                        EventCompetitorCategory(secondCompetitor, firstData.competitorCategory.category),
                        secondReadout
                    )
                ),
                unmatchedReadoutData = listOf(
                    requireNotNull(firstData.readoutData).copy(
                        result = firstData.readoutData.result.copy(
                            id = "unmatched",
                            competitorId = null
                        )
                    )
                )
            ),
            status = PublicResultsPublicationStatus.OFFICIAL
        )

        assertFalse(review.isReady)
        assertTrue(review.issues.any { it.contains("duplicate bib numbers") })
        assertTrue(review.issues.any { it.contains("Error result status") })
        assertTrue(review.issues.any { it.contains("remain unmatched") })
    }

    @Test
    fun officialReviewRequiresBibWhilePreliminaryRemainsAvailable() {
        val base = raceData(RaceLevel.NATIONAL, true)
        val competitorData = base.competitorData.single()
        val withoutBib = competitorData.copy(
            competitorCategory = competitorData.competitorCategory.copy(
                competitor = competitorData.competitorCategory.competitor.copy(bibNumber = "")
            )
        )
        val raceData = base.copy(competitorData = listOf(withoutBib))

        assertTrue(
            PublicResultsPublicationRules.review(
                raceData,
                PublicResultsPublicationStatus.OFFICIAL
            ).issues.any { it.contains("no bib number") }
        )
        assertTrue(
            PublicResultsPublicationRules.review(
                raceData,
                PublicResultsPublicationStatus.PRELIMINARY
            ).isReady
        )
    }

    @Test
    fun storedCourseMappingHasTheSameCoverageOnBothPublishers() {
        val base = raceData(RaceLevel.PRACTICE, true)
        val active = base.categories.single()
        val mapped = active.copy(category = active.category.copy(id = "legacy"), competitors = emptyList())
        val race = base.copy(courseMappings = listOf(mapped))
        val course = protectedCourse()
        val selected = PublicResultsCourseSelection.resolve(race, mapOf("legacy" to course)).single()
        assertEquals("category", selected.categoryId)
        assertEquals(course, selected.courseInfo)
        // A name is not sufficient when two saved mappings disagree.
        val other = mapped.copy(category = mapped.category.copy(id = "other"))
        val failure = assertFailsWith<IllegalArgumentException> {
            PublicResultsCourseSelection.resolve(race.copy(courseMappings = listOf(mapped, other)),
                mapOf("legacy" to course, "other" to course.copy(sourceName = "different.kml")))
        }
        assertTrue(failure.message.orEmpty().contains("Multiple different stored courses"))
    }

    @Test
    fun courseInclusivePublishingRequiresCompleteGeometryAndCoverage() {
        val project = EventProjectFile(raceData = raceData(RaceLevel.PRACTICE, true))
        for (courses in listOf(emptyMap(), mapOf("category" to ProtectedCourseInfo(idealOrder = "Fox 1")))) {
            assertFailsWith<IllegalArgumentException> {
                PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(project, courses,
                    includeCourseDiagrams = true), "2026-07-27T12:00:00Z", "test")
            }
            val rendered = PublicResultsSiteRenderer.renderRace(PublicResultsRaceRenderRequest(project, courses,
                includeCourseDiagrams = false), "2026-07-27T12:00:00Z", "test")
            assertEquals(1, rendered.resultCount)
            assertTrue(rendered.courseGraphics.isEmpty())
            assertTrue(rendered.files.keys.none { it.endsWith(".svg") })
            assertTrue("downloads/live-results.json" in rendered.files)
        }
    }

    private fun entry(path: String, publicationId: String) =
        PublishedPublicResultsEntry(
            path = path,
            name = path,
            start = path.take(10),
            generatedAt = "2026-07-27T12:00:00Z",
            resultCount = 1,
            unofficialResults = false,
            publicationId = publicationId
        )

    private fun raceData(level: RaceLevel, withResult: Boolean): EventRaceData {
        val race = EventRace(
            id = "race",
            name = "Shared Results Race",
            apiKey = "",
            startDateTimeIso = "2026-07-27T10:00:00",
            raceType = RaceType.CLASSIC,
            raceLevel = level,
            raceBand = RaceBand.M80,
            timeLimitSeconds = 7_200
        )
        val category = EventCategory(
            id = "category",
            raceId = race.id,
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
            controlPointsString = ""
        )
        val competitor = EventCompetitor(
            id = "competitor",
            raceId = race.id,
            categoryId = category.id,
            firstName = "Alice",
            lastName = "Runner",
            club = "Club",
            index = "P1",
            isMan = true,
            birthYear = null,
            siNumber = 123456,
            siRent = false,
            startNumber = 1,
            drawnStartTimeSeconds = null,
            bibNumber = "101"
        )
        return EventRaceData(
            race = race,
            categories = listOf(
                EventCategoryData(
                    category = category,
                    controlPoints = emptyList(),
                    competitors = listOf(competitor)
                )
            ),
            aliases = emptyList(),
            competitorData = listOf(
                EventCompetitorData(
                    competitorCategory = EventCompetitorCategory(competitor, category),
                    readoutData = if (withResult) readout() else null
                )
            ),
            unmatchedReadoutData = emptyList()
        )
    }

    private fun readout(): EventReadoutData =
        EventReadoutData(
            result = EventResult(
                id = "result",
                raceId = "race",
                competitorId = "competitor",
                siNumber = 123456,
                cardType = 5,
                checkTimeSeconds = null,
                startTimeSeconds = 36_000,
                finishTimeSeconds = 37_200,
                readoutDateTimeIso = "2026-07-27T10:20:00",
                automaticStatus = true,
                resultStatus = ResultStatus.OK,
                points = 1,
                runTimeSeconds = 1_200,
                modified = false,
                sent = false,
                place = 1,
                categoryId = "category"
            ),
            punches = listOf(
                EventAliasPunch(
                    punch = EventPunch(
                        id = "punch",
                        raceId = "race",
                        resultId = "result",
                        cardNumber = 123456,
                        siCode = 31,
                        siTimeSeconds = 36_600,
                        originalSiTimeSeconds = 36_600,
                        punchType = SIRecordType.CONTROL,
                        order = 1,
                        punchStatus = PunchStatus.VALID,
                        splitSeconds = 600
                    ),
                    alias = null
                )
            )
        )

    private fun protectedCourse(): ProtectedCourseInfo =
        ProtectedCourseInfo(
            idealOrder = "Fox 1",
            sourceName = "course.kml",
            route = listOf(
                ProtectedCourseRoutePoint(35.75, -78.70),
                ProtectedCourseRoutePoint(35.76, -78.69)
            ),
            controlPoints = listOf(
                ProtectedCourseControlPoint(
                    controlId = "fox-1",
                    label = "Fox 1",
                    latitude = 35.755,
                    longitude = -78.695
                )
            )
        )
}
