package org.openardf.radiooracle.desktop

import org.junit.Assert.*
import org.junit.Test
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.*
import java.nio.file.Files

class DesktopPublicResultSeriesLoadingTest {
    @Test fun sprintDownloadPreservesTheFastLoopBackToTheSharedBeacon() {
        val base = EventProjectEditor.addCategory(EventProjectFactory.createEmptyProject("race", "Race", "2026-09-06T09:00"),
            "m21", "M21").raceData
        val controls = listOf(31, 99, 41).map {
            EventControl("c$it", "race", "$it", it, if (it == 99) ControlPointType.BEACON else ControlPointType.CONTROL)
        }
        val category = base.categories.single().copy(controlPoints = controls.mapIndexed { i, c ->
            EventControlPoint("v$i", "m21", c.siCode, c.type, i + 1, c.id)
        })
        val race = base.copy(controls = controls, categories = listOf(category), race = base.race.copy(raceType = RaceType.SPRINT))
        val course = ProtectedCourseInfo(sourceName = "Fixture", idealOrder = "31 41", courseObjects = listOf(
            ProtectedCourseObjectPoint("start", "S", ProtectedCourseObjectType.START, 40.0, -75.0),
            ProtectedCourseObjectPoint("finish", "F", ProtectedCourseObjectType.FINISH, 40.01, -75.0)
        ), controlPoints = controls.mapIndexed { i, c ->
            ProtectedCourseControlPoint(c.id, c.label, 40.001 + i * .001, -75.001, c.type)
        })
        // The first station visit is the spectator. The last leg from the beacon to the finish is solid.
        val geometry = requireNotNull(PrescribedCourseGeometry.forCategory(race, category, course, publication = true))
        val map = requireNotNull(geometry.routeMap("Sprint"))
        assertEquals(listOf(false, false, true, true, false), map.lineStrings.map { it.dashed })
        assertEquals(1, map.points.count { it.label == "Sp, B" })
        val samples = geometry.stops.filterNotNull().map { ProtectedCourseRoutePoint(it.latitude, it.longitude) }
            .toMutableList().apply { add(3, ProtectedCourseRoutePoint(40.004, -75.005)) }
        val sampled = course.copy(route = samples, sampledPointCount = samples.size)
        val projected = requireNotNull(PrescribedCourseGeometry.forCategory(race, category, sampled, publication = true))
        val download = requireNotNull(projected.routeMap("Sprint"))
        assertEquals(map.lineStrings.map { it.dashed }, download.lineStrings.map { it.dashed })
        assertEquals(3, download.lineStrings[2].points.size)
        assertEquals(map.points.size, download.points.size)
    }

    @Test fun missingMemberNeverProducesAPartialPublication() {
        val folder = Files.createTempDirectory("series-coverage-")
        val manifest = folder.resolve("series.radio-oracle.json")
        Files.writeString(manifest, EventSeriesFileJson.encode(EventSeriesFile(seriesId = "series", name = "Series", events = listOf(
            EventSeriesEvent("missing", "missing.json", 0, "Missing race")))))
        assertThrows(IllegalArgumentException::class.java) {
            loadPublicResultSeriesRaces(manifest, null, null, null, emptyMap(), EventAwardDisplayMode.FIRST_TO_THIRD)
        }
    }

    @Test fun courseInclusiveExportLoadsFrozenStoredDataAndResultsOnlySkipsItExplicitly() {
        val folder = Files.createTempDirectory("series-policy-")
        val manifest = folder.resolve("series.radio-oracle.json")
        val race = folder.resolve("race.json")
        var project = EventProjectEditor.addCategory(EventProjectFactory.createEmptyProject("race", "Race", "2026-09-06T09:00"), "m21", "M21")
        val info = ProtectedCourseInfo(sourceName = "current", route = listOf(ProtectedCourseRoutePoint(40.0, -75.0), ProtectedCourseRoutePoint(40.1, -75.0)))
        project = project.withStoredCourseInfo("m21", info, null)
        DesktopProjectFiles.write(race, project)
        Files.writeString(manifest, EventSeriesFileJson.encode(EventSeriesFile(seriesId = "series", name = "Series", events = listOf(EventSeriesEvent("race", "race.json", 0, "Race")))))
        val result = loadPublicResultSeriesRaces(manifest, race, project, null,
            mapOf("m21" to info.copy(sourceName = "stale")), EventAwardDisplayMode.FIRST_TO_THIRD, true).second.single()
        assertEquals(info, result.protectedCourseInfoByCategoryId.getValue("m21"))
        assertTrue(result.includeCourseDiagrams)
        val locked = project.withStoredCourseInfo("m21", info, "fixture-password")
        assertThrows(IllegalArgumentException::class.java) {
            loadPublicResultSeriesRaces(manifest, race, locked, null, emptyMap(), EventAwardDisplayMode.FIRST_TO_THIRD, true)
        }
        // Older Race Files protected the ideal order separately from the coordinates.
        val separate = locked.withStoredIdealOrder("m21", "Fox2 Fox1", "fixture-password")
        val unlocked = loadPublicResultSeriesRaces(manifest, race, separate, "fixture-password",
            emptyMap(), EventAwardDisplayMode.FIRST_TO_THIRD, true).second.single()
        assertEquals("Fox2 Fox1", unlocked.protectedCourseInfoByCategoryId.getValue("m21").idealOrder)
        val onlyResults = loadPublicResultSeriesRaces(manifest, race, locked, null, emptyMap(), EventAwardDisplayMode.FIRST_TO_THIRD, false).second.single()
        assertFalse(onlyResults.includeCourseDiagrams)
        assertTrue(onlyResults.protectedCourseInfoByCategoryId.isEmpty())
    }
}
