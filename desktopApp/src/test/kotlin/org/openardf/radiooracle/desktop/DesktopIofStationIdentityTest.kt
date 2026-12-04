package org.openardf.radiooracle.desktop

import androidx.compose.material.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.openardf.radiooracle.shared.event.*
import org.openardf.radiooracle.shared.files.*

class DesktopIofStationIdentityTest {
    @get:Rule val rule = createComposeRule()
    private val xml = DesktopIofCourseAnalysisTest().xml().replace(">31<", ">121<")

    /** Two applied courses share the same fox before the operator reprograms its station. */
    private fun original(): EventProjectFile {
        val base = DesktopCourseImportAvailabilityTest.project()
        val oldXml = xml.replace("M21", "Old M").replace("W21", "Old W")
        val rows = IofCourseControlMappings.prefill(IofXmlImports.courseControlSources(oldXml), base).map {
            if (it.sourceId == "121") it.copy(publicName = "Fox-1") else it
        }
        val data = IofXmlImports.courseDataWithControlMappings(oldXml, base.raceData.race, rows).parsedData
        val imported = EventProjectEditor.importIofCourseData(base, data).projectFile
        var project = DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(),
            null, elevationLookup = { 100.0 }).project
        for (course in project.raceData.categories) {
            val info = course.category.courseInfo!!.copy(sourceName = "Course Analyzer applied design")
            project = project.withStoredCourseInfo(course.category.id, info, null)
        }
        val fox = project.raceData.controls.single { it.siCode == 121 }
        // A manually entered ideal order can predate the station edit and have no applied geometry.
        project = EventProjectEditor.addCategory(project, "manual", "Manual")
        project = EventProjectEditor.replaceCategoryAssignedControls(project, "manual", listOf(fox.id)) { "manual-$it" }
        project = EventProjectEditor.updateCategoryIdealOrder(project, "manual", "121")
        return EventProjectFileJson.normalizedForStorage(CourseControlEdits.prepareStationCode(project, fox.id, 221, null))
    }

    @Test fun mapping121To221KeepsFoxNameIdentityAndAppliedCourses() = verifyImport(remap = true)

    @Test fun separate121SurvivesClassicCleanupAndReimportWithOldAssignmentsIntact() = verifyImport(remap = false)

    private fun verifyImport(remap: Boolean) {
        val base = original()
        val fox = base.raceData.controls.single { it.siCode == 221 }
        // Five incoming foxes put the retained Fox-1 at risk of being pruned in a Classic race.
        val additions = 222..224
        val incomingCourse = if (remap) xml else xml.replace("-78.999", "-78.996")
        val input = incomingCourse.replace("<Control type=\"Finish\">", additions.joinToString("") {
            """<Control><Id>$it</Id><Position lat="35.001" lng="-78.99${it - 220}"/></Control>"""
        } + "<Control type=\"Finish\">").replace("<CourseControl type=\"Finish\">", additions.joinToString("") {
            "<CourseControl><Control>$it</Control></CourseControl>"
        } + "<CourseControl type=\"Finish\">")
        val sources = IofXmlImports.courseControlSources(input)
        val rows = IofCourseControlMappings.prefill(sources, base)
        val review = PendingIofControlMappingReview(Path.of("stations.xml"), DesktopCourseImportTransaction.prepare(base), input, sources, rows)
        lateinit var acceptedRows: List<IofCourseControlMapping>
        rule.setContent { MaterialTheme {
            IofControlMappingReviewDialog(review, onReview = { mappings, _ -> acceptedRows = mappings; null }, onCancel = {})
        } }
        if (remap) {
            rule.onNodeWithTag("xml-si-121").performScrollTo().performTextReplacement("221")
            rule.onNodeWithTag("xml-name-121").assertTextContains("Fox-1")
        }
        rule.onNodeWithText("Review Courses").performClick()
        val courseReview = DesktopIofControlMappingReview.prepareCourseReview(review, acceptedRows, false, null)
        assertTrue(courseReview.deletedControlNames.isEmpty())
        val candidate = DesktopIofControlMappingReview.stageCourses(base, courseReview.courseData, courseReview.replacement, null).projectFile
        val oldIds = base.raceData.categories.map { it.category.id }.toSet()
        val importedIds = candidate.raceData.categories.map { it.category.id }.toSet() - oldIds
        assertEquals(2, importedIds.size)
        val prepared = DesktopIofCourseAnalysis.prepare(candidate, importedIds, null, elevationLookup = { 100.0 }).project
        val reopened = EventProjectFileJson.decode(EventProjectFileJson.encode(review.transaction.applyTo(base) { prepared }))
        EventControlCatalog.requireCanonical(reopened)
        assertEquals(fox, reopened.raceData.controls.single { it.siCode == 221 })
        assertEquals(base.raceData.categories, reopened.raceData.categories.filter { it.category.id in oldIds })
        val station = reopened.raceData.controls.single { it.siCode == if (remap) 221 else 121 }
        assertEquals(remap, station.id == fox.id)
        val savedOrder = reopened.raceData.categories.single { it.category.id == "manual" }.category.storedIdealOrder(null)
        assertEquals("121", savedOrder)
        assertEquals(221, ProtectedIdealOrderRules.firstControlCode(savedOrder, reopened.raceData.controls))
        // The normal station editor enforces unique stored labels on subsequent SI changes.
        CourseControlEdits.prepareStationCode(reopened, station.id, 231, null)
        assertEquals(!remap, reopened.raceData.controls.any { it.siCode == 121 })
        for (course in reopened.raceData.categories.filter { it.category.id in importedIds }) {
            assertTrue(station.id in course.publicControlIds)
            val info = course.category.courseInfo!!
            val bindings = requireNotNull(info.appliedBindings)
            assertEquals(bindings.orderedControlIds, ProtectedIdealOrderRules.resolveControlIds(info.idealOrder, reopened.raceData.controls))
            val binding = bindings.controls.single { it.controlId == station.id }
            assertEquals(station.siCode, binding.siCode)
            assertTrue(info.suppliedLegLengths.any { it.toId == binding.placementId })
        }
        val replacement = DesktopIofControlMappingReview.courseSetReplacement(reopened, courseReview.courseData, null)
        val repeated = DesktopIofControlMappingReview.stageCourses(reopened, courseReview.courseData, replacement, null).projectFile
        assertEquals(reopened.raceData.controls, repeated.raceData.controls)
        assertEquals(base.raceData.categories, repeated.raceData.categories.filter { it.category.id in oldIds })
    }
}
