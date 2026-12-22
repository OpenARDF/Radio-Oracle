// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.files.CompetitorCsvImportRow
import org.openardf.radiooracle.shared.sportident.SportIdentCodes

/** A checked row carries the operator's choices. No gender is supplied by the v1 roster. */
data class RegistrationAssignment(val categoryId: String?, val isMan: Boolean)
data class RegistrationCandidate(
    val entry: RegistrationEntry,
    val selection: RegistrationSelection,
    val hold: String?,
    val notes: List<String> = emptyList(),
    val unchanged: Boolean = false
)

// Apply the same participant, format and card rules to additions and later corrections.
internal fun RegistrationEntry.identityIssue(choice: RegistrationSelection, project: EventProjectFile): String? = when {
    choice.raceType != project.raceData.race.raceType -> choice.warning.ifBlank { "Incompatible race format" }
    quantity != 1 || name.isBlank() || first.isBlank() || last.isBlank() -> "Resolve the participant name or group in WordPress."
    else -> null
}

internal fun RegistrationEntry.cardIssue(assignedCards: Set<Int>, cards: Map<Int, Int>): String? {
    if (si.isEmpty()) return null
    val number = si.toIntOrNull()
    return when {
        siRent || number == null || !SportIdentCodes.isSINumberValid(number) || si.any { it !in '0'..'9' } ->
            "Resolve SI number or rental conflict."
        number in assignedCards || cards[number] != 1 -> "SI number already used in this race"
        else -> null
    }
}

class RegistrationReview(
    private val event: RegistrationEvent,
    entries: List<RegistrationEntry>,
    private val race: String,
    private val project: EventProjectFile
) {
    private val existing = project.raceData.competitorData.registrations().map { it.competitorCategory.competitor }
    private val links = existing.mapNotNull { it.registrationLink }.filter { it.eventId == event.id }.associateBy { it.registrationId }
    private val assignedCards = existing.mapNotNull { it.siNumber }.toSet()
    private val selections = entries.mapNotNull { entry ->
        entry.selections.singleOrNull { it.race == race }?.let { entry to it }
    }
    private val cards = selections.mapNotNull { it.first.si.toIntOrNull() }.groupingBy { it }.eachCount()

    private val reconciliation = RegistrationChanges(event, race, entries, project, assignedCards, cards)
    val changes = reconciliation.changes

    // Missing numbers, rentals and pending payment need an operator decision. Never turn an
    // ambiguous group, incompatible selection or previous registration into a new competitor.
    val rows = selections.map { (entry, choice) ->
        val link = links[entry.id]
        val issue = entry.identityIssue(choice, project)
        val hold = when {
            link != null && (link.revision != entry.revision || link.race != race) ->
                "Registration changed. Review the linked competitor."
            link != null -> "Already imported"
            issue != null -> issue
            entry.payment !in setOf("paid", "pending") -> "Review payment in WordPress."
            else -> entry.cardIssue(assignedCards, cards)
        }
        val notes = entry.issues.toMutableList()
        if (entry.payment == "pending") notes += "Payment pending"
        if (link == null && existing.any { it.firstName.equals(entry.first, true) && it.lastName.equals(entry.last, true) }) {
            notes += "Same name in this race. Verify before adding."
        }
        // Phase 1 links still need a one-time baseline decision even at the same revision.
        val unchanged = link?.race == race && link.revision == entry.revision && link.baseline != null
        RegistrationCandidate(entry, choice, hold, notes, unchanged)
    }

    /** Approval is scoped to this immutable review. The spreadsheet synchronizer's name matching
     * and deletion policy would erase local changes, so only new rows go through the shared editor. */
    fun apply(
        approved: Map<String, RegistrationAssignment>,
        edits: Map<String, RegistrationEdit> = emptyMap(),
        newId: () -> String
    ): EventProjectFile {
        require(edits.values.none { it.registrationId in approved })
        val corrected = reconciliation.apply(edits)
        if (approved.isEmpty()) return corrected
        val additions = rows.filter { it.entry.id in approved }
        require(additions.size == approved.size && additions.all { it.hold == null })
        val imports = additions.map { (entry, choice) ->
            val assignment = approved.getValue(entry.id)
            val category = assignment.categoryId?.let { id ->
                requireNotNull(project.raceData.categories.singleOrNull { it.category.id == id }?.category)
            }
            require(category?.gender?.isMan == null || category.isMan == assignment.isMan)
            CompetitorCsvImportRow(
                siNumber = entry.si.toIntOrNull(), startNumber = null, firstName = entry.first,
                lastName = entry.last, categoryName = category?.name.orEmpty(), isMan = assignment.isMan,
                birthYear = null, club = entry.club, personId = "", startTimeText = null, siRent = entry.siRent,
                registrationLink = entry.linkFor(event, choice)
            )
        }
        return EventProjectEditor.importCompetitorRowsWithOutcome(
            corrected, imports, newId, { error("Select an existing category.") }, createMissingCategories = false
        ).projectFile
    }
}
