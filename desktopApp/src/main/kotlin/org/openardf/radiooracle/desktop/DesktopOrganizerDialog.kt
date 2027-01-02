// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import org.openardf.radiooracle.shared.event.*

/** Only this dialog requests personal information. Reusing the Registration token
 * for import must never put the check-in details in the poller or a Race File. */
private class OrganizerDesk(
    val links: OrganizerRaceLinks,
    private val cache: DesktopOrganizerCache,
    private val addressBook: RegistrationAddress,
    private val scope: CoroutineScope
) {
    private var access: DesktopOrganizerAccess? = null
    var view by mutableStateOf<OrganizerSnapshot?>(null)
        private set
    val offline get() = view != null && access == null
    var changes by mutableStateOf<OrganizerChanges?>(null)
    var until by mutableStateOf<Long?>(null)
    var feedback by mutableStateOf<DesktopFeedback?>(null)
    var busy by mutableStateOf(false)
    var query by mutableStateOf("")
    var address by mutableStateOf(addressBook.value)
    var token by mutableStateOf("")
    var retain by mutableStateOf(false)
    private var saved by mutableStateOf(addressBook.settings.address)
    val canSave get() = saved.isEmpty() || saved == address.trim()
    val useSaved get() = token.isBlank() && saved.isNotBlank() && saved == address.trim()
    val hasToken get() = token.isNotBlank() || useSaved
    val choice = WordPressEventChoice()

    fun lock() {
        access = null
        choice.reset()
        changes = null
        token = ""
        retain = false
        query = ""
        view = null
        feedback = null
    }

    private fun request(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        feedback = null
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: WordPressFailure) {
                if (failure.denied) lock()
                if (failure.choices.isNotEmpty()) choice.reset(failure.choices)
                // Only say we retained a view after handling revocation and clearing personal information.
                feedback = failure.feedback(retained = view != null)
            } catch (_: InvalidWordPressToken) {
                feedback = DesktopFeedback.Failed(RegistrationLabels.INVALID_TOKEN)
            } catch (_: IllegalArgumentException) {
                feedback = DesktopFeedback.Failed(if (view == null) RegistrationLabels.INVALID_URL
                    else "Could not update the offline copy. Check your access dates and select Refresh.")
            } catch (_: Exception) {
                feedback = DesktopFeedback.Failed("Unable to update the offline copy. Check available disk space and try again.")
            } finally {
                busy = false
                checkExpiry()
            }
        }
    }

    suspend fun checkExpiry() {
        val expiry = withContext(Dispatchers.IO) { runCatching { cache.expires() } }
        if (expiry.isFailure) feedback = DesktopFeedback.Failed("Cannot check the offline copy. Check the file permissions and reopen Organizer Check-in.")
        until = expiry.getOrNull()
        // Enforce a known server deadline even if the director leaves the online view open.
        if ((view?.accessDeadlineMillis ?: Long.MAX_VALUE) <= System.currentTimeMillis()) {
            lock()
            feedback = DesktopFeedback.Failed(RegistrationLabels.CHECK_IN_EXPIRED)
        }
        if (offline && until == null) {
            lock()
            feedback = DesktopFeedback.Failed("Offline copy expired or unavailable. Connect to WordPress and select Load check-in.")
        }
    }

    fun load(offlineOnly: Boolean) = request {
        // Resolve only on the explicit Load or Open action, never into a visible
        // field. A changed address cannot inherit the saved credential.
        val site = address.trim()
        val entered = token
        val grant = withContext(Dispatchers.IO) { addressBook.settings.resolve(site, entered) }
        if (offlineOnly) {
            view = withContext(Dispatchers.IO) { cache.open(grant, links.events) }
        } else {
            val client = DesktopWordPressClient(site, grant, choice.selected?.id, cache)
            val session = DesktopOrganizerAccess(grant, cache) { client.organizer(links.events) }
            // Save only after WordPress approved the selected event and check-in access.
            val save = retain && entered.isNotBlank()
            view = withContext(Dispatchers.IO) {
                val current = session.read()
                if (save) addressBook.settings.remember(site, grant)
                current
            }
            if (save) saved = site
            addressBook.value = site
            access = session
        }
        token = ""
        retain = false
        feedback = DesktopFeedback.Success(if (offlineOnly) "Offline copy opened." else "Check-in list loaded.",
            "Use Search registrations to find a participant.")
    }

    fun refresh() = request {
        val previous = requireNotNull(view)
        val session = requireNotNull(access)
        val next = withContext(Dispatchers.IO) { session.read() }
        changes = next.changesFrom(previous)
        view = next
        feedback = DesktopFeedback.Success("Check-in list refreshed.", "Use Search registrations to find a participant.")
    }

    fun save() = request {
        val snapshot = requireNotNull(view)
        val session = requireNotNull(access)
        until = withContext(Dispatchers.IO) { session.save(snapshot) }
        feedback = DesktopFeedback.Success("Offline copy saved.", "To reopen personal information without internet access, select Lock, then Open offline.")
    }

    fun purge() = request {
        withContext(Dispatchers.IO) { cache.purge() }
        if (offline) lock()
        until = null
        feedback = DesktopFeedback.Success("Offline copy removed.", "Select Close when you are finished.")
    }
}

@Composable
internal fun DesktopOrganizerDialog(race: EventRaceData, cache: DesktopOrganizerCache,
    addressBook: RegistrationAddress = remember { RegistrationAddress() }, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val desk = remember(race, cache) { OrganizerDesk(OrganizerRaceLinks(race), cache, addressBook, scope) }
    LaunchedEffect(desk) {
        while (true) {
            if (!desk.busy) desk.checkExpiry()
            delay(30_000)
        }
    }
    val current = desk.view
    DesktopAlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(RegistrationLabels.CHECK_IN, style = MaterialTheme.typography.h6)
            DesktopActionFeedback(desk.feedback)
            if (desk.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            desk.until?.let { Text("Offline copy expires " + localTime(Instant.ofEpochMilli(it)), style = MaterialTheme.typography.caption) }
            if (current != null) {
                current.accessExpiresAt?.let { Text("Registration token · Expires " + localTime(Instant.ofEpochSecond(it))) }
                CheckInHeader(desk, current)
            }
        },
        text = {
            if (current == null) OrganizerSignIn(desk)
            else key(current.snapshotId) { OrganizerDirectory(current, desk.links, desk.query, desk.changes) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
        confirmButton = { OrganizerActions(desk) }
    )
}

@Composable
private fun OrganizerSignIn(desk: OrganizerDesk) {
    Text("By default, Event Directors can view all the registration information your club makes available for their events.")
    Text("${RegistrationLabels.PERSONAL} such as phone numbers, email addresses, vehicle descriptions and license plate numbers can help keep participants safe. If a participant is overdue, use Organizer Check-in to look up their phone number and identify their car in the parking lot.")
    Text("Radio-Oracle keeps these details out of competitor lists, scoring and published results.")
    if (desk.useSaved) {
        Text(RegistrationLabels.SAVED)
        Text("Lock hides the list. Anyone using your saved Registration token can reopen it. Lock your computer when you step away.")
    } else {
        Text("Use the same Registration token you use to retrieve registrations. To pair this computer, open Connect Radio-Oracle in WordPress. " + RegistrationLabels.STEPS)
    }
    PasteConnection(!desk.busy, { desk.feedback = it.asRegistrationFailure() }) { site, secret ->
        desk.choice.reset()
        desk.address = site
        desk.retain = false
        desk.token = secret
    }
    Text("The Events URL finds your events. You can enter both fields separately. WordPress checks your permission to view personal information each time you connect.")
    OutlinedTextField(desk.address, edit@{
        if (containsCredential(it)) {
            desk.feedback = DesktopFeedback.Failed(RegistrationLabels.WRONG_FIELD)
            return@edit
        }
        if (desk.address.trim() != it.trim()) {
            desk.token = ""
            desk.retain = false
            desk.choice.reset()
        }
        desk.address = it
        desk.feedback = null
    }, Modifier.fillMaxWidth().testTag("organizer-address"), enabled = !desk.busy,
        singleLine = true, label = { Text(RegistrationLabels.URL) })
    OutlinedTextField(desk.token, { desk.choice.reset(); desk.token = it; desk.feedback = null },
        Modifier.fillMaxWidth().testTag("organizer-token"), enabled = !desk.busy, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), label = { Text(RegistrationLabels.REGISTRATION) })
    if (desk.token.isNotBlank()) {
        if (desk.canSave) SaveRegistrationToken(desk.retain, !desk.busy) { desk.retain = it }
        else Text("To save a different site, select Disconnect in Retrieve registrations from WordPress first.")
    }
    // Only the online request opens a picker. Offline reads never contact WordPress.
    desk.choice.Picker(!desk.busy) { desk.load(offlineOnly = false) }
    Text("Select ${RegistrationLabels.LOAD_CHECK_IN} to look up participants. A saved offline copy includes personal information for up to 24 hours or until your access expires, whichever comes first.")
    if (desk.until != null) Text("Open offline uses the Registration token that saved the copy.")
}

@Composable
private fun OrganizerActions(desk: OrganizerDesk) {
    var confirm by remember(desk.view) { mutableStateOf("") }
    val enabled = !desk.busy
    if (confirm.isNotEmpty()) {
        TextButton(onClick = { confirm = "" }) { Text("Cancel") }
        Button(onClick = {
            if (confirm == "purge") desk.purge() else desk.save()
            confirm = ""
        }, enabled = enabled) { Text(if (confirm == "purge") "Confirm purge" else "Confirm replacement") }
        return
    }
    if (desk.until != null) {
        TextButton(onClick = { confirm = "purge" }, enabled = enabled) { Text("Purge offline copy") }
    }
    if (desk.view == null) {
        if (desk.until != null) {
            OutlinedButton(onClick = { desk.load(true) }, enabled = enabled && desk.hasToken) { Text("Open offline") }
        }
        Button(onClick = { desk.load(false) }, enabled = enabled && desk.hasToken && desk.address.isNotBlank()) {
            Text(RegistrationLabels.LOAD_CHECK_IN)
        }
    } else {
        TextButton(onClick = desk::lock, enabled = enabled) { Text("Lock") }
        if (!desk.offline) {
            OutlinedButton(onClick = {
                if (desk.until == null) desk.save() else confirm = "replace"
            }, enabled = enabled) { Text(if (desk.until == null) "Save offline up to 24 hours" else "Replace offline copy") }
            Button(onClick = desk::refresh, enabled = enabled) { Text("Refresh") }
        }
    }
}

internal fun localTime(time: Instant) = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm:ss z").withZone(ZoneId.systemDefault()).format(time)

@Composable
private fun CheckInHeader(desk: OrganizerDesk, view: OrganizerSnapshot) {
    val maps = view.knownMaps?.let { "$it extra maps" } ?: if (view.entries.all { it.organizer.extraMaps.isBlank() }) {
        "Extra maps · Not provided"
    } else "Extra maps · Unconfirmed"
    val review = view.unresolvedOrders
    Text("Event · " + view.event.name, style = MaterialTheme.typography.subtitle1)
    val source = if (desk.offline) "Offline" else "Online"
    Text("$source · Downloaded · " + localTime(Instant.parse(view.retrievedAt)), style = MaterialTheme.typography.caption)
    Text("${view.count} entries · ${view.orders.size} orders · $maps" +
        if (review == 0) "" else " · check $review orders")
    desk.changes?.let { delta ->
        val counts = listOf(delta.added.size, delta.updated.size, delta.missing.size)
        Text(if (counts.all { it == 0 }) "No changes" else
            "${counts[0]} new · ${counts[1]} updated · ${counts[2]} no longer listed")
    }
    OutlinedTextField(desk.query, { desk.query = it }, Modifier.fillMaxWidth().testTag("organizer-search"),
        singleLine = true, label = { Text("Search registrations") })
}
