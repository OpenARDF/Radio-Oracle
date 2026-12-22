// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.files.CompetitorCsvImportRow

/** A checked row carries the operator's choices. No gender is supplied by the v1 roster. */
data class RegistrationAssignment(val categoryId: String?, val isMan: Boolean)
data class RegistrationCandidate(
    val entry: RegistrationEntry,
    val selection: RegistrationSelection,
    val hold: String?,
    val notes: List<String> = emptyList()
)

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

    // Missing numbers, rentals and pending payment need an operator decision. Never turn an
    // ambiguous group, incompatible selection or previous registration into a new competitor.
    val rows = selections.map { (entry, choice) ->
        val link = links[entry.id]
        val card = entry.si.toIntOrNull()
        val hold = when {
            link != null && (link.revision != entry.revision || link.race != race) ->
                "Registration changed. Keep the existing competitor and review manually."
            link != null -> "Already imported"
            choice.raceType != project.raceData.race.raceType -> choice.warning.ifBlank { "Incompatible race format" }
            entry.quantity != 1 || entry.name.isBlank() || entry.first.isBlank() || entry.last.isBlank() ->
                "Resolve the participant name or group in WordPress."
            entry.payment !in setOf("paid", "pending") -> "Review payment in WordPress."
            entry.si.isNotEmpty() && (entry.siRent || card == null || card <= 0 || entry.si.any { it !in '0'..'9' }) ->
                "Resolve SI number or rental conflict."
            card != null && (card in assignedCards || cards[card] != 1) -> "SI number already used in this race"
            else -> null
        }
        val notes = entry.issues.toMutableList()
        if (entry.payment == "pending") notes += "Payment pending"
        if (existing.any { it.firstName.equals(entry.first, true) && it.lastName.equals(entry.last, true) }) {
            notes += "Same name in this race. Verify before adding."
        }
        RegistrationCandidate(entry, choice, hold, notes)
    }

    /** Approval is scoped to this immutable review. The spreadsheet synchronizer's name matching
     * and deletion policy would erase local changes, so only new rows go through the shared editor. */
    fun apply(approved: Map<String, RegistrationAssignment>, newId: () -> String): EventProjectFile {
        if (approved.isEmpty()) return project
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
                registrationLink = RegistrationLink(event.id, entry.id, entry.revision, race, choice.course, entry.receiverRent)
            )
        }
        return EventProjectEditor.importCompetitorRowsWithOutcome(
            project, imports, newId, { error("Select an existing category.") }, createMissingCategories = false
        ).projectFile
    }
}
