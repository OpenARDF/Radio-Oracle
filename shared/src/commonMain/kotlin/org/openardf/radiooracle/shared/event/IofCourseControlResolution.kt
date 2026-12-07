package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.course.ControlPointDefinition
import org.openardf.radiooracle.shared.course.ControlPointRules
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.files.IofCourseDataPreview

/** Bind XML references once per station, using its current SI number in the destination race. */
fun IofCourseDataPreview.resolveControlIds(
    raceData: EventRaceData,
    replacedCategoryIds: Set<String>,
    courseInfo: (EventCategory) -> ProtectedCourseInfo? = EventCategory::courseInfo
): IofCourseDataPreview {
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
    // Resolve against the original catalog before replacements or reviewed names change the evidence.
    val positionedStations = categories.flatMap { it.category.courseInfo?.controlPoints.orEmpty() }
        .mapNotNull { bindings[it.controlId]?.id }.toSet()
    val priorCourses = (raceData.categories + raceData.courseMappings).mapNotNull { data ->
        val info = courseInfo(data.category)
        // Locked coordinates cannot be checked or carried forward on a passwordless import.
        if (info == null && !data.category.encryptedCourseInfo.isNullOrBlank()) {
            require(data.publicControlIds.none(positionedStations::contains) && data.controlPoints.none { it.controlId in positionedStations }) {
                "Unlock the course data for ${data.category.name} before importing station locations."
            }
        }
        info?.let { it to (data.category.id !in replacedCategoryIds) }
    }
    val priorLocations = bindings.values.associate { target ->
        val existing = existingByCode[target.siCode]?.singleOrNull()
        target.id to if (existing == null) emptyList() else priorCourses.mapNotNull { (info, retained) ->
            CourseControlResolver.resolve(existing, listOf(info)).location?.let { SavedIofLocation(it, retained) }
        }
    }
    return copy(controls = bindings.values.toList(), categories = categories.map { it.bindIofControls(bindings, priorLocations) })
}

private data class SavedIofLocation(val location: CourseControlLocation, val retained: Boolean)

private fun List<SavedIofLocation>.heightFor(station: EventControl, lat: Double, lon: Double, supplied: Double?): Double? {
    val (matching, elsewhere) = partition { it.location.latitude == lat && it.location.longitude == lon }
    require(elsewhere.none { it.retained }) {
        "Course locations disagree for ${EventControlCatalog.displayLabel(station)} (SI ${station.siCode}). Review the station coordinates before importing."
    }
    if (supplied != null) return supplied
    val heights = matching.mapNotNull { it.location.elevationMeters }.distinct()
    require(heights.size <= 1) { "Saved elevations disagree for SI ${station.siCode}. Review the station height before importing." }
    return heights.singleOrNull()
}

/** Geometry and supplied leg lengths refer to XML control IDs until the import is accepted. */
@Suppress("DEPRECATION") // Room and legacy readers still need the derived station fields.
private fun EventCategoryData.bindIofControls(
    bindings: Map<String, EventControl>,
    priorLocations: Map<String, List<SavedIofLocation>>
): EventCategoryData {
    val points = controlPoints.mapIndexed { index, point ->
        val station = bindings.getValue(point.controlId)
        point.copy(controlId = station.id, siCode = station.siCode, type = station.type, order = index + 1)
    }
    val info = category.courseInfo?.let { course ->
        val objects = course.courseObjects.map { point -> bindings[point.id]?.let { station ->
            point.copy(id = station.id, label = EventControlCatalog.displayLabel(station), type = station.type.placementType(),
                elevationMeters = priorLocations.getValue(station.id).heightFor(station, point.latitude, point.longitude, point.elevationMeters))
        } ?: point }
        val heights = objects.knownVertexElevations()
        course.copy(
            courseObjects = objects,
            route = course.route.map { it.copy(elevationMeters = it.elevationMeters ?: heights[it.latitude to it.longitude]) },
            controlPoints = course.controlPoints.map { point -> bindings[point.controlId]?.let { station ->
                point.copy(controlId = station.id, label = EventControlCatalog.displayLabel(station), type = station.type,
                    elevationMeters = priorLocations.getValue(station.id).heightFor(station, point.latitude, point.longitude, point.elevationMeters))
            } ?: point },
            suppliedLegLengths = course.suppliedLegLengths.map { leg ->
                leg.copy(fromId = bindings[leg.fromId]?.id ?: leg.fromId, toId = bindings[leg.toId]?.id ?: leg.toId)
            }
        )
    }
    val definitions = points.map { ControlPointDefinition(it.siCode, it.type, it.order, it.randomOrder) }
    return copy(category = category.copy(courseInfo = info, controlPointsString = ControlPointRules.formatControlPoints(definitions)),
        controlPoints = points, publicControlIds = points.map { it.controlId })
}
