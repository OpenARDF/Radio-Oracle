// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.domain.RaceType
import kotlin.test.*

class WordPressReviewTest {
    private val classic = EventProjectFactory.createEmptyProject("race", "Classic", "2026-12-12T10:00:00")
    private val choice = RegistrationSelection("80m", "radio_classic", "", "", "")
    private val entry = RegistrationEntry("a", "r1", "order", 1, "paid", "Test Runner", "Test", "Runner",
        "Club", "12345", false, true, listOf(choice), emptyList())
    // A second line on the same order remains a separate participant even with an identical name.
    private val other = entry.copy(id = "b", si = "", siRent = true, receiverRent = false, payment = "pending")
    private val event = RegistrationEvent("lab", "Lab")
    private val selected = mapOf("a" to RegistrationAssignment(null, true), "b" to RegistrationAssignment(null, false))
    private fun review(file: EventProjectFile, vararg rows: RegistrationEntry) =
        RegistrationReview(event, rows.toList(), "80m", file)

    @Test
    fun aLocalCardIsValidatedAgainstTheIncomingRosterAndEveryOtherDecisionAtApply() {
        val missing = entry.copy(si = "")
        val plan = review(classic, missing, other.copy(siRent = false))
        val local = RegistrationAssignment(null, true, localSi = 654321)
        assertFailsWith<IllegalArgumentException> { plan.apply(mapOf("a" to local, "b" to local)) { "id" } }
        assertFailsWith<IllegalArgumentException> { plan.apply(mapOf("a" to local.copy(localSi = 0))) { "id" } }
        assertFailsWith<IllegalArgumentException> { review(classic, entry).apply(mapOf("a" to local)) { "id" } }
        assertFailsWith<IllegalArgumentException> { review(classic, other).apply(mapOf("b" to local)) { "id" } }
        assertFailsWith<IllegalArgumentException> {
            review(classic, missing, other.copy(siRent = false, si = "654321")).apply(mapOf("a" to local)) { "id" }
        }
        val file = plan.apply(mapOf("a" to local)) { "id" }
        assertTrue(review(file, missing).rows.single().unchanged)
        val corrected = review(file, missing.copy(revision = "r2", si = "98765"))
        assertNotNull(corrected.changes.single().differences.single { it.field == RegistrationField.SI }.protectedReason)
        assertFailsWith<IllegalArgumentException> { review(file, other.copy(siRent = false)).apply(mapOf("b" to local)) { "id" } }
    }

    @Test
    fun sharedOrdersDuplicateNamesAndSeveralWarningsDoNotDistortReviewCounts() {
        val first = entry.copy(si = "", payment = "pending", issues = listOf("Missing SI number"))
        val rows = listOf(first, other)
        val roster = RegistrationRoster(1, event, true, "snapshot", "now", 2, mapOf("pending" to 1), emptyList(),
            RegistrationSummary(1, 2, 2, mapOf("80m" to 2), 2, 0, 1, 1), rows)
        val queue = RegistrationQueue(roster, mapOf("80m" to review(classic, first, other)))
        assertEquals(2, queue.tasks.size)
        assertEquals(setOf("a", "b"), queue.tasks.map { it.id }.toSet())
        assertTrue(queue.tasks.first().reasons.containsAll(listOf("Missing SI number", "Payment pending")))
        assertEquals(RegistrationTotals(0, 0, 2), queue.totals(emptyMap()).getValue("80m"))
        assertTrue(queue.pending(mapOf("80m" to RaceApproval("local", selected))).isEmpty())
    }

    @Test
    fun matchingCorrectionsExcludeLocalEditsAndAlreadyReviewedRaces() {
        val names = listOf("First", "Second", "Locally edited", "Reviewed")
        val original = entry.copy(selections = names.map { choice.copy(race = it) })
        val incoming = original.copy(revision = "r2", club = "")
        val plans = names.associateWith { race ->
            val linked = RegistrationReview(event, listOf(original), race, classic)
                .apply(mapOf("a" to RegistrationAssignment(null, true))) { race }
            val file = if (race == "Locally edited")
                EventProjectEditor.updateCompetitorClubPersonId(linked, race, "Local", "") else linked
            RegistrationReview(event, listOf(incoming), race, file)
        }
        val roster = RegistrationRoster(1, event, true, "snapshot", "now", 1, mapOf("paid" to 1), emptyList(),
            RegistrationSummary(1, 1, 1, names.associateWith { 1 }, 1, 0, 0, 0), listOf(incoming))
        val approvals = mapOf("Reviewed" to RaceApproval("file", emptyMap(), mapOf("Reviewed" to RegistrationEdit("a", "r2"))))
        val queue = RegistrationQueue(roster, plans)
        val fern = plans.getValue("First").changes.single()
        assertEquals(setOf("First", "Second"), queue.matchingCorrections(fern, setOf(RegistrationField.CLUB), approvals).keys)
        assertTrue(queue.matchingCorrections(fern, emptySet(), approvals).isEmpty())
    }

    // The destination's level controls inclusion, even if the WordPress event is identical.
    @Test
    fun practiceIncludesCleanNewEntriesAndEveryOtherLevelRequiresApproval() {
        val setup = EventProjectEditor.addCategory(classic, "women", "W21")
        val paid = entry.copy(selections = listOf(choice.copy(category = "W21")))
        val rental = paid.copy(id = "r", order = "rental", si = "", siRent = true, name = "Other Runner", first = "Other")
        for (level in RaceLevel.entries) {
            val file = setup.copy(raceData = setup.raceData.copy(race = setup.raceData.race.copy(raceLevel = level)))
            val plan = review(file, paid, rental)
            var next = 0
            val added = plan.apply(emptyMap()) { "person-" + ++next }
            if (level != RaceLevel.PRACTICE) {
                assertEquals(file, added)
                assertEquals(1, plan.apply(mapOf("a" to RegistrationAssignment("women", false))) { "a" }.raceData.competitorData.size)
                continue
            }
            val people = added.raceData.competitorData.map { it.competitorCategory.competitor }
            assertEquals(listOf("a", "r"), people.map { it.registrationLink?.registrationId })
            assertTrue(people.all { it.categoryId == "women" && !it.isMan })
            assertEquals(added, review(added, rental, paid).apply(emptyMap()) { error("Repeat") })
        }
    }

    @Test
    fun practiceUsesTheOnlyOpenCategoryButNeverGuessesBetweenCourses() {
        val file = EventProjectEditor.addCategory(classic, "open", "Open")
        val added = review(file, entry).apply(emptyMap()) { "runner" }
        val runner = added.raceData.competitorData.single().competitorCategory.competitor
        assertEquals("open", runner.categoryId)
        assertTrue(runner.isMan)
        val alternate = EventProjectEditor.addCategory(file, "other", "Other")
        assertEquals(alternate, review(alternate, entry).apply(emptyMap()) { error("Ambiguous category") })
        assertEquals(file, review(file, entry.copy(selections = listOf(choice.copy(category = "Other"))))
            .apply(emptyMap()) { error("Unknown category") })
        val override = review(file, entry).apply(mapOf("a" to RegistrationAssignment("open", false))) { "runner" }
        assertFalse(override.raceData.competitorData.single().competitorCategory.competitor.isMan)
    }

    @Test
    fun practiceLeavesQuestionableEntriesAndReplacementsForReview() {
        val file = EventProjectEditor.addCategory(classic, "women", "W21")
        val paid = entry.copy(selections = listOf(choice.copy(category = "W21")))
        listOf(paid.copy(payment = "pending"), paid.copy(issues = listOf("Check name")), paid.copy(si = ""),
            paid.copy(si = "0"), paid.copy(quantity = 2), paid.copy(payment = "cancelled"),
            paid.copy(selections = listOf(choice.copy(category = "Unknown"))),
            paid.copy(selections = listOf(choice.copy(category = "W21", warning = "Unsupported")))
        ).forEach { assertEquals(file, review(file, it).apply(emptyMap()) { error("Unexpected inclusion") }) }
        val duplicate = paid.copy(id = "b", si = "98765", first = "TEST")
        assertEquals(file, review(file, paid, duplicate).apply(emptyMap()) { error("Same names") })
        val linked = review(file, paid).apply(mapOf("a" to RegistrationAssignment("women", false))) { "a" }
        val changed = duplicate.copy(first = "Another", name = "Another Runner")
        assertEquals(linked, review(linked, changed).apply(emptyMap()) { error("Possible replacement") })
        assertEquals(linked, review(linked, paid, duplicate.copy(order = "new")).apply(emptyMap()) { error("Local match") })
    }

    @Test
    fun savedComparisonUsesAnOrderKeyAndNeverCopiesTheStoreOrderNumber() {
        val source = entry.copy(order = "private-order-890")
        val saved = review(classic, source).apply(selected.filterKeys { it == "a" }) { "runner" }
        val json = EventProjectFileJson.encode(saved)
        assertFalse(json.contains(source.order))
        assertTrue(json.contains("\"orderKey\""))
        assertTrue(json.contains("\"payment\": \"paid\""))
        assertEquals(saved.raceData.competitorData, EventProjectFileJson.decode(json).raceData.competitorData)
    }

    @Test
    fun sameNameAndOrderStaySeparateAndRepeatIsANoOpAfterReopen() {
        val plan = review(classic, entry, other)
        assertEquals(classic, plan.apply(emptyMap()) { error("No approval") })
        var counter = 0
        val file = plan.apply(selected) { "comp-" + ++counter }
        val saved = EventProjectFileJson.decode(EventProjectFileJson.encode(file))
        val people = saved.raceData.competitorData.map { it.competitorCategory.competitor }
        assertEquals(2, people.size)
        assertEquals(listOf("a","b"), people.map { it.registrationLink?.registrationId })
        assertEquals(listOf(true,false), people.map { it.registrationLink?.receiverRent })
        assertEquals(listOf(false,true), people.map { it.siRent })
        assertTrue(people.all { it.index.isEmpty() && it.bibNumber.isEmpty() })
        assertEquals(listOf(true,false), people.map { it.isMan })
        val repeat = review(saved, other, entry)
        assertTrue(repeat.rows.all { it.hold != null })
        assertEquals(saved, repeat.apply(emptyMap()) { error("No duplicate") })
        assertFails { repeat.apply(selected) { "another" } }
    }

    @Test
    fun invalidSelectionsAndConflictsCannotBeApproved() {
        val unrelated = entry.copy(id = "foot", selections = listOf(choice.copy(race = "Foot", format = "foot")))
        assertEquals(1, review(classic, entry, unrelated).rows.size)
        listOf(entry.copy(quantity = 2), entry.copy(si = "0"), entry.copy(si = "not a card"),
            entry.copy(siRent = true), entry.copy(first = ""), entry.copy(payment = "refunded"),
            entry.copy(selections = listOf(choice.copy(format = "score"))),
            entry.copy(selections = listOf(choice.copy(warning = "Verify")))).forEach {
            val plan = review(classic, it)
            assertNotNull(plan.rows.single().hold)
            assertFails { plan.apply(selected.filterKeys { id -> id == it.id }) { "new" } }
        }
        val conflict = review(classic, entry, other.copy(siRent = false, si = "12345"))
        assertTrue(conflict.rows.all { it.hold != null })
        assertFails { conflict.apply(selected) { "id" } }
    }

    @Test
    fun importsConfirmedCategoryAndRetainsPhysicalCourseSeparately() {
        val project = EventProjectEditor.addCategory(classic, "women", "W21")
        val plan = review(project, entry.copy(selections = listOf(choice.copy(course = "Blue", category = "Open"))))
        assertFails { plan.apply(mapOf("a" to RegistrationAssignment("women", true))) { "runner" } }
        val updated = plan.apply(mapOf("a" to RegistrationAssignment("women", false))) { "runner" }
        val saved = EventProjectFileJson.decode(EventProjectFileJson.encode(updated))
        val competitor = saved.raceData.competitorData.single().competitorCategory.competitor
        assertEquals("women", competitor.categoryId)
        assertFalse(competitor.isMan)
        assertEquals("Blue", competitor.registrationLink?.course)
        assertEquals(listOf("W21"), saved.raceData.categories.map { it.category.name })
    }

    @Test
    fun preservesLocalChangesAndRestrictsCategoriesAndFormats() {
        val first = review(classic, entry).apply(selected.filterKeys { it == "a" }) { "comp" }
        val person = first.raceData.competitorData.single().competitorCategory.competitor
        val edited = person.copy(firstName = "Local", siNumber = 999, drawnStartTimeSeconds = 90, startNumber = 1)
        val local = first.copy(raceData = first.raceData.copy(competitorData = listOf(
            EventCompetitorData(EventCompetitorCategory(edited, null), null))))
        val plan = review(local, entry.copy(revision = "r2"), other)
        assertTrue(plan.rows.first().hold.orEmpty().contains("changed", ignoreCase = true))
        val applied = plan.apply(selected.filterKeys { it == "b" }) { "second" }
        assertEquals(edited, applied.raceData.competitorData.first().competitorCategory.competitor)
        assertNotNull(review(local, entry.copy(id = "late", si = "999")).rows.single().hold)
        assertFails { plan.apply(mapOf("b" to RegistrationAssignment("unknown", true))) { "another" } }
        assertNull(review(classic, entry.copy(si = "", issues = listOf("Missing SI number"))).rows.single().hold)
        val incompatible = classic.copy(raceData = classic.raceData.copy(race = classic.raceData.race.copy(raceType = RaceType.SPRINT)))
        assertNotNull(review(incompatible, entry).rows.single().hold)
    }
}
