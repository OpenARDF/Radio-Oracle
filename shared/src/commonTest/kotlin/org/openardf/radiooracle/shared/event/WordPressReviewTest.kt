// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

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
