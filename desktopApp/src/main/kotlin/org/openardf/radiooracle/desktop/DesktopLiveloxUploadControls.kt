package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.net.URI
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openardf.radiooracle.shared.event.EventRace
import org.openardf.radiooracle.shared.files.LiveloxCourseDataFormat
import org.openardf.radiooracle.shared.files.LiveloxEventImporter
import org.openardf.radiooracle.shared.files.LiveloxEventUpload
import org.openardf.radiooracle.shared.files.LiveloxImportStatus

private data class LiveloxSubmission(
    val review: DesktopLiveloxReview,
    val importUrl: String,
    val requestedPublication: String
)

@Composable
internal fun LiveloxUploadControls(
    race: EventRace,
    reviewed: DesktopLiveloxReview?,
    openBrowser: (String) -> Unit,
    signIn: suspend (URI, (String) -> Unit) -> LiveloxEventImporter = { redirect, browser ->
        DesktopLiveloxConnection().signIn(redirect, browser)
    }
) {
    val importId = remember(race.id) { liveloxImportId(race.id) }
    val redirect = remember { configuredLiveloxRedirect() }
    val scope = rememberCoroutineScope()
    var importer by remember(importId) { mutableStateOf<LiveloxEventImporter?>(null) }
    var status by remember(importId) {
        mutableStateOf<LiveloxImportStatus?>(runCatching { DesktopLiveloxEventLinks.read(importId) }.getOrNull())
    }
    var progress by remember(importId) { mutableStateOf<String?>(null) }
    var failure by remember(importId) { mutableStateOf<String?>(null) }
    var zone by remember(importId) { mutableStateOf(ZoneId.systemDefault().id) }
    var end by remember(importId) { mutableStateOf("") }
    var publication by remember(importId) { mutableStateOf("") }
    var submission by remember(importId) { mutableStateOf<LiveloxSubmission?>(null) }

    fun runAction(description: String, action: suspend () -> Unit) {
        failure = null
        progress = description
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.message ?: "The Livelox operation failed."
            } finally {
                progress = null
            }
        }
    }

    suspend fun showStatus(newStatus: LiveloxImportStatus) {
        status = newStatus
        if (newStatus !is LiveloxImportStatus.Pending) submission = null
        if (newStatus is LiveloxImportStatus.Linked) {
            withContext(Dispatchers.IO) { DesktopLiveloxEventLinks.remember(importId, newStatus) }
        }
    }

    fun openLink(url: String) = runAction("Opening Livelox…") {
        withContext(Dispatchers.IO) { openBrowser(url) }
    }

    // A status check can return a newer upload for this race. Only offer the link from this approved preview.
    val pending = status as? LiveloxImportStatus.Pending
    val currentSubmission = submission?.takeIf { it.review === reviewed && it.importUrl == pending?.importUrl }
    val readyForBrowser = currentSubmission != null && pending?.validation?.errors?.isEmpty() == true

    Divider()
    Text("Livelox import", style = MaterialTheme.typography.subtitle2)
    if (redirect == null) {
        Text("Direct upload is unavailable until the desktop callback is configured.")
    } else {
        val session = importer
        val idle = progress == null
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = idle, onClick = {
                runAction("Waiting for Livelox authorization in your browser…") {
                    importer = signIn(redirect, openBrowser)
                    submission = null
                }
            }) { Text(if (session == null) "Sign in to Livelox…" else "Sign in again…") }
            OutlinedButton(enabled = session != null && idle, onClick = {
                runAction("Checking the import…") { showStatus(requireNotNull(session).check(importId)) }
            }) { Text("Check import status") }
        }
        if (reviewed != null && status !is LiveloxImportStatus.Linked && !readyForBrowser) {
            Text("Livelox receives the reviewed map, world file and course XML for GPS replay. " +
                "Use Radio-Oracle for official standings and splits.")
            if (reviewed.courses.format == LiveloxCourseDataFormat.CONTROLS_ONLY) {
                Text("Choose Rogaining under Classes in Livelox for controls-only replay. " +
                    "Use Radio-Oracle to check required visits.")
            }
            OutlinedTextField(zone, { zone = it }, singleLine = true, enabled = idle,
                label = { Text("Event time zone") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(end, { end = it }, Modifier.weight(1f), singleLine = true, enabled = idle,
                    label = { Text("Local event end") }, placeholder = { Text("YYYY-MM-DD HH:MM") })
                OutlinedTextField(publication, { publication = it }, Modifier.weight(1f), singleLine = true, enabled = idle,
                    label = { Text("Local publication time") }, placeholder = { Text("YYYY-MM-DD HH:MM") })
            }
            Button(enabled = session != null && idle && zone.isNotBlank() && end.isNotBlank() && publication.isNotBlank(),
                onClick = {
                    runAction("Uploading the reviewed files and checking validation…") {
                        val schedule = desktopLiveloxSchedule(race.startDateTimeIso, end, publication, zone)
                        val requestedPublication = "${publication.trim().replace('T', ' ')} (${schedule.timeZone})"
                        val upload = LiveloxEventUpload(importId, race.name, schedule, reviewed.courses, reviewed.map,
                            reviewed.imageBytes, reviewed.worldFileText)
                        status = null
                        submission = null
                        val uploaded = requireNotNull(session).upload(upload)
                        // Record the preview captured at upload time, even if it changed during the request.
                        if (uploaded is LiveloxImportStatus.Pending) {
                            submission = LiveloxSubmission(reviewed, uploaded.importUrl, requestedPublication)
                        }
                        showStatus(uploaded)
                    }
                }
            ) { Text("Upload reviewed files") }
        }
    }

    when (val current = status) {
        null -> Unit
        LiveloxImportStatus.Missing -> Text("There is no import for this race in the signed-in Livelox account.")
        is LiveloxImportStatus.Pending -> {
            if (currentSubmission == null) {
                Text("Review and upload the current files to continue in Livelox.")
            } else {
                current.validation.errors.forEach { Text(it, color = MaterialTheme.colors.error) }
                current.validation.warnings.forEach { Text("Livelox warning — $it") }
            }
            if (readyForBrowser) {
                Text("Choose Create new event in Livelox. Before saving, review Publishing time and Searchability.")
                Text("For a specific publishing time, choose Publish at another time and enter the date and time in Livelox. " +
                    "Livelox may default to an earlier time.")
                Text("Requested publishing time in the event time zone is ${currentSubmission.requestedPublication}.")
                Text("For an unlisted event, clear Show the event in the event list. " +
                    "After saving, return here and choose Check import status.")
                Button(enabled = progress == null, onClick = { openLink(current.importUrl) }) {
                    Text("Review import in Livelox…")
                }
            }
        }
        is LiveloxImportStatus.Linked -> {
            Text("Linked Livelox event ${current.eventId}.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = progress == null, onClick = { openLink(current.replayUrl) }) { Text("Open GPS replay…") }
                OutlinedButton(enabled = progress == null, onClick = { openLink(current.editUrl) }) { Text("Manage event…") }
            }
        }
    }
    progress?.let { Text(it) }
    failure?.let { Text(it, color = MaterialTheme.colors.error) }
}
