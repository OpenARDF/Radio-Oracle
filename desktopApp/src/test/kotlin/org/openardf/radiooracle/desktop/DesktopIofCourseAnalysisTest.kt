package org.openardf.radiooracle.desktop

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.*
import org.openardf.radiooracle.shared.files.*

class DesktopIofCourseAnalysisTest {
    @Test fun descriptiveFastFoxLabelsKeepTheSpectatorBetweenSprintLoops() {
        val original = project().let { project ->
            project.copy(raceData = project.raceData.copy(race = project.raceData.race.copy(raceType = RaceType.SPRINT)))
        }
        val mappings = IofCourseControlMappings.prefill(
            IofXmlImports.courseControlSources(sprintXml()),
            original
        ).map { mapping ->
            when (mapping.sourceId) {
                "161" -> mapping.copy(publicName = "Sprint 1")
                "171" -> mapping.copy(publicName = "Sprint 1F")
                "137" -> mapping.copy(publicName = "Spectator", pointType = ProtectedCourseObjectType.SPECTATOR)
                "99" -> mapping.copy(publicName = "Beacon", pointType = ProtectedCourseObjectType.BEACON)
                else -> mapping
            }
        }
        val parsed = IofXmlImports.courseDataWithControlMappings(
            sprintXml(),
            original.raceData.race,
            mappings
        ).parsedData
        val imported = EventProjectEditor.importIofCourseData(original, parsed).projectFile

        val result = DesktopIofCourseAnalysis.prepare(
            imported,
            imported.raceData.categories.map { it.category.id }.toSet(),
            null,
            elevationLookup = { 100.0 }
        )
        val controlsById = result.project.raceData.controls.associateBy { it.id }
        val orderedSiCodes = result.project.raceData.categories.single().category.courseInfo!!.courseObjects
            .mapNotNull { controlsById[it.id]?.siCode }

        assertEquals(listOf(161, 137, 171, 99), orderedSiCodes)
    }

    @Test fun optionalCondesRouteBendsStayOffByDefaultAndNeverBecomeScoredStationsWhenSelected() {
        val original = project()
        val input = xml().replace("<Control><Id>32</Id>", "<Control><Id>900</Id><Position lat=\"35.0001\" lng=\"-78.9985\"/></Control><Control><Id>32</Id>")
            .replace("<CourseControl><Control>32</Control>", "<CourseControl><Control>900</Control></CourseControl><CourseControl><Control>32</Control>")
            .replace("<LegLength>1500</LegLength>", "")
        val parsed = IofXmlImports.validatedCourseData(input, IofXmlSchemaResource.loadBundledSchema(), original.raceData.race).parsedData
        assertTrue(900 in parsed.controlSiCodes())
        val bends = parsed.withCondesRouteBends()
        assertFalse(900 in bends.controlSiCodes())
        val imported = EventProjectEditor.importIofCourseData(original, bends).projectFile
        val prepared = DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(), null, elevationLookup = { 100.0 }).project
        assertFalse(prepared.raceData.controls.any { it.siCode == 900 })
        val info = prepared.raceData.categories.first().category.courseInfo!!
        assertEquals(1, info.courseObjects.count { it.type == ProtectedCourseObjectType.WAYPOINT })
        assertTrue(info.route.any { it.latitude == 35.0001 && it.longitude == -78.9985 })
        assertFalse(info.idealOrder.contains("900"))
        assertEquals(1, DesktopMandatoryCourseLegs.from(info).size)
        val summary = DesktopCourseAnalyzer.analyze(prepared, prepared.raceData.categories.first().category.id, info, info.idealOrder,
            elevationLookup = { 100.0 }, allowFoxRenumbering = false)
        assertTrue(summary.kmlFolders.any { folder -> folder.courseObjects.any { it.type == DesktopCourseKmlExportPointType.WAYPOINT } })
        summary.routeMaps.forEach { map ->
            val bend = map.points.single { it.type == DesktopCourseRouteMapPointType.Waypoint }
            assertFalse(map.pointsForDrawing().contains(bend))
            assertTrue(map.routeLinesForDrawing().any { line -> line.points.any {
                it.xFraction == bend.xFraction && it.yFraction == bend.yFraction
            } })
        }

        EventControlCatalog.requireCanonical(EventProjectFileJson.decode(EventProjectFileJson.encode(prepared)))
        val missing = IofXmlImports.courseData(input.replace("<Position lat=\"35.0001\" lng=\"-78.9985\"/>", ""), original.raceData.race).parsedData
        assertThrows(IllegalArgumentException::class.java) { missing.withCondesRouteBends() }
        val special = IofXmlImports.courseData(input.replace("<Id>900</Id>", "<Id>900</Id><Name>Beacon</Name>"), original.raceData.race).parsedData
        assertThrows(IllegalArgumentException::class.java) { special.withCondesRouteBends() }
        val repeated = IofXmlImports.courseData(input.replace("<CourseControl><Control>900</Control></CourseControl>",
            "<CourseControl><Control>900</Control></CourseControl><CourseControl><Control>900</Control></CourseControl>"), original.raceData.race).parsedData
        assertThrows(IllegalArgumentException::class.java) { repeated.withCondesRouteBends() }
    }

    @Test fun reimportPreservesAnExistingBeaconRoleEverywhereWithoutChangingTheSource() {
        val original = project()
        val input = xml().replace("32", "79")
        val parsed = IofXmlImports.validatedCourseData(input, IofXmlSchemaResource.loadBundledSchema(), original.raceData.race).parsedData
        val imported = EventProjectEditor.importIofCourseData(original, parsed).projectFile
        val beacon = imported.raceData.controls.single { it.siCode == 79 }
        val corrected = EventProjectEditor.updateControl(imported, beacon.id, "", "79", ControlPointType.BEACON, false, "B", "")
        val source = EventProjectFileJson.decode(EventProjectFileJson.encode(corrected))
        val before = EventProjectFileJson.encode(source)
        val transaction = DesktopCourseImportTransaction.prepare(source)
        val candidate = EventProjectEditor.importIofCourseData(transaction.baseProject, parsed).projectFile
        val prepared = DesktopIofCourseAnalysis.prepare(candidate, candidate.raceData.categories.map { it.category.id }.toSet(), null,
            elevationLookup = { 100.0 }).project
        assertEquals(before, EventProjectFileJson.encode(source))
        val result = EventProjectFileJson.decode(EventProjectFileJson.encode(transaction.applyTo(source) { prepared }))
        assertEquals(source.raceData.controls, result.raceData.controls)
        val resultControlsById = result.raceData.controls.associateBy { it.id }
        result.raceData.categories.forEach { data ->
            val info = data.category.courseInfo!!
            val assignedBeacon = data.controlPoints.single { resultControlsById[it.controlId]?.siCode == 79 }
            assertEquals(ControlPointType.BEACON, resultControlsById.getValue(assignedBeacon.controlId).type)
            assertEquals(ControlPointType.BEACON, info.controlPoints.single { it.controlId == beacon.id }.type)
            assertEquals(ProtectedCourseObjectType.BEACON, info.courseObjects.single { it.id == beacon.id }.type)
            assertEquals(parsed.categories.first().category.courseInfo!!.courseObjects.associate { it.id to (it.latitude to it.longitude) },
                info.courseObjects.associate { it.id to (it.latitude to it.longitude) })
            assertNull(CourseDesignBindings.validationError(info))
        }
        assertEquals(result, EventProjectEditor.importIofCourseData(result, parsed).projectFile.let { reimport ->
            DesktopIofCourseAnalysis.prepare(reimport, reimport.raceData.categories.map { it.category.id }.toSet(), null,
                elevationLookup = { 100.0 }).project
        })
        val explicitConflict = IofXmlImports.courseData(input.replace("<Id>79</Id>", "<Id>79</Id><Name>Spectator</Name>"), source.raceData.race).parsedData
        val error = assertThrows(IllegalArgumentException::class.java) { EventProjectEditor.importIofCourseData(source, explicitConflict) }
        assertTrue(error.message.orEmpty().contains("SI 79"))
        assertEquals(before, EventProjectFileJson.encode(source))
    }

    @Test fun importedFoxCanBeCorrectedToBeaconAndAnalyzedAfterSavingAndReopening() {
        val original = project()
        val input = xml().replace("32", "79").replace("<LegLength>1500</LegLength>", "")
        val imported = EventProjectEditor.importIofCourseData(original,
            IofXmlImports.courseData(input, original.raceData.race).parsedData).projectFile
        val prepared = DesktopIofCourseAnalysis.prepare(imported,
            imported.raceData.categories.map { it.category.id }.toSet(), null, elevationLookup = { 100.0 }).project
        val stored = prepared.raceData.categories.last()
        var updated = prepared.copy(raceData = prepared.raceData.copy(
            categories = prepared.raceData.categories.dropLast(1), courseMappings = listOf(stored)))
        val beacon = updated.raceData.controls.single { it.siCode == 79 }
        val fox = updated.raceData.controls.single { it.siCode == 31 }
        updated = EventProjectEditor.updateControl(updated, fox.id, fox.label, "31", ControlPointType.CONTROL, true, "Fox 1", "")
        updated = EventProjectEditor.updateControl(updated, beacon.id, "", "79", ControlPointType.BEACON, false, "", "")
        updated = EventProjectEditor.updateControl(updated, beacon.id, "", "79", ControlPointType.BEACON, false, "Beacon", "")
        updated = EventProjectFileJson.decode(EventProjectFileJson.encode(updated))
        val updatedControlsById = updated.raceData.controls.associateBy { it.id }
        (updated.raceData.categories + updated.raceData.courseMappings).forEach { data ->
            val info = data.category.courseInfo!!
            val assignedBeacon = data.controlPoints.single { it.controlId == beacon.id }
            assertEquals(ControlPointType.BEACON, updatedControlsById.getValue(assignedBeacon.controlId).type)
            assertEquals(ProtectedCourseObjectType.BEACON, info.courseObjects.single { it.id == beacon.id }.type)
            assertNull(CourseDesignBindings.validationError(info))
            assertEquals(0, data.category.lengthMeters)
            assertEquals(0, data.category.climbMeters)
            assertNull(data.category.idealOrder)
            val before = prepared.raceData.categories.single { it.category.id == data.category.id }.category.courseInfo!!
            assertEquals(before.courseObjects.map { it.id to (it.latitude to it.longitude) },
                info.courseObjects.map { it.id to (it.latitude to it.longitude) })
            val summary = DesktopCourseAnalyzer.analyze(updated, data.category.id, info, data.category.idealOrder,
                elevationLookup = { 100.0 }, controlIdentityMode = DesktopCourseControlIdentityMode.RESULT_CONTROLS,
                allowFoxRenumbering = false, magneticDeclinationProvider = { null })
            val route = requireNotNull(summary.calculatedRouteSection)
            assertNotNull(route.estimatedIdealSeconds)
            assertEquals(listOf("S", "Fox 1", "B", "F"), route.routeOrder)
            assertTrue(summary.missingElements.toString(), summary.missingElements.none {
                it.contains("Route geometry") || it.contains("Start coordinates") || it.contains("Finish coordinates")
            })
        }
        val beforeReport = EventProjectFileJson.encode(updated)
        val report = DesktopCourseBriefReports.build(updated, emptyMap()).single()
        assertNotNull(report.routeMap)
        assertEquals(listOf("S", "Fox 1", "B", "F"), report.idealOrder)
        assertNotNull(report.estimatedIdealSeconds)
        assertFalse(report.notice.orEmpty().contains("Run Course Analyzer"))
        assertEquals(beforeReport, EventProjectFileJson.encode(updated))
    }

    @Test fun reviewedReimportKeepsStationHeightsWhileSamplingInterveningTerrain() {
        for (type in listOf(RaceType.CLASSIC, RaceType.ORIENTEERING)) {
            val base = project().let { it.copy(raceData = it.raceData.copy(race = it.raceData.race.copy(raceType = type))) }
            fun prepare(source: EventProjectFile, input: String, terrain: Double): EventProjectFile {
                val parsed = IofXmlImports.courseData(input, source.raceData.race).parsedData
                val imported = EventProjectEditor.importIofCourseData(source, parsed).projectFile
                val names = parsed.categories.map { it.category.name }
                val ids = imported.raceData.categories.filter { it.category.name in names }.map { it.category.id }.toSet()
                return DesktopIofCourseAnalysis.prepare(imported, ids, null, elevationLookup = { terrain }).project
            }
            val saved = prepare(base, xml(), 180.18)
            val updated = prepare(saved, xml().replace("W21", "W35"), 181.62)
            val info = updated.raceData.categories.single { it.category.name == "W35" }.category.courseInfo!!
            val station = info.controlPoints.single { it.longitude == -78.999 }
            assertEquals(180.18, station.elevationMeters!!, 0.0)
            assertEquals(station.elevationMeters, info.courseObjects.single { it.id == station.controlId }.elevationMeters)
            assertEquals(180.18, info.route.first { it.longitude == station.longitude }.elevationMeters!!, 0.0)
            assertTrue(info.route.any { it.longitude in -78.9999..-78.9991 && it.elevationMeters == 181.62 })
        }
    }

    @Test fun importsPositionsClassAssignmentsAndLegsIntoOneReviewedCourseWithoutChangingRace() {
        val original = project()
        val before = EventProjectFileJson.encode(original)
        val transaction = DesktopCourseImportTransaction.prepare(original)
        val parsed = IofXmlImports.validatedCourseData(xml(), IofXmlSchemaResource.loadBundledSchema(), original.raceData.race)
        assertEquals(listOf("W21", "M21"), parsed.parsedData.categories.map { it.category.name })
        val temporary = EventProjectEditor.importIofCourseData(transaction.baseProject, parsed.parsedData).projectFile
        val ids = temporary.raceData.categories.map { it.category.id }.toSet()
        val result = DesktopIofCourseAnalysis.prepare(temporary, ids, null, elevationLookup = { 100.0 })
        assertEquals(before, EventProjectFileJson.encode(original)) // Reject is simply discarding result.
        assertEquals(1, result.reports.size)
        val report = result.reports.single()
        assertTrue(report.courseName.contains("W21"))
        assertTrue(report.courseName.contains("M21"))
        assertEquals(0, report.climbMeters)
        assertEquals(report.horizontalLengthMeters, report.effectiveLengthMeters)
        assertTrue(report.legWarnings.single().contains("keep-out"))
        val applied = EventProjectFileJson.decode(EventProjectFileJson.encode(transaction.applyTo(original) { result.project }))
        assertEquals(setOf("W21", "M21"), applied.raceData.categories.map { it.category.name }.toSet())
        assertTrue(applied.raceData.courseMappings.isEmpty())
        applied.raceData.categories.forEach { data ->
            val info = data.category.courseInfo!!
            assertEquals(1500.0, info.suppliedLegLengths.single().lengthMeters, 0.0)
            assertEquals(report.horizontalLengthMeters, info.lengthMeters)
            assertNull(CourseDesignBindings.validationError(info))
            assertFalse(info.idealOrder.isBlank())
        }
    }

    @Test fun suppliedDistanceChangesOptimalOrderAndIsRetainedEvenWhenThatLegIsNotChosen() {
        fun analyze(input: String): DesktopIofCourseAnalysis.Result {
            val original = project()
            val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(input, original.raceData.race).parsedData).projectFile
            return DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(), null,
                elevationLookup = { null })
        }
        val direct = analyze(xml().replace("<LegLength>1500</LegLength>", ""))
        val detour = analyze(xml())
        assertNotEquals(direct.reports.single().idealOrder, detour.reports.single().idealOrder)
        assertNull(detour.reports.single().climbMeters)
        assertNull(detour.reports.single().effectiveLengthMeters)
        assertTrue(detour.reports.single().notice!!.contains("horizontal length"))
        assertEquals(1500.0, detour.project.raceData.categories.first().category.courseInfo!!.suppliedLegLengths.single().lengthMeters, 0.0)
    }

    @Test fun missingCoordinatesCanBeAcceptedWithoutInventingAnOrderOrClimb() {
        val original = project()
        val imported = EventProjectEditor.importIofCourseData(original,
            IofXmlImports.courseData(xml().replace(Regex("<Position[^>]*/>"), ""), original.raceData.race).parsedData).projectFile
        val result = DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(), null)
        assertNull(result.reports.single().horizontalLengthMeters)
        assertNull(result.reports.single().climbMeters)
        assertTrue(result.reports.single().idealOrder.isEmpty())
        assertTrue(result.reports.single().legWarnings.single().contains("comparison unavailable"))
        val applied = DesktopCourseImportTransaction.prepare(original).applyTo(original) { result.project }
        assertEquals(2, applied.raceData.categories.first().controlPoints.size)
    }

    @Test fun incompleteCoverageUsesOneHorizontalObjectiveForAllPermutations() {
        val original = project()
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(xml(), original.raceData.race).parsedData).projectFile
        val ids = imported.raceData.categories.map { it.category.id }.toSet()
        val result = DesktopIofCourseAnalysis.prepare(imported, ids, null,
            elevationLookup = { point -> if (point.longitude > -78.998) null else 100.0 })
        assertTrue(result.reports.single().notice!!.contains("Route selected by horizontal length"))
    }

    @Test fun elevationCanChangeTheWinnerFromTheHorizontallyShortestRoute() {
        val original = project()
        val input = xml().replace("<LegLength>1500</LegLength>", "")
            .replace("lat=\"35.0\" lng=\"-78.999\"", "lat=\"35.001\" lng=\"-78.999\"")
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(input, original.raceData.race).parsedData).projectFile
        val ids = imported.raceData.categories.map { it.category.id }.toSet()
        val horizontal = DesktopIofCourseAnalysis.prepare(imported, ids, null, elevationLookup = { null })
        val effective = DesktopIofCourseAnalysis.prepare(imported, ids, null,
            elevationLookup = { if (it.longitude < -78.9995 && it.latitude > 35.0001) 200.0 else 0.0 })
        assertNotEquals(horizontal.reports.single().idealOrder, effective.reports.single().idealOrder)
        assertTrue(effective.reports.single().horizontalLengthMeters!! > horizontal.reports.single().horizontalLengthMeters!!)
        assertTrue(effective.reports.single().notice!!.contains("Route selected by effective length"))
    }

    @Test fun invalidLegLengthsAreRejected() {
        for (value in listOf("-1", "NaN", "INF")) {
            assertThrows(IllegalArgumentException::class.java) { IofXmlImports.courseData(xml().replace("1500", value), project().raceData.race) }
        }
    }

    @Test fun encryptedAcceptanceProtectsNewGeometryAndRetainsLegLengths() {
        val original = project()
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(xml(), original.raceData.race).parsedData).projectFile
        val result = DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(), "fixture-password", elevationLookup = { 100.0 })
        val data = result.project.raceData.categories.first().category
        assertNull(data.courseInfo)
        assertNotNull(data.encryptedCourseInfo)
        assertEquals(1500.0, data.storedCourseInfo("fixture-password")!!.suppliedLegLengths.single().lengthMeters, 0.0)
    }

    @Test fun downloadedCandidateElevationsAreUsedAndSaved() = kotlinx.coroutines.runBlocking {
        val original = project()
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(xml(), original.raceData.race).parsedData).projectFile
        val ids = imported.raceData.categories.map { it.category.id }.toSet()
        var requests = 0
        val lookup = DesktopIofCourseAnalysis.fetchCandidateElevations(imported, ids, null,
            provider = { points -> requests++; points.map { 100.0 + (it.longitude + 79) * 10000 } }, local = { null })
        assertEquals(1, requests)
        val result = DesktopIofCourseAnalysis.prepare(imported, ids, null, elevationLookup = lookup)
        assertTrue(result.reports.single().notice!!.contains("Route selected by effective length"))
        assertTrue(result.reports.single().climbMeters!! > 0)
        assertTrue(result.project.raceData.categories.first().category.courseInfo!!.route.all { it.elevationMeters != null })
    }

    @Test fun straightLineToleranceIncludesThreeMetersInBothDirectionsAndRetainsXmlValues() {
        val original = project()
        val parsed = IofXmlImports.courseData(xml(), original.raceData.race).parsedData
        val info = parsed.categories.first().category.courseInfo!!
        val leg = info.suppliedLegLengths.single()
        val from = info.courseObjects.single { it.id == leg.fromId }
        val to = info.courseObjects.single { it.id == leg.toId }
        val direct = CourseGeoPoint(from.latitude, from.longitude).distanceMetersTo(CourseGeoPoint(to.latitude, to.longitude))
        for (difference in listOf(-3.01, -3.0, -2.0, 0.0, 2.0, 3.0, 3.01)) {
            val changed = info.copy(suppliedLegLengths = listOf(leg.copy(lengthMeters = direct + difference)))
            assertEquals("difference=$difference", kotlin.math.abs(difference) > 3.0, DesktopIofCourseAnalysis.legWarnings(changed).isNotEmpty())
            assertEquals(direct + difference, changed.suppliedLegLengths.single().lengthMeters, 0.0)
        }
        val closeXml = xml().replace("1500", (direct + 2.0).toString())
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(closeXml, original.raceData.race).parsedData).projectFile
        val result = DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(), null, elevationLookup = { 100.0 })
        assertTrue(result.reports.single().legWarnings.isEmpty())
        assertFalse(result.reports.single().notice!!.contains("unknown detours"))
        assertEquals(direct + 2.0, result.project.raceData.categories.first().category.courseInfo!!.suppliedLegLengths.single().lengthMeters, 0.0)
    }

    @Test fun orienteeringFileOrderSurvivesApplicationAnalysisReopenAndExport() {
        val base = project()
        val original = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val input = xml().replace("<CourseControl><Control>31</Control><LegLength>1500</LegLength></CourseControl>",
            "<CourseControl><Control>32</Control></CourseControl>" +
                "<CourseControl randomOrder='true'><Control>31</Control></CourseControl>")
            .replace("<CourseControl><Control>32</Control></CourseControl>\n            <CourseControl type=",
                "<CourseControl randomOrder='1'><Control>32</Control></CourseControl>" +
                "<CourseControl><Control>31</Control></CourseControl>\n            <CourseControl type=")
        val parsed = IofXmlImports.validatedCourseData(input, IofXmlSchemaResource.loadBundledSchema(), original.raceData.race)
        val imported = EventProjectEditor.importIofCourseData(original, parsed.parsedData).projectFile
        val prepared = DesktopIofCourseAnalysis.prepare(imported, imported.raceData.categories.map { it.category.id }.toSet(),
            null, elevationLookup = { 100.0 })
        val reopened = EventProjectFileJson.decode(EventProjectFileJson.encode(prepared.project))
        assertEquals(EventProjectFileFormat.CURRENT_SCHEMA_VERSION, reopened.schemaVersion)
        val codes = listOf(32, 31, 32, 31)
        val flags = listOf(false, true, true, false)
        val controls = reopened.raceData.controls.associateBy { it.id }
        for (data in reopened.raceData.categories) {
            val visits = data.controlPoints.sortedBy { it.order }
            assertEquals(codes, visits.map { controls.getValue(it.controlId).siCode })
            assertEquals(flags, visits.map { it.randomOrder })
            val info = requireNotNull(data.category.courseInfo)
            assertEquals(codes, info.appliedBindings!!.orderedControlIds.map { controls.getValue(it).siCode })
            val analysis = DesktopCourseAnalyzer.analyze(reopened, data.category.id, info, info.idealOrder, elevationLookup = { 100.0 })
            assertNull(analysis.calculatedRouteSection)
            val file = Files.createTempFile("course-visits", ".kml")
            try {
                DesktopCourseAnalysisExports.exportKml(file, analysis)
                val target = EventProjectEditor.replaceImportedCategoryVisits(reopened, data.category.id,
                    visits.map { it.controlId }) { "fixed-$it" }
                val (mapImport, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(file, target, null,
                    categoryOverrideId = data.category.id, elevationProvider = { 100.0 })
                assertTrue(summary.rejectedRoutes.toString(), data.category.id in summary.matchedCategoryIds)
                val mapVisits = mapImport.raceData.categories.single { it.category.id == data.category.id }.controlPoints
                assertEquals(codes, mapVisits.map { controls.getValue(it.controlId).siCode })
                assertEquals(flags, mapVisits.map { it.randomOrder })
            } finally {
                Files.deleteIfExists(file)
            }
            val section = requireNotNull(analysis.providedRouteSection)
            assertEquals(listOf("S", "1 (SI 32)", "2 (SI 31) (any order)", "3 (SI 32) (any order)", "4 (SI 31)", "F"), section.routeOrder)
            val map = requireNotNull(section.routeMap)
            assertEquals(listOf("S", "1", "2", "3", "4", "F"), map.routeLabels)
            assertEquals(listOf("S", "1, 3", "2, 4", "F"), map.points.map { it.label })
            assertEquals(5, map.routeLinesForDrawing().size)
            assertEquals(listOf("1", "2", "3", "4", "F"), section.legRows.map { it.toLabel })
            assertThrows(IllegalArgumentException::class.java) {
                EventProjectEditor.updateCategoryControlPoints(reopened, data.category.id, "31 32") { "edit-$it" }
            }
            assertThrows(IllegalArgumentException::class.java) {
                EventProjectEditor.replaceCategoryAssignedControls(reopened, data.category.id, visits.map { it.controlId }.reversed()) { "edit-$it" }
            }
            assertThrows(IllegalArgumentException::class.java) { EventCourseDrafts.edit(reopened) { it } }
            assertThrows(IllegalArgumentException::class.java) { prepareCourseDesign(reopened, emptyList(), null) }
            assertEquals(5, section.legRows.size)
            assertTrue(section.legRows.all { (it.lengthMeters ?: 0) > 0 })
        }
        val directory = Files.createTempDirectory("verify-prescribed-export")
        try {
            val race = directory.resolve("race.json")
            Files.writeString(race, EventProjectFileJson.encode(reopened))
            val messages = java.io.ByteArrayOutputStream()
            java.io.PrintStream(messages).use { stream ->
                assertEquals(messages.toString(), 0, DesktopCourseDesignCommands.exportVerify(
                    listOf(race.toString(), directory.resolve("exports").toString()), stream, stream))
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
        val csv = EventCsvExports.categories(reopened.raceData)
        assertTrue(csv.contains("32,31*,32*,31"))
        val rows = EventCsvImports.parseAndroidCategoryRows(csv)
        assertTrue(rows.invalidLines.isEmpty())
        var categoryNumber = 0
        val csvRoundTrip = EventProjectEditor.importCategoryRows(original, rows.rows,
            { "category-${++categoryNumber}" }, { id, index -> "$id-$index" })
        for (data in csvRoundTrip.raceData.categories) {
            assertEquals(flags, data.controlPoints.map { it.randomOrder })
            assertEquals(codes, EventControlCatalog.assignedControls(data, csvRoundTrip.raceData.controls).map { it.siCode })
        }
        assertTrue(DesktopCourseReportCsv.generate(reopened).contains("32,31*,32*,31"))
        val exported = IofXmlExports.courseData(reopened.raceData)
        val roundTrip = IofXmlImports.courseData(exported, original.raceData.race).parsedData
        assertEquals(flags, roundTrip.categories.first().controlPoints.map { it.randomOrder })
        assertEquals(codes, roundTrip.categories.first().controlPoints.map { visit -> roundTrip.controls.single { it.id == visit.controlId }.siCode })
    }

    @Test fun missingCoordinatesRetainDifferentCoursesWithTheSameControls() {
        val base = project()
        val original = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val input = """<CourseData iofVersion="3.0"><Event><Name>Courses</Name></Event><RaceCourseData>
            <Course><Name>Blue</Name><CourseControl><Control>45</Control></CourseControl><CourseControl><Control>31</Control></CourseControl></Course>
            <Course><Name>Red</Name><CourseControl><Control>31</Control></CourseControl><CourseControl><Control>45</Control></CourseControl></Course>
            <ClassCourseAssignment><ClassName>M21</ClassName><CourseName>Blue</CourseName></ClassCourseAssignment>
            <ClassCourseAssignment><ClassName>W21</ClassName><CourseName>Red</CourseName></ClassCourseAssignment>
            </RaceCourseData></CourseData>"""
        val parsed = IofXmlImports.courseData(input, original.raceData.race)
        val imported = EventProjectEditor.importIofCourseData(original, parsed.parsedData).projectFile
        val ids = imported.raceData.categories.map { it.category.id }.toSet()
        val result = DesktopIofCourseAnalysis.prepare(imported, ids, null)
        assertEquals(setOf(listOf("1 (SI 45)", "2 (SI 31)"), listOf("1 (SI 31)", "2 (SI 45)")), result.reports.map { it.idealOrder }.toSet())
        assertTrue(result.reports.all { it.routeMap == null && it.prescribed })
        assertEquals(2, DesktopCourseReportCsv.rows(result.project).size)
        val score = input.replace("<Control>45</Control>", "<Control>45</Control><Score>20</Score>")
        // Partial point lists can be imported for a scored ResultList. Local scoring requires
        // the organizer to fill the missing values before accepting the category settings.
        val valued = IofXmlImports.courseData(score, original.raceData.race).parsedData
        assertTrue(valued.categories.all { it.category.scoreValues == mapOf(45 to 20) })
    }

    @Test fun pointToPointExportsUseEachCoursesVisitsAndStationCodes() {
        val base = project()
        val original = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val input = xml().replace("<ClassCourseAssignment><ClassName>M21</ClassName><CourseName>Shared course",
            """<Course><Name>Return</Name><CourseControl type="Start"><Control>S</Control></CourseControl>
            <CourseControl><Control>32</Control></CourseControl>
            <CourseControl randomOrder="true"><Control>31</Control></CourseControl>
            <CourseControl randomOrder="true"><Control>32</Control></CourseControl>
            <CourseControl type="Finish"><Control>F</Control></CourseControl></Course>
            <ClassCourseAssignment><ClassName>M21</ClassName><CourseName>Return""")
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(input, original.raceData.race).parsedData).projectFile
        val data = imported.raceData.categories.single { it.category.name == "M21" }
        val info = requireNotNull(data.category.courseInfo)
        val geometry = requireNotNull(PrescribedCourseGeometry.forCategory(imported.raceData, data, info.copy(
            route = emptyList(), courseObjects = info.courseObjects + ProtectedCourseObjectPoint("beacon", "Beacon",
                ProtectedCourseObjectType.BEACON, 35.0, -78.995))))
        val svg = org.openardf.radiooracle.shared.publicresults.CourseDiagramSvg.render("M21", info, geometry)
        assertEquals(4, Regex("<polyline ").findAll(svg).count())
        assertTrue(svg.contains(">1, 3</text>"))
        assertFalse(svg.contains("Beacon"))
        for (format in DesktopControlsRouteKmlKmzExportFormat.entries) {
            val file = Files.createTempFile("visit-labels", format.plainFileSuffix)
            try {
                DesktopControlsRouteKmlKmzExporter.exportPlainFile(DesktopControlsRouteKmlKmzExportTarget(file, format), imported)
                val (reimport, summary) = DesktopCourseKmlImporter.importProtectedCourseInfo(file, original, null,
                    createMissingCategories = true, createMissingControls = true, elevationProvider = { 100.0 })
                assertEquals("$format: ${summary.rejectedRoutes}", 2, summary.importedCategoryCount)
                val actual = (reimport.raceData.categories + reimport.raceData.courseMappings).associate {
                    it.category.name to org.openardf.radiooracle.shared.course.ControlPointRules.formatControlPoints(
                        EventControlCatalog.assignedControlDefinitions(it, reimport.raceData.controls))
                }
                assertEquals("$format: $actual", setOf("31 32", "32 31* 32*"), actual.values.toSet())
            } finally { Files.deleteIfExists(file) }
        }
    }

    @Test fun assigningAPartialCourseRetainsAnUnlocatedVisitAndItsSection() {
        val base = project()
        val original = base.copy(raceData = base.raceData.copy(race = base.raceData.race.copy(raceType = RaceType.ORIENTEERING)))
        val input = xml().replace("<Position lat=\"35.0\" lng=\"-78.999\"/>", "")
            .replace("<CourseControl><Control>31", "<CourseControl randomOrder='true'><Control>31")
        val imported = EventProjectEditor.importIofCourseData(original, IofXmlImports.courseData(input, original.raceData.race).parsedData).projectFile
        val source = imported.raceData.categories.first()
        val copied = DesktopCourseLibrary.apply(imported, DesktopCourseLibraryEdit.Assign(source.category.id, emptySet(), "New"), null)
        val target = copied.raceData.categories.single { it.category.name == "New" }
        assertEquals(source.controlPoints.map { it.controlId to it.randomOrder }, target.controlPoints.map { it.controlId to it.randomOrder })
        val geometry = requireNotNull(PrescribedCourseGeometry.forCategory(copied.raceData, target, requireNotNull(target.category.courseInfo)))
        assertEquals(listOf("S", null, "2", "F"), geometry.stops.map { it?.label })
        assertEquals(listOf("2" to "F"), geometry.legs.map { (a, b) -> a.label to b.label })
    }

    private fun project() = EventProjectFactory.createEmptyProject("race", "Import test", "2026-09-14T09:00")

    internal fun xml() = """<CourseData xmlns="http://www.orienteering.org/datastandard/3.0" iofVersion="3.0"><Event><Name>Import test</Name></Event><RaceCourseData>
        <Control type="Start"><Id>S</Id><Position lat="35.0" lng="-79.0"/></Control>
        <Control><Id>31</Id><Position lat="35.0" lng="-78.999"/></Control>
        <Control><Id>32</Id><Position lat="35.0" lng="-78.998"/></Control>
        <Control type="Finish"><Id>F</Id><Position lat="35.0" lng="-78.997"/></Control>
        <Course><Name>Shared course</Name>
            <CourseControl type="Start"><Control>S</Control></CourseControl>
            <CourseControl><Control>31</Control><LegLength>1500</LegLength></CourseControl>
            <CourseControl><Control>32</Control></CourseControl>
            <CourseControl type="Finish"><Control>F</Control></CourseControl>
        </Course>
        <ClassCourseAssignment><ClassName>W21</ClassName><CourseName>Shared course</CourseName></ClassCourseAssignment>
        <ClassCourseAssignment><ClassName>M21</ClassName><CourseName>Shared course</CourseName></ClassCourseAssignment>
        </RaceCourseData></CourseData>"""

    private fun sprintXml() = """<CourseData xmlns="http://www.orienteering.org/datastandard/3.0" iofVersion="3.0"><Event><Name>Sprint import test</Name></Event><RaceCourseData>
        <Control type="Start"><Id>S</Id><Position lat="35.0" lng="-79.0"/></Control>
        <Control><Id>161</Id><Position lat="35.001" lng="-79.001"/></Control>
        <Control><Id>137</Id><Position lat="35.002" lng="-79.002"/></Control>
        <Control><Id>171</Id><Position lat="35.003" lng="-79.003"/></Control>
        <Control><Id>99</Id><Position lat="35.004" lng="-79.004"/></Control>
        <Control type="Finish"><Id>F</Id><Position lat="35.005" lng="-79.005"/></Control>
        <Course><Name>Sprint &amp; Controls</Name>
            <CourseControl type="Start"><Control>S</Control></CourseControl>
            <CourseControl><Control>161</Control></CourseControl>
            <CourseControl><Control>137</Control></CourseControl>
            <CourseControl><Control>171</Control></CourseControl>
            <CourseControl><Control>99</Control></CourseControl>
            <CourseControl type="Finish"><Control>F</Control></CourseControl>
        </Course>
        <ClassCourseAssignment><ClassName>Sprint &amp; Controls</ClassName><CourseName>Sprint &amp; Controls</CourseName></ClassCourseAssignment>
        </RaceCourseData></CourseData>"""
}
