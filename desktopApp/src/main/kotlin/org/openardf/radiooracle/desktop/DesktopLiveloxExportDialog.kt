package org.openardf.radiooracle.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.files.IofXmlExports
import org.openardf.radiooracle.shared.files.LiveloxCourseDataFormat
import org.openardf.radiooracle.shared.files.LiveloxCoursePreview
import org.openardf.radiooracle.shared.map.LiveloxMapMarker
import org.openardf.radiooracle.shared.map.LiveloxRasterMap
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

internal data class DesktopLiveloxReview(
    val courses: LiveloxCoursePreview,
    val map: LiveloxRasterMap,
    val bitmap: ImageBitmap,
    val markers: List<LiveloxMapMarker>,
    val imageBytes: ByteArray,
    val worldFileText: String
)

@Composable
internal fun DesktopLiveloxExportDialog(
    raceData: EventRaceData,
    unlockedCourseInfo: Map<String, ProtectedCourseInfo>,
    onFileSaved: (Path) -> Unit,
    onDismiss: () -> Unit,
    openBrowser: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selected by remember(raceData.race.id) { mutableStateOf(emptySet<String>()) }
    var format by remember { mutableStateOf(LiveloxCourseDataFormat.FULL_COURSES) }
    var mapImage by remember { mutableStateOf<Path?>(null) }
    var worldFile by remember { mutableStateOf<Path?>(null) }
    var epsg by remember { mutableStateOf("") }
    var scale by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    // A changed input gets a fresh review state. An in-flight check only updates the state it started with.
    val reviewResult = remember(raceData, unlockedCourseInfo, selected, format, mapImage, worldFile, epsg, scale) {
        mutableStateOf<Result<DesktopLiveloxReview>?>(null)
    }
    val review = reviewResult.value?.getOrNull()
    val directUploadIssues = remember(review) { review?.courses?.directUploadIssues().orEmpty() }
    var confirmed by remember(review) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var saveError by remember(review) { mutableStateOf<String?>(null) }

    DesktopAlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text("Preview Livelox Export") },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        confirmButton = {
            Button(
                enabled = review != null && confirmed && review.markers.all { it.onMap } && !busy,
                onClick = {
                    val ready = requireNotNull(review)
                    DesktopFileDialogs.chooseExportIofXml("Save Livelox CourseData XML")?.let { target ->
                        runCatching { DesktopProjectFiles.exportReviewedLiveloxCourseData(target, ready.courses) }
                            .onSuccess { onFileSaved(target); onDismiss() }
                            .onFailure { saveError = it.message ?: "Unable to save the reviewed XML." }
                    }
                }
            ) { Text("Save reviewed XML…") }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(raceData.race.name, style = MaterialTheme.typography.h6)
                Text("Race start (local): ${raceData.race.startDateTimeIso.replace('T', ' ')}")
                Text("Select classes to include. The export contains readable control locations.")
                raceData.categories.sortedBy { it.category.order }.forEach { data ->
                    val id = data.category.id
                    ReviewCheckbox(data.category.name, id in selected) {
                        selected = if (it) selected + id else selected - id
                    }
                }
                ReviewCheckbox("Controls only", format == LiveloxCourseDataFormat.CONTROLS_ONLY) {
                    format = if (it) LiveloxCourseDataFormat.CONTROLS_ONLY else LiveloxCourseDataFormat.FULL_COURSES
                }
                if (format == LiveloxCourseDataFormat.CONTROLS_ONLY) {
                    Text("This format saves station locations. The XML omits class assignments and visit rules.")
                }
                LiveloxMapInputs(mapImage, worldFile, epsg, scale, { mapImage = it }, { worldFile = it },
                    { epsg = it }, { scale = it })
                Button(enabled = selected.isNotEmpty() && mapImage != null && worldFile != null && !busy, onClick = {
                    val imagePath = requireNotNull(mapImage)
                    val worldPath = requireNotNull(worldFile)
                    val crsText = epsg
                    val scaleText = scale
                    val classes = selected
                    val selectedFormat = format
                    confirmed = false
                    busy = true
                    scope.launch {
                        try {
                            reviewResult.value = withContext(Dispatchers.IO) {
                                runCatching {
                                    buildLiveloxReview(raceData, classes, selectedFormat, unlockedCourseInfo,
                                        imagePath, worldPath, crsText, scaleText)
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Checking map…" else "Check map and courses") }
                reviewResult.value?.exceptionOrNull()?.let { Text(it.message ?: "Map check failed.", color = MaterialTheme.colors.error) }
                review?.let { result ->
                    LiveloxAlignmentPreview(result)
                    if (directUploadIssues.isNotEmpty()) {
                        Text("Direct upload unavailable for this selection", style = MaterialTheme.typography.subtitle2)
                        directUploadIssues.forEach { Text(it, color = MaterialTheme.colors.error) }
                    }
                    if (result.markers.all { it.onMap }) {
                        ReviewCheckbox("I reviewed the map alignment and approve these locations for export.", confirmed) { confirmed = it }
                    }
                }
                LiveloxUploadControls(
                    race = raceData.race,
                    reviewed = review?.takeIf {
                        confirmed && it.markers.all { marker -> marker.onMap } && !busy && directUploadIssues.isEmpty()
                    },
                    openBrowser = openBrowser
                )
                saveError?.let { Text(it, color = MaterialTheme.colors.error) }
            }
        }
    )
}

@Composable
private fun ReviewCheckbox(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked, onChecked)
        Text(label)
    }
}

@Composable
private fun LiveloxMapInputs(
    mapImage: Path?, worldFile: Path?, epsg: String, scale: String,
    onImage: (Path) -> Unit, onWorldFile: (Path) -> Unit, onEpsg: (String) -> Unit, onScale: (String) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { DesktopFileDialogs.chooseLiveloxMapImage()?.let(onImage) }) { Text("Choose PNG or JPEG…") }
        OutlinedButton(onClick = { DesktopFileDialogs.chooseLiveloxWorldFile()?.let(onWorldFile) }) { Text("Choose world file…") }
    }
    Text("Map: ${mapImage?.fileName ?: "None selected"}   World file: ${worldFile?.fileName ?: "None selected"}")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(epsg, onEpsg, Modifier.weight(1f), singleLine = true,
            label = { Text("WGS84 UTM EPSG code") }, placeholder = { Text("32617") })
        OutlinedTextField(scale, onScale, Modifier.weight(1f), singleLine = true,
            label = { Text("Map scale (1:n)") }, placeholder = { Text("10000") })
    }
}

private fun buildLiveloxReview(
    race: EventRaceData,
    classes: Set<String>,
    format: LiveloxCourseDataFormat,
    unlocked: Map<String, ProtectedCourseInfo>,
    image: Path,
    worldFile: Path,
    epsg: String,
    scale: String
): DesktopLiveloxReview {
    val code = requireNotNull(epsg.trim().toIntOrNull()) { "Enter the numeric WGS84 UTM EPSG code." }
    val denominator = requireNotNull(scale.trim().toIntOrNull()) { "Enter a numeric map scale denominator." }
    val courses = IofXmlExports.previewLiveloxCourseData(race, classes, format, unlocked)
    // The Compose bitmap retains the native Skia image for drawing.
    val imageBytes = Files.readAllBytes(image)
    val worldFileText = Files.readString(worldFile)
    val bitmap = SkiaImage.makeFromEncoded(imageBytes).toComposeImageBitmap()
    val map = LiveloxRasterMap.fromWorldFile(bitmap.width, bitmap.height, code, denominator, worldFileText)
    return DesktopLiveloxReview(courses, map, bitmap, courses.stations.map(map::locate), imageBytes, worldFileText)
}

@Composable
private fun LiveloxAlignmentPreview(review: DesktopLiveloxReview) {
    val map = review.map
    Text("EPSG:${map.epsg} · 1:${map.scale} · ${map.width} × ${map.height} px")
    Text(String.format(Locale.getDefault(), "Map resolution %.2f × %.2f m/px", map.metersPerColumn, map.metersPerRow))
    val measurer = rememberTextMeasurer()
    val aspect = review.bitmap.width.toFloat() / review.bitmap.height
    Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).aspectRatio(aspect).testTag("livelox-map-preview")) {
        Image(review.bitmap, "Selected base map", Modifier.matchParentSize(), contentScale = ContentScale.Fit)
        Canvas(Modifier.matchParentSize()) {
            // Apply the same pixel-to-canvas scale as the image so marks stay aligned when resized.
            val fit = min(size.width / map.width, size.height / map.height)
            val origin = Offset((size.width - fit * map.width) / 2, (size.height - fit * map.height) / 2)
            review.markers.filter { it.onMap }.forEach { (station, pixel) ->
                val point = origin + Offset((fit * pixel.x).toFloat(), (fit * pixel.y).toFloat())
                drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(4.dp.toPx()))
                drawCircle(Color(0xFF80217E), 9.dp.toPx(), point, style = Stroke(2.dp.toPx()))
                val label = measurer.measure(station.code,
                    style = TextStyle(color = Color(0xFF60135D), background = Color.White, fontSize = 12.sp))
                drawText(label, topLeft = Offset(
                    (point.x + 10.dp.toPx()).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f)),
                    (point.y - 10.dp.toPx()).coerceIn(0f, (size.height - label.size.height).coerceAtLeast(0f))
                ))
            }
        }
    }
    val outside = review.markers.filterNot { it.onMap }.map { "${it.station.code} ${it.station.label}" }
    if (outside.isNotEmpty()) {
        Text("Outside the map: ${outside.joinToString()}. Check the map, world file and CRS.", color = MaterialTheme.colors.error)
    } else {
        Text("All ${review.markers.size} selected locations fall within the map. Compare the markers with known features.")
    }
    review.courses.classes.forEach { course ->
        val visits = course.visits.joinToString(" → ") { visit ->
            val label = if (visit.label == visit.code) visit.code else "${visit.label} (${visit.code})"
            if (visit.anyOrder) "$label [any order]" else label
        }
        Text(course.name, style = MaterialTheme.typography.subtitle2)
        Text("Start → $visits → Finish")
    }
}
