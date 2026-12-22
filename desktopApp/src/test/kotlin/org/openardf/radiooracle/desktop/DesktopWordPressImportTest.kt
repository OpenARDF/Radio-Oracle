// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Files
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.event.*

class DesktopWordPressImportTest {
    @get:Rule val folder = TemporaryFolder()
    private val types = mapOf("80m" to RaceType.CLASSIC, "Sprint" to RaceType.SPRINT, "Orienteering" to RaceType.ORIENTEERING)
    private val entry = RegistrationEntry("line", "v1", "order", 1, "paid", "Test Runner", "Test", "Runner",
        "", "890012", false, true, listOf(RegistrationSelection("80m", "radio_classic", "", "", ""),
            RegistrationSelection("Sprint", "radio_sprint", "", "", "")), emptyList())
    private val fixture = RegistrationRoster(1, RegistrationEvent("sample", "Sample"), true, "s", "now", 1,
        mapOf("paid" to 1), emptyList(), RegistrationSummary(1, 1, 1, mapOf("80m" to 1, "Sprint" to 1), 1, 0, 0, 0),
        listOf(entry))

    private fun series(root: Path): DesktopWordPressImport {
        Files.createDirectories(root)
        val manifest = root.resolve(EVENT_SERIES_FILE_NAME)
        val events = types.keys.mapIndexed { index, name -> EventSeriesEvent(name, "$name.rom.json", index, name) }
        DesktopEventSeriesFiles.write(manifest, EventSeriesFile(seriesId = "example", name = "Test series", events = events))
        val targets = events.map { event ->
            val name = event.displayName
            val empty = EventProjectFactory.createEmptyProject(name, name, "2026-12-12T10:00:00")
            // A placeholder control and category enable the same Setup menu as a prepared race.
            val file = EventProjectEditor.addCategory(
                EventProjectEditor.addControl(empty, "lab", "31", "31", ControlPointType.CONTROL), "open", "Open"
            )
            val race = file.raceData.race.copy(raceType = types.getValue(name),
                raceBand = if (name == "80m") RaceBand.M80 else RaceBand.NONE)
            val path = root.resolve(event.eventFilePath)
            DesktopProjectFiles.write(path, file.copy(raceData = file.raceData.copy(race = race),
                seriesLink = EventSeriesLink("example", name)))
            DesktopSpreadsheetCompetitorImportTarget(name, name, path, DesktopProjectFiles.read(path))
        }
        return DesktopWordPressImport(targets, manifest)
    }

    // Only these fictional test races use generated gender choices. The UI requires operator input.
    private fun approve(roster: RegistrationRoster) = roster.summary.races.keys.associateWith { race ->
        val choices = roster.entries.filter { row -> row.selections.any { it.race == race } }
        RaceApproval(race, choices.associate { row ->
            row.id to RegistrationAssignment("open", roster.entries.indexOf(row) % 2 == 0)
        })
    }

    @Test
    fun commitsOnlyApprovedRacesAndRetainsLinksOffline() {
        val work = series(folder.root.toPath())
        var backups = 0
        val result = work.apply(fixture, approve(fixture)) { backups++ }
        assertEquals(2, result.size)
        assertEquals(2, backups)
        for (target in work.targets) {
            val saved = DesktopProjectFiles.read(target.path!!)
            if (target.displayName == "Orienteering") assertEquals(target.projectFile, saved)
            else assertEquals("line", saved.raceData.competitorData.single().competitorCategory.competitor.registrationLink?.registrationId)
        }
    }

    @Test
    fun savesMultipleRacesInsideOneReopenableArchive() {
        val work = series(folder.root.toPath())
        val manifest = DesktopEventSeriesFiles.read(requireNotNull(work.manifest))
        val archive = EventSeriesArchive(manifest, work.targets.associate { it.targetId to it.projectFile })
        val path = folder.root.toPath().resolve("mixed.roseries")
        val workspace = DesktopEventSeriesArchiveWorkspaces.create(path, archive)
        try {
            val targets = work.targets.map { target ->
                val member = workspace.memberPaths.single { workspace.seriesEventIdForPath(it) == target.targetId }
                target.copy(path = member, projectFile = DesktopProjectFiles.read(member))
            }
            DesktopWordPressImport(targets, workspace.manifestPath).apply(fixture, approve(fixture)) {}
        } finally {
            DesktopEventSeriesArchiveWorkspaces.close(workspace)
        }
        val saved = EventSeriesArchiveZipCodec.decode(Files.readAllBytes(path))
        assertEquals(listOf(1, 1, 0), types.keys.map { saved.member(it).raceData.competitorData.size })
    }

    @Test
    fun staleMemberCancelsTheWholeBatch() {
        val work = series(folder.root.toPath())
        val (first, second) = work.targets
        DesktopProjectFiles.write(second.path!!, EventProjectEditor.renameRace(second.projectFile, "Edited outside the review"))
        assertThrows(IllegalArgumentException::class.java) { work.apply(fixture, approve(fixture)) {} }
        assertEquals(first.projectFile, DesktopProjectFiles.read(first.path!!))
        assertEquals("Edited outside the review", DesktopProjectFiles.read(second.path).raceData.race.name)
    }

    // The opt-in replay reads a short-lived token from a private file outside the checkout.
    // The normal CI suite never requests credentials or contacts an external service.
    @Test
    fun grayOwlThroughWordPress() {
        val tokenFile = System.getProperty("radiooracle.wordpressLabToken")
        org.junit.Assume.assumeTrue("Requires the isolated Gray Owl lab", tokenFile != null)
        val token = Files.readString(Path.of(tokenFile)).trim()
        val client = DesktopWordPressClient("http://127.0.0.1:8787", token)
        val roster = client.load()
        assertEquals("Gray Owl registration lab", roster.event.name)
        assertEquals(17, roster.summary.orders)
        assertEquals(18, roster.summary.participants)
        assertEquals(18, roster.count)
        assertEquals(mapOf("80m" to 7, "Sprint" to 7, "Orienteering" to 18), roster.summary.races)
        assertEquals(7, roster.summary.missingSi)
        assertEquals(mapOf("pending" to 1, "paid" to 16), roster.payments)
        assertEquals(2, roster.entries.count { it.siRent })
        assertEquals(2, roster.entries.count { it.receiverRent })
        val names = "Aster Birch Cedar Daisy Elm Fern Grove Hazel Iris Juniper Kestrel Linden Maple Nutmeg Oak Pine Quartz Rowan"
        check(roster.entries.map { it.name }.toSet() == names.split(" ").map { "$it Owl" }.toSet())
        val foot = roster.entries.map { it.selections.single { choice -> choice.race == "Orienteering" }.course }
        assertEquals(mapOf("Blue" to 4, "Green" to 3, "Brown" to 3, "Red" to 4, "Tan" to 4), foot.groupingBy { it }.eachCount())
        val root = Files.createTempDirectory(folder.root.toPath(), "gray-owl")
        val work = series(root)
        val repeat = client.load()
        assertEquals(roster, repeat.copy(retrievedAt = roster.retrievedAt))
        val result = work.apply(roster, approve(roster)) {}
        assertEquals(3, result.size)
        // Reopen without making further network calls. Check each association against the
        // selected race, including both people who share one order and both rental answers.
        val offline = work.targets.map { it.copy(projectFile = DesktopProjectFiles.read(it.path!!)) }
        val reopened = DesktopWordPressImport(offline, work.manifest)
        for (target in offline) {
            val expected = roster.entries.filter { row -> row.selections.any { it.race == target.targetId } }
            val people = target.projectFile.raceData.competitorData.map { it.competitorCategory.competitor }
            assertEquals(expected.size, people.size)
            assertEquals(expected.map { it.id }.toSet(), people.map { it.registrationLink?.registrationId }.toSet())
            for (row in expected) {
                val person = people.single { it.registrationLink?.registrationId == row.id }
                val selection = row.selections.single { it.race == target.targetId }
                assertEquals("open", person.categoryId)
                assertEquals(selection.course, person.registrationLink?.course)
                assertEquals(row.receiverRent, person.registrationLink?.receiverRent)
                assertEquals(row.siRent, person.siRent)
                assertEquals(row.si.toIntOrNull(), person.siNumber)
                assertEquals(row.name, "${person.firstName} ${person.lastName}")
            }
            val encoded = Files.readString(requireNotNull(target.path))
            assertFalse(encoded.contains(token) || encoded.contains("example.invalid") || encoded.contains("Test Wagon"))
            assertTrue(reopened.review(repeat, target.targetId, target).rows.all { it.hold == "Already imported" })
        }
        // Leave two local evaluation files only for this explicitly selected fictional fixture.
        val reports = Files.createDirectories(Path.of("build/reports/wordpress-lab"))
        val output = Files.createTempDirectory(reports, "gray-owl-")
        val manifest = DesktopEventSeriesFiles.read(requireNotNull(work.manifest)).copy(name = "Gray Owl registration lab")
        for ((label, targets) in listOf("Prepared" to work.targets, "Imported" to offline)) {
            val archive = EventSeriesArchive(manifest, targets.associate { it.targetId to it.projectFile })
            val path = output.resolve("Gray Owl - $label.roseries")
            Files.write(path, EventSeriesArchiveZipCodec.encode(archive))
            val restored = EventSeriesArchiveZipCodec.decode(Files.readAllBytes(path))
            for (target in targets) {
                assertEquals(target.projectFile.raceData.competitorData, restored.member(target.targetId).raceData.competitorData)
            }
        }
    }

    @Test
    fun noImplicitChangesToTheOpenRace() {
        val target = series(folder.root.toPath()).targets.first().copy(path = null)
        val work = DesktopWordPressImport(listOf(target), null)
        assertThrows(IllegalArgumentException::class.java) { work.apply(fixture, emptyMap()) {} }
        val approved = approve(fixture).filterKeys { it == "80m" }
        val changed = work.apply(fixture, approved) {}.getValue(target)
        assertTrue(target.projectFile.raceData.competitorData.isEmpty())
        assertEquals(1, changed.raceData.competitorData.size)
    }
}
