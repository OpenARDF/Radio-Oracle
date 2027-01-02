// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

data class RaceApproval(
    val targetId: String,
    val rows: Map<String, RegistrationAssignment>,
    val edits: Map<String, RegistrationEdit> = emptyMap()
)

/** One decision per registration and race, even with several warnings or possible
 * replacements. The same order may contain different people with identical names. */
data class RegistrationTask(
    val id: String,
    val name: String,
    val race: String?,
    val candidate: RegistrationCandidate?,
    val changes: List<RegistrationChange>,
    val reasons: List<String>
) {
    fun ready(approval: RaceApproval?): Boolean = approval != null &&
        (id in approval.rows || approval.edits.values.any { it.registrationId == id })
}

data class RegistrationTotals(val added: Int, val reviewed: Int, val pending: Int)

class RegistrationQueue(roster: RegistrationRoster, private val plans: Map<String, RegistrationReview>) {
    private val races = roster.summary.races.keys + plans.keys

    // A missing line can still need review after the last entrant drops a race.
    // Use the old link for this case only. Never infer identity from an order or name.
    val tasks = buildList {
        for (race in races) {
            val plan = plans[race]
            if (plan == null) {
                for (entry in roster.entries) {
                    val selection = entry.selections.singleOrNull { it.race == race } ?: continue
                    val reason = selection.warning.ifBlank { "Choose a compatible Race File." }
                    add(RegistrationTask(entry.id, entry.name, race, null, emptyList(), entry.issues + reason))
                }
                continue
            }
            val changes = plan.changes.groupBy {
                it.entry?.id ?: requireNotNull(it.competitor.registrationLink).registrationId
            }
            val candidates = plan.rows.filter { !it.unchanged && it.entry.id !in plan.automatic }.associateBy { it.entry.id }
            for (id in candidates.keys + changes.keys) {
                val row = candidates[id]
                val edits = changes[id].orEmpty()
                val entry = row?.entry ?: edits.first().entry
                val name = entry?.name ?: edits.first().competitor.fullName()
                val addition = row?.takeIf { edits.isEmpty() || edits.any { change -> change.kind == RegistrationChangeKind.REPLACEMENT } }
                val reasons = buildList {
                    if (addition != null) {
                        addAll(addition.notes)
                        addition.hold?.let { add(it) }
                        if (isEmpty()) add("Individual approval required")
                    }
                    if (edits.isNotEmpty()) addAll(entry?.issues.orEmpty())
                }
                add(RegistrationTask(id, name, race, addition, edits, reasons.distinct()))
            }
        }
        // Count these as registrations requiring attention, never as invented race entries.
        for (entry in roster.entries.filter { it.selections.isEmpty() }) {
            add(RegistrationTask(entry.id, entry.name, null, null, emptyList(), entry.issues + "No race selected in WordPress."))
        }
    }

    fun pending(approvals: Map<String, RaceApproval>) = tasks.filterNot { it.ready(approvals[it.race]) }

    fun totals(approvals: Map<String, RaceApproval>): Map<String, RegistrationTotals> {
        val left = pending(approvals).groupingBy { it.race }.eachCount()
        return races.associateWith { race ->
            val approved = approvals[race]
            RegistrationTotals(approved?.rows?.size ?: 0, approved?.edits?.size ?: 0, left[race] ?: 0)
        }
    }

    // Only identical, unprotected field changes can share one decision. Other editable
    // differences, payment changes, relinking, SI assignments and previous approvals
    // require a separate look in that race.
    fun matchingCorrections(
        change: RegistrationChange, fields: Set<RegistrationField>, approvals: Map<String, RaceApproval>
    ): Map<String, RegistrationChange> {
        val entry = change.entry ?: return emptyMap()
        if (fields.isEmpty() || RegistrationField.SI in fields || entry.payment != "paid") return emptyMap()
        fun eligible(item: RegistrationChange): Boolean {
            val link = item.competitor.registrationLink ?: return false
            val choice = item.selection ?: return false
            return item.kind == RegistrationChangeKind.CORRECTION && item.canApprove && item.entry == entry &&
                link.baseline?.payment == entry.payment && link.baseline.category == choice.category &&
                link.course == choice.course && link.receiverRent == entry.receiverRent &&
                item.differences.filter { it.protectedReason == null }.map { it.field }.toSet() == fields &&
                item.differences.filter { it.field in fields } == change.differences.filter { it.field in fields }
        }
        if (!eligible(change)) return emptyMap()
        return plans.mapNotNull { (race, plan) ->
            val match = plan.changes.singleOrNull { eligible(it) } ?: return@mapNotNull null
            if (approvals[race]?.edits?.containsKey(match.competitor.id) == true) null else race to match
        }.toMap()
    }
}
