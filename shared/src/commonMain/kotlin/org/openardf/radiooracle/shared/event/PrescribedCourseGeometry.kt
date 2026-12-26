package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType

/** Presentation of one imported course. A missing position breaks its adjoining legs, but still
 * consumes its visit number. Multiple visits can share a station and its physical map symbol. */
data class PrescribedCourseGeometry(
    val stops: List<ProtectedCourseObjectPoint?>,
    val estimated: Boolean = false,
    private val fastControlIds: Set<String> = emptySet(),
    // Each sampled path includes both control endpoints. Terrain samples are never markers.
    val sampledLegs: List<List<ProtectedCourseRoutePoint>> = emptyList()
) {
    val markers: List<ProtectedCourseObjectPoint> = stops.filterNotNull()
        .filterNot { it.type == ProtectedCourseObjectType.WAYPOINT }
        .groupBy { it.type to it.id }.values.map { visits ->
            visits.first().copy(label = visits.joinToString(", ") { it.label })
        }
    val legs = stops.zipWithNext().mapNotNull { (from, to) ->
        if (from == null || to == null) null else from to to
    }

    // Index only drawable legs so missing coordinates cannot shift the fast loop onto the finish leg.
    val fastLegs = legs.mapIndexedNotNull { index, (from, to) ->
        index.takeIf { from.id in fastControlIds || to.id in fastControlIds }
    }.toSet()

    /** Only the mandatory part of a matching leg belongs on a punch-order diagram.
     * Do not project the ideal route or the terrain samples onto unrelated runner visits. */
    internal fun withCourseBends(info: ProtectedCourseInfo): PrescribedCourseGeometry {
        if (sampledLegs.isNotEmpty() || info.courseObjects.none { it.type == ProtectedCourseObjectType.WAYPOINT }) return this
        val points = info.courseObjects.associateBy { it.id }
        val order = info.appliedBindings?.orderedPlacementIds ?: info.courseObjects.map { it.id }
        val byLeg = courseBendsByLeg(order, points)
        fun ProtectedCourseObjectPoint.vertex() = ProtectedCourseRoutePoint(latitude, longitude, elevationMeters)
        val paths = legs.map { (from, to) ->
            // Prefer the exact direction. A two-way trail has its turns in reverse order on the return.
            val turns = byLeg[from.id to to.id]?.removeFirstOrNull()
                ?: byLeg[to.id to from.id]?.removeFirstOrNull()?.asReversed().orEmpty()
            listOf(from.vertex()) + turns.map { points.getValue(it).vertex() } + to.vertex()
        }
        return if (paths.any { it.size > 2 }) copy(sampledLegs = paths) else this
    }

    companion object {
        fun forCategory(race: EventRaceData, category: EventCategoryData, info: ProtectedCourseInfo,
                        publication: Boolean = false): PrescribedCourseGeometry? {
            // Free-order radio scoring must not suppress the course's ideal line in mixed events.
            if (category.category.effectiveRaceType(race.race) != RaceType.ORIENTEERING) {
                return if (publication) RadioCourseGeometry.forPublication(race, category, info)?.withCourseBends(info) else null
            }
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
            val score = publication && category.category.format == CourseFormat.SCORE_O
            val numbered = visits.mapIndexed { index, control ->
                val label = when {
                    score -> control.siCode.toString() + (category.category.scoreValues[control.siCode]?.let { " ($it)" } ?: "")
                    else -> (index + 1).toString()
                }
                // Legacy files can carry radio roles. Leave a visible gap until the course is replaced.
                locations[control.id]?.takeIf { control.type == ControlPointType.CONTROL }?.copy(id = control.id, label = label)
            }
            // Editor and KML projections preserve file order for round trips. In a public diagram,
            // an any-order section has no prescribed line into, through or out of its controls.
            val free = category.controlPoints.sortedBy { it.order }.map { it.randomOrder }
            if (publication && (score || free.any { it })) return PrescribedCourseGeometry(buildList {
                add(start)
                numbered.forEachIndexed { i, point ->
                    if (score || free.getOrNull(i) == true) { add(null); add(point); add(null) } else add(point)
                }
                add(finish)
            })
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

/** Editors and published diagrams both need the original occurrence of a repeated leg.
 * Each call returns fresh queues so one runner's visits cannot consume another's turns. */
internal fun courseBendsByLeg(
    oldOrder: List<String>, oldPoints: Map<String, ProtectedCourseObjectPoint>
): Map<Pair<String, String>, ArrayDeque<List<String>>> {
    val waypoints = oldPoints.filterValues { it.type == ProtectedCourseObjectType.WAYPOINT }.keys
    val bendsByLeg = mutableMapOf<Pair<String, String>, ArrayDeque<List<String>>>()
    var previous: String? = null
    val pending = mutableListOf<String>()
    for (id in oldOrder) {
        if (id in waypoints) pending += id else {
            previous?.let { bendsByLeg.getOrPut(it to id) { ArrayDeque() }.addLast(pending.toList()) }
            pending.clear()
            previous = id
        }
    }
    return bendsByLeg
}
