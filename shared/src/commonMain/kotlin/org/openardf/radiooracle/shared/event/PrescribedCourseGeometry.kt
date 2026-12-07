package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType

/** Presentation of one imported course. A missing position breaks its adjoining legs, but still
 * consumes its visit number. Multiple visits can share a station and its physical map symbol. */
data class PrescribedCourseGeometry(val stops: List<ProtectedCourseObjectPoint?>) {
    val markers: List<ProtectedCourseObjectPoint> = stops.filterNotNull()
        .filterNot { it.type == ProtectedCourseObjectType.WAYPOINT }
        .groupBy { it.type to it.id }.values.map { visits ->
            visits.first().copy(label = visits.joinToString(", ") { it.label })
        }
    val legs = stops.zipWithNext().mapNotNull { (from, to) ->
        if (from == null || to == null) null else from to to
    }

    companion object {
        fun forCategory(race: EventRaceData, category: EventCategoryData, info: ProtectedCourseInfo): PrescribedCourseGeometry? {
            if (race.race.raceType != RaceType.ORIENTEERING) return null
            val bindings = info.appliedBindings
            val byPlacement = bindings?.controls.orEmpty().associate { it.placementId to it.controlId }
            val placements = info.courseObjects.associateBy { it.id }
            val ordered = bindings?.orderedPlacementIds?.mapNotNull(placements::get) ?: info.courseObjects
            val locations = buildMap {
                info.controlPoints.filter { it.type == ControlPointType.CONTROL }.forEach {
                    put(byPlacement[it.controlId] ?: it.controlId, ProtectedCourseObjectPoint(it.controlId, it.label,
                        ProtectedCourseObjectType.CONTROL, it.latitude, it.longitude, it.elevationMeters))
                }
                ordered.filter { it.type == ProtectedCourseObjectType.CONTROL }.forEach { put(byPlacement[it.id] ?: it.id, it) }
            }
            val visits = if (category.controlPoints.isEmpty()) {
                val catalog = race.controls.associateBy { it.id }
                category.publicControlIds.map(catalog::getValue)
            } else EventControlCatalog.assignedControls(category, race.controls)
            val start = ordered.firstOrNull { it.type == ProtectedCourseObjectType.START }?.copy(label = "S")
            val finish = ordered.lastOrNull { it.type == ProtectedCourseObjectType.FINISH }?.copy(label = "F")
            val numbered = visits.mapIndexed { index, control ->
                // Legacy files can carry radio roles. Leave a visible gap until the course is replaced.
                locations[control.id]?.takeIf { control.type == ControlPointType.CONTROL }?.copy(id = control.id, label = (index + 1).toString())
            }
            val locatedIds = ordered.filter { it.type == ProtectedCourseObjectType.CONTROL }.map { byPlacement[it.id] ?: it.id }
            // Insert imported bends only when their adjoining visits are unambiguous.
            val stops = if (locatedIds == visits.map { it.id } && ordered.any { it.type == ProtectedCourseObjectType.WAYPOINT }) {
                var index = 0
                buildList {
                    add(start)
                    for (placement in ordered) {
                        when (placement.type) {
                            ProtectedCourseObjectType.CONTROL -> add(numbered[index++])
                            ProtectedCourseObjectType.WAYPOINT -> add(placement)
                            else -> Unit
                        }
                    }
                    add(finish)
                }
            } else listOf(start) + numbered + listOf(finish)
            return PrescribedCourseGeometry(stops)
        }
    }
}
