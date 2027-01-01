// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openardf.radiooracle.shared.event.*

@Composable
internal fun CompetitorRosterHeader(data: EventRaceData, pending: Int? = null, onReview: () -> Unit) {
    // The editor and this heading both count registrations, including manual additions.
    val count = remember(data.competitorData) { data.competitorData.registrations().size }
    Surface(color = MaterialTheme.colors.surface, elevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Competitors ($count)", Modifier.weight(1f), style = MaterialTheme.typography.h6)
            Column(horizontalAlignment = Alignment.End) {
                // Keep the action visible in every state. Text conveys status without relying on red.
                val enabled = pending != null && pending > 0
                Button(onClick = onReview, enabled = enabled, colors = ButtonDefaults.buttonColors(
                    backgroundColor = MaterialTheme.colors.error, contentColor = MaterialTheme.colors.onError
                )) {
                    Text(RegistrationLabels.REVIEW + if (enabled) " ($pending)" else "")
                }
                if (!enabled) Text(if (pending == null) "Use " + RegistrationLabels.RETRIEVE else "Review complete",
                    style = MaterialTheme.typography.caption)
            }
        }
    }
}

internal fun quantity(count: Int, one: String, many: String = one + "s") =
    "$count " + if (count == 1) one else many

private fun entries(count: Int) = quantity(count, "race entry", "race entries")

internal fun registrationSummary(summary: RegistrationSummary) =
    quantity(summary.orders, "order") + " · " + quantity(summary.participants, "participant") +
        " · " + entries(summary.races.values.sum())

internal fun reviewCount(tasks: List<RegistrationTask>) =
    quantity(tasks.distinctBy { it.id }.size, "registrant") + " · " + entries(tasks.count { it.race != null })

// Receipts stay in the active session. Neither this view nor the review list adds
// participant details to the saved report or the connection's keyring record.
internal class ImportReceipt(
    val roster: RegistrationRoster,
    val counts: Map<String, RegistrationTotals>,
    val pending: List<RegistrationTask>,
    val matches: WordPressRaceMatches
)

@Composable
internal fun WordPressImportReceipt(
    receipt: ImportReceipt, standalone: Boolean, finish: () -> Unit, review: () -> Unit
) {
    DesktopAlertDialog(
        onDismissRequest = finish,
        title = {
            // Applying to a standalone file updates the editor. Only a series saves the files here.
            val next = when {
                standalone -> "Save this Race File to keep your changes."
                receipt.pending.isNotEmpty() -> "Changes saved. Select ${RegistrationLabels.REVIEW} to continue."
                else -> "Changes saved to the selected Race Files. Select Finish."
            }
            DesktopActionFeedback(DesktopFeedback.Success("Registration import complete", next))
        },
        text = {
            val summary = receipt.roster.summary
            Text(receipt.roster.event.name, fontWeight = FontWeight.Bold)
            Text(registrationSummary(summary))
            @Composable fun totals(race: String, values: List<String>) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(race, Modifier.weight(1.6f), fontWeight = FontWeight.Medium)
                    values.forEach { Text(it, Modifier.weight(1f)) }
                }
            }
            totals("Race", listOf("Added", "Reviewed", "Pending"))
            Divider()
            receipt.counts.forEach { (race, values) ->
                totals(race, listOf(values.added.toString(), values.reviewed.toString(), values.pending.toString()))
            }
            Divider()
            val rows = receipt.counts.values
            totals("Total", listOf(rows.sumOf { it.added }, rows.sumOf { it.reviewed }, rows.sumOf { it.pending }).map { it.toString() })
            Text(if (receipt.pending.isEmpty()) "No registrations need review."
                else "Still to review · ${reviewCount(receipt.pending)}", fontWeight = FontWeight.Medium)
        },
        dismissButton = { TextButton(onClick = finish) { Text("Finish") } },
        confirmButton = {
            if (receipt.pending.isNotEmpty()) Button(onClick = review) { Text(RegistrationLabels.REVIEW) }
        }
    )
}

/** Both views edit the same decisions. Only explicit choices live in the mutable map.
 * Automatic inclusions are recalculated from each destination on every preview. */
internal class ReviewDecisions(
    val queue: RegistrationQueue,
    val plans: Map<String, RegistrationReview>,
    val mapped: Map<String, String>,
    val approvals: Map<String, RaceApproval>,
    private val choices: MutableMap<String, RaceApproval>,
    private val deferred: MutableMap<Pair<String, String>, Boolean>
) {
    private fun manual(race: String) = choices[race] ?: RaceApproval(mapped.getValue(race), emptyMap())

    fun add(race: String, id: String, assignment: RegistrationAssignment?) {
        if (assignment != null) deferred.remove(race to id)
        val old = manual(race)
        choices[race] = old.copy(rows = if (assignment == null) old.rows - id else old.rows + (id to assignment))
    }

    fun edit(race: String, id: String, edit: RegistrationEdit?) {
        if (edit != null) deferred.remove(race to edit.registrationId)
        val old = manual(race)
        choices[race] = old.copy(edits = if (edit == null) old.edits - id else old.edits + (id to edit))
    }

    fun isDeferred(race: String?, id: String) = race != null && (race to id) in deferred

    fun defer(race: String, id: String) {
        // With a replacement, adding and relinking are mutually exclusive alternatives.
        val old = manual(race)
        choices[race] = old.copy(rows = old.rows - id, edits = old.edits.filterValues { it.registrationId != id })
        deferred[race to id] = true
    }
}

@Composable
internal fun WordPressReviewList(
    work: DesktopWordPressImport, state: ReviewDecisions, showAll: () -> Unit
) {
    val tasks = state.queue.tasks
    if (tasks.isEmpty()) {
        Text("No registrations need review. Choose All registrations to see automatic additions and unchanged entries.")
        return
    }
    var query by remember { mutableStateOf("") }
    var race by remember { mutableStateOf<String?>(null) }
    Text("Review each person below. Apply includes your approvals and Practice entries with no issues.")
    val races = tasks.mapNotNull { it.race }.distinct()
    if (races.size > 1) EnumPicker(race, listOf(null) + races, { it ?: "All races" }, { race = it })
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Find a name or reason") })
    val groups = tasks.filter { item ->
        (race == null || race == item.race) && (listOf(item.name) + item.reasons +
            item.changes.map { it.label() }).any { it.contains(query.trim(), ignoreCase = true) }
    }.groupBy { it.id }
    if (groups.isEmpty()) Text("No matching registrations. Try a different name, issue or race.")
    for ((id, items) in groups) key(id) {
        var expanded by remember { mutableStateOf(false) }
        Divider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(items.first().name.ifBlank { "Unnamed entry" }, fontWeight = FontWeight.Bold)
                if (!expanded) Text(items.mapNotNull { it.race }.joinToString(" · "))
            }
            OutlinedButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Close" else "Review") }
        }
        if (!expanded) {
            val reasons = items.flatMap { item ->
                if (state.isDeferred(item.race, item.id)) listOf("Left for later")
                else if (item.ready(state.approvals[item.race])) listOf("Ready to apply")
                else item.reasons + item.changes.map { it.label() }
            }
            Text(reasons.distinct().joinToString(" · "))
        } else for (item in items) key(item.race) {
            val target = item.race?.let { state.mapped[it] }
            if (target == null) {
                Text((listOfNotNull(item.race) + item.reasons).joinToString(" · "))
                if (item.race != null) TextButton(onClick = showAll) { Text("Check race matches") }
            } else {
                Text(requireNotNull(item.race), fontWeight = FontWeight.Bold)
                WordPressTask(item, work.targets.single { it.targetId == target }, state)
            }
        }
    }
}
