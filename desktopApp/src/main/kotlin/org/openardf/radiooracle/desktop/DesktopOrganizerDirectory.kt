// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.openardf.radiooracle.shared.event.*

// Filter participants, not entire families. A plate or phone search must not expand
// everyone else's contact details or change the order's map allocation.
@Composable
internal fun OrganizerDirectory(
    view: OrganizerSnapshot,
    links: OrganizerRaceLinks,
    query: String,
    changes: OrganizerChanges?
) {
    val visible = remember(view, links, query) { view.search(query, links).map { it.id }.toSet() }
    val orders = remember(view) { view.orders.sortedBy { it.people.first().name.lowercase() } }
    var expanded by remember(view, query) { mutableStateOf<String?>(null) }
    // Keep the reminder with the list, including when it was opened offline.
    Text(RegistrationLabels.PERSONAL, style = MaterialTheme.typography.subtitle2)
    if (visible.isNotEmpty()) {
        Text("Select a participant’s name to see their answers. If a participant is overdue, look for their phone number and license plate here.")
    }
    if (visible.isEmpty()) Text(if (view.count == 0) "No registrations." else "No matching registrations.")
    for (order in orders) {
        val matches = order.people.filter { it.id in visible }
        if (matches.isEmpty()) continue
        Divider()
        if (order.people.size > 1) {
            Text("Shared order · ${order.people.size} entries · extra maps " + (order.maps?.toString() ?: "unknown") +
                if (order.needsReview) " · confirm quantity" else "", style = MaterialTheme.typography.caption)
        }
        for (row in matches) key(row.id) {
            val local = links.find(view.event.id, row.id)
            val flag = when (row.id) {
                in changes?.added.orEmpty() -> "New"
                in changes?.updated.orEmpty() -> "Updated"
                else -> ""
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { expanded = if (expanded == row.id) null else row.id }, modifier = Modifier.weight(1f)) {
                    Text(row.name.ifBlank { "Unnamed entry" }, Modifier.fillMaxWidth())
                }
                if (flag.isNotEmpty()) Text(flag, color = MaterialTheme.colors.primary)
                val label = when {
                    local == null -> "Not linked here"
                    local.siNumber != null -> "SI ${local.siNumber}"
                    local.siRent -> "SI card rental"
                    else -> "No SI number"
                }
                Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.caption)
            }
            if (expanded == row.id) {
                local?.let { Text("In this race · ${it.fullName()}") }
                OrganizerFields(row.organizer)
            }
        }
    }
}

@Composable
private fun OrganizerFields(details: OrganizerDetails) {
    // Match the WordPress field labels while preserving free text. A missing quantity is different from zero.
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, value) in listOf(
            "Email" to details.email, "Telephone" to details.phone, "Car description and license" to details.vehicle,
            "License plate" to details.plate, "Vehicle make" to details.make, "Vehicle model" to details.model,
            "Extra maps" to details.extraMaps, "Comments" to details.comments
        )) {
            if (value.isNotBlank() || label == "Extra maps") {
                Text("$label · " + value.ifBlank { "Not provided" })
            }
        }
    }
}
