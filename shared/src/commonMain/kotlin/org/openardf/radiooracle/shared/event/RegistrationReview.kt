// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.files.CompetitorCsvImportRow
import org.openardf.radiooracle.shared.sportident.SportIdentCodes

/** Explicit choices can override the Practice defaults. The v1 roster supplies no gender. */
data class RegistrationAssignment(val categoryId: String?, val isMan: Boolean, val localSi: Int? = null) {
    companion object {
        // Open has no gender restriction. Use its stored Practice default for the required
        // legacy Boolean without inferring anything from a participant's name.
        fun resolve(level: RaceLevel, category: EventCategory?, choice: Boolean? = null): RegistrationAssignment? {
            val default = category?.isMan?.takeIf { level == RaceLevel.PRACTICE }
            val isMan = category?.gender?.isMan ?: choice ?: default ?: return null
            return RegistrationAssignment(category?.id, isMan)
        }
    }
}

data class RegistrationCandidate(
    val entry: RegistrationEntry,
    val selection: RegistrationSelection,
    val hold: String?,
    val notes: List<String> = emptyList(),
    val unchanged: Boolean = false,
    val suggestedCategory: EventCategory? = null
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

    // A locally supplied card belongs only to this race. Reserve numbers from the
    // entire incoming list, including additions and corrections awaiting approval.
    fun localCardIssue(entry: RegistrationEntry, input: String, approved: Map<String, RegistrationAssignment>): String? {
        if (input.isBlank()) return null
        val number = input.toIntOrNull()
        return when {
            entry.si.isNotBlank() || entry.siRent -> "Use the competitor editor to change an assigned or rented card."
            number == null || input.any { it !in '0'..'9' } || !SportIdentCodes.isSINumberValid(number) ->
                "Enter a valid SI number."
            number in cards || number in assignedCards || approved.any { it.key != entry.id && it.value.localSi == number } ->
                "SI number already used in this race."
            else -> null
        }
    }

    private val reconciliation = RegistrationChanges(event, race, entries, project, assignedCards, cards)
    val changes = reconciliation.changes
    private val level = project.raceData.race.raceLevel
    private val practice = level == RaceLevel.PRACTICE
    private val categories = project.raceData.categories.map { it.category }
    private val localNames = existing.map { nameKey(it.firstName, it.lastName) }.toSet()
    private val incomingNames = selections.groupingBy { nameKey(it.first.first, it.first.last) }.eachCount()

    private fun nameKey(first: String, last: String) = first.trim().lowercase() to last.trim().lowercase()

    // A physical course is not a competitor category. Only a single Open category is
    // unambiguous when a Practice registration does not request a category.
    private fun categoryFor(choice: RegistrationSelection): EventCategory? = when {
        choice.category.isNotBlank() -> categories.singleOrNull {
            StandardCategoryRules.categoryNamesEquivalent(it.name, choice.category)
        }
        practice -> categories.singleOrNull()?.takeIf { it.gender == CategoryGender.OPEN }
        else -> null
    }

    // A requested rental explains an absent card. Otherwise missing numbers and pending
    // payment need a decision. Block incompatible selections and previously linked entries.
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
        val name = nameKey(entry.first, entry.last)
        if (link == null && (name in localNames || incomingNames.getValue(name) > 1)) {
            notes += "Same name in this race. Verify before adding."
        }
        val category = categoryFor(choice)
        if (practice && link == null && hold == null) {
            if (!entry.siRent && entry.si.isBlank()) notes += "Missing SI number"
            if (category == null) notes += "Confirm the category"
        }
        // Phase 1 links still need a one-time baseline decision even at the same revision.
        val unchanged = link?.race == race && link.revision == entry.revision && link.baseline != null
        RegistrationCandidate(entry, choice, hold, notes.distinct(), unchanged, category)
    }

    // A replacement can have an entirely new name and SI number. Only a person can
    // decide whether a new line on a previously linked order is a separate entrant.
    val automatic: Map<String, RegistrationAssignment> = if (!practice) emptyMap() else {
        val reviewIds = changes.mapNotNull { it.entry?.id }.toSet()
        rows.mapNotNull { row ->
            val category = row.suggestedCategory ?: return@mapNotNull null
            if (row.hold != null || row.notes.isNotEmpty() || row.entry.id in reviewIds) return@mapNotNull null
            row.entry.id to requireNotNull(RegistrationAssignment.resolve(level, category))
        }.toMap()
    }

    /** Approval is scoped to this immutable review. The spreadsheet synchronizer's name matching
     * and deletion policy would erase local changes, so only new rows go through the shared editor. */
    fun apply(
        approved: Map<String, RegistrationAssignment>,
        edits: Map<String, RegistrationEdit> = emptyMap(),
        newId: () -> String
    ): EventProjectFile {
        val included = automatic + approved
        require(edits.values.none { it.registrationId in included })
        val corrected = reconciliation.apply(edits)
        if (included.isEmpty()) return corrected
        val additions = rows.filter { it.entry.id in included }
        require(additions.size == included.size && additions.all { it.hold == null })
        val imports = additions.map { (entry, choice) ->
            val assignment = included.getValue(entry.id)
            val category = assignment.categoryId?.let { id ->
                requireNotNull(project.raceData.categories.singleOrNull { it.category.id == id }?.category)
            }
            require(category?.gender?.isMan == null || category.isMan == assignment.isMan)
            // Recheck at Apply. Keep the original feed in the link so a refresh
            // recognizes the director's card assignment as a local change.
            assignment.localSi?.let { require(localCardIssue(entry, it.toString(), included) == null) }
            CompetitorCsvImportRow(
                siNumber = assignment.localSi ?: entry.si.toIntOrNull(), startNumber = null, firstName = entry.first,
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
