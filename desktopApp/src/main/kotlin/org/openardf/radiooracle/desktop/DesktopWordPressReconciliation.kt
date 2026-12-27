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
    Text("Last successful refresh · ${monitor.lastSuccess}")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = !monitor.busy, onClick = { scope.launch { monitor.refresh() } }) {
            Text(if (monitor.busy) "Refreshing…" else "Refresh now")
        }
        EnumPicker(monitor.minutes, listOf(0, 1, 5, 15, 30), {
            when (it) {
                0 -> "Polling off"
                1 -> "Every minute"
                else -> "Every $it minutes"
            }
        }, { monitor.minutes = it }, Modifier.weight(1f))
    }
    if (monitor.minutes > 0) Text("Polling continues after closing this dialog for the current race. Changes require review.")
    TextButton(onClick = { monitor.stop() }) { Text("Stop and disconnect session") }
}

@Composable
internal fun WordPressRefreshNotice(monitor: DesktopWordPressMonitor) {
    if (monitor.failure.isNotEmpty()) {
        Text("${monitor.failure} Last good list retained. Refresh before applying.", color = MaterialTheme.colors.error)
    } else if (monitor.pending != null) {
        Text("New data available. Reviewing it clears the current approvals.")
        Button(onClick = { monitor.openLatest() }, enabled = !monitor.busy) { Text("Review latest") }
    }
}

/** Approve the registration revision separately from any individual field replacements.
 * Merely viewing a cancellation or checking a field cannot change a competitor. */
@Composable
internal fun WordPressChangeRow(
    race: String,
    change: RegistrationChange,
    selected: RegistrationEdit?,
    choose: (RegistrationEdit?) -> Unit
) {
    val person = change.competitor
    val link = requireNotNull(person.registrationLink)
    val entry = change.entry
    val choice = change.selection
    val label = when (change.kind) {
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
    var fields by remember(change) { mutableStateOf(emptySet<RegistrationField>()) }
    val checked = selected?.registrationId == entry.id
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
            "${diff.local.ifBlank { "—" }} → ${diff.incoming.ifBlank { "—" }}"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (diff.protectedReason == null) {
                Checkbox(diff.field in fields, { include ->
                    fields = if (include) fields + diff.field else fields - diff.field
                    if (checked) choose(null)
                }, Modifier.testTag("wordpress-field-$tag-${diff.field}"))
            }
            Text("$field · $values" + (diff.protectedReason?.let { " · $it" } ?: ""))
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, { approve ->
            choose(if (approve) RegistrationEdit(entry.id, entry.revision, fields) else null)
        }, Modifier.testTag("wordpress-review-$tag"))
        Text(when {
            change.kind == RegistrationChangeKind.REPLACEMENT -> "Link this line to ${person.fullName()} and apply checked fields"
            fields.isEmpty() -> "Mark reviewed and keep local values"
            else -> "Approve checked fields and keep all other local values"
        })
    }
}
