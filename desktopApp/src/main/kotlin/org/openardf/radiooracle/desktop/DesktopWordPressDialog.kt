// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openardf.radiooracle.shared.event.*

@Composable
internal fun DesktopWordPressDialog(
    work: DesktopWordPressImport,
    onApply: (RegistrationRoster, Map<String, RaceApproval>) -> Unit,
    onCancel: () -> Unit
) {
    val settings = remember { WordPressConnections.desktop() }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(settings.address) }
    var url by remember { mutableStateOf(saved) }
    var token by remember { mutableStateOf("") }
    var retain by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<RegistrationRoster?>(null) }

    fun runRequest(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = "Connecting…"
        scope.launch {
            try {
                operation()
            } catch (problem: WordPressFailure) {
                status = problem.message.orEmpty()
            } catch (_: IllegalArgumentException) {
                status = "Check the site URL and 64-character roster token. Use HTTPS outside the local lab."
            } catch (_: Exception) {
                status = "Connection failed. Your competitor lists are unchanged."
            } finally {
                busy = false
            }
        }
    }

    fun connect(test: Boolean) = runRequest {
        val address = url.trim()
        val entered = token
        val save = retain && entered.isNotBlank()
        val (event, roster) = withContext(Dispatchers.IO) {
            val secret = settings.resolve(address, entered)
            val client = DesktopWordPressClient(address, secret)
            val result = if (test) null else client.load()
            val event = result?.event ?: client.test()
            if (save) settings.remember(address, secret)
            event to result
        }
        if (save) {
            saved = address
            token = ""
            retain = false
        }
        status = "Connected to ${event.name}"
        snapshot = roster
    }

    val current = snapshot
    if (current == null) {
        DesktopAlertDialog(
            onDismissRequest = { if (!busy) onCancel() },
            title = { Text("Import Competitors from WordPress") },
            text = {
                Text("In WordPress, open Radio-Oracle → Device access. Copy the events URL and a roster token.")
                OutlinedTextField(url, {
                    // A pasted grant must not follow a changed destination, even before saving it.
                    if (url.trim() != it.trim()) {
                        token = ""
                        retain = false
                    }
                    url = it
                    status = ""
                }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text("WordPress site or events URL") }, singleLine = true)
                OutlinedTextField(token, { token = it; status = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text(if (saved.isNotEmpty() && saved == url.trim()) "Saved token · leave blank to use" else "Roster token") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(retain, { retain = it }, enabled = !busy && (saved.isEmpty() || saved == url.trim()))
                    Text("Remember this connection in the OS keyring")
                }
                if (saved.isNotEmpty()) {
                    Text("Saved site · $saved")
                    TextButton(enabled = !busy, onClick = {
                        runRequest {
                            withContext(Dispatchers.IO) { settings.disconnect() }
                            saved = ""
                            url = ""
                            token = ""
                            retain = false
                            status = "Disconnected. Saved access removed from this computer."
                        }
                    }) { Text("Disconnect") }
                }
                if (status.isNotBlank()) Text(status)
            },
            dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") } },
            confirmButton = {
                OutlinedButton(onClick = { connect(true) }, enabled = !busy) { Text("Test connection") }
                Button(onClick = { connect(false) }, enabled = !busy) { Text("Retrieve registrations") }
            }
        )
    } else {
        WordPressReviewPanel(work, current, { onApply(current, it) }, onCancel)
    }
}

@Composable
internal fun WordPressReviewPanel(
    work: DesktopWordPressImport,
    roster: RegistrationRoster,
    onApply: (Map<String, RaceApproval>) -> Unit,
    onCancel: () -> Unit
) {
    val mapped = remember(roster) { mutableStateMapOf<String, String>() }
    val approvals = remember(roster) { mutableStateMapOf<String, RaceApproval>() }
    var problem by remember { mutableStateOf("") }
    val total = approvals.values.sumOf { it.rows.size }
    val summary = roster.summary
    val duplicate = approvals.values.distinctBy { it.targetId }.size != approvals.size
    DesktopAlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(roster.event.name, style = MaterialTheme.typography.h6)
            Text("${summary.orders} orders · ${summary.entries} entries · ${summary.participants} participants · " +
                "${summary.foot} foot · ${summary.radio} radio · ${summary.missingSi} missing SI · ${summary.review} for review")
            if (duplicate) Text("Choose a different Race File for each race.", color = MaterialTheme.colors.error)
            if (problem.isNotEmpty()) Text(problem, color = MaterialTheme.colors.error)
        },
        text = {
            Text("Retrieved ${roster.retrievedAt} · " + roster.payments.entries.joinToString(" · ") { "${it.value} ${it.key}" })
            Text("Choose a Race File for each race to import. Confirm category and gender, then check each addition. " +
                "Existing competitors stay unchanged. A course color does not assign a category.")
            if (roster.unobserved.isNotEmpty()) Text("Check missing WordPress fields · " + roster.unobserved.joinToString())
            for ((race, count) in summary.races) key(race) {
                val choices = remember(roster, race) {
                    roster.entries.mapNotNull { row -> row.selections.singleOrNull { it.race == race }?.let { row to it } }
                }
                val type = choices.firstNotNullOfOrNull { it.second.raceType }
                val compatible = work.targets.filter { it.projectFile.raceData.race.raceType == type }
                val target = compatible.singleOrNull { it.targetId == mapped[race] }
                Divider()
                Text("$race · $count", style = MaterialTheme.typography.subtitle1)
                when {
                    choices.isEmpty() -> Text("No entries")
                    type == null -> Text("Unsupported or unresolved format. Keep for review.")
                    compatible.isEmpty() -> Text("No compatible Race File open. These entries will stay pending.")
                    else -> EnumPicker(
                        target, listOf(null) + compatible,
                        { item -> item?.let {
                            val local = it.projectFile.raceData.race
                            "${it.displayName} · ${DesktopRaceFormat.from(local.raceType, local.raceBand).label}"
                        } ?: "Choose Race File" },
                        { selected ->
                            // A previous approval is valid only for the Race File shown at the time.
                            approvals.remove(race)
                            if (selected == null) mapped.remove(race) else mapped[race] = selected.targetId
                        }, Modifier.fillMaxWidth()
                    )
                }
                if (target == null) {
                    choices.forEach { (row, selection) -> RegistrationDetails(row, selection, row.issues) }
                } else key(target.targetId) {
                    val review = remember(roster, race, target) { work.review(roster, race, target) }
                    review.rows.forEach { row ->
                        val checked = approvals[race]?.rows.orEmpty()
                        RegistrationChoiceRow(row, target, row.entry.id in checked) { assignment ->
                            val next = if (assignment == null) checked - row.entry.id else checked + (row.entry.id to assignment)
                            if (next.isEmpty()) approvals.remove(race) else approvals[race] = RaceApproval(target.targetId, next)
                        }
                    }
                }
            }
            roster.entries.filter { it.selections.isEmpty() }.forEach {
                Text("${it.name} · No race mapped · ${it.issues.joinToString()}")
            }
        },
        dismissButton = {
            Text(if (work.manifest == null) "Save the Race File after importing." else "Adding saves the selected Race Files.")
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
        confirmButton = {
            Button(modifier = Modifier.testTag("wordpress-apply"), enabled = total > 0 && !duplicate,
                onClick = {
                    try {
                        onApply(approvals.toMap())
                    } catch (_: Exception) {
                        problem = "Could not complete the import. Check the Race Files and reload before retrying."
                    }
                }) { Text("Add selected ($total)") }
        }
    )
}

@Composable
private fun RegistrationDetails(entry: RegistrationEntry, selection: RegistrationSelection, notes: List<String>) {
    val details = listOfNotNull(
        entry.name.ifBlank { "Unnamed entry" }, entry.club, entry.payment, selection.course,
        selection.category.takeIf { it.isNotEmpty() }?.let { "Category $it" },
        if (entry.siRent) "SI rental" else "SI ${entry.si.ifBlank { "—" }}",
        if (entry.receiverRent) "Receiver rental" else null,
        if (entry.quantity != 1) "Quantity ${entry.quantity}" else null,
        selection.warning
    ) + notes
    Text(details.filter { it.isNotBlank() }.distinct().joinToString(" · "), style = MaterialTheme.typography.body2)
}

@Composable
private fun RegistrationChoiceRow(
    row: RegistrationCandidate,
    target: DesktopSpreadsheetCompetitorImportTarget,
    checked: Boolean,
    choose: (RegistrationAssignment?) -> Unit
) {
    val categories = target.projectFile.raceData.categories.map { it.category }
    var category by remember(row.entry.id) { mutableStateOf(categories.singleOrNull { it.name == row.selection.category }) }
    var gender by remember(row.entry.id) { mutableStateOf<Boolean?>(null) }
    val fixed = category?.gender?.isMan
    val selectedGender = fixed ?: gender
    RegistrationDetails(row.entry, row.selection, row.notes)
    if (row.hold != null) {
        Text(requireNotNull(row.hold), style = MaterialTheme.typography.caption)
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Checkbox(checked, { add -> choose(if (add) RegistrationAssignment(category?.id, requireNotNull(selectedGender)) else null) },
            modifier = Modifier.testTag("wordpress-add-${row.selection.race}-${row.entry.id}"), enabled = selectedGender != null)
        EnumPicker(category, listOf(null) + categories, { it?.name ?: "No category" },
            { category = it; choose(null) }, Modifier.weight(1f))
        EnumPicker(selectedGender, listOf(null, true, false), { when (it) { true -> "Men"; false -> "Women"; null -> "Gender" } },
            { gender = it; choose(null) }, Modifier.weight(1f), enabled = fixed == null)
    }
}
