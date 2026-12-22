// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import kotlin.test.*
import org.openardf.radiooracle.shared.event.RegistrationChangeKind.*
import org.openardf.radiooracle.shared.event.RegistrationField.*

class WordPressReconciliationTest {
    private val race = "Classic"
    private val date = "2026-12-12T10:00:00"
    private val event = RegistrationEvent("owl", "Lab")
    private val choice = RegistrationSelection(race, "radio_classic", "Green", "Open", "")
    private val line = RegistrationEntry("line", "v1", "family", 1, "paid", "Aster Owl", "Aster", "Owl",
        "Club", "", false, false, listOf(choice), listOf("Missing SI number"))
    private val category = RegistrationAssignment("open", false)
    private val empty = EventProjectEditor.addCategory(EventProjectFactory.createEmptyProject("race", race, date), "open", "Open")
    private fun review(file: EventProjectFile, vararg rows: RegistrationEntry) =
        RegistrationReview(event, rows.toList(), race, file)
    private val linked = review(empty, line).apply(mapOf(line.id to category)) { "runner" }
    private val correction = line.copy(revision = "v2", club = "New", first = "New", last = "Name", si = "12345")
    private fun RegistrationReview.accept(row: RegistrationEntry, vararg fields: RegistrationField) =
        apply(emptyMap(), mapOf("runner" to RegistrationEdit(row.id, row.revision, fields.toSet()))) { error("Duplicate") }
    private val EventProjectFile.runner get() = raceData.competitorData.first().competitorCategory.competitor

    @Test
    fun distinguishesAbsentSelectionsAndFinancialChangesWithoutDeletingAnyone() {
        val absent = review(linked)
        assertEquals(MISSING, absent.changes.single().kind)
        assertFalse(absent.changes.single().canApprove)
        assertEquals(linked, absent.apply(emptyMap()) { error("No additions") })
        assertFails { absent.accept(line) }
        val moved = correction.copy(selections = listOf(choice.copy(race = "Other")))
        assertEquals(LEFT_RACE, review(linked, moved).changes.single().kind)
        for ((state, kind) in mapOf("cancelled" to CANCELLED, "partially_refunded" to REFUND,
            "refunded" to REFUND, "incomplete" to PAYMENT_REVIEW)) {
            val paid = correction.copy(payment = state)
            val plan = review(linked, paid)
            assertEquals(kind, plan.changes.single().kind)
            assertFails { plan.accept(paid, CLUB) }
            val saved = plan.accept(paid)
            assertEquals(linked.runner.copy(registrationLink = saved.runner.registrationLink), saved.runner)
            assertEquals(state, saved.runner.registrationLink?.baseline?.payment)
            assertTrue(review(saved, paid).changes.isEmpty())
        }
        assertTrue(RegistrationReview(event.copy(id = "other"), emptyList(), race, linked).changes.isEmpty())
    }

    @Test
    fun onlyExplicitFieldsChangeAndPriorLocalEditsSurviveFurtherRefreshes() {
        val local = EventProjectEditor.renameCompetitor(linked, "runner", "Local", "Owl")
        val plan = review(local, correction)
        val change = plan.changes.single()
        assertEquals(CORRECTION, change.kind)
        assertNotNull(change.differences.single { it.field == FIRST_NAME }.protectedReason)
        assertFails { plan.accept(correction, FIRST_NAME) }
        assertFails { plan.accept(line, LAST_NAME) }
        val saved = plan.accept(correction, CLUB, SI)
        assertEquals("New", saved.runner.club)
        assertEquals("Local", saved.runner.firstName)
        assertEquals("Owl", saved.runner.lastName)
        assertEquals(12345, saved.runner.siNumber)
        assertEquals(saved.runner, saved.raceData.categories.single().competitors.single())
        val reopened = EventProjectFileJson.decode(EventProjectFileJson.encode(saved))
        assertTrue(review(reopened, correction).changes.isEmpty())
        val later = correction.copy(revision = "v3", last = "Changed", si = "56789")
        assertFails { review(reopened, later).accept(later, LAST_NAME) }
        assertFails { review(reopened, later).accept(later, SI) }
    }

    @Test
    fun replacedOrderLineNeedsExplicitRelinkingAndCanNeverAlsoBeAdded() {
        val replacement = correction.copy(id = "second")
        val unrelated = line.copy(order = "separate", id = "third")
        val plan = review(linked, replacement, unrelated)
        val change = plan.changes.single()
        assertEquals(REPLACEMENT, change.kind)
        assertEquals("second", change.entry?.id)
        assertFails { plan.accept(unrelated) }
        assertFails {
            plan.apply(mapOf(replacement.id to category), mapOf("runner" to RegistrationEdit("second", "v2"))) { "dup" }
        }
        val updated = plan.accept(replacement, CLUB)
        assertEquals("runner", updated.runner.id)
        assertEquals("second", updated.runner.registrationLink?.registrationId)
        assertEquals("New", updated.runner.club)
        assertTrue(review(updated, replacement).changes.isEmpty())
        assertEquals(MISSING, review(linked, unrelated).changes.single().kind)
    }

    @Test
    fun preservesEveryPracticeReadoutDrawnStartAndLocalCard() {
        val ready = EventProjectEditor.updateCompetitorNumbers(linked, "runner", "", "654321")
        val result = EventProjectEditor.markCompetitorDidNotStart(ready, "runner", "r1", date)
        val data = result.raceData.competitorData.single()
        val value = data.competitorCategory.copy(competitor = result.runner.copy(drawnStartTimeSeconds = 345, startNumber = 1))
        val readout = requireNotNull(data.readoutData)
        val rows = listOf(data.copy(competitorCategory = value), data.copy(competitorCategory = value,
            readoutData = readout.copy(result = readout.result.copy(id = "r2"))))
        val local = result.copy(raceData = result.raceData.copy(competitorData = rows))
        val plan = review(local, correction)
        assertEquals(1, plan.changes.size)
        assertFails { plan.accept(correction, SI) }
        val saved = plan.accept(correction, CLUB)
        assertEquals(rows.map { it.readoutData }, saved.raceData.competitorData.map { it.readoutData })
        assertTrue(saved.raceData.competitorData.all {
            it.competitorCategory.competitor == value.competitor.copy(club = "New", registrationLink = saved.runner.registrationLink)
        })
    }

    @Test
    fun noDuplicateWarningForOnesOwnLink() {
        assertFalse(review(linked, line).rows.single().notes.any { it.contains("Same name") })
    }

    @Test
    fun newAndRevisedCardsRespectSportIdentRange() {
        for (bad in listOf("999", "10000000", "1000a", "+12345")) {
            val incoming = correction.copy(si = bad)
            assertNotNull(review(empty, incoming).rows.single().hold)
            assertFails { review(linked, incoming).accept(incoming, SI) }
        }
        val good = correction.copy(si = "0012345")
        assertEquals(12345, review(linked, good).accept(good, SI).runner.siNumber)
    }

    @Test
    fun rejectsAmbiguousOrderRelinksAndPreservesLocalWalkIns() {
        val sibling = line.copy(id = "sibling")
        val walkIn = EventProjectEditor.addCompetitor(linked, "walk-in", "Test", "Visitor", "", "")
        val family = review(walkIn, sibling).apply(mapOf(sibling.id to category)) { "second" }
        val revised = correction.copy(id = "replacement")
        val plan = review(family, revised)
        assertEquals(2, plan.changes.count { it.kind == REPLACEMENT })
        val decision = RegistrationEdit(revised.id, revised.revision)
        assertFails { plan.apply(emptyMap(), mapOf("runner" to decision, "second" to decision)) { "new" } }
        val after = plan.accept(revised)
        assertEquals(family.raceData.competitorData.drop(1), after.raceData.competitorData.drop(1))
    }

    @Test
    fun oldLinksNeedABaselineAndConflictsCannotDonateACard() {
        val data = linked.raceData.competitorData.single()
        val legacy = linked.runner.copy(registrationLink = linked.runner.registrationLink?.copy(baseline = null))
        val v1 = linked.copy(raceData = linked.raceData.copy(competitorData = listOf(
            data.copy(competitorCategory = data.competitorCategory.copy(competitor = legacy)))))
        assertNull(v1.runner.registrationLink?.baseline)
        assertEquals(BASELINE, review(v1, line).changes.single().kind)
        assertFails { review(v1, correction).accept(correction, CLUB) }
        val upgraded = review(v1, line).accept(line)
        assertEquals(linked.runner, upgraded.runner)
        val duplicate = correction.copy(id = "late", order = "another")
        assertFails { review(upgraded, correction, duplicate).accept(correction, SI) }
        assertFails { review(upgraded, correction.copy(si = "abc")).accept(correction, SI) }
        assertFails { review(upgraded, correction.copy(quantity = 2)).accept(correction) }
        assertFails { review(upgraded, correction.copy(selections = listOf(choice.copy(format = "score")))).accept(correction) }
    }
}
