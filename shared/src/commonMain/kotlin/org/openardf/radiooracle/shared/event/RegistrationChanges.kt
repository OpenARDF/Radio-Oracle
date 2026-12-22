// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

enum class RegistrationChangeKind {
    CORRECTION, MISSING, LEFT_RACE, REPLACEMENT, CANCELLED, REFUND, PAYMENT_REVIEW, BASELINE, BLOCKED
}

enum class RegistrationField { FIRST_NAME, LAST_NAME, CLUB, SI }

data class RegistrationDifference(
    val field: RegistrationField, val local: String, val incoming: String, val protectedReason: String?
)

/** A choice is valid only for the displayed line and revision of a specific local competitor. */
data class RegistrationEdit(
    val registrationId: String, val revision: String, val fields: Set<RegistrationField> = emptySet()
)

data class RegistrationChange(
    val competitor: EventCompetitor,
    val entry: RegistrationEntry?,
    val selection: RegistrationSelection?,
    val kind: RegistrationChangeKind,
    val differences: List<RegistrationDifference> = emptyList(),
    val canApprove: Boolean = false
)

/** Compare only this event and race. Missing lines and removed selections are separate
 * from a cancelled payment. No state in the feed authorizes removing a local registration. */
internal class RegistrationChanges(
    private val event: RegistrationEvent,
    private val race: String,
    entries: List<RegistrationEntry>,
    private val project: EventProjectFile,
    private val assignedCards: Set<Int>,
    private val cards: Map<Int, Int>
) {
    private val current = entries.associateBy { it.id }
    private val local = project.raceData.competitorData.registrations()
        .map { it.competitorCategory.competitor }
        .filter { it.registrationLink?.eventId == event.id }
    private val linked = local.groupBy { requireNotNull(it.registrationLink).registrationId }
    private val newLines = entries.filter { it.id !in linked && it.selections.any { choice -> choice.race == race } }
        .groupBy { event.comparisonKey(it.order) }

    val changes = local.flatMap { person ->
        val link = requireNotNull(person.registrationLink)
        if (link.race != race) return@flatMap emptyList()
        val entry = current[link.registrationId]
        val selection = entry?.selections?.singleOrNull { it.race == race }
        when {
            linked.getValue(link.registrationId).size != 1 ->
                listOf(RegistrationChange(person, entry, selection, RegistrationChangeKind.BLOCKED))
            entry == null -> {
                // One order can contain several people. Offer each candidate for explicit review.
                val candidates = link.baseline?.let { newLines[it.orderKey] }.orEmpty()
                candidates.map { compare(person, it, replacement = true) }.ifEmpty {
                    listOf(RegistrationChange(person, null, null, RegistrationChangeKind.MISSING))
                }
            }
            selection == null -> listOf(RegistrationChange(person, entry, null, RegistrationChangeKind.LEFT_RACE))
            link.revision == entry.revision && link.baseline != null -> emptyList()
            else -> listOf(compare(person, entry, replacement = false))
        }
    }

    private fun compare(person: EventCompetitor, entry: RegistrationEntry, replacement: Boolean): RegistrationChange {
        val link = requireNotNull(person.registrationLink)
        val choice = entry.selections.single { it.race == race }
        val valid = entry.identityIssue(choice, project) == null
        val kind = when {
            !valid -> RegistrationChangeKind.BLOCKED
            replacement -> RegistrationChangeKind.REPLACEMENT
            entry.payment == "cancelled" -> RegistrationChangeKind.CANCELLED
            entry.payment in setOf("refunded", "partially_refunded") -> RegistrationChangeKind.REFUND
            entry.payment !in setOf("paid", "pending") -> RegistrationChangeKind.PAYMENT_REVIEW
            link.revision == entry.revision -> RegistrationChangeKind.BASELINE
            else -> RegistrationChangeKind.CORRECTION
        }
        val payable = entry.payment in setOf("paid", "pending")
        val baseline = link.baseline
        val differences = mutableListOf<RegistrationDifference>()
        fun field(type: RegistrationField, local: String, source: String, previous: String?, lock: String? = null) {
            if (local == source) return
            val reason = when {
                !valid || !payable -> "Review only"
                previous == null -> "No earlier field comparison"
                previous != event.comparisonKey(local) -> "Keep race-day edit"
                else -> lock
            }
            differences += RegistrationDifference(type, local, source, reason)
        }
        field(RegistrationField.FIRST_NAME, person.firstName, entry.first, baseline?.firstKey)
        field(RegistrationField.LAST_NAME, person.lastName, entry.last, baseline?.lastKey)
        field(RegistrationField.CLUB, person.club, entry.club, baseline?.clubKey)
        val number = entry.si.toIntOrNull()
        val locked = when {
            person.siNumber != null -> "Keep assigned SI card"
            project.raceData.competitorData.any { it.competitorCategory.competitor.id == person.id && it.readoutData != null } ->
                "Keep recorded result"
            else -> entry.cardIssue(assignedCards, cards)
        }
        field(RegistrationField.SI, "${person.siNumber}:${person.siRent}", "${number}:${entry.siRent}", baseline?.cardKey, locked)
        return RegistrationChange(person, entry, choice, kind, differences, valid && (!replacement || payable))
    }

    fun apply(edits: Map<String, RegistrationEdit>): EventProjectFile {
        if (edits.isEmpty()) return project
        require(edits.values.distinctBy { it.registrationId }.size == edits.size)
        val updates = edits.mapValues { (id, edit) ->
            val change = changes.single { it.competitor.id == id && it.entry?.id == edit.registrationId }
            val entry = requireNotNull(change.entry)
            require(change.canApprove && entry.revision == edit.revision)
            require(edit.fields.all { field ->
                change.differences.any { it.field == field && it.protectedReason == null }
            })
            val person = change.competitor
            person.copy(
                firstName = if (RegistrationField.FIRST_NAME in edit.fields) entry.first else person.firstName,
                lastName = if (RegistrationField.LAST_NAME in edit.fields) entry.last else person.lastName,
                club = if (RegistrationField.CLUB in edit.fields) entry.club else person.club,
                siNumber = if (RegistrationField.SI in edit.fields) entry.si.toIntOrNull() else person.siNumber,
                siRent = if (RegistrationField.SI in edit.fields) entry.siRent else person.siRent,
                registrationLink = entry.linkFor(event, requireNotNull(change.selection))
            )
        }
        // Practice may have many readouts for one local ID. Change only the competitor projections,
        // preserving every result, punch, category and drawn start without rerunning the draw.
        val data = project.raceData
        return project.copy(raceData = data.copy(
            competitorData = data.competitorData.map { row ->
                val pair = row.competitorCategory
                updates[pair.competitor.id]?.let { row.copy(competitorCategory = pair.copy(competitor = it)) } ?: row
            },
            categories = data.categories.map { category ->
                category.copy(competitors = category.competitors.map { updates[it.id] ?: it })
            }
        ))
    }
}
