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
            if (it == null) "Choose WordPress event" else "${it.name} · Event ID ${it.id.take(8)}"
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
    monitor: DesktopWordPressMonitor = remember { DesktopWordPressMonitor() },
    addressBook: RegistrationAddress = remember { RegistrationAddress() },
    onReview: (WordPressRaceMatches) -> Unit = { onCancel() }
) {
    val settings = remember { WordPressConnections.desktop() }
    val choice = remember { WordPressEventChoice() }
    // Selecting from a multi-event catalog continues the original action.
    // Testing must never become a roster read or an automatic import.
    var testing by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(settings.address) }
    var url by remember { mutableStateOf(addressBook.value.ifEmpty { saved }) }
    var token by remember { mutableStateOf("") }
    var retain by remember { mutableStateOf(false) }
    // Show a previous denial on return, but discard it as soon as the operator corrects either field.
    var status by remember(monitor.failure) { mutableStateOf<DesktopFeedback?>(monitor.failure.asRegistrationFailure()) }
    var busy by remember { mutableStateOf(false) }

    fun runRequest(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = DesktopFeedback.Hint("Connecting…")
        scope.launch {
            try {
                operation()
            } catch (problem: WordPressFailure) {
                if (problem.choices.isNotEmpty() || problem.denied) choice.reset(problem.choices)
                if (problem.denied) monitor.denied(problem.message ?: "Access denied.")
                status = problem.feedback()
            } catch (_: InvalidWordPressToken) {
                status = DesktopFeedback.Failed(RegistrationLabels.invalidToken(RegistrationLabels.REGISTRATION))
            } catch (_: IllegalArgumentException) {
                status = DesktopFeedback.Failed(RegistrationLabels.INVALID_URL)
            } catch (_: Exception) {
                status = DesktopFeedback.Failed("Radio-Oracle could not finish the request. Check the Events URL and ${RegistrationLabels.REGISTRATION}, then try again. Your competitor lists are unchanged.")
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
        addressBook.value = address
        choice.selected = event
        status = if (test) DesktopFeedback.Success("Connected to ${event.name}",
            "Select ${RegistrationLabels.DOWNLOAD} to review the entries.") else null
        if (roster != null) {
            token = ""
            choice.reset()
            monitor.connect(roster) { withContext(Dispatchers.IO) { client.load() } }
        }
    }

    val current = monitor.current.takeIf { work.reviewOnly || monitor.connected }
    var receipt by remember(work) { mutableStateOf<ImportReceipt?>(null) }
    val completed = receipt
    if (completed != null) {
        WordPressImportReceipt(completed, work.manifest == null, onCancel) { onReview(completed.matches) }
    } else if (current == null) {
        DesktopAlertDialog(
            onDismissRequest = { if (!busy) onCancel() },
            title = {
                Text(RegistrationLabels.RETRIEVE)
                DesktopActionFeedback(status, Modifier.testTag("wordpress-connection-result"))
            },
            text = {
                Text("Download registrations and preview changes before adding competitors. Your Race Files stay unchanged until you select Apply.")
                Text("Open Connect Radio-Oracle or Device access in WordPress. " + RegistrationLabels.steps(RegistrationLabels.REGISTRATION))
                PasteConnection(RegistrationLabels.REGISTRATION, !busy, { status = it.asRegistrationFailure() }) { site, secret ->
                    choice.reset()
                    url = site
                    token = secret
                    retain = false
                }
                Text("The Events URL tells Radio-Oracle where to find your events. You can also enter the two fields separately.")
                OutlinedTextField(url, edit@{
                    if (containsCredential(it)) {
                        status = DesktopFeedback.Failed(RegistrationLabels.wrongField(RegistrationLabels.REGISTRATION))
                        return@edit
                    }
                    // A pasted grant must not follow a changed destination, even before saving it.
                    if (url.trim() != it.trim()) {
                        choice.reset()
                        token = ""
                        retain = false
                    }
                    url = it
                    status = null
                }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text(RegistrationLabels.URL) }, singleLine = true)
                OutlinedTextField(token, { choice.reset(); token = it; status = null }, Modifier.fillMaxWidth(), enabled = !busy,
                    label = { Text(RegistrationLabels.REGISTRATION) },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (saved.isNotEmpty() && saved == url.trim()) Text("${RegistrationLabels.REGISTRATION} · Saved. Leave the field empty to use it or paste a replacement.")
                choice.Picker(!busy) { connect(testing) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(retain, { retain = it }, enabled = !busy && (saved.isEmpty() || saved == url.trim()))
                    Text("Save the ${RegistrationLabels.REGISTRATION} in this computer’s password manager")
                }
                if (saved.isNotEmpty()) {
                    Text("Events URL · Saved · $saved")
                    TextButton(enabled = !busy, onClick = {
                        runRequest {
                            withContext(Dispatchers.IO) { settings.disconnect() }
                            monitor.stop()
                            addressBook.value = ""
                            saved = ""
                            choice.reset()
                            url = ""
                            token = ""
                            retain = false
                            status = DesktopFeedback.Success("Saved access removed from this computer.",
                                "Select ${RegistrationLabels.paste(RegistrationLabels.REGISTRATION)} to reconnect.")
                        }
                    }) { Text("Disconnect") }
                }
                Text("Test connection checks which events you can open. Retrieve registrations downloads the selected event for review.")
            },
            dismissButton = { TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") } },
            confirmButton = {
                OutlinedButton(onClick = { connect(true) }, enabled = !busy) { Text("Test connection") }
                Button(onClick = { connect(false) }, enabled = !busy) { Text(RegistrationLabels.DOWNLOAD) }
            }
        )
    } else {
        // Reset every row choice when the operator explicitly switches snapshots.
        key(work, current.snapshotId) {
            WordPressReviewPanel(work, current, { onApply(current, it) }, onCancel, monitor) {
                monitor.record(it.roster, it.matches, it.pending.size)
                receipt = it
            }
        }
    }
}

@Composable
internal fun WordPressReviewPanel(
    work: DesktopWordPressImport,
    roster: RegistrationRoster,
    onApply: (Map<String, RaceApproval>) -> Unit,
    onCancel: () -> Unit,
    monitor: DesktopWordPressMonitor? = null,
    onComplete: (ImportReceipt) -> Unit = {}
) {
    val linked = remember(work, roster.event) { work.linkedTargets(roster.event) }
    val mapped = remember(work, roster, linked) {
        mutableStateMapOf<String, String>().apply {
            putAll(work.initialFiles(roster, linked))
        }
    }
    var focused by remember(work, roster) { mutableStateOf(work.reviewOnly) }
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
    val queue = remember(plans) { RegistrationQueue(roster, plans) }
    val deferred = remember(roster) { mutableStateMapOf<Pair<String, String>, Boolean>() }
    val reviewState = ReviewDecisions(queue, plans, mapped, approvals, decisions, deferred)
    val pending = queue.pending(approvals)
    // A checkmark is only a proposal. Until Apply succeeds the header must count
    // every unresolved entry, including tentative approvals and Leave for later.
    val selectedFiles = mapped.toMap()
    SideEffect {
        monitor?.record(roster, WordPressRaceMatches(roster.event.id, roster.snapshotId, selectedFiles), queue.tasks.size)
    }
    // Retire an earlier write failure when the operator changes the proposed import.
    var problem by remember(selectedFiles, approvals, monitor?.busy) { mutableStateOf("") }
    val additions = approvals.values.sumOf { it.rows.size }
    val updates = approvals.values.sumOf { it.edits.size }
    val total = additions + updates
    val summary = roster.summary
    val duplicate = mapped.values.distinct().size != mapped.size
    val conflict = approvals.values.any { approval ->
        val lines = approval.edits.values.map { it.registrationId }
        lines.distinct().size != lines.size || lines.any { it in approval.rows }
    }
    DesktopAlertDialog(
        onDismissRequest = onCancel,
        scrollKey = focused,
        title = {
            Text(if (focused) RegistrationLabels.REVIEW else roster.event.name, style = MaterialTheme.typography.h6)
            Text(if (focused) roster.event.name else
                registrationSummary(summary))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Still to review", style = MaterialTheme.typography.caption)
                    Text(reviewCount(pending))
                }
                TextButton(onClick = { focused = !focused }) {
                    Text(if (focused) "All registrations" else "Registrations requiring review")
                }
            }
            if (problem.isNotEmpty()) DesktopActionFeedback(DesktopFeedback.Failed(problem))
            else if (monitor != null) WordPressRefreshNotice(monitor, !work.reviewOnly && !focused)
            if (conflict) Text("Choose one action for each replacement line.", color = MaterialTheme.colors.error)
            if (duplicate) Text("Choose a different Race File for each race.", color = MaterialTheme.colors.error)
        },
        text = {
            monitor?.deadline?.let {
                Text("${RegistrationLabels.REGISTRATION} · Expires " + localTime(java.time.Instant.ofEpochSecond(it)))
            }
            if (focused) {
                Text("Downloaded · ${monitor?.lastSuccess ?: roster.retrievedAt}")
                Text("Select Review to decide what to do for each race. Leave for later keeps the entry here. Apply saves approved changes.")
                WordPressReviewList(work, reviewState) { focused = false }
                return@DesktopAlertDialog
            }
            if (monitor?.connected == true) WordPressRefreshControls(monitor)
            else if (monitor != null) Text("Use Retrieve registrations from WordPress to check for changes.")
            Text("Downloaded · ${roster.retrievedAt} · " + roster.payments.entries.joinToString(" · ") { "${it.value} ${it.key}" })
            Text("${summary.foot} foot · ${summary.radio} radio · " +
                quantity(summary.missingSi, "missing SI number") + " · ${summary.review} flagged by WordPress")
            Text("Choose a Race File. Practice includes new entries automatically when no issues are found. " +
                "Other races require approval for each addition. Approve corrections separately. " +
                "Missing entries, cancellations and refunds never remove competitors.")
            if (roster.unobserved.isNotEmpty()) Text("Not found in these orders · " + roster.unobserved.joinToString())
            WordPressRaceMatchesPanel(work, roster, linked, reviewState) { race, selected ->
                // A previous approval is valid only for the Race File shown at the time.
                decisions.remove(race)
                deferred.keys.removeAll { it.first == race }
                if (selected == null) mapped.remove(race) else mapped[race] = selected.targetId
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (work.manifest == null) "Save the file after import." else "Apply saves the files.",
                    style = MaterialTheme.typography.caption)
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        },
        confirmButton = {
            Button(modifier = Modifier.testTag("wordpress-apply"),
                enabled = total > 0 && !duplicate && !conflict && monitor?.canApply(roster) != false,
                onClick = {
                    try {
                        require(monitor?.canApply(roster) != false)
                        val matches = WordPressRaceMatches(roster.event.id, roster.snapshotId, mapped.toMap())
                        val result = ImportReceipt(roster, queue.totals(approvals), pending, matches)
                        onApply(approvals.toMap())
                        onComplete(result)
                    } catch (_: Exception) {
                        problem = "Could not complete the import. Check the Race Files for changes and reload them before trying again."
                    }
                }) { Text("Apply · $additions new · $updates reviewed") }
        }
    )
}

@Composable
private fun WordPressRaceMatchesPanel(
    work: DesktopWordPressImport,
    roster: RegistrationRoster,
    linked: Map<String, List<DesktopSpreadsheetCompetitorImportTarget>>,
    reviewState: ReviewDecisions,
    onMatch: (String, DesktopSpreadsheetCompetitorImportTarget?) -> Unit
) {
    val summary = roster.summary
    val mapped = reviewState.mapped
    for (race in summary.races.keys + linked.keys) key(race) {
        val count = summary.races[race] ?: 0
        val choices = remember(roster, race) {
            roster.entries.mapNotNull { row -> row.selections.singleOrNull { it.race == race }?.let { row to it } }
        }
        val type = choices.firstNotNullOfOrNull { it.second.raceType }
        val compatible = linked[race] ?: work.targets.filter { it.projectFile.raceData.race.raceType == type }
        val target = compatible.singleOrNull { it.targetId == mapped[race] }
        Divider()
        Text("$race · " + quantity(count, "race entry", "race entries"), style = MaterialTheme.typography.subtitle1)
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
                { selected -> onMatch(race, selected) }, Modifier.fillMaxWidth()
            )
        }
        if (target == null) {
            choices.forEach { (row, selection) -> RegistrationDetails(row, selection, row.issues) }
        } else key(target.targetId) {
            WordPressRaceDecisions(race, target, reviewState)
        }
    }
    roster.entries.filter { it.selections.isEmpty() }.forEach {
        Text("${it.name} · No race mapped · ${it.issues.joinToString()}")
    }
}

@Composable
private fun WordPressRaceDecisions(
    race: String,
    target: DesktopSpreadsheetCompetitorImportTarget,
    state: ReviewDecisions
) {
    val review = state.plans.getValue(race)
    for (task in state.queue.tasks.filter { it.race == race }) key(task.id) {
        Divider()
        WordPressTask(task, target, state)
    }
    if (review.automatic.isNotEmpty()) {
        Text("Practice · ${review.automatic.size} included automatically", style = MaterialTheme.typography.subtitle2)
        for (row in review.rows.filter { it.entry.id in review.automatic }) key(row.entry.id) {
            RegistrationChoiceRow(row, target, state, automatic = true)
        }
    }
    val unchanged = review.rows.filter { it.unchanged }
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
        entry.name.ifBlank { "Unnamed entry" }, entry.club.takeIf { it.isNotBlank() }?.let { "Club · $it" },
        entry.payment.replace('_', ' ').takeUnless { "Payment $it" in notes }?.let { "Payment $it" },
        selection.course.takeIf { it.isNotBlank() }?.let { "Course · $it" },
        selection.category.takeIf { it.isNotEmpty() }?.let { "Category $it" },
        if (entry.siRent) "SI card rental" else if (entry.si.isBlank()) "Missing SI number" else "SI ${entry.si}",
        if (entry.receiverRent) "Receiver rental" else null,
        if (entry.quantity != 1) "Quantity ${entry.quantity}" else null,
        selection.warning
    ) + notes
    Text(details.filter { it.isNotBlank() }.distinct().joinToString(" · "), style = MaterialTheme.typography.body2)
}

@Composable
internal fun WordPressTask(
    task: RegistrationTask, target: DesktopSpreadsheetCompetitorImportTarget, state: ReviewDecisions
) {
    val race = requireNotNull(task.race)
    if (state.isDeferred(race, task.id)) Text("Left for later · You can still approve this entry.")
    for (change in task.changes) key(change.competitor.id, change.entry?.id) {
        WordPressChangeRow(race, change, state)
    }
    if (task.changes.isNotEmpty() && task.candidate != null) {
        Text("Only add separately if this is a different person from the possible replacement above.")
    }
    task.candidate?.let { RegistrationChoiceRow(it, target, state, automatic = false) }
}

@Composable
private fun RegistrationChoiceRow(
    row: RegistrationCandidate,
    target: DesktopSpreadsheetCompetitorImportTarget,
    state: ReviewDecisions,
    automatic: Boolean
) {
    val race = row.selection.race
    val id = row.entry.id
    val approved = state.approvals[race]?.rows.orEmpty()
    val selected = approved[id]
    val checked = selected != null
    fun choose(assignment: RegistrationAssignment?) = state.add(race, id, assignment)
    val data = target.projectFile.raceData
    val categories = data.categories.map { it.category }
    var category by remember(id) {
        mutableStateOf(if (selected == null) row.suggestedCategory else categories.find { it.id == selected.categoryId })
    }
    var gender by remember(id) { mutableStateOf(selected?.isMan) }
    var card by remember(id) { mutableStateOf(selected?.localSi?.toString().orEmpty()) }
    val fixed = category?.gender?.isMan
    val openDefault = RegistrationAssignment.resolve(data.race.raceLevel, category)?.isMan.takeIf { fixed == null }
    val cardIssue = state.plans.getValue(race).localCardIssue(row.entry, card, approved)
    fun assignment() = RegistrationAssignment.resolve(data.race.raceLevel, category, gender)
        ?.takeIf { cardIssue == null }?.copy(localSi = card.toIntOrNull())
    RegistrationDetails(row.entry, row.selection, row.notes)
    if (row.hold != null) {
        Text(requireNotNull(row.hold), color = MaterialTheme.colors.error)
        return
    }
    if (!automatic && row.entry.si.isBlank() && !row.entry.siRent) {
        OutlinedTextField(card, { card = it.trim(); choose(null) },
            Modifier.fillMaxWidth().testTag("wordpress-si-$race-$id"),
            singleLine = true, isError = cardIssue != null, label = { Text("SI number for $race") })
        Text(cardIssue ?: "Enter a number for this race or leave it empty to add without one. WordPress stays unchanged.",
            color = if (cardIssue == null) LocalContentColor.current else MaterialTheme.colors.error)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        EnumPicker(category, if (automatic) categories else listOf(null) + categories, { it?.name ?: "No category" },
            { category = it; gender = null; choose(if (automatic) assignment() else null) }, Modifier.weight(1f))
        val prompt = when (openDefault) { true -> "Default (Men)"; false -> "Default (Women)"; null -> "Gender" }
        EnumPicker(fixed ?: gender, listOf(null, true, false), { when (it) { true -> "Men"; false -> "Women"; null -> prompt } },
            { gender = it; choose(if (automatic) assignment() else null) }, Modifier.weight(1f), enabled = fixed == null)
    }
    if (!automatic) {
        if (assignment() == null && cardIssue == null) Text("Choose a category or gender to enable approval.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked, { add -> choose(if (add) assignment() else null) },
                modifier = Modifier.testTag("wordpress-add-$race-$id"), enabled = assignment() != null)
            Text(if (checked) "Ready to apply" else "Approve addition to $race", Modifier.weight(1f))
            TextButton(onClick = { state.defer(race, id) }) { Text("Leave for later") }
        }
    }
}
