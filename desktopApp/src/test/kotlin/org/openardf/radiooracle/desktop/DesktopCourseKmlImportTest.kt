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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.EventCategoryDetails
import org.openardf.radiooracle.shared.event.EventControl
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.EventProjectEditor
import org.openardf.radiooracle.shared.event.EventProjectFactory
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectType
import java.nio.file.Files
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class DesktopCourseKmlImportTest {
    @Test
    fun importsSavedRoutesIntoCustomCategoriesWithoutFallbackAssumptions() {
        val kml = sampleKmlWithDuplicateM21Routes()
            .replaceFirst(
                "<name>M21</name>",
                "<name>Classic - 3 Foxes - 2.51 km - Short</name>" +
                    "<description>Route: Saved route\nCategories: Short</description>"
            )
            .replaceFirst(
                "<name>M21</name>",
                "<name>Classic - 5 Foxes - 4.13 km - Full</name>" +
                    "<description>Route: Saved route\nCategories: Full</description>"
            )
        val (updated, summary) = importCustomCategoryKml(kml, listOf("Full", "Short", "M21"))

        assertEquals(listOf("Short", "Full"), summary.matchedCategoryNames)
        assertEquals(2, summary.importedCategoryCount)
        assertTrue(summary.categoryAssumptions.isEmpty())
        assertTrue(summary.missingCategoryNames.isEmpty())
        assertTrue(updated.raceData.courseMappings.isEmpty())
        val categories = updated.raceData.categories.associate { it.category.name to it.category }
        assertEquals("31", categories.getValue("Short").courseInfo?.idealOrder)
        assertEquals("32", categories.getValue("Full").courseInfo?.idealOrder)
        assertNull(categories.getValue("M21").courseInfo)
    }

    @Test
    fun matchesWholeCustomNamesInRouteSuffixesAndExplicitDescriptions() {
        val variants = listOf(
            "Classic - 3 Foxes - 2.51 km - Shorter" to "",
            "Classic - 3 Foxes - 2.51 km - Junior - Short" to "",
            "Classic - 3 Foxes - 2.51 km - Shorter, Junior - Short" to "",
            "Course" to "Route: Saved route\nCategories: Shorter, Junior - Short\nClimb: 20m",
            "Course" to "Matching Categories: Shorter, Junior - Short",
            "Course" to "category: shorter",
            "Course (Shorter)" to ""
        )
        variants.forEach { (name, description) ->
            val kml = sampleKmlWithRouteName(name)
                .replace("<name>$name</name>", "<name>$name</name><description>$description</description>")
            val expected = when {
                name.endsWith("- Shorter") || name == "Course (Shorter)" || description == "category: shorter" -> listOf("Shorter")
                name.endsWith("- Junior - Short") && ',' !in name -> listOf("Junior - Short")
                else -> listOf("Shorter", "Junior - Short")
            }
            val (_, summary) = importCustomCategoryKml(kml, listOf("Short", "Shorter", "Junior - Short", "M21"))
            assertEquals("$name / $description", expected.toSet(), summary.matchedCategoryNames.toSet())
            assertTrue("$name / $description", summary.categoryAssumptions.isEmpty())
            assertTrue("$name / $description", summary.missingCategoryNames.isEmpty())
        }
    }

    @Test
    fun previewsAndCreatesMissingCustomMappingsFromExplicitCategoryDescriptions() {
        val kml = sampleKmlWithRouteName("Course")
            .replace("<name>Course</name>", "<name>Course</name><description>Categories: Short, Full</description>")
        val (_, preview) = importCustomCategoryKml(kml, listOf("Full", "M21"))
        assertEquals(listOf("Short"), preview.missingCategoryNames)
        assertEquals(listOf("Full"), preview.matchedCategoryNames)
        assertTrue(preview.categoryAssumptions.isEmpty())

        val (updated, summary) = importCustomCategoryKml(kml, listOf("Full", "M21"), createMissing = true)
        assertEquals(setOf("Short", "Full"), summary.matchedCategoryNames.toSet())
        assertEquals(listOf("Short"), summary.createdCategoryNames)
        assertEquals("Short", updated.raceData.courseMappings.single().category.name)
        assertNotNull(updated.raceData.courseMappings.single().category.courseInfo)
    }

    @Test
    fun explicitCustomCategoryMetadataTakesPrecedenceOverOtherRouteNameClues() {
        val kml = sampleKmlWithRouteName("Classic - 3 Foxes - M21")
            .replace("<name>Classic - 3 Foxes - M21</name>",
                "<name>Classic - 3 Foxes - M21</name><description>Categories: Short, Full</description>")
        val (_, summary) = importCustomCategoryKml(kml, listOf("M21", "Full"))
        assertEquals(listOf("Full"), summary.matchedCategoryNames)
        assertEquals(listOf("Short"), summary.missingCategoryNames)
        assertTrue(summary.categoryAssumptions.isEmpty())
    }

    @Test
    fun importsCustomCategoryNamesFromGpxDescription() {
        val path = Files.createTempFile("custom-category-description", ".gpx")
        try {
            Files.writeString(path, sampleGpxTrackWithCategoryDescription().replace("M21, W35, M50", "Short, Full"))
            val (_, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
                path, customCategoryProject(listOf("Full", "Short", "M21")), password = null,
                elevationProvider = { null }
            )
            assertEquals(setOf("Short", "Full"), summary.matchedCategoryNames.toSet())
            assertEquals(2, summary.importedCategoryCount)
            assertTrue(summary.categoryAssumptions.isEmpty())
        } finally {
            Files.deleteIfExists(path)
        }
    }

    private fun customCategoryProject(names: List<String>): EventProjectFile =
        names.fold(classicPresetProject()) { project, name ->
            EventProjectEditor.addCategory(project, categoryId = "cat-$name", name = name)
        }

    @Test
    fun namedGpxVisitsAndRepeatedKmlVerticesKeepTheSettersOrder() {
        val base = customCategoryProject(listOf("Blue"))
        val project = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val vertices = listOf("Start" to -79.0, "32" to -78.998, "31" to -78.999, "32" to -78.998, "Finish" to -78.997)
        // Untyped endpoint markers can carry SI timing codes just like numbered course stations.
        val stationCodes = mapOf("Start" to 200, "Finish" to 201, "31" to 31, "32" to 32)
        val markers = vertices.distinct().joinToString("") { (name, lon) ->
            "<Placemark><name>$name</name><description>SI=${stationCodes.getValue(name)}</description>" +
                "<Point><coordinates>$lon,35</coordinates></Point></Placemark>"
        }
        val coordinates = vertices.joinToString(" ") { (_, lon) -> "$lon,35" }
        val kml = "<kml><Document>$markers<Placemark><name>Blue</name><LineString><coordinates>$coordinates</coordinates></LineString></Placemark></Document></kml>"
        val gpx = "<gpx><rte><name>Blue</name>" + vertices.joinToString("") { (name, lon) ->
            """<rtept lat="35" lon="$lon"><name>$name</name><desc>SI=${stationCodes.getValue(name)}</desc></rtept>"""
        } + "</rte></gpx>"
        for ((suffix, content) in listOf(".kml" to kml, ".gpx" to gpx)) {
            val file = Files.createTempFile("orienteering-sprint", suffix)
            try {
                Files.writeString(file, content)
                val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(file, project, null,
                    createMissingControls = true, elevationProvider = { 100.0 })
                assertEquals(1, summary.importedCategoryCount)
                val categoryId = imported.raceData.categories.single().category.id
                val applied = DesktopAuthoritativeCourseImport.prepare(imported, setOf(categoryId), null)
                val race = applied.raceData
                val visits = race.categories.single().controlPoints
                assertEquals(listOf(32, 31, 32), visits.map { visit -> race.controls.single { it.id == visit.controlId }.siCode })
                assertTrue(race.controls.none { it.siCode == 200 || it.siCode == 201 })
                val stops = requireNotNull(race.categories.single().category.courseInfo).courseObjects
                assertEquals(ProtectedCourseObjectType.START, stops.first().type)
                assertEquals(ProtectedCourseObjectType.FINISH, stops.last().type)
                Files.writeString(file, if (suffix == ".kml") "<kml><Document>$markers</Document></kml>" else
                    "<gpx>" + vertices.distinct().joinToString("") { (name, lon) -> """<wpt lat="35" lon="$lon"><name>$name</name></wpt>""" } + "</gpx>")
                val reason = runCatching { DesktopCourseKmlImporter.importProtectedCourseInfo(file, project, null) }.exceptionOrNull()
                assertTrue(reason?.message.orEmpty().contains("required visit order"))
            } finally {
                Files.deleteIfExists(file)
            }
        }
    }

    @Test
    fun separateEndpointsDoNotReversePrescribedControlOrder() {
        val base = customCategoryProject(listOf("Blue"))
        val project = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val file = Files.createTempFile("prescribed-control-line", ".gpx")
        try {
            Files.writeString(file, """<gpx>
                <wpt lat="35" lon="-78.995"><name>Start</name></wpt>
                <wpt lat="35" lon="-79.001"><name>Finish</name></wpt>
                <rte><name>Blue</name>
                <rtept lat="35" lon="-79"><name>53</name></rtept>
                <rtept lat="35" lon="-78.998"><name>42</name></rtept>
                <rtept lat="35" lon="-78.996"><name>31</name></rtept>
                </rte></gpx>""")
            val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(file, project, null,
                createMissingControls = true, elevationProvider = { 100.0 })
            assertEquals(1, summary.importedCategoryCount)
            val race = imported.raceData
            val data = race.categories.single()
            assertEquals(listOf(53, 42, 31), EventControlCatalog.assignedControls(data, race.controls).map { it.siCode })
            val stops = requireNotNull(data.category.courseInfo).courseObjects
            assertEquals(-78.995, stops.first().longitude, 0.000001)
            assertEquals(-79.001, stops.last().longitude, 0.000001)
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun longClosedKmzLineIsAnOrienteeringCourse() {
        val base = customCategoryProject(listOf("Blue"))
        val project = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val codes = listOf(45, 31, 45)
        val points = listOf("Start" to 0, "31" to 10, "45" to 20, "Finish" to 0)
        fun coordinate(i: Int) = "${-79.0 + i * 0.0001},35"
        val markers = points.joinToString("") { (name, i) ->
            "<Placemark><name>$name</name><Point><coordinates>${coordinate(i)}</coordinates></Point></Placemark>"
        }
        // Extra vertices represent bends near the start, followed by three distinct visits and a return to start.
        val positions = List(22) { coordinate(-it) } + listOf(20, 10, 20, 0).map(::coordinate)
        val kml = "<kml><Document>$markers<Placemark><name>Blue</name><LineString><coordinates>" +
            positions.joinToString(" ") + "</coordinates></LineString></Placemark></Document></kml>"
        val file = Files.createTempFile("closed-course", ".kmz")
        try {
            java.util.zip.ZipOutputStream(Files.newOutputStream(file)).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("doc.kml"))
                zip.write(kml.toByteArray())
            }
            val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(file, project, null,
                createMissingControls = true, elevationProvider = { 100.0 })
            assertEquals(1, summary.importedCategoryCount)
            val race = imported.raceData
            assertEquals(codes, EventControlCatalog.assignedControls(race.categories.single(), race.controls).map { it.siCode })
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private fun importCustomCategoryKml(
        kml: String,
        names: List<String>,
        createMissing: Boolean = false
    ): Pair<EventProjectFile, DesktopCourseKmlImportSummary> {
        val path = Files.createTempFile("saved-foxes-and-routes", ".kml")
        return try {
            Files.writeString(path, kml)
            DesktopCourseKmlImporter.importProtectedCourseInfo(
                path, customCategoryProject(names), password = null,
                elevationProvider = { null }, createMissingCategories = createMissing
            )
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test
    fun importsRouteAsPlaintextWhenRaceFileIsNotEncrypted() {
        val kmlPath = Files.createTempFile("radio-oracle-plaintext-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = null,
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        assertEquals(1, summary.importedCategoryCount)
        assertEquals("31 32", category.idealOrder)
        assertEquals("31 32", category.courseInfo?.idealOrder)
        assertNull(category.encryptedIdealOrder)
        assertNull(category.encryptedCourseInfo)

        val cleared = DesktopCourseKmlImporter.clearStaleCourseMappings(updated, listOf("cat-m21"))
            .raceData.categories.single().category
        assertNull(cleared.idealOrder)
        assertNull(cleared.courseInfo)
    }

    @Test
    fun importsRouteDerivedCourseInfoIntoProtectedFields() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { point ->
                when {
                    point.longitude < -94.9990 -> 100.0
                    point.longitude < -94.9980 -> 112.0
                    else -> 108.0
                }
            }
        )

        val categoryData = updated.raceData.categories.single()
        val category = categoryData.category
        assertEquals(1, summary.matchedCategoryCount)
        assertEquals(listOf("cat-m21"), summary.matchedCategoryIds)
        assertEquals(listOf("M21"), summary.matchedCategoryNames)
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(2, summary.assignedCategoryControlCount)
        assertEquals(0, summary.changedControlLocationCount)
        assertEquals(0, summary.duplicateCategoryCount)
        assertTrue(summary.routeElevationPointCount > 0)
        assertEquals("", categoryData.legacyControlPointsText())
        assertTrue(categoryData.controlPoints.isEmpty())
        assertEquals("31 32", summary.categoryAssignmentUpdates.single().controlPointsText)
        assertNotNull(category.encryptedIdealOrder)
        assertNotNull(category.encryptedCourseInfo)
        assertEquals("31 32", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            category.encryptedCourseInfo!!,
            "course-key"
        )
        assertEquals("31 32", protectedCourseInfo.idealOrder)
        assertTrue(protectedCourseInfo.lengthMeters!! > 100)
        assertTrue(protectedCourseInfo.climbMeters!! >= 12)
        assertEquals(protectedCourseInfo.lengthMeters, category.lengthMeters)
        assertEquals(protectedCourseInfo.climbMeters, category.climbMeters)
        assertEquals(kmlPath.fileName.toString(), protectedCourseInfo.sourceName)
        assertEquals(summary.sourceSha256, protectedCourseInfo.sourceSha256)
        assertEquals(64, protectedCourseInfo.sourceSha256.length)
        assertTrue(protectedCourseInfo.route.isNotEmpty())
        assertEquals(listOf("Start", "31", "Mandatory point B", "32", "Finish"), protectedCourseInfo.courseObjects.map { it.label })
        assertTrue(protectedCourseInfo.courseObjects.all { it.elevationMeters != null })
        assertTrue(updated.raceData.controls.all { it.latitude == null && it.longitude == null })
    }

    @Test
    fun duplicateCategoryRoutesRequireSingleSelectedRoute() {
        val kmlPath = Files.createTempFile("radio-oracle-duplicate-category-routes", ".kml")
        Files.writeString(kmlPath, sampleKmlWithDuplicateM21Routes())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (defaultUpdated, defaultSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(1, defaultSummary.matchedCategoryCount)
        assertEquals(1, defaultSummary.importedCategoryCount)
        val duplicateAssignment = defaultSummary.duplicateRouteAssignments.single()
        assertEquals("cat-m21", duplicateAssignment.categoryId)
        assertEquals("M21", duplicateAssignment.categoryName)
        assertEquals(2, duplicateAssignment.routeChoices.size)
        assertEquals(duplicateAssignment.routeChoices.first().routeKey, duplicateAssignment.selectedRouteKey)
        val defaultCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(defaultUpdated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals("31", defaultCourseInfo.idealOrder)

        val (selectedUpdated, selectedSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            selectedDuplicateRouteChoices = mapOf(
                duplicateAssignment.categoryId to duplicateAssignment.routeChoices.last().routeKey
            )
        )

        assertEquals(1, selectedSummary.matchedCategoryCount)
        assertEquals(1, selectedSummary.importedCategoryCount)
        assertEquals(
            duplicateAssignment.routeChoices.last().routeKey,
            selectedSummary.duplicateRouteAssignments.single().selectedRouteKey
        )
        val selectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(selectedUpdated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals("32", selectedCourseInfo.idealOrder)
    }

    @Test
    fun importsSpeedSpecifiersIntoProtectedCourseInfo() {
        val kmlPath = Files.createTempFile("radio-oracle-course-speed", ".kml")
        Files.writeString(kmlPath, sampleKmlWithImportSpeedSpecifiers())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        assertEquals(1, summary.importedCategoryCount)
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )
        assertEquals(0.85, protectedCourseInfo.courseObjects.single { it.label == "Start" }.speedFactor ?: -1.0, 0.001)
        assertEquals(0.50, protectedCourseInfo.courseObjects.single { it.label == "31" }.speedFactor ?: -1.0, 0.001)
        assertEquals(1.20, protectedCourseInfo.courseObjects.single { it.label == "32" }.speedFactor ?: -1.0, 0.001)
        assertNull(protectedCourseInfo.courseObjects.single { it.label == "Finish" }.speedFactor)
        assertEquals(0.50, protectedCourseInfo.controlPoints.single { it.label == "31" }.speedFactor ?: -1.0, 0.001)
        assertEquals(1.20, protectedCourseInfo.controlPoints.single { it.label == "32" }.speedFactor ?: -1.0, 0.001)
    }

    @Test
    fun missingKmlFoxesAreNotDowngradedToMandatoryWaypoints() {
        val kmlPath = Files.createTempFile("2m Practice", ".kml")
        Files.writeString(kmlPath, sampleTwoMeterPracticeKml())
        val project = EventProjectEditor.addCategory(
            partialTwoMeterProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(listOf("Fox 2", "Fox 3", "Fox 4", "Fox 5"), summary.missingControlNames)
        assertEquals("'Fox 1' Beacon", protectedCourseInfo.idealOrder)
        assertEquals(
            emptyList<String>(),
            protectedCourseInfo.courseObjects
                .filter { it.type == ProtectedCourseObjectType.WAYPOINT }
                .map { it.label }
        )
    }

    @Test
    fun creatingMissingKmlFoxesImportsThemAsControls() {
        val kmlPath = Files.createTempFile("2m Practice", ".kml")
        Files.writeString(kmlPath, sampleTwoMeterPracticeKml())
        val project = EventProjectEditor.addCategory(
            partialTwoMeterProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 },
            createMissingControls = true
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(listOf("Fox 2", "Fox 3", "Fox 4", "Fox 5"), summary.createdControlNames)
        assertEquals(6, summary.matchedControlPointCount)
        assertEquals("'Fox 1' 'Fox 2' 'Fox 3' 'Fox 4' 'Fox 5' Beacon", protectedCourseInfo.idealOrder)
        assertEquals(
            listOf("'Fox 1'", "'Fox 2'", "'Fox 3'", "'Fox 4'", "'Fox 5'", "Beacon"),
            protectedCourseInfo.controlPoints.map { it.label }
        )
        assertEquals(
            listOf("SI=221", "SI=222", "SI=223", "SI=224", "SI=225", "SI=136"),
            protectedCourseInfo.controlPoints.map { it.description }
        )
        assertEquals(
            protectedCourseInfo.controlPoints.associate { it.controlId to it.description },
            protectedCourseInfo.courseObjects
                .filter { it.type == ProtectedCourseObjectType.CONTROL || it.type == ProtectedCourseObjectType.BEACON }
                .associate { it.id to it.description }
        )
    }

    @Test
    fun importsNonControlPointsVisitedByRouteAsMandatoryWaypoints() {
        val kmlPath = Files.createTempFile("radio-oracle-course-waypoint", ".kml")
        Files.writeString(kmlPath, sampleKmlWithMandatoryWaypoint())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(1, summary.importedCategoryCount)
        assertEquals("31 32", protectedCourseInfo.idealOrder)
        assertEquals(
            listOf("Start", "31", "Gate A", "32", "Finish"),
            protectedCourseInfo.courseObjects.map { it.label }
        )
        val waypoint = protectedCourseInfo.courseObjects.single { it.label == "Gate A" }
        assertEquals(ProtectedCourseObjectType.WAYPOINT, waypoint.type)
        assertEquals("31 32", summary.categoryAssignmentUpdates.single().controlPointsText)
    }

    @Test
    fun onlyIncludesCourseObjectsNearExplicitLineStringEndpoints() {
        val kmlPath = Files.createTempFile("radio-oracle-course-endpoints", ".kml")
        Files.writeString(kmlPath, sampleKmlWithSegmentOnlyCourseObjects())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(3, summary.matchedControlPointCount)
        assertEquals("31 32", protectedCourseInfo.idealOrder)
        assertEquals(listOf("31", "32"), protectedCourseInfo.controlPoints.map { it.label })
        assertEquals(
            listOf("Start", "31", "32", "Finish"),
            protectedCourseInfo.courseObjects.map { it.label }
        )
        assertEquals("31 32", summary.categoryAssignmentUpdates.single().controlPointsText)
    }

    @Test
    fun importsGpxWaypointsAndRoutesIntoProtectedFields() {
        val gpxPath = Files.createTempFile("radio-oracle-course", ".gpx")
        Files.writeString(gpxPath, sampleGpx())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(1, summary.routeCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals("31 32", protectedCourseInfo.idealOrder)
        assertEquals(gpxPath.fileName.toString(), protectedCourseInfo.sourceName)
        assertEquals(listOf("31", "32"), protectedCourseInfo.controlPoints.map { it.label })
        assertEquals("31 32", summary.categoryAssignmentUpdates.single().controlPointsText)
    }

    @Test
    fun ignoresNonFiniteOcadGpxRoutePointsBeforeCourseDisplay() {
        val gpxPath = Files.createTempFile("ocad-route-points", ".gpx")
        Files.writeString(gpxPath, sampleOcadGpxWithNamedRoutePointsAndInvalidCoordinate())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(2, summary.assignedCategoryControlCount)
        assertEquals("31 32", summary.categoryAssignmentUpdates.single().controlPointsText)
        assertEquals("fox1 fox2", protectedCourseInfo.idealOrder)
        assertTrue(protectedCourseInfo.route.all { it.latitude.isFinite() && it.longitude.isFinite() })

        val analysis = DesktopCourseAnalyzer.analyze(
            projectFile = updated,
            categoryId = "cat-m21",
            protectedCourseInfo = protectedCourseInfo,
            protectedIdealOrderText = null
        )
        val routeMap = requireNotNull(analysis.providedRouteSection?.routeMap)
        assertTrue(routeMap.points.all { it.xFraction.isFinite() && it.yFraction.isFinite() })
    }

    @Test
    fun courseAnalyzerImportSynthesizesM21RouteWhenNoLineStringExists() {
        val controlsOnlyPath = Files.createTempFile("radio-oracle-controls", ".kml")
        Files.writeString(controlsOnlyPath, controlsOnlyAnalyzerKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = controlsOnlyPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(1, summary.routeCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(3, summary.matchedControlPointCount)
        assertEquals(1, summary.matchedBeaconCount)
        assertEquals("31 32 M", protectedCourseInfo.idealOrder)
        assertEquals(listOf("Start", "31", "32", "M", "Finish"), protectedCourseInfo.courseObjects.map { it.label })
        assertEquals(listOf("31", "32", "M"), protectedCourseInfo.controlPoints.map { it.label })
        assertEquals("31 32 99B", summary.categoryAssignmentUpdates.single().controlPointsText)
    }

    @Test
    fun importedRouteRequiresBeaconBeforeFinishWhenLineStringStopsAtLastFox() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithExplicitBeaconAndFinishAfterRoute())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )
        assertEquals("31 32 M", protectedCourseInfo.idealOrder)
        assertEquals(listOf("Start", "31", "32", "M", "Finish"), protectedCourseInfo.courseObjects.map { it.label })
        assertEquals("31 32 99B", summary.categoryAssignmentUpdates.single().controlPointsText)
        assertEquals(-94.9960, protectedCourseInfo.route.last().longitude, 0.000001)
        assertTrue(protectedCourseInfo.route.any { kotlin.math.abs(it.longitude - -94.9970) < 0.000001 })
        assertTrue(protectedCourseInfo.lengthMeters!! > 250)
    }

    @Test
    fun importedRouteKeepsLastLineStringPointAsFinishWhenNoFinishPlacemarkExists() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithBeaconAndInferredFinish())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, _) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )
        assertEquals("31 32 M", protectedCourseInfo.idealOrder)
        assertEquals(-94.9960, protectedCourseInfo.route.last().longitude, 0.000001)
        assertTrue(protectedCourseInfo.route.dropLast(1).any { kotlin.math.abs(it.longitude - -94.9970) < 0.000001 })
        assertEquals(listOf("M", "Finish"), protectedCourseInfo.courseObjects.takeLast(2).map { it.label })
        assertEquals("Finish", protectedCourseInfo.courseObjects.last().label)
        assertEquals(-94.9960, protectedCourseInfo.courseObjects.last().longitude, 0.000001)
    }

    @Test
    fun assumesM21ForSingleRouteWithoutCategoryIndicator() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithRouteName("Course"))
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(1, summary.matchedCategoryCount)
        assertEquals(listOf("M21"), summary.matchedCategoryNames)
        assertEquals(listOf(DesktopCourseKmlCategoryAssumption("Course", "M21")), summary.categoryAssumptions)
        assertNotNull(updated.raceData.categories.single { it.category.name == "M21" }.category.encryptedCourseInfo)
    }

    @Test
    fun assumesCategoriesButSkipsAssumedRoutesWithoutMatchedControls() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithUnnamedRoutes(listOf("Course A", "Course B", "Course C")))
        val project = listOf("M21", "M40", "W21").fold(
            classicPresetProject()
        ) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(3, summary.matchedCategoryCount)
        assertEquals(listOf("M21"), summary.matchedCategoryNames)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(2, summary.rejectedRoutes.size)
        assertEquals(setOf("M40", "W21"), summary.rejectedRoutes.map { it.categoryName }.toSet())
        assertEquals(
            listOf(
                DesktopCourseKmlCategoryAssumption("Course A", "M21"),
                DesktopCourseKmlCategoryAssumption("Course B", "M40"),
                DesktopCourseKmlCategoryAssumption("Course C", "W21")
            ),
            summary.categoryAssumptions
        )
        assertNotNull(updated.raceData.categories.single { it.category.name == "M21" }.category.encryptedCourseInfo)
        assertNull(updated.raceData.categories.single { it.category.name == "M40" }.category.encryptedCourseInfo)
        assertNull(updated.raceData.categories.single { it.category.name == "W21" }.category.encryptedCourseInfo)
    }

    @Test
    fun importsCategoryCourseInfoFromControlsProjectedOntoEachRoute() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithThreeCategoryRoutes())
        val project = listOf("M21", "M50", "W65").fold(
            classicPresetProject()
        ) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        fun protectedInfo(categoryName: String) = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single { it.category.name == categoryName }.category.encryptedCourseInfo),
            "course-key"
        )

        assertEquals(3, summary.importedCategoryCount)
        assertEquals(14, summary.assignedCategoryControlCount)
        assertEquals(listOf("31", "32", "33", "34", "35", "M"), protectedInfo("M21").controlPoints.map { it.label })
        assertEquals(listOf("31", "33", "35", "M"), protectedInfo("M50").controlPoints.map { it.label })
        assertEquals(listOf("32", "34", "35", "M"), protectedInfo("W65").controlPoints.map { it.label })
        assertEquals(listOf("Start", "31", "33", "35", "M", "Finish"), protectedInfo("M50").courseObjects.map { it.label })
    }

    @Test
    fun importsSprintRoutesForAllCategoriesEmbeddedInLineStringNames() {
        val kmlPath = Files.createTempFile("Sprint", ".kml")
        Files.writeString(kmlPath, sampleKmlWithSprintCategoryRouteNames())
        val expectedCategoryNames = listOf("M21", "M50", "W35", "M60", "W55", "M16", "W19", "W75", "M70")
        val project = (expectedCategoryNames + "W21").fold(
            classicPresetProject(raceName = "Sprint Test", startDateTimeIso = "2026-06-11T09:00")
        ) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        fun courseLength(categoryName: String): Int = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single { it.category.name == categoryName }.category.encryptedCourseInfo),
            "course-key"
        ).lengthMeters!!

        assertEquals(4, summary.routeCount)
        assertEquals(expectedCategoryNames.size, summary.matchedCategoryCount)
        assertEquals(expectedCategoryNames.toSet(), summary.matchedCategoryNames.toSet())
        assertEquals(expectedCategoryNames.size, summary.importedCategoryCount)
        assertEquals(null, updated.raceData.categories.single { it.category.name == "W21" }.category.encryptedCourseInfo)

        val sprint10Length = courseLength("M21")
        val sprint8Length = courseLength("M50")
        val sprint7Length = courseLength("M60")
        val sprint6Length = courseLength("M16")
        assertEquals(sprint8Length, courseLength("W35"))
        assertEquals(sprint7Length, courseLength("W55"))
        assertEquals(sprint6Length, courseLength("W19"))
        assertEquals(sprint6Length, courseLength("W75"))
        assertEquals(sprint6Length, courseLength("M70"))
        assertTrue(sprint10Length < sprint8Length)
        assertTrue(sprint8Length < sprint7Length)
        assertTrue(sprint7Length < sprint6Length)
    }

    @Test
    fun importsSprintRoutesForCategoriesListedInLineStringDescriptions() {
        val kmlPath = Files.createTempFile("Sprint Described Courses", ".kml")
        Files.writeString(kmlPath, sampleKmlWithSprintCategoryRouteDescriptions())
        val expectedCategoryNames = listOf("M21", "M50", "W35", "M60", "W55", "M16", "W19", "W75", "M70")
        val project = (expectedCategoryNames + "W21").fold(
            classicPresetProject(raceName = "Sprint Test", startDateTimeIso = "2026-06-11T09:00")
        ) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        fun courseLength(categoryName: String): Int = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single { it.category.name == categoryName }.category.encryptedCourseInfo),
            "course-key"
        ).lengthMeters!!

        assertEquals(4, summary.routeCount)
        assertEquals(emptyList<DesktopCourseKmlCategoryAssumption>(), summary.categoryAssumptions)
        assertEquals(expectedCategoryNames.size, summary.matchedCategoryCount)
        assertEquals(expectedCategoryNames.toSet(), summary.matchedCategoryNames.toSet())
        assertEquals(expectedCategoryNames.size, summary.importedCategoryCount)
        assertEquals(null, updated.raceData.categories.single { it.category.name == "W21" }.category.encryptedCourseInfo)
        assertTrue(courseLength("M21") < courseLength("M50"))
        assertEquals(courseLength("M50"), courseLength("W35"))
        assertEquals(courseLength("M60"), courseLength("W55"))
        assertEquals(courseLength("M16"), courseLength("W19"))
        assertEquals(courseLength("M16"), courseLength("W75"))
        assertEquals(courseLength("M16"), courseLength("M70"))
    }

    @Test
    fun importsGpxTrackForCategoriesListedInDescription() {
        val gpxPath = Files.createTempFile("radio-oracle-described-track", ".gpx")
        Files.writeString(gpxPath, sampleGpxTrackWithCategoryDescription())
        val project = listOf("M21", "W35", "M50").fold(classicPresetProject()) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (_, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(1, summary.routeCount)
        assertEquals(emptyList<DesktopCourseKmlCategoryAssumption>(), summary.categoryAssumptions)
        assertEquals(3, summary.matchedCategoryCount)
        assertEquals(setOf("M21", "W35", "M50"), summary.matchedCategoryNames.toSet())
        assertEquals(3, summary.importedCategoryCount)
    }

    @Test
    fun skipsMatchedRoutesWhoseLineStringsDoNotMatchCourseControls() {
        val kmlPath = Files.createTempFile("radio-oracle-mixed-routes", ".kml")
        Files.writeString(kmlPath, sampleKmlWithMixedValidAndInvalidRoutes())
        val project = listOf("M21", "M50", "W65").fold(classicPresetProject()) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        assertEquals(3, summary.matchedCategoryCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(listOf("M21"), summary.matchedCategoryNames)
        assertEquals(2, summary.rejectedRoutes.size)
        assertEquals(setOf("M50", "W65"), summary.rejectedRoutes.map { it.categoryName }.toSet())
        assertTrue(summary.rejectedRoutes.any { it.reason.contains("start endpoint") })
        assertTrue(summary.rejectedRoutes.any { it.reason.contains("has no endpoint near any matched fox controls") })
        assertNotNull(updated.raceData.categories.single { it.category.name == "M21" }.category.encryptedCourseInfo)
        assertNull(updated.raceData.categories.single { it.category.name == "M50" }.category.encryptedCourseInfo)
        assertNull(updated.raceData.categories.single { it.category.name == "W65" }.category.encryptedCourseInfo)
        assertEquals(1, summary.categoryAssignmentUpdates.size)
        assertEquals("M21", summary.categoryAssignmentUpdates.single().categoryName)
    }

    @Test
    fun analyzerIgnoresPartialCourseObjectLineStringsBeforeAssigningRouteCandidates() {
        val kmlPath = Files.createTempFile("radio-oracle-course-objects", ".kml")
        Files.writeString(kmlPath, sampleKmlWithCourseRouteAndPartialCourseObjectLines())
        val project = listOf("M21", "M50", "W65").fold(classicPresetProject()) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        // Only the complete Start-to-Finish line through the Beacon is a route candidate. The
        // mandatory/corridor lines must not consume fallback categories or surface as bad routes.
        assertEquals(1, summary.routeCount)
        assertEquals(listOf("M21"), summary.matchedCategoryNames)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(emptyList<DesktopCourseKmlRejectedRoute>(), summary.rejectedRoutes)
        assertEquals(emptyList<DesktopCourseKmlCategoryAssumption>(), summary.categoryAssumptions)
        assertNotNull(updated.raceData.categories.single { it.category.name == "M21" }.category.encryptedCourseInfo)
        assertNull(updated.raceData.categories.single { it.category.name == "M50" }.category.encryptedCourseInfo)
        assertNull(updated.raceData.categories.single { it.category.name == "W65" }.category.encryptedCourseInfo)
    }

    @Test
    fun sprintAnalyzerAlsoRequiresRouteCandidatesToIntersectSpectator() {
        val kmlPath = Files.createTempFile("radio-oracle-sprint-course-objects", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithRouteThatSkipsSpectator())
        val project = EventProjectEditor.addCategory(
            sprintPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (_, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(1, summary.routeCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(emptyList<DesktopCourseKmlDuplicateRouteAssignment>(), summary.duplicateRouteAssignments)
        assertEquals(emptyList<DesktopCourseKmlRejectedRoute>(), summary.rejectedRoutes)
    }

    @Test
    fun sprintAnalyzerRequiresBeaconTransitionAndTerminalVisitsWhenNoSpectatorIsUsed() {
        val kmlPath = Files.createTempFile("radio-oracle-sprint-beacon-transition", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithBeaconTransition())
        val project = EventProjectEditor.addCategory(
            sprintPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (_, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        // The accepted route visits Beacon before and after a fast fox. The competing LineString
        // reaches Beacon only after the fast fox, so it cannot supply the missing transition.
        assertEquals(1, summary.routeCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(emptyList<DesktopCourseKmlDuplicateRouteAssignment>(), summary.duplicateRouteAssignments)
        assertEquals(emptyList<DesktopCourseKmlRejectedRoute>(), summary.rejectedRoutes)
    }

    @Test
    fun optionallyCreatesMissingCategoriesListedInSprintRouteNames() {
        val kmlPath = Files.createTempFile("Sprint", ".kml")
        Files.writeString(kmlPath, sampleKmlWithSprintCategoryRouteNames())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(raceName = "Sprint Test", startDateTimeIso = "2026-06-11T09:00"),
            categoryId = "cat-m21",
            name = "M21"
        )
        val expectedMissingCategoryNames = listOf("M50", "W35", "M60", "W55", "M16", "W19", "W75", "M70")

        val (withoutCreatedCategories, withoutCreatedSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )
        val (withCreatedMappings, withCreatedSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingCategories = true,
            missingCategoryIdFactory = { name -> "cat-${name.lowercase()}" }
        )

        assertEquals(expectedMissingCategoryNames, withoutCreatedSummary.missingCategoryNames)
        assertEquals(emptyList<String>(), withoutCreatedSummary.createdCategoryNames)
        assertEquals(listOf("M21"), withoutCreatedCategories.raceData.categories.map { it.category.name })
        assertEquals(1, withoutCreatedSummary.importedCategoryCount)

        assertEquals(expectedMissingCategoryNames, withCreatedSummary.missingCategoryNames)
        assertEquals(expectedMissingCategoryNames, withCreatedSummary.createdCategoryNames)
        assertEquals(listOf("M21"), withCreatedMappings.raceData.categories.map { it.category.name })
        assertEquals(expectedMissingCategoryNames, withCreatedMappings.raceData.courseMappings.map { it.category.name })
        assertEquals(true, withCreatedMappings.raceData.courseMappings.single { it.category.name == "M50" }.category.isMan)
        assertEquals(false, withCreatedMappings.raceData.courseMappings.single { it.category.name == "W35" }.category.isMan)
        assertEquals(9, withCreatedSummary.importedCategoryCount)
        assertNotNull(
            withCreatedMappings.raceData.courseMappings
                .single { it.category.name == "W35" }
                .category.encryptedCourseInfo
        )
        assertNotNull(
            withCreatedMappings.raceData.courseMappings
                .single { it.category.name == "M70" }
                .category.encryptedCourseInfo
        )
    }

    @Test
    fun selectedMissingMappingsDoNotBlockExistingCategoryRouteUpdates() {
        val kmlPath = Files.createTempFile("Sprint", ".kml")
        Files.writeString(kmlPath, sampleKmlWithSprintCategoryRouteNames())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(raceName = "Sprint Test", startDateTimeIso = "2026-06-11T09:00"),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            missingCategoryNamesToCreate = setOf("W35"),
            missingCategoryIdFactory = { name -> "cat-${name.lowercase()}" }
        )

        assertEquals(listOf("W35"), summary.createdCategoryNames)
        assertEquals(listOf("M21"), updated.raceData.categories.map { it.category.name })
        assertEquals(listOf("W35"), updated.raceData.courseMappings.map { it.category.name })
        assertEquals(2, summary.importedCategoryCount)
        assertNotNull(
            updated.raceData.categories
                .single { it.category.name == "M21" }
                .category.encryptedCourseInfo
        )
        assertNotNull(
            updated.raceData.courseMappings
                .single { it.category.name == "W35" }
                .category.encryptedCourseInfo
        )
        assertFalse(updated.raceData.categories.any { it.category.name == "M50" })
    }

    @Test
    fun previewsMissingCategoriesWhenNoExistingCategoryOrControlMatches() {
        val kmlPath = Files.createTempFile("Sprint", ".kml")
        Files.writeString(kmlPath, sampleRouteOnlyKmlWithCategoryNames())
        val project = classicPresetProject(raceName = "Sprint Test", startDateTimeIso = "2026-06-11T09:00")
        val expectedMissingCategoryNames = listOf("M21", "W35")

        val (withoutCreatedCategories, withoutCreatedSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )
        val (withCreatedCategories, withCreatedSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingCategories = true,
            missingCategoryIdFactory = { name -> "cat-${name.lowercase()}" }
        )

        assertEquals(expectedMissingCategoryNames, withoutCreatedSummary.missingCategoryNames)
        assertEquals(emptyList<String>(), withoutCreatedSummary.createdCategoryNames)
        assertEquals(0, withoutCreatedSummary.matchedCategoryCount)
        assertEquals(0, withoutCreatedSummary.matchedControlPointCount)
        assertEquals(0, withoutCreatedSummary.importedCategoryCount)
        assertEquals(emptyList<String>(), withoutCreatedCategories.raceData.categories.map { it.category.name })

        assertEquals(expectedMissingCategoryNames, withCreatedSummary.missingCategoryNames)
        assertEquals(expectedMissingCategoryNames, withCreatedSummary.createdCategoryNames)
        assertEquals(emptyList<String>(), withCreatedCategories.raceData.categories.map { it.category.name })
        assertEquals(expectedMissingCategoryNames, withCreatedCategories.raceData.courseMappings.map { it.category.name })
        assertEquals(2, withCreatedSummary.matchedCategoryCount)
        assertEquals(2, withCreatedSummary.importedCategoryCount)
        assertNotNull(
            withCreatedCategories.raceData.courseMappings
                .single { it.category.name == "M21" }
                .category.encryptedCourseInfo
        )
        assertNotNull(
            withCreatedCategories.raceData.courseMappings
                .single { it.category.name == "W35" }
                .category.encryptedCourseInfo
        )
    }

    @Test
    fun importsOnlySelectedMissingCourseMappings() {
        val kmlPath = Files.createTempFile("Sprint", ".kml")
        Files.writeString(kmlPath, sampleRouteOnlyKmlWithCategoryNames())
        val project = classicPresetProject(raceName = "Sprint Test", startDateTimeIso = "2026-06-11T09:00")

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            missingCategoryNamesToCreate = setOf("M21"),
            missingCategoryIdFactory = { name -> "cat-${name.lowercase()}" }
        )

        assertEquals(listOf("M21", "W35"), summary.missingCategoryNames)
        assertEquals(listOf("M21"), summary.createdCategoryNames)
        assertEquals(emptyList<String>(), updated.raceData.categories.map { it.category.name })
        assertEquals(listOf("M21"), updated.raceData.courseMappings.map { it.category.name })
        assertEquals(1, summary.matchedCategoryCount)
        assertEquals(1, summary.importedCategoryCount)
        assertNotNull(
            updated.raceData.courseMappings
                .single { it.category.name == "M21" }
                .category.encryptedCourseInfo
        )
    }

    @Test
    fun createsMissingControlsBeforeImportingCreatedCategoryRoutes() {
        val kmlPath = Files.createTempFile("Sprint Practice", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithSiDescriptions())
        val project = EventProjectFactory.createEmptyProject(
            raceId = "race",
            raceName = "Sprint Practice",
            startDateTimeIso = "2026-06-11T09:00"
        )

        val (previewProject, previewSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )
        val (updatedProject, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingCategories = true,
            createMissingControls = true,
            missingCategoryIdFactory = { name -> "cat-${name.lowercase()}" }
        )

        assertEquals(listOf("M21"), previewSummary.missingCategoryNames)
        assertEquals(listOf("1", "2", "S", "1F", "Beacon"), previewSummary.missingControlNames)
        assertEquals(emptyList<String>(), previewProject.raceData.controls.map { it.label })

        assertEquals(listOf("M21"), summary.createdCategoryNames)
        assertEquals(listOf("1", "2", "S", "1F", "Beacon"), summary.createdControlNames)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(0, summary.assignedCategoryControlCount)
        assertEquals(emptyList<DesktopCourseKmlCategoryAssignmentUpdate>(), summary.categoryAssignmentUpdates)
        assertEquals(
            emptyList<String>(),
            updatedProject.raceData.categories.map { it.category.name }
        )
        assertEquals(
            listOf("M21"),
            updatedProject.raceData.courseMappings.map { it.category.name }
        )
        assertEquals(
            listOf("M", "S", "1", "2", "F1"),
            updatedProject.raceData.controls.map { it.label }
        )
        assertEquals(
            listOf("Beacon", "S", "1", "2", "1F"),
            updatedProject.raceData.controls.map { it.publicLabel }
        )
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updatedProject.raceData.courseMappings.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(5, protectedCourseInfo.controlPoints.size)
        assertEquals("1 2 S 1F Beacon", protectedCourseInfo.idealOrder)
        assertNotNull(updatedProject.raceData.courseMappings.single().category.encryptedIdealOrder)
    }

    @Test
    fun importsOcadVhfOnlyGpxAsCreatedCourseMappingWithMissingControls() {
        val gpxPath = Files.createTempFile("2027-Scout-Setting-VHF-only.Courses", ".gpx")
        Files.writeString(gpxPath, sampleOcadVhfOnlyGpx())
        val project = EventProjectFactory.createEmptyProject(
            raceId = "race",
            raceName = "Testing File",
            startDateTimeIso = "2026-07-05T09:00"
        )

        val (previewProject, previewSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { it.elevationMeters }
        )
        val (updatedProject, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { it.elevationMeters },
            createMissingCategories = true,
            createMissingControls = true,
            missingCategoryIdFactory = { name -> "cat-${name.lowercase()}" }
        )

        assertEquals(1, previewSummary.routeCount)
        assertEquals(listOf("M21"), previewSummary.missingCategoryNames)
        assertEquals(listOf("V1", "V2", "V3", "V4", "V5"), previewSummary.missingControlNames)
        assertEquals(emptyList<String>(), previewProject.raceData.controls.map { it.label })

        assertEquals(listOf("M21"), summary.createdCategoryNames)
        assertEquals(listOf("V1", "V2", "V3", "V4", "V5"), summary.createdControlNames)
        assertEquals(1, summary.matchedCategoryCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(0, summary.assignedCategoryControlCount)
        assertEquals(emptyList<DesktopCourseKmlCategoryAssignmentUpdate>(), summary.categoryAssignmentUpdates)
        assertEquals(emptyList<String>(), updatedProject.raceData.categories.map { it.category.name })
        assertEquals(listOf("M21"), updatedProject.raceData.courseMappings.map { it.category.name })
        assertEquals(listOf("1", "2", "3", "4", "5"), updatedProject.raceData.controls.map { it.label })
        assertEquals(listOf("V1", "V2", "V3", "V4", "V5"), updatedProject.raceData.controls.map { it.publicLabel })
        assertEquals(
            updatedProject,
            DesktopCourseKmlImporter.applyCategoryAssignmentUpdates(
                projectFile = updatedProject,
                updates = listOf(
                    DesktopCourseKmlCategoryAssignmentUpdate(
                        categoryId = updatedProject.raceData.courseMappings.single().category.id,
                        categoryName = "M21",
                        controlPointsText = "31 32 33 34 35",
                        controls = emptyList()
                    )
                )
            )
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updatedProject.raceData.courseMappings.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals("V1 V2 V4 V5 V3", protectedCourseInfo.idealOrder)
        assertEquals(
            listOf("Start", "V1", "V2", "V4", "V5", "V3", "VMO", "Finish"),
            protectedCourseInfo.courseObjects.map { it.label }
        )
        assertEquals(listOf("M21"), protectedCourseStateCategories(updatedProject.raceData).map { it.category.name })
    }

    @Test
    fun pointOnlySprintImportPromotesImportedNamesToPublicLabelsNotNotes() {
        val kmlPath = Files.createTempFile("Sprint All controls", ".kml")
        Files.writeString(kmlPath, samplePointOnlySprintAllControlsKml())
        val baseProject = sprintPresetProject()
        val project = baseProject.copy(
            raceData = baseProject.raceData.copy(
                controls = baseProject.raceData.controls.map { control ->
                    val staleImportedName = when (control.label) {
                        in listOf("1", "2", "3", "4", "5") -> control.label
                        "F1" -> "1F"
                        "F2" -> "2F"
                        "F3" -> "3F"
                        "F4" -> "4F"
                        "F5" -> "5F"
                        "M" -> "B"
                        else -> ""
                    }
                    control.copy(
                        publicLabel = null,
                        notes = staleImportedName.takeIf { it.isNotBlank() }
                    )
                }
            )
        )

        val (updatedProject, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingControls = true,
            requireRoutes = false
        )

        assertEquals(0, summary.routeCount)
        assertEquals(11, summary.matchedControlPointCount)
        assertEquals(emptyList<String>(), summary.createdControlNames)
        assertEquals(
            listOf("1", "2", "3", "4", "5", "1F", "2F", "3F", "4F", "5F", null, "B"),
            updatedProject.raceData.controls.map { it.publicLabel }
        )
        assertEquals(
            List(12) { null },
            updatedProject.raceData.controls.map { it.notes }
        )
    }

    @Test
    fun pointOnlySprintImportKeepsCreatedFastControlsWhenRaceFileStartedClassic() {
        val kmlPath = Files.createTempFile("Sprint All controls", ".kml")
        Files.writeString(kmlPath, samplePointOnlySprintAllControlsKml())
        val baseProject = classicPresetProject()
        val project = baseProject.copy(
            raceData = baseProject.raceData.copy(
                controls = baseProject.raceData.controls.map { control ->
                    val staleImportedName = when (control.label) {
                        in listOf("1", "2", "3", "4", "5") -> control.label
                        "M" -> "B"
                        else -> ""
                    }
                    control.copy(
                        publicLabel = null,
                        notes = staleImportedName.takeIf { it.isNotBlank() }
                    )
                }
            )
        )

        val (updatedProject, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingControls = true,
            requireRoutes = false
        )

        assertEquals(11, summary.matchedControlPointCount)
        assertEquals(listOf("1F", "2F", "3F", "4F", "5F"), summary.createdControlNames)
        assertEquals(emptyList<String>(), summary.deletedControlNames)
        assertEquals(
            listOf("1", "2", "3", "4", "5", "1F", "2F", "3F", "4F", "5F", "B"),
            updatedProject.raceData.controls.map { it.publicLabel }
        )
        assertEquals(
            List(11) { null },
            updatedProject.raceData.controls.map { it.notes }
        )
    }

    @Test
    fun pointOnlySprintImportPromotesChampionshipSiLabelsFromNotesToPublicLabels() {
        val kmlPath = Files.createTempFile("Sprint All controls", ".kml")
        Files.writeString(kmlPath, samplePointOnlySprintAllControlsKml())
        val baseProject = sprintPresetProject()
        val projectWithControls = baseProject.copy(
            raceData = baseProject.raceData.copy(
                controls = listOf(
                    EventControl("control-b-136-beacon", "race", "B", 136, ControlPointType.BEACON, notes = "B"),
                    EventControl("control-s-137-separator", "race", "S", 137, ControlPointType.SEPARATOR, notes = "S"),
                    EventControl("control-1-161-control", "race", "1", 161, ControlPointType.CONTROL, notes = "1"),
                    EventControl("control-2-162-control", "race", "2", 162, ControlPointType.CONTROL, notes = "2"),
                    EventControl("control-3-163-control", "race", "3", 163, ControlPointType.CONTROL, notes = "3"),
                    EventControl("control-4-164-control", "race", "4", 164, ControlPointType.CONTROL, notes = "4"),
                    EventControl("control-5-165-control", "race", "5", 165, ControlPointType.CONTROL, notes = "5"),
                    EventControl("control-1f-171-control", "race", "1F", 171, ControlPointType.CONTROL, notes = "1F"),
                    EventControl("control-2f-172-control", "race", "2F", 172, ControlPointType.CONTROL, notes = "2F"),
                    EventControl("control-3f-173-control", "race", "3F", 173, ControlPointType.CONTROL, notes = "3F"),
                    EventControl("control-4f-174-control", "race", "4F", 174, ControlPointType.CONTROL, notes = "4F"),
                    EventControl("control-5f-175-control", "race", "5F", 175, ControlPointType.CONTROL, notes = "5F")
                )
            )
        )
        val projectWithCategory = EventProjectEditor.addCategory(
            projectFile = projectWithControls,
            categoryId = "cat-m21",
            name = "M21"
        )
        val project = EventProjectEditor.replaceCategoryAssignedControls(
            projectFile = projectWithCategory,
            categoryId = "cat-m21",
            controlIds = projectWithCategory.raceData.controls.map { it.id },
            controlPointIdFactory = { index -> "cp-$index" }
        )

        val (updatedProject, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingControls = true,
            requireRoutes = false
        )

        assertEquals(
            "missing=${summary.missingControlNames} created=${summary.createdControlNames} deleted=${summary.deletedControlNames}",
            11,
            summary.matchedControlPointCount
        )
        assertEquals(emptyList<String>(), summary.createdControlNames)
        assertEquals(emptyList<String>(), summary.deletedControlNames)
        assertEquals(11, summary.controlPublicLabelUpdateCount)
        assertEquals(11, summary.changedControlLocationCount)
        assertFalse(summary.isControlLocationNoOp)
        assertEquals(
            listOf("B", null, "1", "2", "3", "4", "5", "1F", "2F", "3F", "4F", "5F"),
            updatedProject.raceData.controls.map { it.publicLabel }
        )
        assertEquals(
            listOf(null, "S", null, null, null, null, null, null, null, null, null, null),
            updatedProject.raceData.controls.map { it.notes }
        )
        assertEquals(0, updatedProject.raceData.controls.count { it.latitude != null && it.longitude != null })
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updatedProject.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(11, protectedCourseInfo.controlPoints.size)
        assertEquals(
            setOf("B", "1", "2", "3", "4", "5", "1F", "2F", "3F", "4F", "5F"),
            protectedCourseInfo.controlPoints.map { it.label }.toSet()
        )
    }

    @Test
    fun controlsImportIgnoresCorridorLineStringsForSprintFoxoringAndClassic() {
        val kmlPath = Files.createTempFile("Sprint Course Objects", ".kml")
        Files.writeString(kmlPath, sampleSprintCourseObjectsWithCorridorLineStringsKml())
        val projects = listOf(RaceType.SPRINT, RaceType.FOXORING, RaceType.CLASSIC).map { raceType ->
            sprintControlPresetProject(raceType = raceType)
        }.map { project ->
            listOf("M21", "M50", "M60").fold(project) { currentProject, categoryName ->
                EventProjectEditor.addCategory(
                    currentProject,
                    categoryId = "${currentProject.raceData.race.raceType}-$categoryName",
                    name = categoryName
                )
            }
        }

        val summaries = projects.mapIndexed { index, project ->
            val (_, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
                path = kmlPath,
                projectFile = project,
                password = "course-key-$index",
                elevationProvider = { null },
                createMissingControls = true,
                requireRoutes = false
            )
            summary
        }

        summaries.forEach { summary ->
            assertEquals(0, summary.routeCount)
            assertEquals(0, summary.matchedCategoryCount)
            assertEquals(0, summary.importedCategoryCount)
            assertEquals(emptyList<DesktopCourseKmlRejectedRoute>(), summary.rejectedRoutes)
            assertEquals(emptyList<DesktopCourseKmlCategoryAssumption>(), summary.categoryAssumptions)
            assertEquals(emptyList<String>(), summary.createdControlNames)
            assertEquals(11, summary.matchedControlPointCount)
        }
    }

    @Test
    fun controlsImportKeepsCategoryLineStringWithStartAndFinishEndpoints() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithValidEndpointRoute())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (_, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            requireRoutes = false
        )

        assertEquals(1, summary.routeCount)
        assertEquals(1, summary.matchedCategoryCount)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(emptyList<DesktopCourseKmlRejectedRoute>(), summary.rejectedRoutes)
    }

    @Test
    fun matchesImportedFoxLabelsToExistingControlsByInferredSiCode() {
        val kmlPath = Files.createTempFile("radio-oracle-foxoring-si-labels", ".kml")
        Files.writeString(kmlPath, sampleFoxoringKmlWithSiCodeLabeledControls())
        val emptyProject = EventProjectFactory.createEmptyProject(
            raceId = "race",
            raceName = "Foxoring Import",
            startDateTimeIso = "2026-06-24T09:00"
        )
        val baseProject = emptyProject.copy(
            raceData = emptyProject.raceData.copy(
                controls = listOf(
                    EventControl("control-fox1-31-control", "race", "FOX 1", 31, ControlPointType.CONTROL),
                    EventControl("control-32-32-control", "race", "32", 32, ControlPointType.CONTROL),
                    EventControl("control-33-33-control", "race", "33", 33, ControlPointType.CONTROL),
                    EventControl("control-41-41-control", "race", "41", 41, ControlPointType.CONTROL),
                    EventControl("control-42-42-control", "race", "42", 42, ControlPointType.CONTROL)
                )
            )
        )
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingControls = true
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        val importedFoxLabels = setOf("1F", "2", "3", "2F", "4")
        val importedFoxObjects = protectedCourseInfo.courseObjects.filter { it.label in importedFoxLabels }
        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(listOf("4"), summary.createdControlNames)
        assertEquals("1F 2 3 2F 4", protectedCourseInfo.idealOrder)
        assertEquals(importedFoxLabels, importedFoxObjects.map { it.label }.toSet())
        assertTrue(importedFoxObjects.all { it.type == ProtectedCourseObjectType.CONTROL })
        assertTrue(protectedCourseInfo.courseObjects.none { it.type == ProtectedCourseObjectType.WAYPOINT })
    }

    @Test
    fun sprintImportTreatsEndpointSAsStartAndMiddleSAsSpectator() {
        val kmlPath = Files.createTempFile("Sprint Two S", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithEndpointAndMiddleS())
        val project = EventProjectEditor.addCategory(
            sprintPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(1, summary.importedCategoryCount)
        assertEquals("1 S F1 M", protectedCourseInfo.idealOrder)
        assertEquals(listOf("1", "S", "F1", "M"), protectedCourseInfo.controlPoints.map { it.label })
        assertEquals(-94.9960, protectedCourseInfo.controlPoints.single { it.label == "S" }.longitude, 0.000001)
        assertEquals(-95.0000, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.START }.longitude, 0.000001)
        assertEquals("31 46! 41 99B", summary.categoryAssignmentUpdates.single().controlPointsText)
    }

    @Test
    fun sprintImportKeepsMiddleSAsSpectatorWhenAnotherRouteEndpointTouchesIt() {
        val kmlPath = Files.createTempFile("Sprint Multi Route Two S", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithOtherRouteEndpointAtMiddleS())
        val project = listOf("M21", "W55", "M60").fold(sprintPresetProject()) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val m21 = updated.raceData.categories.single { it.category.name == "M21" }
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(m21.category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(3, summary.matchedCategoryCount)
        assertEquals("1 S F1 M", protectedCourseInfo.idealOrder)
        assertEquals(-94.9960, protectedCourseInfo.controlPoints.single { it.label == "S" }.longitude, 0.000001)
        assertEquals(-94.9960, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.SPECTATOR }.longitude, 0.000001)
        assertEquals(-94.9920, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.BEACON }.longitude, 0.000001)

        val analysis = DesktopCourseAnalyzer.analyze(
            projectFile = updated,
            categoryId = m21.category.id,
            protectedCourseInfo = protectedCourseInfo,
            protectedIdealOrderText = protectedCourseInfo.idealOrder
        )
        val importedRouteStops = analysis.kmlFolders
            .single { it.title == "Applied foxes and route" }
            .routeStops
        val importedRouteMap = requireNotNull(analysis.providedRouteSection?.routeMap)
        val spectatorStop = importedRouteStops.single { it.label == "S" && kotlin.math.abs(it.point.longitude - -94.9960) < 0.000001 }
        assertEquals(-94.9960, spectatorStop.point.longitude, 0.000001)
        assertEquals("B", importedRouteStops.single { it.label == "B" }.label)
        assertEquals(-94.9920, importedRouteStops.single { it.label == "B" }.point.longitude, 0.000001)
        assertEquals(listOf("S", "1", "S", "F1", "B", "F"), importedRouteMap.routeLabels)
        assertEquals(6, importedRouteMap.routePointIndexes.size)
        val startMapPoint = importedRouteMap.points[importedRouteMap.routePointIndexes.first()]
        val spectatorMapPoint = importedRouteMap.points[importedRouteMap.routePointIndexes[2]]
        assertTrue(importedRouteMap.routePointIndexes.first() != importedRouteMap.routePointIndexes[2])
        assertEquals(DesktopCourseRouteMapPointType.Start, startMapPoint.type)
        assertEquals(DesktopCourseRouteMapPointType.Spectator, spectatorMapPoint.type)
        assertEquals(listOf("Calculated ideal route matches applied route"), requireNotNull(analysis.calculatedRouteSection).routeOrder)
    }

    @Test
    fun sprintImportTreatsSpectatorPrefixPointAsSpectatorWhenStartIsExplicit() {
        val kmlPath = Files.createTempFile("Sprint Start Sp Waypoints", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithExplicitStartSpectatorPrefixAndWaypoints())
        val project = EventProjectEditor.addCategory(
            sprintPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        val spectator = protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.SPECTATOR }
        val waypoints = protectedCourseInfo.courseObjects
            .filter { it.type == ProtectedCourseObjectType.WAYPOINT }
            .map { it.label }

        assertEquals(1, summary.importedCategoryCount)
        assertEquals("1 S F1 Beacon", protectedCourseInfo.idealOrder)
        assertEquals("S", protectedCourseInfo.controlPoints.single { it.type == ControlPointType.SEPARATOR }.label)
        assertEquals(-94.9960, spectator.longitude, 0.000001)
        assertEquals(listOf("End Corridor_Strt", "End Corridor_S", "Mandatory point E"), waypoints)
        assertEquals(-94.99575, protectedCourseInfo.courseObjects.single { it.label == "End Corridor_S" }.longitude, 0.000001)
    }

    @Test
    fun sprintImportTreatsSpectatorPrefixPointAsSpectatorWhenEndpointSAndFinishAreClear() {
        val kmlPath = Files.createTempFile("Sprint Endpoint S Sp Finish", ".kml")
        Files.writeString(kmlPath, sampleSprintKmlWithEndpointSAndExplicitFinish())
        val project = EventProjectEditor.addCategory(
            sprintPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        val spectator = protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.SPECTATOR }

        assertEquals(1, summary.importedCategoryCount)
        assertEquals("1 S F1 M", protectedCourseInfo.idealOrder)
        assertEquals(-95.0000, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.START }.longitude, 0.000001)
        assertEquals(-94.9960, spectator.longitude, 0.000001)
        assertEquals(-94.9900, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.FINISH }.longitude, 0.000001)
    }

    @Test
    fun importReplacesExistingCategoryAssignmentsWithImportedControls() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithReversedControlPlacemarkOrder())
        val categoryId = "cat-m21"
        val project = EventProjectEditor.updateCategoryControlPoints(
            projectFile = EventProjectEditor.addCategory(
                classicPresetProject(),
                categoryId = categoryId,
                name = "M21"
            ),
            categoryId = categoryId,
            controlPointsText = "32 33 31"
        ) { index ->
            "$categoryId-existing-control-${index + 1}"
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )

        val categoryData = updated.raceData.categories.single()
        assertEquals(2, summary.assignedCategoryControlCount)
        assertEquals("32 33 31", categoryData.legacyControlPointsText())
        assertEquals(listOf(32, 33, 31), updated.raceData.assignedSiCodesFor(categoryData))

        val applied = DesktopCourseKmlImporter.applyCategoryAssignmentUpdates(
            projectFile = updated,
            updates = summary.categoryAssignmentUpdates
        )
        val appliedCategoryData = applied.raceData.categories.single()
        assertEquals("31 32", appliedCategoryData.legacyControlPointsText())
        assertEquals(listOf(31, 32), applied.raceData.assignedSiCodesFor(appliedCategoryData))
    }

    @Test
    fun categoryAssignmentApplyPreservesPublicLabelMappingAndDisplaysInPublicLabelOrder() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithClassicControlsInReversePublicLabelOrder())
        val categoryId = "cat-m21"
        val baseProject = classicPresetProject()
            .withControlPublicLabel(siCode = 31, publicLabel = "Fox 5")
            .withControlPublicLabel(siCode = 32, publicLabel = "Fox 4")
            .withControlPublicLabel(siCode = 33, publicLabel = "Fox 3")
            .withControlPublicLabel(siCode = 34, publicLabel = "Fox 2")
            .withControlPublicLabel(siCode = 35, publicLabel = "Fox 1")
            .withControlPublicLabel(siCode = 99, publicLabel = "B")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = categoryId,
            name = "M21"
        )
        val originalPublicLabelsBySi = project.raceData.controls.associate { it.siCode to it.publicLabel }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        val applied = DesktopCourseKmlImporter.applyCategoryAssignmentUpdates(
            projectFile = updated,
            updates = summary.categoryAssignmentUpdates
        )

        assertEquals(originalPublicLabelsBySi, applied.raceData.controls.associate { it.siCode to it.publicLabel })
        val appliedCategory = applied.raceData.categories.single()
        assertEquals(listOf(35, 34, 33, 32, 31, 99), applied.raceData.assignedSiCodesFor(appliedCategory))
        assertEquals("35 34 33 32 31 99B", appliedCategory.legacyControlPointsText())
        assertEquals("'Fox 1' 'Fox 2' 'Fox 3' 'Fox 4' 'Fox 5' B", EventCategoryDetails.from(applied.raceData).single().controlPointsText)
    }

    @Test
    fun lineStringNameMatchTakesPrecedenceOverFileNameCategoryMatch() {
        val kmlPath = Files.createTempFile("W21 route", ".kml")
        Files.writeString(kmlPath, sampleKmlWithRouteName("M21"))
        val project = EventProjectEditor.addCategory(
            EventProjectEditor.addCategory(
                classicPresetProject(),
                categoryId = "cat-m21",
                name = "M-21"
            ),
            categoryId = "cat-w21",
            name = "W21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(listOf("cat-m21"), summary.matchedCategoryIds)
        assertEquals(listOf("M-21"), summary.matchedCategoryNames)
        assertNotNull(updated.raceData.categories.single { it.category.id == "cat-m21" }.category.encryptedCourseInfo)
        assertEquals(null, updated.raceData.categories.single { it.category.id == "cat-w21" }.category.encryptedCourseInfo)
    }

    @Test
    fun infersSingleUnmatchedRouteCategoryFromFileName() {
        val kmlPath = Files.createTempFile("W21 route", ".kml")
        Files.writeString(kmlPath, sampleKmlWithRouteName("Exported route"))
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-w21",
            name = "W21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        assertEquals(listOf("cat-w21"), summary.matchedCategoryIds)
        assertEquals(listOf("W21"), summary.matchedCategoryNames)
        assertNotNull(updated.raceData.categories.single().category.encryptedCourseInfo)
    }

    @Test
    fun appliesSingleUnmatchedRouteToSelectedCategoryOverride() {
        val kmlPath = Files.createTempFile("route-export", ".kml")
        Files.writeString(kmlPath, sampleKmlWithRouteName("Exported route"))
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-w21",
            name = "W21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            categoryOverrideId = "cat-w21",
            elevationProvider = { null }
        )

        assertEquals(listOf("cat-w21"), summary.matchedCategoryIds)
        assertEquals(1, summary.importedCategoryCount)
        assertNotNull(updated.raceData.categories.single().category.encryptedCourseInfo)
    }

    @Test
    fun importsBeaconByVisibleLabelInsteadOfCrypticToken() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithBeacon())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals("31 M", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))
    }

    @Test
    fun reportsLikelyControlLabelConversionsBeforeImportIsKept() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithCompactFoxLabels())
        val baseProject = classicPresetProject()
            .withControlPublicLabel(siCode = 31, publicLabel = "Fox 1")
            .withControlPublicLabel(siCode = 32, publicLabel = "Fox 2")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(
            listOf(
                DesktopCourseKmlLabelConversion("Transmitter 1", "Fox 1"),
                DesktopCourseKmlLabelConversion("FOX2", "Fox 2")
            ),
            summary.labelConversions
        )
        assertEquals(true, summary.hasLabelConversions)
        assertEquals("'Fox 1' 'Fox 2'", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))
        assertEquals("1", updated.raceData.controls.single { it.siCode == 31 }.label)
        assertEquals("Fox 1", updated.raceData.controls.single { it.siCode == 31 }.publicLabel)
        assertEquals("2", updated.raceData.controls.single { it.siCode == 32 }.label)
        assertEquals("Fox 2", updated.raceData.controls.single { it.siCode == 32 }.publicLabel)
    }

    @Test
    fun importFillsBlankPublicLabelsFromMatchedCoursePointNames() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithCompactFoxLabels())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals("Transmitter 1", updated.raceData.controls.single { it.siCode == 31 }.publicLabel)
        assertEquals("FOX2", updated.raceData.controls.single { it.siCode == 32 }.publicLabel)
        assertEquals("'Transmitter 1' FOX2", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))
    }

    @Test
    fun importsClassic80PrefixedFoxNamesUsingLineStringRouteOrder() {
        val kmlPath = Files.createTempFile("80m Classic 2025", ".kml")
        Files.writeString(kmlPath, sampleClassic80KmlWithPrefixedFoxNames())
        val baseProject = classicPresetProject(raceName = "Classic 80m Test", startDateTimeIso = "2026-06-12T09:00")
            .withControlIdentity(oldSiCode = 31, newSiCode = 131, label = "131", publicLabel = "Fox1")
            .withControlIdentity(oldSiCode = 32, newSiCode = 132, label = "132", publicLabel = "Fox2")
            .withControlIdentity(oldSiCode = 33, newSiCode = 133, label = "133", publicLabel = "Fox3")
            .withControlIdentity(oldSiCode = 34, newSiCode = 134, label = "134", publicLabel = "Fox4")
            .withControlIdentity(oldSiCode = 35, newSiCode = 135, label = "135", publicLabel = "Fox5")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val category = updated.raceData.categories.single().category
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            category.encryptedCourseInfo!!,
            "course-key"
        )

        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(5, summary.assignedCategoryControlCount)
        assertEquals("131 132 133 134 135", summary.categoryAssignmentUpdates.single().controlPointsText)
        assertEquals("Fox2 Fox4 Fox3 Fox5 Fox1", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))
        assertEquals("Fox2 Fox4 Fox3 Fox5 Fox1", protectedCourseInfo.idealOrder)
        assertEquals(listOf("Fox2", "Fox4", "Fox3", "Fox5", "Fox1"), protectedCourseInfo.controlPoints.map { it.label })
        assertEquals(
            listOf("Classic 80 Fox 1", "Classic 80 Fox 2", "Classic 80 Fox 3", "Classic 80 Fox 4", "Classic 80 Fox 5"),
            summary.labelConversions.map { it.importedName }
        )
    }

    @Test
    fun importsMorseFoxAliasesCaseInsensitively() {
        val kmlPath = Files.createTempFile("morse-fox-aliases", ".kml")
        Files.writeString(kmlPath, sampleKmlWithMorseFoxAliases())
        val baseProject = classicPresetProject()
            .withControlPublicLabel(siCode = 31, publicLabel = "Fox 1")
            .withControlPublicLabel(siCode = 32, publicLabel = "Fox 2")
            .withControlPublicLabel(siCode = 33, publicLabel = "Fox 3")
            .withControlPublicLabel(siCode = 34, publicLabel = "Fox 4")
            .withControlPublicLabel(siCode = 35, publicLabel = "Fox 5")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val category = updated.raceData.categories.single().category
        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(
            listOf(
                DesktopCourseKmlLabelConversion("moi", "Fox 2"),
                DesktopCourseKmlLabelConversion("Mos", "Fox 3"),
                DesktopCourseKmlLabelConversion("moh", "Fox 4")
            ),
            summary.labelConversions
        )
        assertEquals("'Fox 1' 'Fox 2' 'Fox 3' 'Fox 4' 'Fox 5'", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))
    }

    @Test
    fun importsGpxMorseFoxAliasesCaseInsensitively() {
        val gpxPath = Files.createTempFile("morse-fox-aliases", ".gpx")
        Files.writeString(gpxPath, sampleGpxWithMorseFoxAliases())
        val baseProject = classicPresetProject()
            .withControlPublicLabel(siCode = 31, publicLabel = "Fox 1")
            .withControlPublicLabel(siCode = 32, publicLabel = "Fox 2")
            .withControlPublicLabel(siCode = 33, publicLabel = "Fox 3")
            .withControlPublicLabel(siCode = 34, publicLabel = "Fox 4")
            .withControlPublicLabel(siCode = 35, publicLabel = "Fox 5")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val category = updated.raceData.categories.single().category
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(
            listOf(
                DesktopCourseKmlLabelConversion("moi", "Fox 2"),
                DesktopCourseKmlLabelConversion("Mos", "Fox 3"),
                DesktopCourseKmlLabelConversion("moh", "Fox 4")
            ),
            summary.labelConversions
        )
        assertEquals("'Fox 1' 'Fox 2' 'Fox 3' 'Fox 4' 'Fox 5'", DesktopProtectedCourseOrder.decrypt(category.encryptedIdealOrder!!, "course-key"))
        assertEquals(
            baseProject.raceData.controls
                .filter { it.siCode in 31..35 }
                .sortedBy { it.siCode }
                .map { it.id },
            protectedCourseInfo.controlPoints.map { it.controlId }
        )
    }

    @Test
    fun importsOcadGpxFoxNamesIntoExistingNumericSiControls() {
        val gpxPath = Files.createTempFile("ocad-scout-classic", ".gpx")
        Files.writeString(gpxPath, sampleOcadGpxWithScoutClassicTracks())
        val baseProject = classicPresetProject()
            .withControlIdentity(oldSiCode = 31, newSiCode = 31, label = "FOX 1", publicLabel = "FOX1")
            .withControlIdentity(oldSiCode = 32, newSiCode = 32, label = "32", publicLabel = "")
            .withControlIdentity(oldSiCode = 33, newSiCode = 33, label = "33", publicLabel = "")
            .withControlIdentity(oldSiCode = 34, newSiCode = 34, label = "4", publicLabel = "FOX4")
            .withControlIdentity(oldSiCode = 35, newSiCode = 35, label = "5", publicLabel = "FOX5")
            .withControlPublicLabel(siCode = 99, publicLabel = "B")
        val project = listOf("M21", "M70").fold(baseProject) { currentProject, categoryName ->
            EventProjectEditor.addCategory(
                projectFile = currentProject,
                categoryId = "cat-${categoryName.lowercase()}",
                name = categoryName
            )
        }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val controlsById = updated.raceData.controls.associateBy { it.id }
        fun protectedInfo(categoryName: String) = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single { it.category.name == categoryName }.category.encryptedCourseInfo),
            "course-key"
        )
        fun ProtectedCourseInfo.controlSiCodes(): List<Int> =
            controlPoints.map { controlPoint -> requireNotNull(controlsById[controlPoint.controlId]).siCode }

        val m21Info = protectedInfo("M21")
        val m70Info = protectedInfo("M70")
        assertEquals(6, summary.matchedControlPointCount)
        assertEquals(2, summary.importedCategoryCount)
        assertEquals(listOf("M21", "M70"), summary.matchedCategoryNames)
        assertEquals(listOf(32, 34, 31, 35, 33, 99), m21Info.controlSiCodes())
        assertEquals("FOX2 FOX4 FOX1 FOX5 FOX3 B", m21Info.idealOrder)
        assertEquals(listOf("Start", "FOX2", "FOX4", "FOX1", "FOX5", "FOX3", "B", "Finish"), m21Info.courseObjects.map { it.label })
        assertEquals(listOf(35, 33, 99), m70Info.controlSiCodes())
        assertEquals("FOX5 FOX3 B", m70Info.idealOrder)
        assertEquals(listOf("Start", "FOX5", "FOX3", "B", "Finish"), m70Info.courseObjects.map { it.label })
        assertEquals(
            listOf(
                DesktopCourseKmlLabelConversion("FOX2", "32"),
                DesktopCourseKmlLabelConversion("FOX3", "33")
            ),
            summary.labelConversions.filter { it.importedName in setOf("FOX2", "FOX3") }
        )
    }

    @Test
    fun importAllControlsDeletesUnmatchedControlsThatExceedClassicLimits() {
        val gpxPath = Files.createTempFile("ocad-scout-classic", ".gpx")
        Files.writeString(gpxPath, sampleOcadGpxWithScoutClassicTracks())
        val projectWithCategory = EventProjectEditor.addCategory(
            projectFile = classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val projectWithStaleControls = projectWithCategory.copy(
            raceData = projectWithCategory.raceData.copy(
                controls = projectWithCategory.raceData.controls + listOf(
                    EventControl("stale-41", "race", "41", 41, ControlPointType.CONTROL),
                    EventControl("stale-42", "race", "42", 42, ControlPointType.CONTROL),
                    EventControl("stale-90", "race", "90B", 90, ControlPointType.BEACON)
                )
            )
        )
        val project = EventProjectEditor.updateCategoryControlPoints(
            projectFile = projectWithStaleControls,
            categoryId = "cat-m21",
            controlPointsText = "31 32 33 34 35 41 42 90B"
        ) { index -> "cat-m21-control-${index + 1}" }

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = gpxPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null },
            createMissingControls = true
        )

        assertEquals(listOf("41 (41)", "42 (42)", "90B (90)"), summary.deletedControlNames)
        assertFalse(updated.raceData.controls.any { it.siCode in setOf(41, 42, 90) })
        val updatedCategory = updated.raceData.categories.single { it.category.id == "cat-m21" }
        assertEquals(listOf(31, 32, 33, 34, 35), updated.raceData.assignedSiCodesFor(updatedCategory))
        assertEquals("31 32 33 34 35", updatedCategory.legacyControlPointsText())
    }

    @Test
    fun preservesExistingControlSiCodesWhenImportedDescriptionLinesDifferByDefault() {
        val kmlPath = Files.createTempFile("description-si-controls", ".kml")
        Files.writeString(kmlPath, sampleKmlWithDescriptionSiLines())
        val baseProject = classicPresetProject(raceName = "Description SI Test", startDateTimeIso = "2026-06-12T09:00")
            .withControlIdentity(oldSiCode = 31, newSiCode = 131, label = "131", publicLabel = "Fox1")
            .withControlIdentity(oldSiCode = 32, newSiCode = 132, label = "132", publicLabel = "Fox2")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        assertEquals(1, summary.controlSiConflictCount)
        assertEquals(0, summary.controlIdentityUpdateCount)
        assertEquals(131, updated.raceData.controls.single { it.publicLabel == "Fox1" }.siCode)
        assertEquals(132, updated.raceData.controls.single { it.publicLabel == "Fox2" }.siCode)
        assertEquals("131 132", summary.categoryAssignmentUpdates.single().controlPointsText)
        assertEquals(false, summary.isControlLocationNoOp)
        assertEquals("Fox1 Fox2", DesktopProtectedCourseOrder.decrypt(updated.raceData.categories.single().category.encryptedIdealOrder!!, "course-key"))
    }

    @Test
    fun overwritesControlSiCodesFromKmlDescriptionLinesWhenRequested() {
        val kmlPath = Files.createTempFile("description-si-controls", ".kml")
        Files.writeString(kmlPath, sampleKmlWithDescriptionSiLines())
        val baseProject = classicPresetProject(raceName = "Description SI Test", startDateTimeIso = "2026-06-12T09:00")
            .withControlIdentity(oldSiCode = 31, newSiCode = 131, label = "131", publicLabel = "Fox1")
            .withControlIdentity(oldSiCode = 32, newSiCode = 132, label = "132", publicLabel = "Fox2")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 },
            siImportPolicy = DesktopCourseKmlSiImportPolicy.OverwriteFromImport
        )

        assertEquals(1, summary.controlSiConflictCount)
        assertEquals(1, summary.controlIdentityUpdateCount)
        assertEquals(231, updated.raceData.controls.single { it.publicLabel == "Fox1" }.siCode)
        assertEquals(132, updated.raceData.controls.single { it.publicLabel == "Fox2" }.siCode)
        assertEquals("231 132", summary.categoryAssignmentUpdates.single().controlPointsText)
        assertEquals("Fox1 Fox2", DesktopProtectedCourseOrder.decrypt(updated.raceData.categories.single().category.encryptedIdealOrder!!, "course-key"))
    }

    @Test
    fun doesNotMatchBandNamedStartOrFinishAsNumberedFoxControls() {
        val kmlPath = Files.createTempFile("2m Classic 2025", ".kml")
        Files.writeString(kmlPath, sampleClassic2mKmlWithEndpointNames())
        val baseProject = classicPresetProject(raceName = "Classic 2m Test", startDateTimeIso = "2026-06-12T09:00")
            .withControlIdentity(oldSiCode = 31, newSiCode = 221, label = "221", publicLabel = "Fox1")
            .withControlIdentity(oldSiCode = 32, newSiCode = 222, label = "222", publicLabel = "Fox2")
            .withControlIdentity(oldSiCode = 33, newSiCode = 223, label = "223", publicLabel = "Fox3")
            .withControlIdentity(oldSiCode = 34, newSiCode = 224, label = "224", publicLabel = "Fox4")
            .withControlIdentity(oldSiCode = 35, newSiCode = 225, label = "225", publicLabel = "Fox5")
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )

        assertEquals(5, summary.matchedControlPointCount)
        assertEquals(
            listOf("Classic 2m Fox 2", "Classic 2m Fox 5", "Classic 2m Fox 1", "Classic 2m Fox 4", "Classic 2m Fox 3"),
            summary.labelConversions.map { it.importedName }
        )
        assertEquals("Fox2 Fox5 Fox4 Fox3 Fox1", protectedCourseInfo.idealOrder)
        assertEquals(listOf("Fox2", "Fox5", "Fox4", "Fox3", "Fox1"), protectedCourseInfo.controlPoints.map { it.label })
        val fox2 = protectedCourseInfo.controlPoints.single { it.label == "Fox2" }
        assertEquals(39.0000, fox2.latitude, 0.000001)
        assertEquals(-95.0000, fox2.longitude, 0.000001)
        val start = protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.START }
        val finish = protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.FINISH }
        assertEquals(-95.0100, start.longitude, 0.000001)
        assertEquals(-94.9500, finish.longitude, 0.000001)
    }

    @Test
    fun classicImportTreatsEndpointStartAndFinishAbbreviationsAsCourseEndpoints() {
        val kmlPath = Files.createTempFile("classic-endpoint-abbreviations", ".kml")
        Files.writeString(kmlPath, sampleEndpointAbbreviationKml(startName = "st", finishName = "Finish-2m"))
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(0, summary.missingControlNames.count { it.equals("st", ignoreCase = true) || it.contains("finish", ignoreCase = true) })
        assertEquals("31 32", protectedCourseInfo.idealOrder)
        assertEquals(-95.0000, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.START }.longitude, 0.000001)
        assertEquals(-94.9940, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.FINISH }.longitude, 0.000001)
    }

    @Test
    fun foxoringImportTreatsEndpointStartAndFinishAbbreviationsAsCourseEndpoints() {
        val kmlPath = Files.createTempFile("foxoring-endpoint-abbreviations", ".kml")
        Files.writeString(kmlPath, sampleEndpointAbbreviationKml(startName = "STAR-80m", finishName = "f-80m"))
        val baseProject = classicPresetProject()
        val foxoringProject = baseProject.copy(
            raceData = baseProject.raceData.copy(
                race = baseProject.raceData.race.copy(raceType = RaceType.FOXORING)
            )
        )
        val project = EventProjectEditor.addCategory(
            foxoringProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            requireNotNull(updated.raceData.categories.single().category.encryptedCourseInfo),
            "course-key"
        )
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(emptyList<String>(), summary.missingControlNames)
        assertEquals("31 32", protectedCourseInfo.idealOrder)
        assertEquals(-95.0000, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.START }.longitude, 0.000001)
        assertEquals(-94.9940, protectedCourseInfo.courseObjects.single { it.type == ProtectedCourseObjectType.FINISH }.longitude, 0.000001)
    }

    @Test
    fun doesNotGuessNumberBasedControlMatchWhenAmbiguous() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKmlWithAmbiguousControlNumber())
        val baseProject = EventProjectEditor.addControl(
            classicPresetProject(),
            controlId = "control-fast-1",
            label = "F1",
            siCode = "41",
            type = ControlPointType.CONTROL
        )
        val project = EventProjectEditor.addCategory(
            baseProject,
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { null }
        )

        val category = updated.raceData.categories.single().category
        assertEquals(0, summary.matchedControlPointCount)
        assertEquals(emptyList<DesktopCourseKmlLabelConversion>(), summary.labelConversions)
        assertEquals(null, category.encryptedIdealOrder)
    }

    @Test
    fun defaultImportIgnoresKmlElevationsUntilElevationFetchIsRequested() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )

        val category = updated.raceData.categories.single().category
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            category.encryptedCourseInfo!!,
            "course-key"
        )
        assertEquals(0, summary.routeElevationPointCount)
        assertTrue(summary.missingElevationPointCount > 0)
        assertTrue(summary.hasMissingStoredElevations)
        assertTrue(protectedCourseInfo.route.all { it.elevationMeters == null })
        assertTrue(protectedCourseInfo.courseObjects.all { it.elevationMeters == null })
        assertEquals(null, protectedCourseInfo.climbMeters)
    }

    @Test
    fun skipsReloadingIdenticalImportedFileButReportsMissingElevations() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, firstSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        var unexpectedElevationRequestCount = 0

        val (duplicateProject, duplicateSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = imported,
            password = "course-key",
            elevationProvider = {
                unexpectedElevationRequestCount++
                999.0
            }
        )

        assertEquals(imported, duplicateProject)
        assertEquals(firstSummary.sourceSha256, duplicateSummary.sourceSha256)
        assertEquals(1, duplicateSummary.matchedCategoryCount)
        assertEquals(0, duplicateSummary.importedCategoryCount)
        assertEquals(1, duplicateSummary.duplicateCategoryCount)
        assertEquals(2, duplicateSummary.assignedCategoryControlCount)
        assertEquals(false, duplicateSummary.isDuplicateOnly)
        assertTrue(duplicateSummary.hasDuplicateMissingElevations)
        assertTrue(duplicateSummary.duplicateMissingElevationPointCount > 0)
        assertEquals(0, unexpectedElevationRequestCount)
    }

    @Test
    fun identicalImportedFileWithMissingElevationsDoesNotTriggerControlLocationUpdate() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, _) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        val importedCategory = imported.raceData.categories.single().category
        val importedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            importedCategory.encryptedCourseInfo!!,
            "course-key"
        )
        val shiftedControl = importedCourseInfo.controlPoints.first()
        val shiftedCourseInfo = importedCourseInfo.copy(
            controlPoints = importedCourseInfo.controlPoints.map { controlPoint ->
                if (controlPoint.controlId == shiftedControl.controlId) {
                    controlPoint.copy(latitude = controlPoint.latitude + 0.0001)
                } else {
                    controlPoint
                }
            },
            courseObjects = importedCourseInfo.courseObjects.map { courseObject ->
                if (courseObject.id == shiftedControl.controlId) {
                    courseObject.copy(latitude = courseObject.latitude + 0.0001)
                } else {
                    courseObject
                }
            }
        )
        val projectWithShiftedProtectedLocation = EventProjectEditor.updateCategoryEncryptedCourseInfo(
            imported,
            "cat-m21",
            DesktopProtectedCourseOrder.encryptCourseInfo(shiftedCourseInfo, "course-key")
        )

        val (duplicateProject, duplicateSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = projectWithShiftedProtectedLocation,
            password = "course-key"
        )

        assertEquals(projectWithShiftedProtectedLocation, duplicateProject)
        assertEquals(1, duplicateSummary.duplicateCategoryCount)
        assertEquals(0, duplicateSummary.importedCategoryCount)
        assertEquals(0, duplicateSummary.changedControlLocationCount)
        assertTrue(duplicateSummary.hasDuplicateMissingElevations)
        assertTrue(duplicateSummary.duplicateMissingElevationPointCount > 0)
    }

    @Test
    fun duplicateImportedRouteStillRepairsMissingCategoryAssignedControls() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, _) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        val legacyImported = imported.copy(
            raceData = imported.raceData.copy(
                categories = imported.raceData.categories.map { categoryData ->
                    categoryData.copy(
                        category = categoryData.category.copy(controlPointsString = ""),
                        controlPoints = emptyList(),
                        publicControlIds = emptyList()
                    )
                }
            )
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = legacyImported,
            password = "course-key"
        )

        val categoryData = updated.raceData.categories.single()
        assertEquals(0, summary.importedCategoryCount)
        assertEquals(1, summary.duplicateCategoryCount)
        assertEquals(2, summary.assignedCategoryControlCount)
        assertEquals(false, summary.isDuplicateOnly)
        assertEquals("", categoryData.legacyControlPointsText())
        assertTrue(categoryData.controlPoints.isEmpty())

        val applied = DesktopCourseKmlImporter.applyCategoryAssignmentUpdates(
            projectFile = updated,
            updates = summary.categoryAssignmentUpdates
        )
        val appliedCategoryData = applied.raceData.categories.single()
        assertEquals("31 32", appliedCategoryData.legacyControlPointsText())
        assertEquals(listOf(31, 32), applied.raceData.assignedSiCodesFor(appliedCategoryData))
    }

    @Test
    fun controlsOnlyKmlUpdatesChangedStoredControlLocations() {
        val routeKmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(routeKmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, _) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = routeKmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )
        val controlsOnlyPath = Files.createTempFile("radio-oracle-controls", ".kml")
        Files.writeString(controlsOnlyPath, controlsOnlyKml(longitude31 = -95.0100, longitude32 = -94.9980))

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = controlsOnlyPath,
            projectFile = imported,
            password = "course-key",
            elevationProvider = { 222.0 },
            requireRoutes = false
        )

        assertEquals(0, summary.routeCount)
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(1, summary.changedControlLocationCount)
        assertEquals(1, summary.controlLocationAffectedCategoryCount)
        assertEquals(listOf("cat-m21"), summary.staleCourseMappingCategoryIds)
        assertEquals(listOf("M21"), summary.staleCourseMappingCategoryNames)
        assertEquals(0, summary.importedCategoryCount)
        val publicControl = updated.raceData.controls.single { it.siCode == 31 }
        assertEquals(null, publicControl.latitude)
        assertEquals(null, publicControl.longitude)
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )
        val protectedControl = protectedCourseInfo.controlPoints.single { it.longitude == -95.0100 }
        assertEquals(-95.0100, protectedControl.longitude, 0.000001)
        assertEquals(222.0, requireNotNull(protectedControl.elevationMeters), 0.001)
        assertTrue(protectedCourseInfo.route.isEmpty())
        assertEquals(null, protectedCourseInfo.lengthMeters)
        assertEquals(null, protectedCourseInfo.climbMeters)

        val cleared = DesktopCourseKmlImporter.clearStaleCourseMappings(
            projectFile = updated,
            categoryIds = summary.staleCourseMappingCategoryIds
        )
        assertNull(cleared.raceData.categories.single().category.encryptedCourseInfo)
        assertNull(cleared.raceData.categories.single().category.encryptedIdealOrder)
    }

    @Test
    fun controlsOnlyKmlIgnoresUnchangedStoredControlLocations() {
        val routeKmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(routeKmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, _) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = routeKmlPath,
            projectFile = project,
            password = "course-key"
        )
        val controlsOnlyPath = Files.createTempFile("radio-oracle-controls", ".kml")
        Files.writeString(controlsOnlyPath, controlsOnlyKml(longitude31 = -95.0000, longitude32 = -94.9980))

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = controlsOnlyPath,
            projectFile = imported,
            password = "course-key",
            elevationProvider = { error("Unchanged point placemarks should not fetch elevation") },
            requireRoutes = false
        )

        assertEquals(imported, updated)
        assertEquals(0, summary.routeCount)
        assertEquals(2, summary.matchedControlPointCount)
        assertEquals(0, summary.changedControlLocationCount)
        assertTrue(summary.isControlLocationNoOp)
    }

    @Test
    fun reprocessesIdenticalImportedFileWhenStoredProtectedLocationsAreIncomplete() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val password = "course-key"
        val (imported, firstSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = password
        )
        val (elevated, _) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = imported,
            categoryIds = firstSummary.matchedCategoryIds,
            password = password,
            elevationProvider = { 100.0 }
        )
        val elevatedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            elevated.raceData.categories.single().category.encryptedCourseInfo!!,
            password
        )
        val legacyCourseInfo = elevatedCourseInfo.copy(
            controlPoints = emptyList(),
            courseObjects = emptyList()
        )
        val legacyProject = EventProjectEditor.updateCategoryEncryptedCourseInfo(
            elevated,
            "cat-m21",
            DesktopProtectedCourseOrder.encryptCourseInfo(legacyCourseInfo, password)
        )

        val (updated, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = legacyProject,
            password = password
        )
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            password
        )

        assertEquals(firstSummary.sourceSha256, summary.sourceSha256)
        assertEquals(1, summary.importedCategoryCount)
        assertEquals(0, summary.duplicateCategoryCount)
        assertEquals(false, summary.isDuplicateOnly)
        assertEquals(2, protectedCourseInfo.controlPoints.size)
        assertEquals(listOf("Start", "31", "Mandatory point B", "32", "Finish"), protectedCourseInfo.courseObjects.map { it.label })
        assertEquals(elevatedCourseInfo.route.size, protectedCourseInfo.route.size)
        assertTrue(protectedCourseInfo.route.all { it.elevationMeters == 100.0 })
    }

    @Test
    fun reportsFullyDownloadedIdenticalFileAsDuplicateWithNoMissingWork() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        val (elevated, _) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = imported,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            elevationProvider = { 100.0 }
        )

        val (duplicateProject, duplicateSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = elevated,
            password = "course-key"
        )

        assertEquals(elevated, duplicateProject)
        assertEquals(false, duplicateSummary.isDuplicateOnly)
        assertEquals(2, duplicateSummary.assignedCategoryControlCount)
        assertEquals(0, duplicateSummary.importedCategoryCount)
        assertEquals(1, duplicateSummary.duplicateCategoryCount)
        assertEquals(0, duplicateSummary.duplicateMissingElevationPointCount)
        assertEquals(false, duplicateSummary.hasDuplicateMissingElevations)
    }

    @Test
    fun treatsSameNamedFileWithDifferentHashAsNewImport() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, firstSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        Files.writeString(kmlPath, sampleKml().replace("-94.9990,39.0000,0", "-94.9995,39.0000,0"))

        val (updated, secondSummary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = imported,
            password = "course-key"
        )
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )

        assertTrue(firstSummary.sourceSha256 != secondSummary.sourceSha256)
        assertEquals(1, secondSummary.importedCategoryCount)
        assertEquals(0, secondSummary.duplicateCategoryCount)
        assertEquals(emptyList<String>(), secondSummary.staleCourseMappingCategoryNames)
        assertEquals(secondSummary.sourceSha256, protectedCourseInfo.sourceSha256)
    }

    @Test
    fun fetchesProtectedRouteElevationsAfterImport() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        val importedCategory = imported.raceData.categories.single().category
        val importedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            importedCategory.encryptedCourseInfo!!,
            "course-key"
        )
        val progressUpdates = mutableListOf<DesktopRouteElevationProgress>()

        val (updated, elevationResult) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = imported,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            elevationProvider = { point ->
                when {
                    point.longitude < -94.9990 -> 100.0
                    point.longitude < -94.9980 -> 112.0
                    else -> 108.0
                }
            },
            onProgress = { progressUpdates += it }
        )

        val category = updated.raceData.categories.single().category
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            category.encryptedCourseInfo!!,
            "course-key"
        )
        assertEquals(1, elevationResult.categoryCount)
        assertTrue(elevationResult.sampledPointCount > importedCourseInfo.sampledPointCount)
        assertTrue(elevationResult.elevatedPointCount < elevationResult.sampledPointCount)
        assertEquals(elevationResult.sampledPointCount, elevationResult.resolvedPointCount)
        assertTrue(protectedCourseInfo.route.all { it.elevationMeters != null })
        assertTrue(protectedCourseInfo.controlPoints.all { it.elevationMeters != null })
        assertEquals(listOf("Start", "31", "Mandatory point B", "32", "Finish"), protectedCourseInfo.courseObjects.map { it.label })
        assertTrue(protectedCourseInfo.courseObjects.all { it.elevationMeters != null })
        assertTrue(protectedCourseInfo.climbMeters!! >= 12)
        assertEquals(protectedCourseInfo.lengthMeters, category.lengthMeters)
        assertEquals(protectedCourseInfo.climbMeters, category.climbMeters)
        assertEquals(
            protectedCourseInfo.route.size + protectedCourseInfo.courseObjects.size,
            elevationResult.elevatedPointCount
        )
        assertEquals(0, progressUpdates.first().completedPointCount)
        assertEquals(elevationResult.sampledPointCount, progressUpdates.last().completedPointCount)
    }

    @Test
    fun fetchesMissingProtectedControlElevationsWhenRouteAndObjectsAlreadyHaveElevations() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key",
            elevationProvider = { 100.0 }
        )
        val importedCategory = imported.raceData.categories.single().category
        val importedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            importedCategory.encryptedCourseInfo!!,
            "course-key"
        )
        val missingControlCourseInfo = importedCourseInfo.copy(
            controlPoints = importedCourseInfo.controlPoints.map { it.copy(elevationMeters = null) }
        )
        val projectWithMissingControlElevations = EventProjectEditor.updateCategoryEncryptedCourseInfo(
            imported,
            "cat-m21",
            DesktopProtectedCourseOrder.encryptCourseInfo(missingControlCourseInfo, "course-key")
        )
        var requestCount = 0

        val (updated, elevationResult) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = projectWithMissingControlElevations,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            elevationProvider = {
                requestCount++
                123.0
            }
        )
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )

        assertEquals(missingControlCourseInfo.controlPoints.size, elevationResult.sampledPointCount)
        assertEquals(0, elevationResult.elevatedPointCount)
        assertEquals(missingControlCourseInfo.controlPoints.size, elevationResult.resolvedPointCount)
        assertEquals(0, requestCount)
        assertTrue(protectedCourseInfo.route.all { it.elevationMeters == 100.0 })
        assertTrue(protectedCourseInfo.courseObjects.all { it.elevationMeters == 100.0 })
        assertTrue(protectedCourseInfo.controlPoints.all { it.elevationMeters == 100.0 })
    }

    @Test
    fun fetchProtectedCourseElevationsUsesLocalCacheBeforeNetwork() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        var networkRequestCount = 0

        val (updated, elevationResult) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = imported,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            elevationProvider = {
                networkRequestCount++
                999.0
            },
            localElevationProvider = { 123.0 }
        )
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )

        assertEquals(0, networkRequestCount)
        assertTrue(elevationResult.cachedPointCount > 0)
        assertEquals(elevationResult.sampledPointCount, elevationResult.resolvedPointCount)
        assertEquals(0, elevationResult.elevatedPointCount)
        assertTrue(protectedCourseInfo.route.all { it.elevationMeters == 123.0 })
        assertTrue(protectedCourseInfo.courseObjects.all { it.elevationMeters == 123.0 })
        assertTrue(protectedCourseInfo.controlPoints.all { it.elevationMeters == 123.0 })
    }

    @Test
    fun fetchProtectedCourseElevationsBatchesRemoteRequests() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )
        val batchSizes = mutableListOf<Int>()

        val (updated, elevationResult) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = imported,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            batchElevationProvider = { points ->
                batchSizes += points.size
                points.map { 125.0 }
            },
            localElevationProvider = { null }
        )
        val protectedCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            updated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )

        assertTrue(batchSizes.isNotEmpty())
        assertTrue(batchSizes.size < elevationResult.sampledPointCount)
        assertEquals(batchSizes.sum(), elevationResult.elevatedPointCount)
        assertEquals(elevationResult.sampledPointCount, elevationResult.resolvedPointCount)
        assertTrue(protectedCourseInfo.route.all { it.elevationMeters == 125.0 })
        assertTrue(protectedCourseInfo.courseObjects.all { it.elevationMeters == 125.0 })
        assertTrue(protectedCourseInfo.controlPoints.all { it.elevationMeters == 125.0 })
    }

    @Test
    fun fetchesOnlyMissingElevationsAndPreservesExistingValues() = runBlocking {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml")
        Files.writeString(kmlPath, sampleKml())
        val project = EventProjectEditor.addCategory(
            classicPresetProject(),
            categoryId = "cat-m21",
            name = "M21"
        )
        val (imported, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(
            path = kmlPath,
            projectFile = project,
            password = "course-key"
        )

        val (elevated, firstResult) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = imported,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            elevationProvider = { point ->
                when {
                    point.longitude < -94.9990 -> 100.0
                    point.longitude < -94.9980 -> 112.0
                    else -> 108.0
                }
            }
        )
        var unexpectedFetchCount = 0
        val (refetched, secondResult) = DesktopCourseKmlImporter.fetchProtectedCourseElevations(
            projectFile = elevated,
            categoryIds = summary.matchedCategoryIds,
            password = "course-key",
            elevationProvider = {
                unexpectedFetchCount++
                -999.0
            }
        )

        val firstCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            elevated.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )
        val secondCourseInfo = DesktopProtectedCourseOrder.decryptCourseInfo(
            refetched.raceData.categories.single().category.encryptedCourseInfo!!,
            "course-key"
        )
        assertTrue(firstResult.elevatedPointCount > 0)
        assertEquals(0, secondResult.sampledPointCount)
        assertEquals(0, secondResult.elevatedPointCount)
        assertEquals(0, unexpectedFetchCount)
        assertEquals(firstCourseInfo.route.map { it.elevationMeters }, secondCourseInfo.route.map { it.elevationMeters })
        assertEquals(
            firstCourseInfo.courseObjects.map { it.elevationMeters },
            secondCourseInfo.courseObjects.map { it.elevationMeters }
        )
    }

    @Test
    fun parsesKmlDocuments() {
        val kmlPath = Files.createTempFile("radio-oracle-course", ".kml").also {
            Files.writeString(it, sampleKml())
        }

        val parsed = DesktopCourseFileReader.read(kmlPath)

        assertEquals(listOf("31", "32"), parsed.controls.map { it.name })
        assertEquals(listOf("M21"), parsed.routes.map { it.name })
    }

    @Test
    fun parsesPerLegSpeedSpecifiersFromKmlDescriptions() {
        val kmlPath = Files.createTempFile("radio-oracle-course-speed", ".kml").also {
            Files.writeString(it, sampleKmlWithSpeedSpecifiers())
        }

        val parsed = DesktopCourseFileReader.read(kmlPath)

        assertEquals(0.75, parsed.controls.single { it.name == "Start" }.speedFactorHint ?: -1.0, 0.001)
        assertEquals(0.60, parsed.controls.single { it.name == "31" }.speedFactorHint ?: -1.0, 0.001)
        assertNull(parsed.controls.single { it.name == "Finish" }.speedFactorHint)
        assertEquals(0.90, parsed.routes.single { it.name == "M21" }.speedFactorHint ?: -1.0, 0.001)
    }

    @Test
    fun parserIgnoresLikelyCircularKmlLineStrings() {
        val kmlPath = Files.createTempFile("radio-oracle-course-circular-linestring", ".kml").also {
            Files.writeString(it, sampleKmlWithOnlyCircularLineString())
        }

        val parsed = DesktopCourseFileReader.read(kmlPath)

        assertEquals(listOf("Start", "31", "32", "M", "Finish"), parsed.controls.map { it.name })
        assertTrue(parsed.routes.isEmpty())
    }

    @Test
    fun rejectsInvalidPerLegSpeedSpecifiersExceptOnFinish() {
        val finishIgnoredPath = Files.createTempFile("radio-oracle-finish-speed", ".kml").also {
            Files.writeString(
                it,
                sampleKmlWithSpeedSpecifiers(
                    startDescription = "SS=1.10",
                    foxDescription = "SS=0.70",
                    routeDescription = "SS=0.95",
                    finishDescription = "SS=not-a-number"
                )
            )
        }
        val parsed = DesktopCourseFileReader.read(finishIgnoredPath)
        assertNull(parsed.controls.single { it.name == "Finish" }.speedFactorHint)

        val invalidFoxPath = Files.createTempFile("radio-oracle-bad-speed", ".kml").also {
            Files.writeString(it, sampleKmlWithSpeedSpecifiers(foxDescription = "SS=5.00"))
        }

        val error = runCatching { DesktopCourseFileReader.read(invalidFoxPath) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error?.message.orEmpty().contains("Invalid SS speed specifier"))
    }

    @Test
    fun parsesKmzKmlDocuments() {
        val kmzPath = Files.createTempFile("radio-oracle-course", ".kmz")
        ZipOutputStream(Files.newOutputStream(kmzPath)).use { zip ->
            zip.putNextEntry(ZipEntry("doc.kml"))
            zip.write(sampleKml().toByteArray())
            zip.closeEntry()
        }

        val parsed = DesktopCourseFileReader.read(kmzPath)

        assertEquals(listOf("31", "32"), parsed.controls.map { it.name })
        assertEquals(listOf("M21"), parsed.routes.map { it.name })
    }

    private fun sampleKml(): String =
        sampleKmlWithRouteName("M21")

    private fun sampleKmlWithDuplicateM21Routes(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9995,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -94.9980,39.0000,0
                  -94.9975,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleGpx(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="Radio-Oracle test" xmlns="http://www.topografix.com/GPX/1/1">
          <wpt lat="39.0000" lon="-95.0000">
            <name>31</name>
          </wpt>
          <wpt lat="39.0000" lon="-94.9980">
            <name>32</name>
          </wpt>
          <rte>
            <name>M21</name>
            <rtept lat="39.0000" lon="-95.0000" />
            <rtept lat="39.0000" lon="-94.9990" />
            <rtept lat="39.0000" lon="-94.9980" />
          </rte>
        </gpx>
        """.trimIndent()

    private fun sampleOcadGpxWithScoutClassicTracks(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="OCAD 2020.8.4.4823" xmlns="http://www.topografix.com/GPX/1/1">
          <wpt lat="35.00113526" lon="-106.29762296"><name>S1</name></wpt>
          <wpt lat="34.99798144" lon="-106.32312509"><name>B</name></wpt>
          <wpt lat="35.00582704" lon="-106.30440855"><name>FOX1</name></wpt>
          <wpt lat="35.00233493" lon="-106.28221280"><name>FOX2</name></wpt>
          <wpt lat="34.99952284" lon="-106.31194746"><name>FOX3</name></wpt>
          <wpt lat="35.01091486" lon="-106.28653278"><name>FOX4</name></wpt>
          <wpt lat="35.00635377" lon="-106.31124181"><name>FOX5</name></wpt>
          <wpt lat="34.99743600" lon="-106.32351917"><name>F1</name></wpt>
          <trk>
            <name>M21</name>
            <trkseg>
              <trkpt lat="35.00113526" lon="-106.29762296"><name>S1</name></trkpt>
              <trkpt lat="35.00233493" lon="-106.28221280"><name>FOX2</name></trkpt>
              <trkpt lat="35.01091486" lon="-106.28653278"><name>FOX4</name></trkpt>
              <trkpt lat="35.00582704" lon="-106.30440855"><name>FOX1</name></trkpt>
              <trkpt lat="35.00635377" lon="-106.31124181"><name>FOX5</name></trkpt>
              <trkpt lat="34.99952284" lon="-106.31194746"><name>FOX3</name></trkpt>
              <trkpt lat="34.99798144" lon="-106.32312509"><name>B</name></trkpt>
              <trkpt lat="34.99743600" lon="-106.32351917"><name>F1</name></trkpt>
            </trkseg>
          </trk>
          <trk>
            <name>m70</name>
            <trkseg>
              <trkpt lat="35.00113526" lon="-106.29762296"><name>S1</name></trkpt>
              <trkpt lat="35.00635377" lon="-106.31124181"><name>FOX5</name></trkpt>
              <trkpt lat="34.99952284" lon="-106.31194746"><name>FOX3</name></trkpt>
              <trkpt lat="34.99798144" lon="-106.32312509"><name>B</name></trkpt>
              <trkpt lat="34.99743600" lon="-106.32351917"><name>F1</name></trkpt>
            </trkseg>
          </trk>
        </gpx>
        """.trimIndent().trimStart()

    private fun sampleOcadVhfOnlyGpx(): String =
        """
        <?xml version="1.0" encoding="UTF-8" standalone="no" ?>
        <gpx xmlns="http://www.topografix.com/GPX/1/1"
        creator="OCAD 2020.8.4.4823" version="1.1"
        xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
        xsi:schemaLocation="http://www.topografix.com/GPX/1/1
        http://www.topografix.com/GPX/1/1/gpx.xsd">
          <metadata>
            <link href="http://www.ocad.com"><text>OCAD AG</text></link>
            <time>2026-06-14T3:39:46 PM</time>
            <bounds maxlat="35.01010110" maxlon="-106.28063078" minlat="34.99743600" minlon="-106.32351917"/>
          </metadata>
          <wpt lat="35.00113526" lon="-106.29762296"><name>S2</name><ele>2296.34</ele><cmt></cmt></wpt>
          <wpt lat="35.00582704" lon="-106.30440855"><name>V1</name><ele>2277.24</ele><cmt></cmt></wpt>
          <wpt lat="35.00233493" lon="-106.28221280"><name>V2</name><ele>2237.04</ele><cmt></cmt></wpt>
          <wpt lat="34.99952284" lon="-106.31194746"><name>V3</name><ele>2313.77</ele><cmt></cmt></wpt>
          <wpt lat="35.01091486" lon="-106.28653278"><name>V4</name><ele>2245.91</ele><cmt></cmt></wpt>
          <wpt lat="35.00635377" lon="-106.31124181"><name>V5</name><ele>2307.60</ele><cmt></cmt></wpt>
          <wpt lat="34.99798144" lon="-106.32312509"><name>VMO</name><ele>2345.26</ele><cmt></cmt></wpt>
          <wpt lat="34.99743600" lon="-106.32351917"><name>F2</name><ele>2342.65</ele><cmt></cmt></wpt>
          <trk>
            <name>VHF-classic M21</name>
            <trkseg>
              <trkpt lat="35.00113526" lon="-106.29762296"><name>S2</name><ele>2296.34</ele></trkpt>
              <trkpt lat="35.00582704" lon="-106.30440855"><name>V1</name><ele>2277.24</ele></trkpt>
              <trkpt lat="35.00233493" lon="-106.28221280"><name>V2</name><ele>2237.04</ele></trkpt>
              <trkpt lat="35.01091486" lon="-106.28653278"><name>V4</name><ele>2245.91</ele></trkpt>
              <trkpt lat="35.00635377" lon="-106.31124181"><name>V5</name><ele>2307.60</ele></trkpt>
              <trkpt lat="34.99952284" lon="-106.31194746"><name>V3</name><ele>2313.77</ele></trkpt>
              <trkpt lat="34.99798144" lon="-106.32312509"><name>VMO</name><ele>2345.26</ele></trkpt>
              <trkpt lat="34.99743600" lon="-106.32351917"><name>F2</name><ele>2342.65</ele></trkpt>
            </trkseg>
          </trk>
        </gpx>
        """.trimIndent().trimStart()

    private fun sampleOcadGpxWithNamedRoutePointsAndInvalidCoordinate(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="OCAD" xmlns="http://www.topografix.com/GPX/1/1">
          <rte>
            <name>M21</name>
            <rtept lat="39.0000" lon="-95.0000">
              <name>fox1</name>
            </rtept>
            <rtept lat="NaN" lon="-94.9990">
              <name>bad point</name>
            </rtept>
            <rtept lat="39.0000" lon="-94.9980">
              <name>fox2</name>
            </rtept>
          </rte>
        </gpx>
        """.trimIndent().trimStart()

    private fun sampleGpxWithMorseFoxAliases(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="Radio-Oracle test" xmlns="http://www.topografix.com/GPX/1/1">
          <wpt lat="39.0000" lon="-95.0000">
            <name>MOE</name>
          </wpt>
          <wpt lat="39.0000" lon="-94.9990">
            <name>moi</name>
          </wpt>
          <wpt lat="39.0000" lon="-94.9980">
            <name>Mos</name>
          </wpt>
          <wpt lat="39.0000" lon="-94.9970">
            <name>moh</name>
          </wpt>
          <wpt lat="39.0000" lon="-94.9960">
            <name>MO5</name>
          </wpt>
          <rte>
            <name>M21</name>
            <rtept lat="39.0000" lon="-95.0000" />
            <rtept lat="39.0000" lon="-94.9990" />
            <rtept lat="39.0000" lon="-94.9980" />
            <rtept lat="39.0000" lon="-94.9970" />
            <rtept lat="39.0000" lon="-94.9960" />
          </rte>
        </gpx>
        """.trimIndent().trimStart()

    private fun sampleKmlWithRouteName(routeName: String): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>$routeName</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleKmlWithValidEndpointRoute(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-95.0010,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0010,39.0000,0
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9970,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleKmlWithImportSpeedSpecifiers(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>31</name>
              <description>SS=0.50</description>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <description>SS=1.20</description>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <description>SS=bad-finish-value</description>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <description>SS=0.85</description>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                  -94.9970,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleTwoMeterPracticeKml(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                  -94.9970,39.0000,0
                  -94.9960,39.0000,0
                  -94.9950,39.0000,0
                  -94.9940,39.0000,0
                  -94.9930,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Fox 1</name>
              <description>SI=221</description>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Fox 2</name>
              <description>SI=222</description>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Fox 3</name>
              <description>SI=223</description>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Fox 4</name>
              <description>SI=224</description>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Fox 5</name>
              <description>SI=225</description>
              <Point><coordinates>-94.9950,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Beacon</name>
              <description>SI=136</description>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-94.9930,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleKmlWithSpeedSpecifiers(
        startDescription: String = "SS=0.75",
        foxDescription: String = "SS=0.60",
        routeDescription: String = "SS=0.90",
        finishDescription: String = "SS=0.25"
    ): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Start</name>
              <description>$startDescription</description>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>31</name>
              <description>$foxDescription</description>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <description>$finishDescription</description>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <description>$routeDescription</description>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleKmlWithMandatoryWaypoint(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Gate A</name>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithSegmentOnlyCourseObjects(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0010,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9990,39.0003,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>33</name>
              <Point><coordinates>-95.0000,39.0003,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Gate B</name>
              <Point><coordinates>-95.0000,38.9997,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0010,39.0000,0
                  -94.9990,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithMixedValidAndInvalidRoutes(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-94.9900,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>33</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>M50</name>
              <LineString>
                <coordinates>
                  -96.0000,39.5000,0
                  -95.9000,39.5000,0
                  -95.8000,39.5000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>W65</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -95.4000,39.3000,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithCourseRouteAndPartialCourseObjectLines(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark><name>Start</name><Point><coordinates>-95.0000,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>1</name><Point><coordinates>-94.9980,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>M</name><Point><coordinates>-94.9960,39.0020,0</coordinates></Point></Placemark>
            <Placemark><name>Finish</name><Point><coordinates>-94.9900,39.0000,0</coordinates></Point></Placemark>
            <Placemark>
              <name>M21</name>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9960,39.0020,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>M50 Mandatory Start Route</name>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>W65 Finish Corridor</name>
              <LineString><coordinates>
                -94.9960,39.0020,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>Long mandatory route with an arbitrary name</name>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9940,39.0000,0
                -94.9920,39.0000,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithRouteThatSkipsSpectator(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark><name>Start</name><Point><coordinates>-95.0000,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>1</name><Point><coordinates>-94.9980,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>Sp</name><Point><coordinates>-94.9960,39.0020,0</coordinates></Point></Placemark>
            <Placemark><name>F1</name><Point><coordinates>-94.9940,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>M</name><Point><coordinates>-94.9920,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>Finish</name><Point><coordinates>-94.9900,39.0000,0</coordinates></Point></Placemark>
            <Placemark>
              <name>M21</name>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9960,39.0020,0
                -94.9940,39.0000,0
                -94.9920,39.0000,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <description>Mandatory route that deliberately bypasses the spectator.</description>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9940,39.0000,0
                -94.9920,39.0000,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <description>Mandatory route that reaches the slow fox only after spectator.</description>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9960,39.0020,0
                -94.9980,39.0000,0
                -94.9940,39.0000,0
                -94.9920,39.0000,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <description>Mandatory route with no fast fox after spectator.</description>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9960,39.0020,0
                -94.9920,39.0000,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithBeaconTransition(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark><name>Start</name><Point><coordinates>-95.0000,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>1</name><Point><coordinates>-94.9980,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>M</name><Point><coordinates>-94.9960,39.0020,0</coordinates></Point></Placemark>
            <Placemark><name>F1</name><Point><coordinates>-94.9940,39.0000,0</coordinates></Point></Placemark>
            <Placemark><name>Finish</name><Point><coordinates>-94.9900,39.0000,0</coordinates></Point></Placemark>
            <Placemark>
              <name>M21</name>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9960,39.0020,0
                -94.9940,39.0000,0
                -94.9960,39.0020,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <description>This line reaches Beacon only once, after the fast fox.</description>
              <LineString><coordinates>
                -95.0000,39.0000,0
                -94.9980,39.0000,0
                -94.9940,39.0000,0
                -94.9960,39.0020,0
                -94.9900,39.0000,0
              </coordinates></LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithExplicitBeaconAndFinishAfterRoute(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithBeaconAndInferredFinish(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9960,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithUnnamedRoutes(routeNames: List<String>): String {
        val routePlacemarks = routeNames.mapIndexed { index, routeName ->
            val start = -95.0000 + index * 0.01
            val middle = start + 0.001
            val finish = start + 0.002
            """
            <Placemark>
              <name>$routeName</name>
              <LineString>
                <coordinates>
                  $start,39.0000,0
                  $middle,39.0000,0
                  $finish,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            """.trimIndent()
        }.joinToString("\n")
        return """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            $routePlacemarks
          </Document>
        </kml>
        """.trimIndent().trimStart()
    }

    private fun sampleKmlWithReversedControlPlacemarkOrder(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithClassicControlsInReversePublicLabelOrder(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>33</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>34</name>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>35</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9950,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                  -94.9970,39.0000,0
                  -94.9960,39.0000,0
                  -94.99575,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithThreeCategoryRoutes(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-95.0000,39.0200,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>33</name>
              <Point><coordinates>-94.9800,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>34</name>
              <Point><coordinates>-94.9800,39.0200,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>35</name>
              <Point><coordinates>-94.9600,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9400,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0100,39.0000,0
                  -95.0000,39.0000,0
                  -95.0000,39.0200,0
                  -94.9800,39.0000,0
                  -94.9800,39.0200,0
                  -94.9600,39.0000,0
                  -94.9400,39.0000,0
                  -94.9300,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>M50</name>
              <LineString>
                <coordinates>
                  -95.0100,39.0000,0
                  -95.0000,39.0000,0
                  -94.9800,39.0000,0
                  -94.9600,39.0000,0
                  -94.9400,39.0000,0
                  -94.9300,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>W65</name>
              <LineString>
                <coordinates>
                  -95.0100,39.0200,0
                  -95.0000,39.0200,0
                  -94.9800,39.0200,0
                  -94.9600,39.0000,0
                  -94.9400,39.0000,0
                  -94.9300,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithSprintCategoryRouteNames(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Sprint 10 foxes (M21) - 2.2 km - 1,2,3,4,5,S,1F,2F,3F,4F,5F</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Sprint 8 foxes (M50, W35) - 2.0 km - 2,3,4,5,S,1F,3F,4F,5F</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9970,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Sprint 7 foxes (M60, W55) - 1.9 km - 1,2,4,S,2F,3F,4F,5F</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9960,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Sprint 6 foxes (M16, W19, W75, M70) - 1.6 km - 2,4,5,S,1F,3F,5F</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9950,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithSprintCategoryRouteDescriptions(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Recommended Set #2 Course #1: S -&gt; 3 -&gt; 5 -&gt; 1 -&gt; 2 -&gt; 4 -&gt; SP -&gt; F</name>
              <description>Matching Categories: M21
Horizontal Length: 2.2 km</description>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Recommended Set #2 Course #2: S -&gt; 5 -&gt; 1 -&gt; 2 -&gt; 4 -&gt; SP -&gt; F</name>
              <description>Matching Categories: W35, M50
Horizontal Length: 2.0 km</description>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9970,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Recommended Set #2 Course #3: S -&gt; 4 -&gt; SP -&gt; F</name>
              <description>Matching Categories: W55, M60
Horizontal Length: 1.9 km</description>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9960,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Recommended Set #2 Course #4: S -&gt; 2 -&gt; SP -&gt; F</name>
              <description>Matching Categories: M16, W19, W75, M70
Horizontal Length: 1.6 km</description>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9950,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun sampleGpxTrackWithCategoryDescription(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="Radio-Oracle test" xmlns="http://www.topografix.com/GPX/1/1">
          <wpt lat="39.0000" lon="-95.0000">
            <name>31</name>
          </wpt>
          <wpt lat="39.0000" lon="-94.9980">
            <name>32</name>
          </wpt>
          <trk>
            <name>Recommended Set #2 Course #2</name>
            <desc>Matching Categories: M21, W35, M50</desc>
            <trkseg>
              <trkpt lat="39.0000" lon="-95.0000" />
              <trkpt lat="39.0000" lon="-94.9990" />
              <trkpt lat="39.0000" lon="-94.9980" />
            </trkseg>
          </trk>
        </gpx>
        """.trimIndent().trimStart()

    private fun sampleRouteOnlyKmlWithCategoryNames(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Alpha</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Bravo</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Sprint course (M21, W35)</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithSiDescriptions(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9940,39.0000,0
                  -94.9920,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>1</name>
              <description>SI=161</description>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2</name>
              <description>SI=162</description>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>S</name>
              <description>SI=137</description>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1F</name>
              <description>SI=171</description>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Beacon</name>
              <description>SI=136</description>
              <Point><coordinates>-94.9920,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-95.0010,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun samplePointOnlySprintAllControlsKml(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Folder>
            <name>All controls</name>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-121.671297229126,45.3007791974368,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1</name>
              <Point><coordinates>-121.673379675263,45.30330948122661,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2</name>
              <Point><coordinates>-121.672234533023,45.3029183727603,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>3</name>
              <Point><coordinates>-121.672079990386,45.3025310127599,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>4</name>
              <Point><coordinates>-121.672341225561,45.30214300567061,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>5</name>
              <Point><coordinates>-121.671477817708,45.3012611398179,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1F</name>
              <Point><coordinates>-121.672222217582,45.3002217133004,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2F</name>
              <Point><coordinates>-121.670164245406,45.2996496016064,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>3F</name>
              <Point><coordinates>-121.670268206351,45.2985780518941,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>4F</name>
              <Point><coordinates>-121.675053357398,45.299863009869,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>5F</name>
              <Point><coordinates>-121.673556347938,45.29727180548831,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>B</name>
              <Point><coordinates>-121.671005324923,45.2968314768436,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-121.672258779476,45.2983419870845,0</coordinates></Point>
            </Placemark>
          </Folder>
        </kml>
        """.trimIndent()

    private fun sampleSprintCourseObjectsWithCorridorLineStringsKml(): String =
        samplePointOnlySprintAllControlsKml().replace(
            "          </Folder>",
            """
            <Placemark>
              <name>SP_CORRIDOR_END</name>
              <Point><coordinates>-121.672900000000,45.301700000000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>ST_CORRIDOR_END</name>
              <Point><coordinates>-121.671700000000,45.300400000000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Spectator Corridor</name>
              <LineString>
                <coordinates>
                  -121.672900000000,45.301700000000,0
                  -121.672234533023,45.3029183727603,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Finish Corridor</name>
              <LineString>
                <coordinates>
                  -121.671005324923,45.2968314768436,0
                  -121.672258779476,45.2983419870845,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>M21 Start Corridor</name>
              <LineString>
                <coordinates>
                  -121.671297229126,45.3007791974368,0
                  -121.671700000000,45.300400000000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Folder>
            """.trimIndent()
        )

    private fun sampleFoxoringKmlWithSiCodeLabeledControls(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>1F</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>3</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2F</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>4</name>
              <Point><coordinates>-94.9920,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9940,39.0000,0
                  -94.9920,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithEndpointAndMiddleS(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Sprint M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9940,39.0000,0
                  -94.9920,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>S</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>S</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>F1</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9920,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithExplicitStartSpectatorPrefixAndWaypoints(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9950,39.0000,0
                  -94.9940,39.0000,0
                  -94.9920,39.0000,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>Start</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>End Corridor_Strt</name>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Sp</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>End Corridor_S</name>
              <Point><coordinates>-94.99575,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>F1</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Beacon</name>
              <Point><coordinates>-94.9920,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-94.9900,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithEndpointSAndExplicitFinish(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9940,39.0000,0
                  -94.9920,39.0000,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>S</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Sp</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>F1</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9920,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Finish</name>
              <Point><coordinates>-94.9900,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithBeacon(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithCompactFoxLabels(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Transmitter 1</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>FOX2</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithMorseFoxAliases(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>MOE</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>moi</name>
              <Point><coordinates>-94.9990,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Mos</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>moh</name>
              <Point><coordinates>-94.9970,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>MO5</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                  -94.9970,39.0000,0
                  -94.9960,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithAmbiguousControlNumber(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Transmitter 1</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9990,39.0000,0
                  -94.9980,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleClassic80KmlWithPrefixedFoxNames(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>80m Start</name>
              <Point><coordinates>-95.0100,39.0100,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>80m Finish</name>
              <Point><coordinates>-94.9300,39.0100,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 80 Fox 1</name>
              <Point><coordinates>-94.9600,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 80 Fox 2</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 80 Fox 3</name>
              <Point><coordinates>-94.9800,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 80 Fox 4</name>
              <Point><coordinates>-94.9900,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 80 Fox 5</name>
              <Point><coordinates>-94.9700,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>80m 5 foxes 8.5 km (M21) - 1,2,3,4,5</name>
              <LineString>
                <coordinates>
                  -95.0100,39.0100,0
                  -95.0000,39.0000,0
                  -94.9900,39.0000,0
                  -94.9800,39.0000,0
                  -94.9700,39.0000,0
                  -94.9600,39.0000,0
                  -94.9300,39.0100,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleSprintKmlWithOtherRouteEndpointAtMiddleS(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9940,39.0000,0
                  -94.9920,39.0000,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>W55</name>
              <LineString>
                <coordinates>
                  -94.9960,39.0000,0
                  -94.9860,39.0100,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>M60</name>
              <LineString>
                <coordinates>
                  -94.9960,39.0000,0
                  -94.9840,39.0120,0
                  -94.9900,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
            <Placemark>
              <name>S</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>1</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>S</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>F1</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M</name>
              <Point><coordinates>-94.9920,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithDescriptionSiLines(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Fox1</name>
              <description>
                Organizer note
                SI=231
              </description>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Fox2</name>
              <description>SI code is 232</description>
              <Point><coordinates>-94.9900,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0100,39.0000,0
                  -95.0000,39.0000,0
                  -94.9900,39.0000,0
                  -94.9500,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleClassic2mKmlWithEndpointNames(): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>Classic 2m Fox 2</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2m Start</name>
              <Point><coordinates>-95.0100,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2m Finish</name>
              <Point><coordinates>-94.9500,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 2m Fox 5</name>
              <Point><coordinates>-94.9900,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 2m Fox 1</name>
              <Point><coordinates>-94.9600,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 2m Fox 4</name>
              <Point><coordinates>-94.9800,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>Classic 2m Fox 3</name>
              <Point><coordinates>-94.9700,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>2m 5 foxes 8.2 km (M21) - 1,2,3,4,5</name>
              <LineString>
                <coordinates>
                  -94.9500,39.0000,0
                  -94.9600,39.0000,0
                  -94.9700,39.0000,0
                  -94.9800,39.0000,0
                  -94.9900,39.0000,0
                  -95.0000,39.0000,0
                  -95.0100,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleEndpointAbbreviationKml(startName: String, finishName: String): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>$startName</name>
              <Point><coordinates>-95.0000,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>31</name>
              <Point><coordinates>-94.9980,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>-94.9960,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>$finishName</name>
              <Point><coordinates>-94.9940,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>M21</name>
              <LineString>
                <coordinates>
                  -95.0000,39.0000,0
                  -94.9980,39.0000,0
                  -94.9960,39.0000,0
                  -94.9940,39.0000,0
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun sampleKmlWithOnlyCircularLineString(): String =
        """
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            ${coursePointPlacemark("Start", -95.0000, 39.0000)}
            ${coursePointPlacemark("31", -94.9990, 39.0000)}
            ${coursePointPlacemark("32", -94.9980, 39.0000)}
            ${coursePointPlacemark("M", -94.9970, 39.0000)}
            ${coursePointPlacemark("Finish", -94.9960, 39.0000)}
            <Placemark>
              <name>Decorative control circle</name>
              <LineString>
                <coordinates>
                  ${circularLineStringCoordinates()}
                </coordinates>
              </LineString>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun controlsOnlyAnalyzerKml(): String =
        """
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            ${coursePointPlacemark("Start", -95.0000, 39.0000)}
            ${coursePointPlacemark("31", -94.9990, 39.0000)}
            ${coursePointPlacemark("32", -94.9980, 39.0000)}
            ${coursePointPlacemark("M", -94.9970, 39.0000)}
            ${coursePointPlacemark("Finish", -94.9960, 39.0000)}
          </Document>
        </kml>
        """.trimIndent().trimStart()

    private fun coursePointPlacemark(name: String, longitude: Double, latitude: Double): String =
        """
        <Placemark>
          <name>$name</name>
          <Point><coordinates>$longitude,$latitude,0</coordinates></Point>
        </Placemark>
        """.trimIndent()

    private fun circularLineStringCoordinates(): String {
        val centerLongitude = -94.9990
        val centerLatitude = 39.0000
        val radiusDegrees = 0.0004
        val points = (0 until 24).map { index ->
            val angle = 2.0 * PI * index / 24.0
            CourseGeoPoint(
                latitude = centerLatitude + radiusDegrees * sin(angle),
                longitude = centerLongitude + radiusDegrees * cos(angle)
            )
        }
        return (points + points.first()).joinToString("\n") { point ->
            "%.7f,%.7f,0".format(Locale.US, point.longitude, point.latitude)
        }
    }

    private fun controlsOnlyKml(longitude31: Double, longitude32: Double): String =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            <Placemark>
              <name>31</name>
              <Point><coordinates>$longitude31,39.0000,0</coordinates></Point>
            </Placemark>
            <Placemark>
              <name>32</name>
              <Point><coordinates>$longitude32,39.0000,0</coordinates></Point>
            </Placemark>
          </Document>
        </kml>
        """.trimIndent()

    private fun classicPresetProject(
        raceId: String = "race",
        raceName: String = "Course Test",
        startDateTimeIso: String = "2026-06-05T09:00"
    ): EventProjectFile {
        val project = EventProjectFactory.createEmptyProject(raceId, raceName, startDateTimeIso)
        return project.copy(
            raceData = project.raceData.copy(
                controls = EventControlCatalog.classicPreset(raceId)
            )
        )
    }

    private fun partialTwoMeterProject(): EventProjectFile {
        val project = EventProjectFactory.createEmptyProject(
            raceId = "race",
            raceName = "2m Practice",
            startDateTimeIso = "2026-06-27T09:00"
        )
        return project.copy(
            raceData = project.raceData.copy(
                controls = listOf(
                    EventControl(
                        id = "control-fox-1",
                        raceId = "race",
                        label = "Fox 1",
                        siCode = 221,
                        type = ControlPointType.CONTROL,
                        publicLabel = "Fox 1"
                    ),
                    EventControl(
                        id = "control-beacon",
                        raceId = "race",
                        label = "Beacon",
                        siCode = 136,
                        type = ControlPointType.BEACON,
                        publicLabel = "Beacon"
                    )
                )
            )
        )
    }

    private fun sprintPresetProject(
        raceId: String = "race",
        raceName: String = "Sprint Course Test",
        startDateTimeIso: String = "2026-06-05T09:00"
    ): EventProjectFile {
        val project = EventProjectFactory.createEmptyProject(raceId, raceName, startDateTimeIso)
        return project.copy(
            raceData = project.raceData.copy(
                race = project.raceData.race.copy(raceType = RaceType.SPRINT),
                controls = EventControlCatalog.sprintPreset(raceId)
            )
        )
    }

    private fun sprintControlPresetProject(
        raceType: RaceType,
        raceId: String = "race-${raceType.name.lowercase()}",
        raceName: String = "${raceType.name.lowercase()} Course Test",
        startDateTimeIso: String = "2026-06-05T09:00"
    ): EventProjectFile {
        val project = sprintPresetProject(raceId, raceName, startDateTimeIso)
        return project.copy(
            raceData = project.raceData.copy(
                race = project.raceData.race.copy(raceType = raceType)
            )
        )
    }

    private fun org.openardf.radiooracle.shared.event.EventProjectFile.withControlPublicLabel(
        siCode: Int,
        publicLabel: String
    ): org.openardf.radiooracle.shared.event.EventProjectFile {
        val control = raceData.controls.single { it.siCode == siCode }
        return EventProjectEditor.updateControl(
            projectFile = this,
            controlId = control.id,
            label = control.label,
            siCode = control.siCode.toString(),
            type = control.type,
            scored = control.scored,
            publicLabel = publicLabel,
            notes = control.notes.orEmpty()
        )
    }

    private fun org.openardf.radiooracle.shared.event.EventProjectFile.withControlIdentity(
        oldSiCode: Int,
        newSiCode: Int,
        label: String,
        publicLabel: String
    ): org.openardf.radiooracle.shared.event.EventProjectFile {
        val control = raceData.controls.single { it.siCode == oldSiCode }
        return EventProjectEditor.updateControl(
            projectFile = this,
            controlId = control.id,
            label = label,
            siCode = newSiCode.toString(),
            type = control.type,
            scored = control.scored,
            publicLabel = publicLabel,
            notes = control.notes.orEmpty()
        )
    }
}
