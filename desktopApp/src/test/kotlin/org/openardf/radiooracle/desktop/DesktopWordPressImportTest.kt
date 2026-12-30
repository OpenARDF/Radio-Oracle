// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceLevel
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

    // Fictional assignments exercise explicit choices as well as overrides for Open categories.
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
    fun refreshFindsPreviouslyMappedRacesEvenWhenTheFeedIsEmptyAndUpdatesOnlyApprovedMembers() {
        val root = folder.root.toPath()
        val work = series(root)
        work.apply(fixture, approve(fixture)) {}
        val targets = work.targets.map { it.copy(projectFile = DesktopProjectFiles.read(it.path!!)) }
        val reopened = DesktopWordPressImport(targets, work.manifest)
        val races = reopened.linkedTargets(fixture.event)
        assertEquals(setOf("80m", "Sprint"), races.keys)
        assertTrue(reopened.linkedTargets(fixture.event.copy(id = "another")).isEmpty())
        val target = races.getValue("Sprint").single()
        val runner = target.projectFile.raceData.competitorData.single().competitorCategory.competitor
        val change = fixture.copy(entries = listOf(entry.copy(club = "Changed", revision = "v2")))
        val edits = mapOf(runner.id to RegistrationEdit(entry.id, "v2", setOf(RegistrationField.CLUB)))
        val decision = mapOf("Sprint" to RaceApproval("Sprint", emptyMap(), edits))
        val backups = mutableListOf<String>()
        reopened.apply(change, decision) { backups += it.targetId }
        assertEquals(listOf("Sprint"), backups)
        assertEquals(targets.first().projectFile, DesktopProjectFiles.read(targets.first().path!!))
        val updated = DesktopProjectFiles.read(target.path!!)
        assertEquals("Changed", updated.raceData.competitorData.single().competitorCategory.competitor.club)
        assertTrue(reopened.review(change, "Sprint", target.copy(projectFile = updated)).changes.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { reopened.apply(change, decision) {} }
    }

    @Test
    fun standaloneRejectsAnIncompleteRosterAndExternalEditsBeforeBackup() {
        val target = series(folder.root.toPath()).targets.first()
        val work = DesktopWordPressImport(listOf(target), null)
        val selected = approve(fixture).filterKeys { it == target.targetId }
        var backups = 0
        assertThrows(IllegalArgumentException::class.java) {
            work.apply(fixture.copy(complete = false), selected) { backups++ }
        }
        DesktopProjectFiles.write(target.path!!, EventProjectEditor.renameRace(target.projectFile, "External edit"))
        assertThrows(IllegalArgumentException::class.java) { work.apply(fixture, selected) { backups++ } }
        assertEquals(0, backups)
    }

    @Test
    fun standaloneRechecksDiskWithoutRejectingUnsavedLocalWork() {
        val original = series(folder.root.toPath()).targets.first()
        val target = original.copy(projectFile = EventProjectEditor.renameRace(original.projectFile, "Local edit"))
        val work = DesktopWordPressImport(listOf(target), null)
        DesktopProjectFiles.write(target.path!!, EventProjectEditor.renameRace(original.projectFile, "External edit"))
        assertThrows(IllegalArgumentException::class.java) {
            work.apply(fixture, approve(fixture).filterKeys { it == target.targetId }) {}
        }
        val current = DesktopWordPressImport(listOf(target), null)
        val updated = current.apply(fixture, approve(fixture).filterKeys { it == target.targetId }) {}.getValue(target)
        assertEquals("Local edit", updated.raceData.race.name)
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

    // The opt-in replay selects the same fixture for a club member or a temporary volunteer.
    // It reads a short-lived token from a private file outside the checkout.
    // The normal CI suite never requests credentials or contacts an external service.
    @Test
    fun grayOwlThroughWordPress() {
        val tokenFile = System.getProperty("radiooracle.wordpressLabToken")
        org.junit.Assume.assumeTrue("Requires the isolated Gray Owl lab", tokenFile != null)
        val token = Files.readString(Path.of(tokenFile)).trim()
        val client = grayOwlRosterClient(token)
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
        val formal = checkPracticeAndChampionshipImports(work, roster)
        val result = work.apply(roster, approve(roster)) {}
        assertEquals(3, result.size)
        // Reopen without making further network calls. Check each association against the
        // selected race, including both people who share one order and both rental answers.
        val offline = work.targets.map { it.copy(projectFile = DesktopProjectFiles.read(it.path!!)) }
        val reopened = DesktopWordPressImport(offline, work.manifest)
        val privatePath = System.getProperty("radiooracle.wordpressOrganizerToken")
        val privateToken = privatePath?.let { Files.readString(Path.of(it)).trim() }
        val privateView = privateToken?.let {
            DesktopWordPressClient("http://127.0.0.1:8787", it).organizer(setOf(roster.event.id))
        }
        for (target in offline) {
            val expected = roster.entries.filter { row -> row.selections.any { it.race == target.targetId } }
            val people = target.projectFile.raceData.competitorData.map { it.competitorCategory.competitor }
            // Look up all 32 local race associations without copying private fields into the series.
            if (privateView != null) {
                val links = OrganizerRaceLinks(target.projectFile.raceData)
                val linked = privateView.entries.mapNotNull { links.find(privateView.event.id, it.id) }
                assertEquals(people.map { it.id }.toSet(), linked.map { it.id }.toSet())
            }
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
        checkGrayOwlExceptions(roster, offline.single { it.targetId == "Sprint" })
        val refresh = grayOwlRefresh(root.resolve("refresh"), roster, client)
        // Leave local evaluation files only for this explicitly selected fictional fixture.
        val reports = Files.createDirectories(Path.of("build/reports/wordpress-lab"))
        val output = Files.createTempDirectory(reports, "gray-owl-")
        val manifest = DesktopEventSeriesFiles.read(requireNotNull(work.manifest))
        for ((label, targets) in listOf("Prepared" to work.targets, "Championship" to formal, "Imported" to offline) + refresh) {
            val archive = EventSeriesArchive(manifest.copy(name = "Gray Owl · $label"), targets.associate { it.targetId to it.projectFile })
            val path = output.resolve("Gray Owl - $label.roseries")
            Files.write(path, EventSeriesArchiveZipCodec.encode(archive))
            val restored = EventSeriesArchiveZipCodec.decode(Files.readAllBytes(path))
            for (target in targets) {
                assertEquals(target.projectFile.raceData.competitorData, restored.member(target.targetId).raceData.competitorData)
                val encoded = EventProjectFileJson.encode(restored.member(target.targetId))
                assertFalse(encoded.contains("example.invalid") || encoded.contains("Test Wagon") || encoded.contains("202-555-"))
                assertFalse(encoded.contains(token) || (privateToken != null && encoded.contains(privateToken)))
            }
        }
        // A director must be able to compare the two approval policies without
        // changing the level or competitor list of an existing race by hand.
        val championshipPath = output.resolve("Gray Owl - Championship.roseries")
        assertTrue("The trial needs a separate championship starter", Files.isRegularFile(championshipPath))
        val restored = EventSeriesArchiveZipCodec.decode(Files.readAllBytes(championshipPath))
        for (target in work.targets) {
            val file = restored.member(target.targetId)
            assertEquals(RaceLevel.NATIONAL, file.raceData.race.raceLevel)
            assertTrue(file.raceData.competitorData.isEmpty())
            val review = work.review(roster, target.targetId, target.copy(projectFile = file))
            assertEquals(file, review.apply(emptyMap()) { error("Championship needs approval") })
        }
    }

    // Use the same real registrations for both levels, without approving any individual row.
    private fun checkPracticeAndChampionshipImports(
        work: DesktopWordPressImport,
        roster: RegistrationRoster
    ): List<DesktopSpreadsheetCompetitorImportTarget> {
        val expected = mapOf("80m" to 4, "Sprint" to 4, "Orienteering" to 11)
        val plans = work.targets.associate { it.targetId to work.review(roster, it.targetId, it) }
        val included = plans.mapValues { (race, plan) -> RaceApproval(race, plan.automatic) }
        val queue = RegistrationQueue(roster, plans)
        val totals = queue.totals(included)
        assertEquals(expected, totals.mapValues { it.value.added })
        assertEquals(mapOf("80m" to 3, "Sprint" to 3, "Orienteering" to 7), totals.mapValues { it.value.pending })
        val pending = queue.pending(included)
        assertEquals("7 registrants · 13 race entries", reviewCount(pending))
        assertTrue(pending.any { it.name == "Pine Owl" && "Payment pending" in it.reasons })
        // No extra server flags or cached approvals are needed to find deferred entries again.
        val reopened = plans.mapValues { (race, plan) ->
            var id = 0
            RegistrationReview(roster.event, roster.entries, race, plan.apply(emptyMap()) { "id-" + ++id })
        }
        assertEquals(pending.map { it.id to it.race }.toSet(),
            RegistrationQueue(roster, reopened).tasks.map { it.id to it.race }.toSet())
        return work.targets.map { target ->
            val file = target.projectFile
            val race = target.targetId
            var id = 0
            val practice = work.review(roster, race, target).apply(emptyMap()) { "automatic-" + ++id }
            val people = practice.raceData.competitorData.map { it.competitorCategory.competitor }
            assertEquals(expected.getValue(race), people.size)
            assertTrue(people.all { it.categoryId == "open" && (it.siRent || it.siNumber != null) })
            val formal = file.copy(raceData = file.raceData.copy(race = file.raceData.race.copy(raceLevel = RaceLevel.NATIONAL)))
            // Export the same empty national-level members that the reopening check uses.
            target.copy(projectFile = formal)
        }
    }

    // Simulate an earlier roster locally. The incoming correction, new order and replacement
    // come from an actual read-only poll of the unchanged Gray Owl development store.
    private fun grayOwlRefresh(
        root: Path,
        roster: RegistrationRoster,
        client: DesktopWordPressClient
    ): List<Pair<String, List<DesktopSpreadsheetCompetitorImportTarget>>> {
        val late = roster.entries.single { it.first == "Daisy" }
        val prior = roster.entries.filterNot { it.id == late.id }.map {
            when (it.first) {
                "Birch" -> it.copy(id = "previous-line", revision = "earlier")
                "Fern" -> it.copy(club = "Old club", revision = "earlier")
                else -> it
            }
        }
        val earlier = roster.copy(snapshotId = "simulation", count = prior.size, entries = prior,
            payments = prior.distinctBy { it.order }.groupingBy { it.payment }.eachCount(),
            summary = roster.summary.copy(orders = 16, participants = 17, entries = 17, foot = 17,
                races = roster.summary.races + ("Orienteering" to 17)))
        val files = series(root)
        files.apply(earlier, approve(earlier)) {}
        val before = files.targets.map { target ->
            val path = requireNotNull(target.path)
            val file = DesktopProjectFiles.read(path)
            val id = file.raceData.competitorData.single { it.competitorCategory.competitor.firstName == "Fern" }
                .competitorCategory.competitor.id
            val local = EventProjectEditor.updateCompetitorNumbers(file, id, "", "654321")
            DesktopProjectFiles.write(path, EventProjectEditor.renameCompetitor(local, id, "Fern", "Local"))
            target.copy(projectFile = DesktopProjectFiles.read(path))
        }
        val work = DesktopWordPressImport(before, files.manifest)
        val monitor = DesktopWordPressMonitor()
        monitor.connect(earlier) { client.load() }
        monitor.minutes = 1
        runBlocking {
            var ticks = 0
            monitor.poll {
                check(++ticks <= 2)
                if (ticks == 2) monitor.minutes = 0
            }
        }
        assertEquals(roster.snapshotId, monitor.pending?.snapshotId)
        assertSame(earlier, monitor.current)
        monitor.openLatest()
        val live = requireNotNull(monitor.current)
        assertTrue(monitor.canApply(live))
        val plans = before.associate { it.targetId to work.review(live, it.targetId, it) }
        val queue = RegistrationQueue(live, plans)
        val fern = plans.getValue("80m").changes.single()
        val matching = queue.matchingCorrections(fern, setOf(RegistrationField.CLUB), emptyMap())
        assertEquals(types.keys, matching.keys)
        assertEquals("2 registrants · 4 race entries", reviewCount(queue.tasks))
        val approvals = before.associate { target ->
            val race = target.targetId
            val review = work.review(live, race, target)
            val edits = review.changes.associate { change ->
                val person = change.competitor
                val incoming = requireNotNull(change.entry)
                val fields = when (change.kind) {
                    RegistrationChangeKind.REPLACEMENT -> {
                        assertEquals("Birch", person.firstName)
                        assertEquals("Birch", incoming.first)
                        emptySet()
                    }
                    RegistrationChangeKind.CORRECTION -> {
                        assertEquals("Fern", person.firstName)
                        setOf(RegistrationField.CLUB)
                    }
                    else -> error("Unexpected change kind")
                }
                person.id to RegistrationEdit(incoming.id, incoming.revision, fields)
            }
            assertEquals(if (race == "Orienteering") 2 else 1, edits.size)
            // Daisy must be included by Practice policy without an individual approval.
            race to RaceApproval(race, emptyMap(), edits)
        }
        val backups = mutableListOf<String>()
        work.apply(live, approvals) { backups += it.targetId }
        assertEquals(3, backups.distinct().size)
        monitor.stop()
        val after = before.map { it.copy(projectFile = DesktopProjectFiles.read(requireNotNull(it.path))) }
        for (target in after) {
            val review = work.review(live, target.targetId, target)
            assertTrue(review.changes.isEmpty())
            assertTrue(review.rows.all { it.hold == "Already imported" })
            val people = target.projectFile.raceData.competitorData.map { it.competitorCategory.competitor }
            assertEquals(live.summary.races.getValue(target.targetId), people.size)
            val edited = people.single { it.firstName == "Fern" }
            assertEquals("Local", edited.lastName)
            assertEquals(654321, edited.siNumber)
            assertEquals(live.entries.single { it.first == "Fern" }.club, edited.club)
        }
        return listOf("Before refresh" to before, "After refresh" to after)
    }

    // Exercise difficult payment and withdrawal cases without changing Ecwid orders.
    private fun checkGrayOwlExceptions(roster: RegistrationRoster, target: DesktopSpreadsheetCompetitorImportTarget) {
        val variations = roster.entries.filterNot { it.first == "Pine" }.map { row ->
            when (row.first) {
                "Grove" -> row.copy(revision = "cancel", payment = "cancelled")
                "Hazel" -> row.copy(revision = "refund", payment = "partially_refunded")
                "Oak" -> row.copy(revision = "withdrawal", selections = row.selections.filterNot { it.race == "Sprint" })
                else -> row
            }
        }
        val plan = RegistrationReview(roster.event, variations, "Sprint", target.projectFile)
        assertEquals(setOf(RegistrationChangeKind.CANCELLED, RegistrationChangeKind.REFUND,
            RegistrationChangeKind.MISSING, RegistrationChangeKind.LEFT_RACE), plan.changes.map { it.kind }.toSet())
        assertEquals(target.projectFile, plan.apply(emptyMap()) { error("No approvals") })
    }

    @Test
    fun mappingAPracticeRaceIncludesCleanRowsWithoutIndividualApproval() {
        val target = series(folder.root.toPath()).targets.first().copy(path = null)
        val work = DesktopWordPressImport(listOf(target), null)
        val mapped = mapOf("80m" to RaceApproval(target.targetId, emptyMap()))
        val changed = work.apply(fixture, mapped) {}.getValue(target)
        assertEquals("line", changed.raceData.competitorData.single().competitorCategory.competitor.registrationLink?.registrationId)
        val formal = target.projectFile.raceData.let { data ->
            target.copy(projectFile = target.projectFile.copy(raceData = data.copy(race = data.race.copy(raceLevel = RaceLevel.NATIONAL))))
        }
        assertThrows(IllegalArgumentException::class.java) { DesktopWordPressImport(listOf(formal), null).apply(fixture, mapped) {} }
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
