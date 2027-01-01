// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.material.OutlinedButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

// Use the same visible names when showing help, masking a saved value and
// identifying the two different clipboard payloads issued by WordPress.
internal object RegistrationLabels {
    const val URL = "Events URL"
    const val REGISTRATION = "Registration token"
    const val ORGANIZER = "Organizer token"
    const val RETRIEVE = "Retrieve registrations from WordPress"
    const val DOWNLOAD = "Retrieve registrations"
    const val REVIEW = "Registrations requiring review"

    // Keep the button name identical in the instructions and in any recovery message.
    fun paste(tokenName: String) = "Paste $URL and $tokenName"
    fun steps(tokenName: String) =
        "Select Copy $URL and $tokenName in WordPress, then select " + paste(tokenName) + " here."
    fun wrongField(tokenName: String) = "The $URL field cannot contain a token. Use " + paste(tokenName) + " or enter only the $URL here."
    fun invalidToken(tokenName: String) = "The $tokenName is incomplete or invalid. Copy the $tokenName again from WordPress."
    const val INVALID_URL = "The Events URL is invalid. Copy the Events URL from WordPress. Use HTTPS outside the local lab."
}

// Multiple authorized events require a decision before the original action can finish.
internal fun WordPressFailure.feedback(retained: Boolean = false): DesktopFeedback {
    val reason = message.orEmpty()
    return if (choices.isNotEmpty()) DesktopFeedback.Hint(reason)
        else DesktopFeedback.Failed(reason + if (retained) " Showing the last successful read." else "")
}

internal fun String.asRegistrationFailure() = takeIf { it.isNotBlank() }?.let { DesktopFeedback.Failed(it) }

// The only state shared by check-in and retrieval is the last successful address.
// A new address must never inherit a token or a decision to save it.
internal class RegistrationAddress(var value: String = "")

// Keep accidentally pasted credentials out of the unmasked address field.
internal fun containsCredential(value: String) =
    value.contains("Radio-Oracle · ") || wordPressTokenPattern.containsMatchIn(value)

// Validate both fields before updating either. Building the client checks its normal
// address restrictions without making a request. Never echo the clipboard in errors.
internal fun readConnection(text: String, label: String, accept: (String, String) -> Unit): String {
    val parts = text.trim().lines()
    val problem = "The clipboard does not contain a valid Events URL and $label. " + RegistrationLabels.steps(label)
    // Accept a copy from an older WordPress plugin only for registration import.
    // Never reinterpret an old registration credential as an Organizer token.
    val legacy = label == RegistrationLabels.REGISTRATION && parts.first() == "Radio-Oracle · Roster token"
    if (parts.size != 3 || (!legacy && parts.first() != "Radio-Oracle · $label")) return problem
    val (_, url, token) = parts
    if (containsCredential(url) || !url.endsWith("/radio-oracle/v1/events") ||
        runCatching { DesktopWordPressClient(url, token) }.isFailure) return problem
    accept(url, token)
    return ""
}

@Composable
internal fun PasteConnection(
    label: String, enabled: Boolean, report: (String) -> Unit, accept: (String, String) -> Unit
) {
    // Access the system clipboard only in response to an explicit click. Manual entry
    // remains available on systems where the clipboard cannot be read.
    OutlinedButton(enabled = enabled, onClick = {
        val text = runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
        }.getOrNull()
        report(if (text == null) "Cannot read the clipboard. Enter the Events URL and $label separately."
            else readConnection(text, label, accept))
    }) { Text(RegistrationLabels.paste(label)) }
}
