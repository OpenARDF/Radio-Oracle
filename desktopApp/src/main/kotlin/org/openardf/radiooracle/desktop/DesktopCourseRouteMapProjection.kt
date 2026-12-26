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

package org.openardf.radiooracle.desktop

import org.openardf.radiooracle.shared.event.PrescribedCourseGeometry
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectType
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Mandatory points and imported Phantom bends shape the route, but have no 2D marker or label. */
internal fun DesktopCourseRouteMap.pointsForDrawing(): List<DesktopCourseRouteMapPoint> =
    points.filter { it.type != DesktopCourseRouteMapPointType.Waypoint }

/** Screen, raster and PDF renderers share one geometry source, retaining repeated visits. */
internal fun DesktopCourseRouteMap.routeLinesForDrawing(): List<DesktopCourseRouteMapLine> {
    val storedLines = lineStrings.filter { it.points.size >= 2 }
    if (storedLines.isNotEmpty()) return storedLines
    val byLabel = points.associateBy { it.label }
    val stops = routePointIndexes.mapNotNull { points.getOrNull(it) }.takeIf { it.size >= 2 }
        ?: routeLabels.mapNotNull { byLabel[it] }
    if (stops.size < 2) return emptyList()
    return listOf(DesktopCourseRouteMapLine(
        label = "",
        points = stops.map { DesktopCourseRouteMapLinePoint(it.xFraction, it.yFraction) },
        dashed = false
    ))
}

internal data class DesktopCourseRouteMapSourcePoint(
    val label: String,
    val point: CourseGeoPoint,
    val type: DesktopCourseRouteMapPointType
)

internal data class DesktopCourseProjectedRouteMapPoint(
    val source: DesktopCourseRouteMapSourcePoint,
    val xMeters: Double,
    val yMeters: Double
)

internal data class DesktopCourseRouteMapBounds(
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double
) {
    val xRange: Double = max(0.001, maxX - minX)
    val yRange: Double = max(0.001, maxY - minY)

    fun xFraction(xMeters: Double): Double =
        (xMeters - minX) / xRange

    fun yFraction(yMeters: Double): Double =
        (maxY - yMeters) / yRange
}

/** Project shared visit geometry once, so a missing location never joins two unrelated legs. */
internal fun PrescribedCourseGeometry.routeMap(title: String, declination: Double? = null,
                                              expiredModel: Boolean = false): DesktopCourseRouteMap? {
    val locations = stops.filterNotNull()
    if (locations.isEmpty()) return null
    val sources = locations.map { stop ->
        val type = when (stop.type) {
            ProtectedCourseObjectType.START -> DesktopCourseRouteMapPointType.Start
            ProtectedCourseObjectType.FINISH -> DesktopCourseRouteMapPointType.Finish
            ProtectedCourseObjectType.WAYPOINT -> DesktopCourseRouteMapPointType.Waypoint
            else -> DesktopCourseRouteMapPointType.Control
        }
        DesktopCourseRouteMapSourcePoint(stop.label, CourseGeoPoint(stop.latitude, stop.longitude), type)
    }
    // Project terrain bends and markers together so long detours stay inside the PNG bounds.
    val samples = sampledLegs.flatten().map {
        DesktopCourseRouteMapSourcePoint("", CourseGeoPoint(it.latitude, it.longitude), DesktopCourseRouteMapPointType.Waypoint)
    }
    val projected = DesktopCourseRouteMapProjection.project(sources + samples, declination)
    val bounds = DesktopCourseRouteMapProjection.bounds(projected)
    val byId = locations.map { it.id }.zip(projected).toMap()
    fun vertex(p: DesktopCourseProjectedRouteMapPoint) =
        DesktopCourseRouteMapLinePoint(bounds.xFraction(p.xMeters), bounds.yFraction(p.yMeters))
    val bends = projected.drop(sources.size).iterator()
    return DesktopCourseRouteMap(title, markers.map { marker ->
        val point = vertex(byId.getValue(marker.id))
        DesktopCourseRouteMapPoint(marker.label, point.xFraction, point.yFraction, byId.getValue(marker.id).source.type)
    }, routeLabels = if (legs.isEmpty()) emptyList() else locations.filter { it.type != ProtectedCourseObjectType.WAYPOINT }.map { it.label },
        // Use the same Sprint loop boundary as the shared public SVG.
        lineStrings = legs.mapIndexed { i, (from, to) ->
            val path = sampledLegs.getOrNull(i)?.map { vertex(bends.next()) }
                ?: listOf(vertex(byId.getValue(from.id)), vertex(byId.getValue(to.id)))
            DesktopCourseRouteMapLine("", path, dashed = i in fastLegs)
        },
        xRangeMeters = bounds.xRange, yRangeMeters = bounds.yRange, magneticDeclinationDegrees = declination,
        magneticDeclinationUsesExpiredModel = expiredModel)
}

internal object DesktopCourseRouteMapProjection {
    fun project(
        sourcePoints: List<DesktopCourseRouteMapSourcePoint>,
        magneticDeclinationDegrees: Double?
    ): List<DesktopCourseProjectedRouteMapPoint> {
        if (sourcePoints.isEmpty()) {
            return emptyList()
        }
        val centerLatitude = sourcePoints.map { it.point.latitude }.average()
        val centerLongitude = sourcePoints.map { it.point.longitude }.average()
        val latitudeMetersPerDegree = 111_320.0
        val longitudeMetersPerDegree = latitudeMetersPerDegree * max(0.000001, cos(Math.toRadians(centerLatitude)))
        val angleRadians = Math.toRadians(magneticDeclinationDegrees ?: 0.0)
        val cosAngle = cos(angleRadians)
        val sinAngle = sin(angleRadians)
        return sourcePoints.map { source ->
            val eastMeters = (source.point.longitude - centerLongitude) * longitudeMetersPerDegree
            val northMeters = (source.point.latitude - centerLatitude) * latitudeMetersPerDegree
            DesktopCourseProjectedRouteMapPoint(
                source = source,
                xMeters = eastMeters * cosAngle - northMeters * sinAngle,
                yMeters = eastMeters * sinAngle + northMeters * cosAngle
            )
        }
    }

    fun bounds(projectedPoints: List<DesktopCourseProjectedRouteMapPoint>): DesktopCourseRouteMapBounds =
        DesktopCourseRouteMapBounds(
            minX = projectedPoints.minOf { it.xMeters },
            maxX = projectedPoints.maxOf { it.xMeters },
            minY = projectedPoints.minOf { it.yMeters },
            maxY = projectedPoints.maxOf { it.yMeters }
        )
}
