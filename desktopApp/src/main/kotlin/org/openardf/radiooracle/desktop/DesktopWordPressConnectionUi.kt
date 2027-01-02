// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.material.Checkbox
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

// Use the same visible names when showing help, masking a saved value and
// validating the single clipboard format issued by WordPress.
internal object RegistrationLabels {
    const val URL = "Events URL"
    const val REGISTRATION = "Registration token"
    const val SAVED = "$REGISTRATION · Saved. Leave the field empty to use it or paste a replacement."
    const val RETRIEVE = "Retrieve registrations from WordPress"
    const val DOWNLOAD = "Retrieve registrations"
    const val REVIEW = "Registrations requiring review"
    const val PERSONAL = "Personal information"
    const val CHECK_IN = "Organizer Check-in"
    const val LOAD_CHECK_IN = "Load check-in"
    // These are the names an administrator will find in the WordPress plugin.
    const val CHECK_IN_SETTINGS = "Include personal information and Club-wide access settings under Authorized Users"
    const val CHECK_IN_EXPIRED = "Access to $CHECK_IN expired. Ask your website administrator to renew your access in Authorized Users. Then select $LOAD_CHECK_IN."

    // Keep the button name identical in the instructions and in any recovery message.
    const val PASTE = "Paste $URL and $REGISTRATION"
    const val STEPS = "Select Copy $URL and $REGISTRATION in WordPress, then select $PASTE here."
    const val WRONG_FIELD = "The $URL field cannot contain a token. Use $PASTE or enter only the $URL here."
    const val INVALID_TOKEN = "The $REGISTRATION is incomplete or invalid. Copy the $REGISTRATION again from WordPress."
    const val INVALID_URL = "The Events URL is invalid. Copy the Events URL from WordPress. Use HTTPS outside the local lab."
}

// Multiple authorized events require a decision before the original action can finish.
internal fun WordPressFailure.feedback(retained: Boolean = false): DesktopFeedback {
    val reason = message.orEmpty()
    return if (choices.isNotEmpty()) DesktopFeedback.Hint(reason)
        else DesktopFeedback.Failed(reason + if (retained) " Showing the last successful read." else "")
}

internal fun String.asRegistrationFailure() = takeIf { it.isNotBlank() }?.let { DesktopFeedback.Failed(it) }

// Both tasks use the same site and password manager. Never put a secret in
// Compose state for reuse or carry a save decision across sites.
internal class RegistrationAddress(val settings: WordPressConnections = WordPressConnections.desktop()) {
    var value: String = settings.address
}

// Keep accidentally pasted credentials out of the unmasked address field.
internal fun containsCredential(value: String) =
    value.contains("Radio-Oracle · ") || wordPressTokenPattern.containsMatchIn(value)

// Validate both fields before updating either. Building the client checks its normal
// address restrictions without making a request. Never echo the clipboard in errors.
internal fun readConnection(text: String, accept: (String, String) -> Unit): String {
    val parts = text.trim().lines()
    val problem = "The clipboard does not contain a valid Events URL and ${RegistrationLabels.REGISTRATION}. " + RegistrationLabels.STEPS
    if (parts.size != 3 || parts.first() != "Radio-Oracle · ${RegistrationLabels.REGISTRATION}") return problem
    val (_, url, token) = parts
    if (containsCredential(url) || !url.endsWith("/radio-oracle/v1/events") ||
        runCatching { DesktopWordPressClient(url, token) }.isFailure) return problem
    accept(url, token)
    return ""
}

// Both windows make storage optional. A shared computer may have multiple operators.
@Composable
internal fun SaveRegistrationToken(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, change, enabled = enabled)
        Text("Save the ${RegistrationLabels.REGISTRATION} in this computer’s password manager")
    }
    if (checked) Text("Save only on a trusted computer. Anyone using this saved token can see the same registrations and personal information you can view.")
}

@Composable
internal fun PasteConnection(
    enabled: Boolean, report: (String) -> Unit, accept: (String, String) -> Unit
) {
    // Access the system clipboard only in response to an explicit click. Manual entry
    // remains available on systems where the clipboard cannot be read.
    OutlinedButton(enabled = enabled, onClick = {
        val text = runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
        }.getOrNull()
        report(if (text == null) "Cannot read the clipboard. Enter the Events URL and ${RegistrationLabels.REGISTRATION} separately."
            else readConnection(text, accept))
    }) { Text(RegistrationLabels.PASTE) }
}
