/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.results.CourseEvaluator
import org.openardf.radiooracle.shared.results.evaluationControlPoints

/** A radio course overview is independent of both the registration order and every runner's punches. */
internal object RadioCourseGeometry {
    fun forPublication(
        race: EventRaceData, category: EventCategoryData, info: ProtectedCourseInfo
    ): PrescribedCourseGeometry? {
        val type = category.category.effectiveRaceType(race.race)
        val assigned = if (category.controlPoints.isNotEmpty()) EventControlCatalog.assignedControls(category, race.controls)
            else category.publicControlIds.map(race.controls.associateBy { it.id }::getValue)
        val controls = assigned.distinctBy { it.id }
        val order = info.idealOrder.ifBlank { category.category.idealOrder.orEmpty() }
        // An IOF inventory cannot establish visit order, even when every fox has a position.
        val saved = info.route.takeIf { it.size >= 2 && !info.isIofInventory(category, race.race) }
        if (controls.isEmpty()) return null
        val start = info.courseObjects.firstOrNull { it.type == ProtectedCourseObjectType.START }?.copy(label = "S")
        val finish = info.courseObjects.lastOrNull { it.type == ProtectedCourseObjectType.FINISH }?.copy(label = "F")
        val points = controls.associate { control ->
            val location = CourseControlResolver.resolve(control, listOf(info)).location
            control.id to location?.let {
                ProtectedCourseObjectPoint(control.id, EventControlCatalog.resultLabel(control, type),
                    control.type.placementType(), it.latitude, it.longitude, it.elevationMeters)
            }
        }
        val sprint = if (type == RaceType.SPRINT) CourseEvaluator.SprintCourse.from(race.evaluationControlPoints(category)) else null
        val transition = controls.singleOrNull { it.siCode == sprint?.transitionControl?.siCode }
        val beacon = controls.singleOrNull { it.type == ControlPointType.BEACON || it.siCode == sprint?.finishBeacon?.siCode }
        fun spectator() = transition?.let { points[it.id]?.copy(label = "Sp") }
        fun terminal() = beacon?.let { points[it.id]?.copy(label = "B") }
        val fastCodes = sprint?.fastControls.orEmpty().map { it.siCode }.toSet()
        val fast = controls.filter { it.siCode in fastCodes }
        val fastIds = fast.map { it.id }.toSet()
        val slow = controls.filter { it != transition && it != beacon && it.siCode !in fastCodes }
        val bindings = info.appliedBindings
        val placements = info.courseObjects.associateBy { it.id }
        val orderedIds = when {
            bindings != null -> bindings.orderedPlacementIds
            order.isNotBlank() -> runCatching { ProtectedIdealOrderRules.resolveControlIds(order, controls) }.getOrNull()
            saved != null -> savedOrder(saved, start, finish, points.values.filterNotNull() +
                placements.values.filter { it.type == ProtectedCourseObjectType.WAYPOINT })
            else -> null
        }
        // Do not use a partial or unresolvable order as a shortcut past a missing fox.
        val reviewed = orderedIds?.takeIf { ids ->
            ids.all { it in points || it in placements } && (slow + fast).all { it.id in ids }
        }
        if (reviewed != null) {
            // A single beacon in the middle of a stored Sprint order represents the spectator
            // visit. The fast loop still returns to that station before the finish.
            val lastFast = reviewed.indexOfLast { it in fastIds }
            val lastBeacon = reviewed.indexOfLast { it == beacon?.id }
            val stops = buildList {
                add(start)
                var crossed = false
                var visitedBeacon = false
                for ((index, id) in reviewed.withIndex()) {
                    // Turns belong inside a leg so consecutive bends cannot interrupt a fast loop.
                    if (id == start?.id || id == finish?.id || placements[id]?.type == ProtectedCourseObjectType.WAYPOINT) continue
                    when {
                        id == transition?.id && (transition != beacon || index < lastFast || index < lastBeacon) -> {
                            add(spectator())
                            crossed = true
                        }
                        id == beacon?.id -> {
                            add(terminal())
                            visitedBeacon = true
                        }
                        else -> {
                            if (!crossed && transition != null && id in fastIds) {
                                add(spectator())
                                crossed = true
                            }
                            add(points[id])
                        }
                    }
                }
                if (beacon != null && !visitedBeacon) add(terminal())
                add(finish)
            }
            val samples = if (saved != null && saved.size > stops.size)
                sampledLegs(saved, stops) else emptyList()
            return PrescribedCourseGeometry(stops, fastControlIds = fastIds, sampledLegs = samples)
        }
        if (saved != null && (saved.size > 2 || start == null || finish == null)) return null
        // Estimate only from complete coordinates. Null stops prevent invented links across
        // unresolved positions. No estimated path is written back to the race or the elevation data.
        if (start == null || finish == null || points.isEmpty() || points.values.any { it == null }) {
            return PrescribedCourseGeometry((listOf(start) + points.values + finish).flatMap { listOf(it, null) })
        }
        val split = spectator()?.takeIf { transition != beacon || fast.isNotEmpty() }
        val end = terminal() ?: finish
        val stops = buildList {
            add(start)
            addAll(shortest(start, slow.map { points.getValue(it.id)!! }, split ?: end))
            if (split != null) add(split)
            addAll(shortest(split ?: last(), fast.map { points.getValue(it.id)!! }, end))
            terminal()?.let(::add)
            add(finish)
        }
        return PrescribedCourseGeometry(stops, estimated = true, fastControlIds = fastIds)
    }

    /** Match successive named locations, ignoring terrain samples between them. */
    private fun savedOrder(
        route: List<ProtectedCourseRoutePoint>, start: ProtectedCourseObjectPoint?, finish: ProtectedCourseObjectPoint?,
        interior: List<ProtectedCourseObjectPoint>
    ): List<String>? {
        if (start == null || finish == null || !route.first().matches(start) || !route.last().matches(finish)) return null
        val byPosition = interior.groupBy { it.latitude to it.longitude }
        return route.subList(1, route.lastIndex).mapNotNull { byPosition[it.latitude to it.longitude]?.singleOrNull()?.id }
    }

    private fun ProtectedCourseRoutePoint.matches(stop: ProtectedCourseObjectPoint) =
        latitude == stop.latitude && longitude == stop.longitude

    /** Split in visit order so two visits to the same beacon delimit different legs. Reject
     * partial matches instead of attaching stale bends to a changed or incomplete course. */
    private fun sampledLegs(
        route: List<ProtectedCourseRoutePoint>, stops: List<ProtectedCourseObjectPoint?>
    ): List<List<ProtectedCourseRoutePoint>> {
        if (!route.first().matches(stops.first() ?: return emptyList())) return emptyList()
        val paths = mutableListOf<List<ProtectedCourseRoutePoint>>()
        var start = 0
        for (stop in stops.drop(1)) {
            if (stop == null) return emptyList()
            var end = start + 1
            while (end < route.size && !route[end].matches(stop)) end++
            if (end == route.size) return emptyList()
            paths.add(route.subList(start, end + 1))
            start = end
        }
        return if (start == route.lastIndex) paths else emptyList()
    }

    /** Shortest horizontal connections for small loops, bounded nearest-neighbor for large Foxoring courses. */
    private fun shortest(
        from: ProtectedCourseObjectPoint, foxes: List<ProtectedCourseObjectPoint>, to: ProtectedCourseObjectPoint
    ): List<ProtectedCourseObjectPoint> {
        if (foxes.size < 2) return foxes
        fun distance(a: ProtectedCourseObjectPoint, b: ProtectedCourseObjectPoint) =
            courseDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        if (foxes.size > 14) {
            val remaining = foxes.toMutableList()
            return buildList {
                while (remaining.isNotEmpty()) {
                    val current = lastOrNull() ?: from
                    add(remaining.removeAt(remaining.indices.minBy { distance(current, remaining[it]) }))
                }
            }
        }
        // Cache one best continuation per (last fox, remaining set) instead of enumerating permutations.
        val vertices = foxes + from
        val n = foxes.size
        val costs = vertices.map { a -> foxes.map { b -> distance(a, b) } }
        val memo = DoubleArray((n + 1) shl n) { -1.0 }
        val choice = IntArray(memo.size)
        fun best(at: Int, left: Int): Double {
            if (left == 0) return distance(vertices[at], to)
            val key = (at shl n) + left
            if (memo[key] >= 0.0) return memo[key]
            var length = Double.POSITIVE_INFINITY
            for (i in foxes.indices) {
                val bit = 1 shl i
                if (left and bit == 0) continue
                val via = costs[at][i] + best(i, left xor bit)
                if (via < length) {
                    length = via
                    choice[key] = i
                }
            }
            memo[key] = length
            return length
        }
        var left = (1 shl n) - 1
        var at = n
        best(at, left)
        return List(n) {
            at = choice[(at shl n) + left]
            left = left xor (1 shl at)
            foxes[at]
        }
    }
}
