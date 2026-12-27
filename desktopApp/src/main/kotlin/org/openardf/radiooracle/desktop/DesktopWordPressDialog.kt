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

/** Names are display labels. Only a server-supplied ID can select a route. */
internal class WordPressEventChoice {
    var selected by mutableStateOf<RegistrationEvent?>(null)
    private var options by mutableStateOf(emptyList<RegistrationEvent>())

    fun reset(events: List<RegistrationEvent> = emptyList()) {
        selected = null
        options = events
    }

    @Composable
    fun Picker(enabled: Boolean, onChoice: () -> Unit) {
        if (options.isEmpty()) return
        EnumPicker<RegistrationEvent?>(selected, options, {
            if (it == null) "Choose WordPress event" else "${it.name} · ${it.id.take(8)}"
        }, { event ->
            if (event != null) {
                selected = event
                onChoice()
            }
        }, enabled = enabled)
    }
}

@Composable
internal fun DesktopWordPressDialog(
    work: DesktopWordPressImport,
    onApply: (RegistrationRoster, Map<String, RaceApproval>) -> Unit,
    onCancel: () -> Unit,
    monitor: DesktopWordPressMonitor = remember { DesktopWordPressMonitor() }
) {
    val settings = remember { WordPressConnections.desktop() }
    val choice = remember { WordPressEventChoice() }
    // Selecting from a multi-event catalog continues the original action.
    // Testing must never become a roster read or an automatic import.
    var testing by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(settings.address) }
    var url by remember { mutableStateOf(saved) }
    var token by remember { mutableStateOf("") }
    var retain by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun runRequest(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = "Connecting…"
        scope.launch {
            try {
                operation()
            } catch (problem: WordPressFailure) {
                if (problem.choices.isNotEmpty() || problem.denied) choice.reset(problem.choices)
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
        testing = test
        val address = url.trim()
        val entered = token
        val save = retain && entered.isNotBlank()
        val (event, roster, client) = withContext(Dispatchers.IO) {
            val secret = settings.resolve(address, entered)
            val client = DesktopWordPressClient(address, secret, choice.selected?.id)
            val result = if (test) null else client.load()
            val event = result?.event ?: client.test()
            if (save) settings.remember(address, secret)
            Triple(event, result, client)
        }
        if (save) {
            saved = address
            token = ""
            retain = false
        }
        choice.selected = event
        status = if (test) "Connected to ${event.name}" else ""
        if (roster != null) {
            token = ""
            choice.reset()
            monitor.connect(roster) { withContext(Dispatchers.IO) { client.load() } }
        }
    }

    val current = monitor.current
    if (current == null) {
        DesktopAlertDialog(
            onDismissRequest = { if (!busy) onCancel() },
            title = { Text("Import Competitors from WordPress") },
            text = {
                Text("Copy the events URL and roster token from Connect Radio-Oracle in WordPress or use a temporary Device access token.")
                OutlinedTextField(url, {
                    // A pasted grant must not follow a changed destination, even before saving it.
                    if (url.trim() != it.trim()) {
                        choice.reset()
                        token = ""
                        retain = false
                    }
                    url = it
                    status = ""
                }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text("WordPress site or events URL") }, singleLine = true)
                OutlinedTextField(token, { choice.reset(); token = it; status = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text(if (saved.isNotEmpty() && saved == url.trim()) "Saved token · leave blank to use" else "Roster token") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                choice.Picker(!busy) { connect(testing) }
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
                            choice.reset()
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
        // Reset every row choice when the operator explicitly switches snapshots.
        key(current.snapshotId) {
            WordPressReviewPanel(work, current, { onApply(current, it) }, onCancel, monitor)
        }
    }
}

@Composable
internal fun WordPressReviewPanel(
    work: DesktopWordPressImport,
    roster: RegistrationRoster,
    onApply: (Map<String, RaceApproval>) -> Unit,
    onCancel: () -> Unit,
    monitor: DesktopWordPressMonitor? = null
) {
    val linked = remember(work, roster.event) { work.linkedTargets(roster.event) }
    val mapped = remember(roster, linked) {
        mutableStateMapOf<String, String>().apply {
            linked.forEach { (race, files) -> files.singleOrNull()?.let { put(race, it.targetId) } }
        }
    }
    val decisions = remember(roster) { mutableStateMapOf<String, RaceApproval>() }
    // Derive defaults from the mapped Race File. Switching to a championship must
    // immediately remove all automatic Practice additions, including from the count.
    val plans = remember(work, roster, mapped.toMap()) {
        mapped.mapValues { (race, id) -> work.review(roster, race, work.targets.single { it.targetId == id }) }
    }
    val approvals = plans.mapValues { (race, review) ->
        val manual = decisions[race] ?: RaceApproval(mapped.getValue(race), emptyMap())
        manual.copy(rows = review.automatic + manual.rows)
    }.filterValues { it.rows.isNotEmpty() || it.edits.isNotEmpty() }
    var problem by remember { mutableStateOf("") }
    val additions = approvals.values.sumOf { it.rows.size }
    val updates = approvals.values.sumOf { it.edits.size }
    val total = additions + updates
    val summary = roster.summary
    val duplicate = approvals.values.distinctBy { it.targetId }.size != approvals.size
    val conflict = approvals.values.any { approval ->
        val lines = approval.edits.values.map { it.registrationId }
        lines.distinct().size != lines.size || lines.any { it in approval.rows }
    }
    DesktopAlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(roster.event.name, style = MaterialTheme.typography.h6)
            Text("${summary.orders} orders · ${summary.entries} entries · ${summary.participants} participants · " +
                "${summary.foot} foot · ${summary.radio} radio · ${summary.missingSi} missing SI · ${summary.review} for review")
            if (monitor != null) WordPressRefreshNotice(monitor)
            if (conflict) Text("Choose one action for each replacement line.", color = MaterialTheme.colors.error)
            if (duplicate) Text("Choose a different Race File for each race.", color = MaterialTheme.colors.error)
            if (problem.isNotEmpty()) Text(problem, color = MaterialTheme.colors.error)
        },
        text = {
            if (monitor != null) WordPressRefreshControls(monitor)
            Text("Reviewing ${roster.retrievedAt} · " + roster.payments.entries.joinToString(" · ") { "${it.value} ${it.key}" })
            Text("Choose a Race File. Practice includes new entries automatically when no issues are found. " +
                "Other races require approval for each addition. Approve corrections separately. " +
                "Missing entries, cancellations and refunds never remove competitors.")
            if (roster.unobserved.isNotEmpty()) Text("Check missing WordPress fields · " + roster.unobserved.joinToString())
            for (race in summary.races.keys + linked.keys) key(race) {
                val count = summary.races[race] ?: 0
                val choices = remember(roster, race) {
                    roster.entries.mapNotNull { row -> row.selections.singleOrNull { it.race == race }?.let { row to it } }
                }
                val type = choices.firstNotNullOfOrNull { it.second.raceType }
                val compatible = linked[race] ?: work.targets.filter { it.projectFile.raceData.race.raceType == type }
                val target = compatible.singleOrNull { it.targetId == mapped[race] }
                Divider()
                Text("$race · $count", style = MaterialTheme.typography.subtitle1)
                when {
                    compatible.size == 1 && race in linked -> Text("Linked Race File · ${compatible.single().displayName}")
                    choices.isEmpty() && compatible.isEmpty() -> Text("No entries")
                    type == null && compatible.isEmpty() -> Text("Unsupported or unresolved format. Keep for review.")
                    compatible.isEmpty() -> Text("No compatible Race File open. These entries will stay pending.")
                    else -> EnumPicker(
                        target, listOf(null) + compatible,
                        { item -> item?.let {
                            val local = it.projectFile.raceData.race
                            "${it.displayName} · ${DesktopRaceFormat.from(local.raceType, local.raceBand).label}"
                        } ?: "Choose Race File" },
                        { selected ->
                            // A previous approval is valid only for the Race File shown at the time.
                            decisions.remove(race)
                            if (selected == null) mapped.remove(race) else mapped[race] = selected.targetId
                        }, Modifier.fillMaxWidth()
                    )
                }
                if (target == null) {
                    choices.forEach { (row, selection) -> RegistrationDetails(row, selection, row.issues) }
                } else key(target.targetId) {
                    val review = plans.getValue(race)
                    val checked = approvals[race] ?: RaceApproval(target.targetId, emptyMap())
                    WordPressRaceDecisions(race, target, review, checked) { next ->
                        if (next.rows.isEmpty() && next.edits.isEmpty()) decisions.remove(race) else decisions[race] = next
                    }
                }
            }
            roster.entries.filter { it.selections.isEmpty() }.forEach {
                Text("${it.name} · No race mapped · ${it.issues.joinToString()}")
            }
        },
        dismissButton = {
            Text(if (work.manifest == null) "Save the Race File after importing." else "Applying saves the selected Race Files.")
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
        confirmButton = {
            Button(modifier = Modifier.testTag("wordpress-apply"),
                enabled = total > 0 && !duplicate && !conflict && monitor?.canApply(roster) != false,
                onClick = {
                    try {
                        require(monitor?.canApply(roster) != false)
                        onApply(approvals.toMap())
                    } catch (_: Exception) {
                        problem = "Could not complete the import. Check the Race Files and reload before retrying."
                    }
                }) { Text("Apply · $additions new · $updates reviewed") }
        }
    )
}

@Composable
private fun WordPressRaceDecisions(
    race: String,
    target: DesktopSpreadsheetCompetitorImportTarget,
    review: RegistrationReview,
    checked: RaceApproval,
    choose: (RaceApproval) -> Unit
) {
    val revised = review.changes.mapNotNull { it.entry?.id }.toSet()
    for (change in review.changes) key(change.competitor.id, change.entry?.id) {
        val id = change.competitor.id
        WordPressChangeRow(race, change, checked.edits[id]) { edit ->
            choose(checked.copy(edits = if (edit == null) checked.edits - id else checked.edits + (id to edit)))
        }
    }
    val possibleReplacements = review.changes.filter { it.kind == RegistrationChangeKind.REPLACEMENT }
        .mapNotNull { it.entry?.id }.toSet()
    // Keep all warnings and review decisions visible ahead of unchanged registrations.
    val candidates = review.rows.filter { it.entry.id !in revised || it.entry.id in possibleReplacements }
    val (unchanged, fresh) = candidates.partition { it.unchanged }
    val (included, pending) = fresh.partition { it.entry.id in review.automatic }
    for (row in pending + included) key(row.entry.id) {
        val id = row.entry.id
        if (row === included.firstOrNull()) {
            Text("Practice · ${included.size} included automatically", style = MaterialTheme.typography.subtitle2)
        }
        if (id in possibleReplacements) {
            Text("Only add separately if this is a different person from the possible replacement above.")
        }
        RegistrationChoiceRow(row, target, id in checked.rows, id in review.automatic) { assignment ->
            choose(checked.copy(rows = if (assignment == null) checked.rows - id else checked.rows + (id to assignment)))
        }
    }
    if (unchanged.isNotEmpty()) {
        var expanded by remember(review) { mutableStateOf(false) }
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Hide unchanged" else "Show unchanged (${unchanged.size})")
        }
        if (expanded) unchanged.forEach { RegistrationDetails(it.entry, it.selection, it.notes) }
    }
}

@Composable
internal fun RegistrationDetails(entry: RegistrationEntry, selection: RegistrationSelection, notes: List<String>) {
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
    automatic: Boolean,
    choose: (RegistrationAssignment?) -> Unit
) {
    val data = target.projectFile.raceData
    val categories = data.categories.map { it.category }
    var category by remember(row.entry.id) { mutableStateOf(row.suggestedCategory) }
    var gender by remember(row.entry.id) { mutableStateOf<Boolean?>(null) }
    val fixed = category?.gender?.isMan
    val openDefault = RegistrationAssignment.resolve(data.race.raceLevel, category)?.isMan.takeIf { fixed == null }
    fun assignment() = RegistrationAssignment.resolve(data.race.raceLevel, category, gender)
    RegistrationDetails(row.entry, row.selection, row.notes)
    if (row.hold != null) {
        Text(requireNotNull(row.hold), style = MaterialTheme.typography.caption)
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!automatic) {
            Checkbox(checked, { add -> choose(if (add) assignment() else null) },
                modifier = Modifier.testTag("wordpress-add-${row.selection.race}-${row.entry.id}"), enabled = assignment() != null)
        }
        EnumPicker(category, if (automatic) categories else listOf(null) + categories, { it?.name ?: "No category" },
            { category = it; choose(if (automatic) assignment() else null) }, Modifier.weight(1f))
        val prompt = when (openDefault) { true -> "Default (Men)"; false -> "Default (Women)"; null -> "Gender" }
        EnumPicker(fixed ?: gender, listOf(null, true, false), { when (it) { true -> "Men"; false -> "Women"; null -> prompt } },
            { gender = it; choose(if (automatic) assignment() else null) }, Modifier.weight(1f), enabled = fixed == null)
    }
}
