package org.openardf.radiooracle.desktop

import org.openardf.radiooracle.shared.domain.RaceType

import java.nio.file.Path
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.openardf.radiooracle.shared.files.*
import org.openardf.radiooracle.shared.event.*

internal const val IOF_COURSE_DATA_RACE_WORKFLOW_TEXT =
    "A Race File represents one race: one continuous competition activity using the single competition format selected under Setup → Race File. A race may contain multiple courses and support multiple categories. Import one complete IOF CourseData XML file containing all courses for this race. Use separate Race Files and a Series for a multi-race or multi-format event."

/** The selected XML bytes are frozen for review; nothing is written to the race at this stage. */
internal data class PendingIofControlMappingReview(
    val path: Path,
    val transaction: DesktopCourseImportTransaction,
    val xml: String,
    val sources: List<IofCourseControlSource>,
    val mappings: List<IofCourseControlMapping>
)

/** Prior IOF-owned course state that a reviewed complete-file import will replace. */
internal data class DesktopIofCourseSetReplacement(
    val categoryIds: Set<String>,
    val activeCategoryNamesToClear: List<String>,
    val inactiveCourseNamesToRemove: List<String>
) {
    companion object {
        val Empty = DesktopIofCourseSetReplacement(emptySet(), emptyList(), emptyList())
    }
}

/** Coordinates the reviewed, complete-file IOF import before the transactional report stage. */
internal object DesktopIofControlMappingReview {
    fun prepareCourseReview(review: PendingIofControlMappingReview, mappings: List<IofCourseControlMapping>,
                            useRouteBends: Boolean, password: String?): PendingIofCourseDataImportReview {
        val transaction = review.transaction
        val currentProject = transaction.baseProject
        val path = review.path
        val parsed = IofXmlImports.courseDataWithControlMappings(review.xml, currentProject.raceData.race,
            mappings, useRouteBends)
        val warningLines = iofWarningLines(parsed.unsupportedItems)
        val replacement = courseSetReplacement(currentProject, parsed.parsedData, password)
        val staged = stageCourses(currentProject, parsed.parsedData, replacement, password)
        return PendingIofCourseDataImportReview(
            path = path,
            transaction = transaction,
            courseData = parsed.parsedData,
            newCourseMappingNames = newIofCourseMappingNames(currentProject, parsed.parsedData.categories),
            preview = DesktopImportPreviews.categoryDataPreview(
                projectFile = currentProject,
                sourceName = path.fileName.toString(),
                categories = parsed.parsedData.categories
            ),
            deletedControlNames = staged.deletedControlNames,
            warningLines = warningLines,
            useRouteBends = useRouteBends,
            replacement = replacement
        )
    }

    /** Preview and acceptance must protect the same stations, including assignments on retained courses. */
    fun stageCourses(base: EventProjectFile, data: IofCourseDataPreview,
                     replacement: DesktopIofCourseSetReplacement, password: String?): DesktopControlImportPruneResult {
        val imported = EventProjectEditor.importIofCourseData(base, data, replacement.categoryIds) {
            it.storedCourseInfo(password)
        }.projectFile
        val project = refreshSharedNames(base, imported, data.reviewedControlNames, password)
        val assignedIds = (project.raceData.categories + project.raceData.courseMappings).flatMap { course ->
            course.publicControlIds + course.controlPoints.map { it.controlId }
        }.toSet()
        return DesktopControlImportPruning.pruneUnmatchedControlsExceedingRaceLimits(project, assignedIds)
    }

    fun courseSetReplacement(
        projectFile: EventProjectFile,
        courseData: IofCourseDataPreview,
        password: String?
    ): DesktopIofCourseSetReplacement {
        val importedNames = courseData.categories.mapTo(mutableSetOf()) {
            StandardCategoryRules.normalizedCategoryName(it.category.name)
        }
        val activeIds = projectFile.raceData.categories.mapTo(mutableSetOf()) { it.category.id }
        // Source provenance prevents a complete IOF replacement from deleting manually authored courses.
        val priorIofCourses = (projectFile.raceData.categories + projectFile.raceData.courseMappings).filter { data ->
            data.category.storedCourseInfo(password)?.sourceName
                ?.startsWith(IOF_COURSE_DATA_SOURCE_PREFIX, ignoreCase = true) == true
        }
        val missing = priorIofCourses.filter { data ->
            StandardCategoryRules.normalizedCategoryName(data.category.name) !in importedNames
        }
        return DesktopIofCourseSetReplacement(
            categoryIds = priorIofCourses.mapTo(mutableSetOf()) { it.category.id },
            activeCategoryNamesToClear = missing.filter { it.category.id in activeIds }.map { it.category.name }.sorted(),
            inactiveCourseNamesToRemove = missing.filterNot { it.category.id in activeIds }.map { it.category.name }.sorted()
        )
    }

    fun refreshSharedNames(base: EventProjectFile, imported: EventProjectFile,
                           names: Map<Int, String>, password: String?): EventProjectFile {
        val renamedIds = base.raceData.controls.filter {
            names[it.siCode]?.let { name -> name != EventControlCatalog.displayLabel(it) } == true
        }.map { it.id }.toSet()
        if (renamedIds.isEmpty()) return imported
        var candidate = imported
        val byId = imported.raceData.controls.associateBy { it.id }
        (imported.raceData.categories + imported.raceData.courseMappings).filter { data ->
            data.controlPoints.any { it.controlId in renamedIds } || data.publicControlIds.any { it in renamedIds }
        }.forEach { data ->
            require(data.category.encryptedCourseInfo == null || !password.isNullOrBlank()) {
                "Unlock course data before changing public names used by protected courses, then import again."
            }
            val info = data.category.storedCourseInfo(password) ?: return@forEach
            val refreshed = if (info.appliedBindings != null) AppliedCourseEdits.refreshCatalog(info, imported.raceData.controls)
                else info.copy(
                    controlPoints = info.controlPoints.map { point -> byId[point.controlId]?.let {
                        point.copy(label = EventControlCatalog.displayLabel(it))
                    } ?: point },
                    courseObjects = info.courseObjects.map { point -> byId[point.id]?.let {
                        point.copy(label = EventControlCatalog.displayLabel(it))
                    } ?: point }
                )
            if (refreshed != info) {
                candidate = candidate.withStoredCourseInfo(data.category.id, refreshed, password)
                if (refreshed.idealOrder.isNotBlank()) candidate = candidate.withStoredIdealOrder(data.category.id, refreshed.idealOrder, password)
            }
        }
        return candidate
    }
}

@Composable
internal fun IofControlMappingReviewDialog(
    review: PendingIofControlMappingReview,
    disabledReason: String? = null,
    onReview: (List<IofCourseControlMapping>, Boolean) -> String?,
    onCancel: () -> Unit
) {
    var mappings by remember(review) { mutableStateOf(review.mappings) }
    val editedNames = remember(review) { mutableSetOf<String>() }
    var useRouteBends by remember(review) { mutableStateOf(false) }
    var preparationError by remember(review) { mutableStateOf<String?>(null) }
    val orienteering = review.transaction.baseProject.raceData.race.raceType == RaceType.ORIENTEERING
    val errors = remember(mappings, useRouteBends) {
        IofCourseControlMappings.errors(review.sources, mappings, useRouteBends)
    }
    fun update(index: Int, row: IofCourseControlMapping) {
        mappings = mappings.mapIndexed { i, old -> if (i == index) row else old }
        preparationError = null
    }
    DesktopAlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Review XML Control Mapping") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("File: ${review.path.fileName}")
                Text(IOF_COURSE_DATA_RACE_WORKFLOW_TEXT)
                if (orienteering) Text("Check SI station codes. Control roles and visit order come from the course file.")
                else Text("Review every point before continuing. Names, roles and SI codes are prefilled from the XML and existing race controls; correct any mistakes. One mapping is used by every course that references the same XML Id.")
                if (!orienteering && review.sources.any { it.id.toIntOrNull() in 900..999 }) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(useRouteBends, {
                            useRouteBends = it
                            preparationError = null
                        }, modifier = Modifier.testTag("xml-mapping-route-bends"))
                        Text("Use 900–999 as route points (no punches)")
                    }
                    Text("Route points guide the line and are hidden on 2D diagrams. They do not need SI station codes.")
                }
                mappings.forEachIndexed { index, row ->
                    val source = review.sources.single { it.id == row.sourceId }
                    val routePoint = IofCourseControlMappings.isRoutePoint(row.sourceId, useRouteBends)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("XML Id: ${row.sourceId} · XML type: ${source.xmlType}", style = MaterialTheme.typography.subtitle2)
                        OutlinedTextField(row.publicName, {
                            editedNames.add(row.sourceId)
                            update(index, row.copy(publicName = it))
                        },
                            label = { Text("Alias / public name") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("xml-name-${row.sourceId}"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                var expanded by remember { mutableStateOf(false) }
                                OutlinedButton(onClick = { expanded = true }, enabled = !routePoint && !orienteering,
                                    modifier = Modifier.fillMaxWidth().testTag("xml-role-${row.sourceId}")) {
                                    Text(if (routePoint) "Route point" else IofCourseControlMappings.typeLabel(row.pointType, orienteering))
                                }
                                DropdownMenu(expanded, { expanded = false }) {
                                    IofCourseControlMappings.pointTypes.filter { !orienteering || it != ProtectedCourseObjectType.BEACON && it != ProtectedCourseObjectType.SPECTATOR }.forEach { type ->
                                        DropdownMenuItem(onClick = {
                                            update(index, row.copy(pointType = type))
                                            expanded = false
                                        }) { Text(IofCourseControlMappings.typeLabel(type, orienteering)) }
                                    }
                                }
                            }
                            OutlinedTextField(if (routePoint) "" else row.siCode,
                                { code ->
                                    // Reuse the destination name unless the operator explicitly supplied one.
                                    val station = review.transaction.baseProject.raceData.controls.singleOrNull { it.siCode == code.trim().toIntOrNull() }
                                    val name = if (row.sourceId in editedNames) row.publicName
                                        else station?.let(EventControlCatalog::displayLabel) ?: review.mappings[index].publicName
                                    update(index, row.copy(siCode = code, publicName = name))
                                }, label = { Text("SI station code") },
                                singleLine = true,
                                enabled = !routePoint && row.pointType.controlRole() != null,
                                modifier = Modifier.weight(1f).testTag("xml-si-${row.sourceId}"))
                        }
                        if (row.pointType in listOf(ProtectedCourseObjectType.START, ProtectedCourseObjectType.FINISH))
                            Text("This is a course endpoint location; it does not create a control station assignment.")
                        row.notes.forEach { Text(it, color = DesktopPalette.Warning) }
                        errors.filter { it.startsWith("${row.sourceId}:") }.forEach { Text(it, color = DesktopPalette.Error) }
                        Divider()
                    }
                }
                errors.filterNot { error -> mappings.any { error.startsWith("${it.sourceId}:") } }
                    .forEach { Text(it, color = DesktopPalette.Error) }
                disabledReason?.let { Text(it, color = DesktopPalette.Error) }
                preparationError?.let { Text(it, color = DesktopPalette.Error) }
                Text("Continue to review the courses and reports. The race is changed only when you accept the prepared import.")
            }
        },
        confirmButton = {
            Button(enabled = errors.isEmpty() && disabledReason == null, onClick = {
                preparationError = onReview(mappings, useRouteBends)
            }) { Text("Review Courses") }
        },
        dismissButton = { Button(onClick = onCancel) { Text("Cancel") } }
    )
}
