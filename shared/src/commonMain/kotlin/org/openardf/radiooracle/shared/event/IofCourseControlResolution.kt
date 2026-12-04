package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.course.ControlPointDefinition
import org.openardf.radiooracle.shared.course.ControlPointRules
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.files.IofCourseDataPreview

/** Bind XML references once per station, using its current SI number in the destination race. */
fun IofCourseDataPreview.resolveControlIds(raceData: EventRaceData): IofCourseDataPreview {
    val sources = controls.associateBy { it.id }
    require(sources.size == controls.size) { "IOF CourseData preview contains duplicate control IDs." }
    val existingByCode = raceData.controls.groupBy { it.siCode }
    val catalog = raceData.controls.toMutableList()
    val referencedIds = categories.flatMap { it.controlPoints }.map { it.controlId }.distinct()
    val bindings = referencedIds.associateWith { sourceId ->
        val source = requireNotNull(sources[sourceId]) { "IOF CourseData preview references an unknown control ID." }
        val matches = existingByCode[source.siCode].orEmpty()
        require(matches.size <= 1) { "SI ${source.siCode} matches more than one existing control. Review Controls before importing." }
        val existing = matches.singleOrNull()
        require(existing == null || existing.type == source.type ||
            (raceData.race.raceType != RaceType.ORIENTEERING && source.type == ControlPointType.CONTROL && source.siCode in unspecifiedRoleSiCodes)) {
            "SI ${source.siCode} has a different explicit role in the XML. Review its role in Controls or correct the XML before importing."
        }
        val target = existing ?: EventControlCatalog.controlForDefinition(raceData.race.id,
            ControlPointDefinition(source.siCode, source.type, 0), catalog = catalog).also(catalog::add)
        val name = reviewedControlNames[source.siCode]
        if (name != null && (existing == null || name != EventControlCatalog.displayLabel(existing))) target.copy(publicLabel = name) else target
    }
    require(bindings.values.map { it.siCode }.distinct().size == bindings.size) {
        "Multiple imported controls use the same SI station code."
    }
    return copy(controls = bindings.values.toList(), categories = categories.map { it.bindIofControls(bindings) })
}

/** Geometry and supplied leg lengths refer to XML control IDs until the import is accepted. */
@Suppress("DEPRECATION") // Room and legacy readers still need the derived station fields.
private fun EventCategoryData.bindIofControls(bindings: Map<String, EventControl>): EventCategoryData {
    val points = controlPoints.mapIndexed { index, point ->
        val station = bindings.getValue(point.controlId)
        point.copy(controlId = station.id, siCode = station.siCode, type = station.type, order = index + 1)
    }
    val info = category.courseInfo?.let { course -> course.copy(
        controlPoints = course.controlPoints.map { point -> bindings[point.controlId]?.let { station ->
            point.copy(controlId = station.id, label = EventControlCatalog.displayLabel(station), type = station.type)
        } ?: point },
        courseObjects = course.courseObjects.map { point -> bindings[point.id]?.let { station ->
            point.copy(id = station.id, label = EventControlCatalog.displayLabel(station), type = station.type.placementType())
        } ?: point },
        suppliedLegLengths = course.suppliedLegLengths.map { leg ->
            leg.copy(fromId = bindings[leg.fromId]?.id ?: leg.fromId, toId = bindings[leg.toId]?.id ?: leg.toId)
        }
    ) }
    val definitions = points.map { ControlPointDefinition(it.siCode, it.type, it.order, it.randomOrder) }
    return copy(category = category.copy(courseInfo = info, controlPointsString = ControlPointRules.formatControlPoints(definitions)),
        controlPoints = points, publicControlIds = points.map { it.controlId })
}
