// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Progress and prompts for input have no outcome yet. Never infer one from message text.
internal sealed class DesktopFeedback(val message: String) {
    class Success(message: String, val nextStep: String) : DesktopFeedback(message)
    class Failed(message: String) : DesktopFeedback(message)
    class Hint(message: String) : DesktopFeedback(message)
}

/** Place in a fixed header so the result stays visible when the form scrolls. */
@Composable
internal fun DesktopActionFeedback(feedback: DesktopFeedback?, modifier: Modifier = Modifier) {
    if (feedback == null) return
    if (feedback is DesktopFeedback.Hint) {
        Text(feedback.message, style = MaterialTheme.typography.body2)
        return
    }
    val success = feedback is DesktopFeedback.Success
    Surface(
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = if (success) DesktopPalette.Success else DesktopPalette.Error,
        contentColor = DesktopPalette.White
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(if (success) "Success" else "Failed", style = MaterialTheme.typography.h6, fontWeight = FontWeight.Bold)
            // A long event name must leave room for the next action. Keep all recovery instructions visible.
            Text(feedback.message, style = MaterialTheme.typography.body1,
                maxLines = if (success) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            if (feedback is DesktopFeedback.Success) Text(feedback.nextStep, style = MaterialTheme.typography.body2)
        }
    }
}
