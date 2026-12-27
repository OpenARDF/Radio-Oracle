/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.FootCourseForm

/** Select by category ID even when two classes share a course or time limit. */
@Composable
internal fun FootCourseSettings(data: EventRaceData, edit: (DesktopCategoryListEdit) -> Boolean) {
    var open by remember { mutableStateOf(false) }
    var selected by remember(data) { mutableStateOf<EventCategoryData?>(null) }
    val courses = data.categories.filterNot { it.category.format?.radio == true }
    Box {
        Button(onClick = { open = true }, enabled = courses.isNotEmpty()) { Text("Course format and scoring…") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            courses.forEach { group ->
                DropdownMenuItem(onClick = { selected = group; open = false }) {
                    Text(group.category.name + " · " + (group.category.format ?: CourseFormat.FOOT_CLASSIC).title)
                }
            }
        }
    }
    selected?.let { group ->
        val codes = EventControlCatalog.assignedControls(group, data.controls).map { it.siCode }.toSet()
        val category = group.category
        var form by remember(group) { mutableStateOf(FootCourseForm.from(category, codes, data.race.timeLimitSeconds)) }
        val problem = runCatching { form.applyTo(category, codes) }.exceptionOrNull()?.message
        DesktopAlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(category.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FootCourseForm.formats.forEach { format ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(form.format == format, { form = form.copy(format = format) })
                            Text(format.title)
                        }
                    }
                    if (form.format == CourseFormat.SCORE_O) ScoreFields(form) { form = it }
                    problem?.let { Text(it, color = MaterialTheme.colors.error) }
                }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } },
            confirmButton = {
                Button(enabled = problem == null, onClick = {
                    if (edit(DesktopCategoryListEdit.Scoring(category.id, form))) selected = null
                }) { Text("Apply") }
            }
        )
    }
}

@Composable
private fun ScoreFields(form: FootCourseForm, change: (FootCourseForm) -> Unit) {
    TextField(form.values, { change(form.copy(values = it)) }, Modifier.fillMaxWidth(),
        label = { Text("Station points (31=10 32=20)") })
    TextField(form.duration, { change(form.copy(duration = it)) }, Modifier.fillMaxWidth(),
        label = { Text("Time limit (minutes or mm:ss)") })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(form.deduction, { change(form.copy(deduction = it)) }, Modifier.weight(1f),
            label = { Text("Points deducted") })
        TextField(form.interval, { change(form.copy(interval = it)) }, Modifier.weight(1f),
            label = { Text("Per started interval (s)") })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(form.massStart, { change(form.copy(massStart = it)) })
        Text("Use scheduled event start for everyone")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(form.breakTiesByTime, { change(form.copy(breakTiesByTime = it)) })
        Text("Break points ties by elapsed time")
    }
}
