/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.files.IOF_COURSE_DATA_SOURCE_PREFIX
import kotlin.math.*

/** Horizontal distance along the saved route, matching Course Analyzer even on steep terrain. */
fun courseDistanceMeters(lat: Double, lon: Double, nextLat: Double, nextLon: Double): Double {
    val dLat = sin(Math.toRadians(nextLat - lat) / 2)
    val dLon = sin(Math.toRadians(nextLon - lon) / 2)
    val a = dLat * dLat + cos(Math.toRadians(lat)) * cos(Math.toRadians(nextLat)) * dLon * dLon
    return 6_371_000.0 * 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

/** CourseData records every positioned object in XML order, even when no route is prescribed.
 * Course Analyzer records a sample count when replacing that inventory with a measured route.
 * Native radio imports may lack randomOrder flags, so also check the effective discipline. */
internal fun ProtectedCourseInfo.isIofInventory(category: EventCategoryData, race: EventRace): Boolean =
    sourceName.startsWith(IOF_COURSE_DATA_SOURCE_PREFIX) && sampledPointCount == 0 && appliedBindings == null &&
        (category.category.effectiveRaceType(race) != RaceType.ORIENTEERING ||
            category.category.format == CourseFormat.SCORE_O || category.controlPoints.any { it.randomOrder })

/** Strip only unmeasured inventory paths from the output copy. Keep the locations for maps,
 * the supplied course statistics and the distinction between excluded and unavailable profiles. */
fun EventRaceData.resultCourses(courses: Map<String, ProtectedCourseInfo>): Map<String, ProtectedCourseInfo> {
    if (courses.isEmpty()) return courses
    val byId = (courseMappings + categories).associateBy { it.category.id }
    return courses.mapValues { (id, info) ->
        val category = byId[id]
        if (category != null && info.isIofInventory(category, race)) info.copy(route = emptyList()) else info
    }
}

/** Public projection of explicitly selected geometry. Never send route coordinates or DEM provenance. */
class CourseElevationProfile private constructor(
    val distance: Int, val low: Int, val high: Int, val points: List<Point>
) {
    // Both SVG and PDF render the same normalized trace, with height measured from the bottom.
    data class Point(val x: Double, val y: Double)

    companion object {
        const val UNAVAILABLE = "Elevation profile unavailable"
        fun from(course: ProtectedCourseInfo): CourseElevationProfile? {
            val route = course.route
            // Missing samples do not mean sea level. In particular never interpolate a
            // straight line over missing terrain, or infer a route from unordered foxes.
            // Reject out-of-range terrain before scaling the axes.
            if (route.size < 2 || route.any { it.elevationMeters == null || it.elevationMeters !in -12_000.0..12_000.0 ||
                    it.latitude !in -90.0..90.0 || it.longitude !in -180.0..180.0 }) return null
            val distances = DoubleArray(route.size)
            for (i in 1 until route.size) {
                val a = route[i - 1]
                val b = route[i]
                distances[i] = distances[i - 1] + courseDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
            }
            val total = distances.last()
            if (total < 0.5) return null
            val minimum = floor(route.minOf { requireNotNull(it.elevationMeters) }).toInt()
            val maximum = ceil(route.maxOf { requireNotNull(it.elevationMeters) }).toInt()
            val low = if (maximum == minimum) minimum - 1 else minimum
            val high = if (maximum == minimum) maximum + 1 else maximum
            // Keep the first, last and extremes in each horizontal pixel, in travel order.
            val points = mutableListOf<Point>()
            var start = 0
            while (start < route.size) {
                val bucket = (distances[start] / total * 540).toInt()
                var end = start
                var min = start
                var max = start
                while (end + 1 < route.size && (distances[end + 1] / total * 540).toInt() == bucket) {
                    end++
                    if (route[end].elevationMeters!! < route[min].elevationMeters!!) min = end
                    if (route[end].elevationMeters!! > route[max].elevationMeters!!) max = end
                }
                for (i in sortedSetOf(start, min, max, end)) {
                    points += Point(distances[i] / total, (route[i].elevationMeters!! - low) / (high.toDouble() - low))
                }
                start = end + 1
            }
            return CourseElevationProfile(total.roundToInt(), low, high, points)
        }
    }
}
