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

package org.openardf.radiooracle.files.xml

import java.io.ByteArrayOutputStream
import junit.framework.TestCase.assertEquals
import org.openardf.radiooracle.backend.files.processors.CsvProcessor
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.files.EventCsvImports
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.files.DataImportValidator
import org.openardf.radiooracle.backend.files.constants.DataType
import org.openardf.radiooracle.backend.files.processors.IofXmlProcessor
import org.openardf.radiooracle.backend.room.ARDFRepository
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.ScoreRules
import org.openardf.radiooracle.backend.shared.toRoomCategory
import org.openardf.radiooracle.backend.shared.toEventCategory
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CategoryXmlTests {

    @Before
    fun setUp() {
        DataProcessor.resetForTests()
    }

    @After
    fun tearDown() {
        DataProcessor.resetForTests()
    }

    @Test
    fun testCategoryValidImport() = runTest {

        val race = Race()
        val context = RuntimeEnvironment.getApplication()

        val stream =
            this::class.java.classLoader?.getResourceAsStream("xml/xml_category_valid_example.xml")!!

        val wrapper = IofXmlProcessor.importCategories(stream, race, context)
        val catA = wrapper.categories[0]
        val catB = wrapper.categories[1]

        assertEquals(2, wrapper.categories.size)
        assertEquals("A", catA.category.name)
        assertEquals(2960, catA.category.length)
        assertEquals(95, catA.category.climb)
        assertEquals("B", catB.category.name)
        assertEquals(2960, catB.category.length)
        assertEquals(95, catB.category.climb)

        val cpA = catA.controlPoints
        val cpB = catB.controlPoints

        assertEquals(31, cpA[0].siCode)
        assertEquals(32, cpA[1].siCode)
        assertEquals(33, cpA[2].siCode)
        assertEquals(31, cpA[3].siCode)
        assertEquals(34, cpA[4].siCode)
        assertEquals(35, cpA[5].siCode)
        assertEquals(31, cpA[6].siCode)
        assertEquals(100, cpA[7].siCode)

        assertEquals(31, cpB[0].siCode)
        assertEquals(34, cpB[1].siCode)
        assertEquals(35, cpB[2].siCode)
        assertEquals(31, cpB[3].siCode)
        assertEquals(32, cpB[4].siCode)
        assertEquals(33, cpB[5].siCode)
        assertEquals(31, cpB[6].siCode)
        assertEquals(100, cpB[7].siCode)
    }

    @Test
    fun reimportKeepsSavedStationHeightAndRejectsAConflictingRoomCourse() = runTest {
        val context = RuntimeEnvironment.getApplication()
        ARDFRepository.initialize(context)
        DataProcessor.initialize(context)
        val processor = DataProcessor.get()
        val race = Race()
        processor.createRace(race)
        suspend fun importCourse(name: String, position: String) {
            val xml = """<CourseData iofVersion="3.0"><Event><Name>Test</Name></Event><RaceCourseData>
                <Control><Id>123</Id><Position $position/></Control>
                <Course><Name>$name</Name><CourseControl><Control>123</Control></CourseControl></Course>
                </RaceCourseData></CourseData>"""
            processor.saveDataImportWrapper(IofXmlProcessor.importCategories(xml.byteInputStream(), race, context))
        }
        val position = "lat='36.09' lng='-79.02'"
        importCourse("Original", "$position alt='180.18'")
        importCourse("New", position)
        val saved = processor.getCategoryDataForRace(race.id)
        val station = saved.single { it.category.name == "New" }.category.toEventCategory().courseInfo!!.controlPoints.single()
        assertEquals(180.18, station.elevationMeters!!, 0.0)
        val failure = runCatching { importCourse("New", "lat='36.10' lng='-79.02'") }.exceptionOrNull()
        assertEquals(IllegalArgumentException::class.java, failure?.javaClass)
        assertEquals(saved, processor.getCategoryDataForRace(race.id))
    }

    @Test
    fun importedScoreSettingsSurviveEditingAndReopeningTheRoomCategory() = runTest {
        val context = RuntimeEnvironment.getApplication()
        ARDFRepository.initialize(context)
        DataProcessor.initialize(context)
        val processor = DataProcessor.get()
        val race = Race().copy(raceType = RaceType.ORIENTEERING)
        processor.createRace(race)
        val xml = """<CourseData iofVersion="3.0"><Event><Name>Test</Name></Event><RaceCourseData>
            <Course><Name>Score</Name><CourseControl><Control>45</Control><Score>10</Score></CourseControl></Course>
            </RaceCourseData></CourseData>"""
        processor.saveDataImportWrapper(IofXmlProcessor.importCategories(xml.byteInputStream(), race, context))
        val stored = processor.getCategoryDataForRace(race.id).single()
        val course = stored.category.toEventCategory()
        assertEquals(CourseFormat.SCORE_O, course.format)
        val edit = course.copy(scoreRules = ScoreRules(1800, 5), scoreValues = mapOf(45 to 15)).toRoomCategory()
        processor.createOrUpdateCategory(stored.category.copy(scoreRules = edit.scoreRules, scoreValues = edit.scoreValues),
            null, manualEdit = true)
        val saved = processor.getCategoryDataForRace(race.id).single()
        assertEquals(stored.controlPoints, saved.controlPoints)
        assertEquals(ScoreRules(1800, 5), saved.category.toEventCategory().scoreRules)
        assertEquals(mapOf(45 to 15), saved.category.toEventCategory().scoreValues)

        val setup = ARDFRepository.get().raceSetup
        val before = setup.stationCatalog(race.id)
        val station = before.raceData.controls.single { it.siCode == 45 }
        setup.applyStationCode(setup.reviewStationCode(before, station.id, 46, null))
        val reopened = processor.getCategoryDataForRace(race.id).single()
        assertEquals(46, reopened.controlPoints.single().siCode)
        assertEquals(mapOf(46 to 15), reopened.category.toEventCategory().scoreValues)
        assertEquals(ScoreRules(1800, 5), reopened.category.toEventCategory().scoreRules)
    }

    @Test
    fun orienteeringCourseSurvivesAndroidImportDatabaseAndExports() = runTest {
        val context = RuntimeEnvironment.getApplication()
        ARDFRepository.initialize(context)
        DataProcessor.initialize(context)
        val processor = DataProcessor.get()
        val race = Race().also { it.raceType = RaceType.ORIENTEERING }
        processor.createRace(race)
        val xml = """<CourseData iofVersion="3.0"><Event><Name>Test</Name></Event><RaceCourseData>
            <Course><Name>Blue</Name><CourseControl><Control>80</Control></CourseControl>
            <CourseControl randomOrder="true"><Control>45</Control></CourseControl>
            <CourseControl randomOrder="true"><Control>32</Control></CourseControl>
            <CourseControl><Control>80</Control></CourseControl></Course>
            <ClassCourseAssignment><ClassName>Blue</ClassName><CourseName>Blue</CourseName></ClassCourseAssignment>
            </RaceCourseData></CourseData>"""
        val imported = IofXmlProcessor.importCategories(xml.byteInputStream(), race, context)
        DataImportValidator.validateDataImport(imported, race.id, DataType.CATEGORIES, processor, context)
        processor.saveDataImportWrapper(imported)
        val stored = processor.getCategoryDataForRace(race.id)
        val blue = stored.single()
        val before = blue.controlPoints.sortedBy { it.order }
        processor.createOrUpdateCategory(blue.category.copy(maxAge = 40, controlPointsString = "99"), null, manualEdit = true)
        val rejected = runCatching {
            processor.createOrUpdateCategory(blue.category.copy(), before.reversed(), manualEdit = true)
        }.exceptionOrNull()
        assertEquals(IllegalArgumentException::class.java, rejected?.javaClass)
        val saved = processor.getCategoryDataForRace(race.id).single()
        assertEquals(40, saved.category.maxAge)
        assertEquals(before, saved.controlPoints.sortedBy { it.order })
        assertEquals(blue.category.controlPointsString, saved.category.controlPointsString)
        val exported = ByteArrayOutputStream()
        IofXmlProcessor.exportCategories(exported, race, processor)
        val visits = IofXmlProcessor.importCategories(exported.toByteArray().inputStream(), race, context).categories.single().controlPoints
        assertEquals(listOf(80, 45, 32, 80), visits.map { it.siCode })
        assertEquals(listOf(false, true, true, false), visits.map { it.randomOrder })
        val csv = ByteArrayOutputStream()
        CsvProcessor.exportCategories(csv, stored, race.raceType)
        val rows = EventCsvImports.parseAndroidCategoryRows(csv.toString("UTF-8"))
        assertEquals("80 45* 32* 80", rows.rows.single().controlPointsText)
    }

    @Test
    fun testCategoryValidImportPersistsControls() = runTest {
        val context = RuntimeEnvironment.getApplication()
        ARDFRepository.initialize(context)
        DataProcessor.initialize(context)
        val dataProcessor = DataProcessor.get()
        val race = Race().also { race ->
            race.name = "IOF CourseData Persistence"
        }
        dataProcessor.createRace(race)
        val stream =
            this::class.java.classLoader?.getResourceAsStream("xml/xml_category_valid_example.xml")!!

        val wrapper = IofXmlProcessor.importCategories(stream, race, context)
        DataImportValidator.validateDataImport(wrapper, race.id, DataType.CATEGORIES, dataProcessor, context)
        dataProcessor.saveDataImportWrapper(wrapper)

        val categoryData = dataProcessor.getCategoryDataForRace(race.id)
        // A course refresh must use the saved class, even if eligibility changed after preview.
        val first = categoryData.single { it.category.name == "A" }.category
        assertEquals(true, first.isOpen)
        dataProcessor.createOrUpdateCategory(first.copy(isOpen = false, isMan = true), null)
        val refreshed = this::class.java.classLoader!!.getResourceAsStream("xml/xml_category_valid_example.xml")!!.use {
            IofXmlProcessor.importCategories(it, race, context, existingCategories = dataProcessor.getCategoriesForRace(race.id))
        }
        val preview = refreshed.categories.single { it.category.name == "A" }.category
        assertEquals(false, preview.isOpen)
        assertEquals(true, preview.isMan)
        dataProcessor.createOrUpdateCategory(first.copy(isOpen = false, isMan = false), null)
        dataProcessor.saveDataImportWrapper(refreshed)
        val saved = dataProcessor.getCategory(first.id)!!
        assertEquals(false, saved.isOpen)
        assertEquals(false, saved.isMan)
        assertEquals(2, dataProcessor.getCategoriesForRace(race.id).size)
        assertEquals(categoryData.first { it.category.id == first.id }.controlPoints.map { it.siCode },
            dataProcessor.getCategoryData(first.id)!!.controlPoints.map { it.siCode })
        assertEquals(2, categoryData.size)
        assertEquals(listOf(31, 32, 33, 31, 34, 35, 31, 100), categoryData.first { it.category.name == "A" }.controlPoints.map { it.siCode })
    }

    @Test
    fun testCategoryNameMissing() = runTest {

        val race = Race()
        val context = RuntimeEnvironment.getApplication()

        val stream =
            this::class.java.classLoader?.getResourceAsStream("xml/xml_category_invalid_example.xml")!!

        val exception = assertThrows(IllegalArgumentException::class.java) {
            IofXmlProcessor.importCategories(stream, race, context)
        }
        assertEquals(
            "CourseData course name missing at /CourseData/RaceCourseData/Course[1].",
            exception.message
        )
    }
}
