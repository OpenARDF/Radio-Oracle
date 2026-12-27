/*
 * MIT License
 *
 * Copyright (c) 2025 Pavel Kolský
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.course.ControlPointDefinition
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType

/** Builds and backfills the race-level logical control catalog. */
object EventControlCatalog {
    /** Joins each visit to its station while retaining occurrence order and section membership. */
    fun <T> mapAssignedVisits(
        categoryData: EventCategoryData,
        controls: List<EventControl>,
        transform: (EventControlPoint, EventControl) -> T
    ): List<T> {
        val byId = controls.associateBy { it.id }
        return categoryData.controlPoints.sortedBy { it.order }.map { visit ->
            val control = requireNotNull(byId[visit.controlId]) {
                "${categoryData.category.name} references an unknown control ID."
            }
            transform(visit, control)
        }
    }

    fun assignedControls(categoryData: EventCategoryData, controls: List<EventControl>): List<EventControl> =
        mapAssignedVisits(categoryData, controls) { _, control -> control }

    fun assignedControlDefinitions(categoryData: EventCategoryData, controls: List<EventControl>): List<ControlPointDefinition> =
        mapAssignedVisits(categoryData, controls) { visit, control ->
            ControlPointDefinition(control.siCode, control.type, visit.order, visit.randomOrder)
        }

    /** Race files reference controls explicitly; never guess identity from an alias or an SI number. */
    fun requireCanonical(project: EventProjectFile) {
        fun validate(controls: List<EventControl>, categories: List<EventCategoryData>, aliases: List<EventAlias>, draft: Boolean) {
            fun check(value: Boolean, detail: String) = require(value) { "Incompatible ${if (draft) "course draft" else "Race File"}: $detail" }
            check(controls.all { it.id.isNotBlank() } && controls.map { it.id }.distinct().size == controls.size,
                "control IDs must be present and unique.")
            check(draft || controls.map { it.siCode }.distinct().size == controls.size,
                "each SI station number must belong to exactly one control.")
            val byId = controls.associateBy { it.id }
            check(aliases.none { alias -> controls.any { it.siCode == alias.siCode } },
                "a station has both a control definition and a separate alias. Control labels must have one source.")
            categories.forEach { data ->
                check(data.controlPoints.all { it.controlId in byId }, "${data.category.name} references an unknown or missing control ID.")
                check(data.publicControlIds.all { it in byId }, "${data.category.name} has an unknown assigned control ID.")
                check(data.publicControlIds.isEmpty() || data.publicControlIds.toSet() == data.controlPoints.map { it.controlId }.toSet(),
                    "${data.category.name} has conflicting lists of assigned controls.")
            }
        }
        val race = project.raceData
        validate(race.controls, race.categories + race.courseMappings, race.aliases, false)
        val appliedInfos = (race.categories + race.courseMappings).mapNotNull { data ->
            data.category.courseInfo?.takeIf { data.category.encryptedCourseInfo == null && it.appliedBindings != null }
                ?.let { data.category.id to it }
        }.toMap()
        appliedInfos.forEach { (id, info) ->
            val name = (race.categories + race.courseMappings).single { it.category.id == id }.category.name
            try {
                ResolvedCourseProjection.courseInfo(race, id, info)
            } catch (error: IllegalArgumentException) {
                throw IllegalArgumentException("Incompatible Race File: $name: ${error.message}", error)
            }
        }
        ResolvedCourseProjection.courseInfos(race, appliedInfos)
        race.courseDraft?.design?.let { validate(it.controls, it.categories + it.courseMappings, it.aliases, true) }
    }

    /** Legacy consumers need aliases; derive catalogued stations from their current control records. */
    fun resolvedAliases(raceData: EventRaceData): List<EventAlias> {
        val current = raceData.controls
            .sortedWith(compareBy<EventControl>({ it.siCode }, { it.type.name }, { it.label }))
            .map { control -> EventAlias("alias-from-${control.id}", raceData.race.id, control.siCode,
                control.publicLabel?.takeIf { it.isNotBlank() } ?: control.label) }
            .filter { it.name.isNotBlank() }
        return (current + raceData.aliases).distinctBy { it.siCode }
    }

    /** The catalog owns these names. Keep legacy aliases only for stations outside that catalog. */
    internal fun removeCatalogAliases(project: EventProjectFile): EventProjectFile {
        fun remaining(controls: List<EventControl>, aliases: List<EventAlias>): List<EventAlias> {
            val codes = controls.filter { it.label.isNotBlank() || !it.publicLabel.isNullOrBlank() }.map { it.siCode }.toSet()
            return aliases.filterNot { it.siCode in codes }
        }
        val race = project.raceData
        val updated = project.copy(raceData = race.copy(aliases = remaining(race.controls, race.aliases),
            courseDraft = race.courseDraft?.let { draft -> draft.copy(design = draft.design.copy(
                aliases = remaining(draft.design.controls, draft.design.aliases))) }))
        return EventCourseDrafts.rebaseNormalizedDraft(project, updated)
    }

    /** Conservative classic radio-orienteering controls: 1..5 plus beacon M. */
    fun classicPreset(raceId: String): List<EventControl> =
        numberedControls(raceId, labels = (1..5).map { it.toString() }, firstSiCode = 31) +
            EventControl(
                id = stableId("M", 99, ControlPointType.BEACON),
                raceId = raceId,
                label = "M",
                siCode = 99,
                type = ControlPointType.BEACON
            )

    /** Sprint radio-orienteering controls: slow 1..5, fast F1..F5, spectator S, and beacon M. */
    fun sprintPreset(raceId: String): List<EventControl> =
        numberedControls(raceId, labels = (1..5).map { it.toString() }, firstSiCode = 31) +
            numberedControls(raceId, labels = (1..5).map { "F$it" }, firstSiCode = 41) +
            EventControl(
                id = stableId("S", 46, ControlPointType.SEPARATOR),
                raceId = raceId,
                label = "S",
                siCode = 46,
                type = ControlPointType.SEPARATOR
            ) +
            EventControl(
                id = stableId("M", 99, ControlPointType.BEACON),
                raceId = raceId,
                label = "M",
                siCode = 99,
                type = ControlPointType.BEACON
            )

    /** Derives a catalog from existing category courses and aliases without changing course behavior. */
    @Suppress("DEPRECATION")
    fun deriveFromRaceData(raceData: EventRaceData): List<EventControl> {
        val aliasesByCode = raceData.aliases.associateBy { it.siCode }
        val derivedControls = (raceData.categories + raceData.courseMappings)
            .flatMap { it.controlPoints }
            .map { controlPoint ->
                val label = aliasesByCode[controlPoint.siCode]?.name ?: defaultLabel(controlPoint)
                raceData.controls.singleOrNull { it.id == controlPoint.controlId } ?: EventControl(
                    id = stableId(label, controlPoint.siCode, controlPoint.type),
                    raceId = raceData.race.id,
                    label = label,
                    siCode = controlPoint.siCode,
                    type = controlPoint.type
                )
            }
            .distinctBy { Triple(it.label, it.siCode, it.type) }
            .sortedWith(compareBy<EventControl>({ it.siCode }, { it.type.name }, { it.label }))
        return (raceData.controls + derivedControls)
            .distinctBy { it.id }
            .sortedWith(compareBy<EventControl>({ it.siCode }, { it.type.name }, { it.label }))
    }

    /** Returns a copy with controls and course control references populated for schema migration. */
    @Suppress("DEPRECATION")
    fun backfillControls(projectFile: EventProjectFile): EventProjectFile {
        val raceData = projectFile.raceData
        val controls = deriveFromRaceData(raceData)
        val controlsByLegacyKey = controls.associateBy { LegacyControlKey(it.siCode, it.type, it.label) }
        val aliasesByCode = raceData.aliases.associateBy { it.siCode }
        fun backfillCategory(categoryData: EventCategoryData): EventCategoryData {
            val controlPoints = categoryData.controlPoints.map { controlPoint ->
                if (controlPoint.controlId.isNotBlank()) {
                    controlPoint
                } else {
                    val label = aliasesByCode[controlPoint.siCode]?.name ?: defaultLabel(controlPoint)
                    controlPoint.copy(
                        controlId = controlsByLegacyKey[LegacyControlKey(controlPoint.siCode, controlPoint.type, label)]?.id
                            ?: stableId(label, controlPoint.siCode, controlPoint.type)
                    )
                }
            }
            val publicControlIds = categoryData.publicControlIds.ifEmpty {
                orderedAssignedControlPoints(
                    controlPoints,
                    categoryData.category.effectiveRaceType(raceData.race)
                ).map { it.controlId }
            }
            return categoryData.copy(controlPoints = controlPoints, publicControlIds = publicControlIds)
        }
        return projectFile.copy(
            raceData = raceData.copy(
                categories = raceData.categories.map(::backfillCategory),
                courseMappings = raceData.courseMappings.map(::backfillCategory),
                controls = controls
            )
        )
    }

    /**
     * Converts pre-scored-control Race Files from the old, unenforced
     * "mandatory" checkbox into the new radio-o scoring model.
     *
     * Legacy mandatory=true is preserved as "not scored" because that was the
     * user-facing intent of the old label. Other controls use the role default:
     * ordinary controls are foxes, while Beacon and assigned Spectator controls
     * are zero-point controls.
     */
    @Suppress("DEPRECATION")
    fun migrateLegacyControlScoring(projectFile: EventProjectFile): EventProjectFile =
        projectFile.copy(
            raceData = projectFile.raceData.copy(
                controls = projectFile.raceData.controls.map { control ->
                    control.copy(
                        scored = if (control.mandatory) false else control.type.defaultScored(),
                        mandatory = false
                    )
                }
            )
        )

    fun controlForDefinition(
        raceId: String,
        definition: ControlPointDefinition,
        preferredLabel: String? = null,
        catalog: Collection<EventControl> = emptyList()
    ): EventControl {
        val label = preferredLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: defaultLabel(definition.siCode, definition.type)
        catalog.singleOrNull { it.siCode == definition.siCode && it.type == definition.type }?.let { return it }
        // A station keeps its ID and stored label when renumbered. Keep both fields unique and
        // retain the default public name when allocating another station at its former number.
        val baseId = stableId(label, definition.siCode, definition.type)
        var id = baseId
        var storedLabel = label
        var suffix = 2
        while (catalog.any { it.id == id || it.label == storedLabel }) {
            id = "$baseId-$suffix"
            if (catalog.any { it.label == storedLabel }) storedLabel = "$label ($suffix)"
            suffix++
        }
        return EventControl(
            id = id,
            publicLabel = label.takeIf { storedLabel != label },
            raceId = raceId,
            label = storedLabel,
            siCode = definition.siCode,
            type = definition.type,
            scored = definition.type.defaultScored()
        )
    }

    fun mergeControls(existing: List<EventControl>, additions: List<EventControl>): List<EventControl> =
        (existing + additions)
            .distinctBy { it.id }
            .sortedWith(compareBy<EventControl>({ it.siCode }, { it.type.name }, { it.label }))

    fun displayLabel(control: EventControl): String = control.publicName

    /** Public results use the field name. Only Sprint has a fixed slow/fast naming convention. */
    fun resultLabel(control: EventControl, raceType: RaceType): String {
        val label = displayLabel(control)
        if (raceType != RaceType.SPRINT || control.type != ControlPointType.CONTROL) return label
        // Older race files can store the preset SI number as the entire name. An actual
        // field name takes precedence even when stations have been reassigned.
        val name = if (label == control.siCode.toString()) sprintDefaults[control.siCode] ?: label else label
        ControlRoleLabelRules.sprintFastFoxNumber(name)?.let { return "${it}F" }
        return ControlRoleLabelRules.foxNumber(name)?.takeIf { it in 1..5 }?.toString() ?: name
    }

    // Use the preset for unnamed stations without renaming F1..F5 in protected course files.
    private val sprintDefaults by lazy {
        sprintPreset("").filter { it.type == ControlPointType.CONTROL }.associate { it.siCode to it.label }
    }

    private fun numberedControls(raceId: String, labels: List<String>, firstSiCode: Int): List<EventControl> =
        labels.mapIndexed { index, label ->
            val siCode = firstSiCode + index
            EventControl(
                id = stableId(label, siCode, ControlPointType.CONTROL),
                raceId = raceId,
                label = label,
                siCode = siCode,
                type = ControlPointType.CONTROL
            )
        }

    private val EventControl.publicName: String
        get() = publicLabel?.takeIf { it.isNotBlank() } ?: label

    @Suppress("DEPRECATION")
    private fun defaultLabel(controlPoint: EventControlPoint): String =
        defaultLabel(controlPoint.siCode, controlPoint.type)

    @Suppress("DEPRECATION")
    private fun orderedAssignedControlPoints(
        controlPoints: List<EventControlPoint>,
        raceType: RaceType
    ): List<EventControlPoint> =
        if (raceType == RaceType.ORIENTEERING) {
            controlPoints.sortedBy { it.order }
        } else {
            controlPoints.sortedWith(
                compareBy<EventControlPoint> {
                    org.openardf.radiooracle.shared.course.ControlPointRules.assignedControlSortGroup(
                        it.siCode,
                        it.type,
                        raceType
                    )
                }
                    .thenBy { it.siCode }
                    .thenBy { it.order }
            )
        }

    fun defaultLabel(siCode: Int, type: ControlPointType): String {
        val suffix = when (type) {
            ControlPointType.BEACON -> "B"
            ControlPointType.SEPARATOR -> "S"
            ControlPointType.CONTROL -> ""
        }
        return "$siCode$suffix"
    }

    fun stableId(label: String, siCode: Int, type: ControlPointType): String =
        "control-${label.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "unnamed" }}-$siCode-${type.name.lowercase()}"

    private fun controlById(controls: List<EventControl>, controlId: String): EventControl? =
        controls.firstOrNull { it.id == controlId }

    private data class LegacyControlKey(
        val siCode: Int,
        val type: ControlPointType,
        val label: String
    )
}
