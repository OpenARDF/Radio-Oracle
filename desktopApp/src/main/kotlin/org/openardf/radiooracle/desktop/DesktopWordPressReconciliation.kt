// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.openardf.radiooracle.shared.event.*

/** Keep the last successful read visible on failure. A new snapshot requires a fresh set of
 * decisions, even when the operator was halfway through selecting a different revision. */
@Composable
internal fun WordPressRefreshControls(monitor: DesktopWordPressMonitor) {
    val scope = rememberCoroutineScope()
    Text("Refresh now checks WordPress once. Choose an interval for automatic checks. You decide which changes to apply.")
    Text("Last successful refresh · ${monitor.lastSuccess}")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = !monitor.busy, onClick = { scope.launch { monitor.refresh() } }) {
            Text(if (monitor.busy) "Refreshing…" else "Refresh now")
        }
        EnumPicker(monitor.minutes, listOf(0, 1, 5, 15, 30), {
            when (it) {
                0 -> "Automatic checks off"
                1 -> "Every minute"
                else -> "Every $it minutes"
            }
        }, { monitor.minutes = it }, Modifier.weight(1f))
    }
    if (monitor.minutes > 0) Text("Automatic checks continue while this race is open. Changes require review.")
    TextButton(onClick = { monitor.stop() }) { Text("Stop and disconnect session") }
}

@Composable
internal fun WordPressRefreshNotice(monitor: DesktopWordPressMonitor, showDownload: Boolean) {
    // A cached review is not a new download. A newer snapshot needs a decision before applying.
    if (monitor.busy) {
        DesktopActionFeedback(DesktopFeedback.Hint("Checking for changes…"))
    } else if (monitor.failure.isNotEmpty()) {
        DesktopActionFeedback(DesktopFeedback.Failed("${monitor.failure} The previous list is still shown. Select Refresh now before applying."))
    } else if (monitor.pending != null) {
        Text("New data available. Reviewing it clears the current approvals.")
        Button(onClick = { monitor.openLatest() }, enabled = !monitor.busy) { Text("Review latest") }
    } else if (showDownload && monitor.connected) {
        val message = if (monitor.refreshed) "Registrations refreshed." else "Registrations downloaded."
        DesktopActionFeedback(DesktopFeedback.Success(message,
            "Match each race to its Race File or check the existing matches."))
    }
}

internal fun RegistrationChange.label() = when (kind) {
    RegistrationChangeKind.MISSING -> "Missing from WordPress · keep competitor"
    RegistrationChangeKind.LEFT_RACE -> "No longer entered in this race · keep competitor"
    RegistrationChangeKind.CANCELLED -> "Cancelled order · keep competitor"
    RegistrationChangeKind.REFUND -> "Refund reported · keep competitor"
    RegistrationChangeKind.PAYMENT_REVIEW -> "Check payment · keep competitor"
    RegistrationChangeKind.CORRECTION -> "Updated registration"
    RegistrationChangeKind.REPLACEMENT -> "Possible replacement on the same order · confirm identity"
    RegistrationChangeKind.BASELINE -> "Older import · record comparison details"
    RegistrationChangeKind.BLOCKED -> "Resolve duplicate link, name, group or race in WordPress"
}

/** Approve the registration revision separately from any individual field replacements.
 * Merely viewing a cancellation or checking a field cannot change a competitor. */
@Composable
internal fun WordPressChangeRow(
    race: String,
    change: RegistrationChange,
    state: ReviewDecisions
) {
    val person = change.competitor
    val selected = state.approvals[race]?.edits?.get(person.id)
    fun choose(edit: RegistrationEdit?) = state.edit(race, person.id, edit)
    val link = requireNotNull(person.registrationLink)
    val entry = change.entry
    val choice = change.selection
    val label = change.label()
    Text("$label · ${person.fullName()}", style = MaterialTheme.typography.subtitle2)
    if (entry == null) return
    if (choice != null) RegistrationDetails(entry, choice, entry.issues)
    else Text("${entry.name} · ${entry.payment} · ${entry.issues.joinToString()}")
    val baseline = link.baseline
    if (baseline != null && baseline.payment != entry.payment) Text("Payment · ${baseline.payment} → ${entry.payment}")
    if (choice == null || !change.canApprove) return
    if (baseline != null && baseline.category != choice.category) {
        Text("Category request changed · ${baseline.category} → ${choice.category}. Review the local category separately.")
    }
    if (link.course != choice.course || link.receiverRent != entry.receiverRent) {
        Text("Approval records the new course request and receiver rental. The local category stays unchanged.")
    }
    val tag = "$race-${person.id}-${entry.id}"
    val checked = selected?.registrationId == entry.id
    var draft by remember(change) { mutableStateOf(emptySet<RegistrationField>()) }
    // Bulk decisions can arrive from another race. Show the fields actually approved.
    val fields = if (checked) requireNotNull(selected).fields else draft
    for (diff in change.differences) {
        val field = when (diff.field) {
            RegistrationField.FIRST_NAME -> "First name"
            RegistrationField.LAST_NAME -> "Last name"
            RegistrationField.CLUB -> "Club"
            RegistrationField.SI -> "SI card"
        }
        val values = if (diff.field == RegistrationField.SI) {
            val old = person.siNumber?.toString() ?: if (person.siRent) "Rental" else "Unassigned"
            val new = entry.si.ifBlank { if (entry.siRent) "Rental" else "Unassigned" }
            "$old → $new"
        } else {
            "Current · ${diff.local.ifBlank { "Empty" }} → WordPress · ${diff.incoming.ifBlank { "Empty" }}"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (diff.protectedReason == null) {
                Checkbox(diff.field in fields, { include ->
                    draft = if (include) fields + diff.field else fields - diff.field
                    if (checked) choose(null)
                }, Modifier.testTag("wordpress-field-$tag-${diff.field}"))
            }
            Text("$field · $values" + (diff.protectedReason?.let { " · $it" } ?: ""))
        }
    }
    val replacement = change.kind == RegistrationChangeKind.REPLACEMENT
    val action = when {
        replacement -> "Link this registration to ${person.fullName()} in $race"
        fields.isEmpty() -> "Keep local values"
        fields == setOf(RegistrationField.CLUB) && entry.club.isBlank() -> "Approve club removal for $race"
        else -> "Approve selected changes for $race"
    }
    val edit = RegistrationEdit(entry.id, entry.revision, fields)
    if (checked) {
        Text("Ready to apply · $action", color = MaterialTheme.colors.primary)
    } else {
        if (fields.isNotEmpty()) Text("Awaiting approval · Apply will keep unchecked fields.")
        else if (!replacement && change.differences.any { it.protectedReason == null }) {
            Text("Choose fields to change or keep the local values for $race.")
        }
        Button(onClick = { choose(edit) }, Modifier.testTag("wordpress-review-$tag")) { Text(action) }
        val matches = state.queue.matchingCorrections(change, fields, state.approvals)
            .filterKeys { !state.isDeferred(it, entry.id) }
        if (matches.size > 1 && race in matches) {
            val names = matches.keys.joinToString()
            Text("These races have the same correction. Each will keep its other local values.")
            OutlinedButton(onClick = {
                matches.forEach { (name, match) -> state.edit(name, match.competitor.id, edit) }
            }) { Text("${action.removeSuffix(race)}$names") }
        }
    }
    Row {
        if (fields.isNotEmpty() && !replacement) {
            TextButton(onClick = {
                draft = emptySet()
                choose(edit.copy(fields = emptySet()))
            }) { Text("Keep local values") }
        }
        TextButton(onClick = {
            draft = emptySet()
            state.defer(race, entry.id)
        }) { Text("Leave for later") }
    }
}
