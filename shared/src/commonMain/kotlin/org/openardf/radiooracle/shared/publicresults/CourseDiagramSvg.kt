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

package org.openardf.radiooracle.shared.publicresults

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.event.PrescribedCourseGeometry
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.cos
import kotlin.math.max

/** Browser-native 2D course renderer shared by every public-results publisher. */
object CourseDiagramSvg {
    private const val WIDTH = 1000.0
    private const val HEIGHT = 720.0
    private const val LEFT = 90.0
    private const val TOP = 138.0
    private const val RIGHT = 150.0
    // Reserve a full symbol diameter above the legend for the southernmost station.
    private const val BOTTOM = 114.0

    fun render(
        title: String, courseInfo: ProtectedCourseInfo, prescribed: PrescribedCourseGeometry? = null,
        fastLegs: Set<Int> = emptySet(), controlLabels: Map<String, String> = emptyMap(),
        routeLegend: String = "Route"
    ): String {
        // Keep a single polyline per leg so a bend does not shift the Sprint loop boundary.
        val lines = when {
            prescribed == null -> listOf(courseInfo.route.map { GeoPoint(it.latitude, it.longitude) })
            prescribed.sampledLegs.isNotEmpty() -> prescribed.sampledLegs.map { path ->
                path.map { GeoPoint(it.latitude, it.longitude) }
            }
            else -> prescribed.legs.map { (a, b) -> listOf(GeoPoint(a.latitude, a.longitude), GeoPoint(b.latitude, b.longitude)) }
        }
        val markers = prescribed?.markers ?: courseInfo.courseObjects
        val controls = if (prescribed == null) courseInfo.controlPoints else emptyList()
        val geoPoints = buildList {
            lines.forEach { addAll(it) }
            controls.forEach { add(GeoPoint(it.latitude, it.longitude)) }
            markers.forEach { add(GeoPoint(it.latitude, it.longitude)) }
        }
        require(geoPoints.isNotEmpty()) {
            "The protected course does not contain route or control coordinates."
        }

        val centerLatitude = geoPoints.map(GeoPoint::latitude).average()
        val longitudeScale = cos(Math.toRadians(centerLatitude)).coerceAtLeast(0.01)
        val projected = geoPoints.map {
            ProjectedPoint(it.longitude * longitudeScale, -it.latitude)
        }
        val minX = projected.minOf(ProjectedPoint::x)
        val maxX = projected.maxOf(ProjectedPoint::x)
        val minY = projected.minOf(ProjectedPoint::y)
        val maxY = projected.maxOf(ProjectedPoint::y)
        val sourceWidth = max(maxX - minX, 0.00001)
        val sourceHeight = max(maxY - minY, 0.00001)
        val scale = minOf(
            (WIDTH - LEFT - RIGHT) / sourceWidth,
            (HEIGHT - TOP - BOTTOM) / sourceHeight
        )
        val usedWidth = sourceWidth * scale
        val usedHeight = sourceHeight * scale
        val offsetX = LEFT + ((WIDTH - LEFT - RIGHT) - usedWidth) / 2.0
        val offsetY = TOP + ((HEIGHT - TOP - BOTTOM) - usedHeight) / 2.0

        fun point(latitude: Double, longitude: Double): ProjectedPoint =
            ProjectedPoint(
                x = offsetX + (longitude * longitudeScale - minX) * scale,
                y = offsetY + (-latitude - minY) * scale
            )

        return buildString {
            append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 720" role="img" aria-labelledby="title description">""")
            append("<title id=\"title\">${xml(title)}</title>")
            append("<desc id=\"description\">Two-dimensional course route and control diagram.</desc>")
            append("""<rect width="1000" height="720" fill="#f8fafc"/>""")
            append("""<rect x="24" y="24" width="952" height="672" rx="12" fill="#fff" stroke="#cbd5e1" stroke-width="2"/>""")
            append("""<text x="52" y="62" font-family="Arial,sans-serif" font-size="26" font-weight="700" fill="#111827">${xml(title)}</text>""")

            // Projected latitude increases upwards, so the arrow denotes geographic north.
            append("""<g aria-label="True north" fill="#334155"><path d="M935 55l-12 39 12-7 12 7z"/><text x="925" y="49" font-size="22">N</text></g>""")
            val metrics = listOfNotNull(courseInfo.lengthMeters?.let { "${it / 1000.0} km" },
                courseInfo.climbMeters?.let { "$it m climb" }).joinToString(" · ")
            append("""<text x="52" y="92" font-size="19" fill="#475569">$metrics</text>""")
            lines.filter { it.size >= 2 }.forEachIndexed { index, line ->
                val routePoints = line.joinToString(" ") {
                    val routePoint = point(it.latitude, it.longitude)
                    "${routePoint.x.svg()},${routePoint.y.svg()}"
                }
                val style = if (index in fastLegs) """stroke="#2455a4" stroke-dasharray="12 6" """ else """stroke="#7c3aed" """
                append("""<polyline points="$routePoints" fill="none" ${style}stroke-width="5" stroke-linecap="round" stroke-linejoin="round" opacity=".76"/>""")
            }

            // A station may appear in either collection. Objects take precedence when both exist.
            val marked = markers.mapTo(mutableSetOf()) { it.id }
            val symbols = buildList {
                controls.filterNot { it.controlId in marked }.forEachIndexed { index, control ->
                    val type = when (control.type) {
                        ControlPointType.BEACON -> ProtectedCourseObjectType.BEACON
                        ControlPointType.SEPARATOR -> ProtectedCourseObjectType.SPECTATOR
                        else -> ProtectedCourseObjectType.CONTROL
                    }
                    val label = controlLabels[control.controlId] ?: control.label
                    add(Symbol(point(control.latitude, control.longitude), type, label.ifBlank { (index + 1).toString() }))
                }
                for (obj in markers) {
                    if (obj.type != ProtectedCourseObjectType.WAYPOINT) {
                        val label = if (obj.type == ProtectedCourseObjectType.CONTROL) controlLabels[obj.id] else null
                        add(Symbol(point(obj.latitude, obj.longitude), obj.type, label ?: obj.label))
                    }
                }
            }
            appendSymbols(symbols)

            append("""<g transform="translate(54 666)" font-family="Arial,sans-serif" font-size="15" fill="#475569">""")
            if (lines.any { it.size > 1 }) append("""<line x1="0" y1="-5" x2="44" y2="-5" stroke="#7c3aed" stroke-width="5"/><text x="54" y="0">${xml(routeLegend)}</text>""")
            append("""<circle cx="232" cy="-5" r="10" fill="none" stroke="#d946ef" stroke-width="3"/><text x="250" y="0">Control</text>""")
            if (fastLegs.isNotEmpty()) {
                append("""<line x1="330" y1="-5" x2="374" y2="-5" stroke="#2455a4" stroke-width="5" stroke-dasharray="12 6"/><text x="384" y="0">Fast loop</text>""")
            }
            append("</g></svg>\n")
        }
    }

    private fun StringBuilder.appendStart(point: ProjectedPoint) {
        append(
            """<polygon points="${point.x.svg()},${(point.y - 24).svg()} ${(point.x - 22).svg()},${(point.y + 20).svg()} ${(point.x + 22).svg()},${(point.y + 20).svg()}" fill="#fff" stroke="#d946ef" stroke-width="6"/>"""
        )
    }

    private fun StringBuilder.appendFinish(point: ProjectedPoint) {
        append("""<circle cx="${point.x.svg()}" cy="${point.y.svg()}" r="24" fill="#fff" stroke="#d946ef" stroke-width="6"/>""")
        append("""<circle cx="${point.x.svg()}" cy="${point.y.svg()}" r="14" fill="none" stroke="#d946ef" stroke-width="5"/>""")
    }

    private fun StringBuilder.appendControl(point: ProjectedPoint) {
        append("""<circle class="course-control" cx="${point.x.svg()}" cy="${point.y.svg()}" r="22" fill="#fff" stroke="#d946ef" stroke-width="6"/>""")
    }

    private fun StringBuilder.appendWaypoint(point: ProjectedPoint) {
        append("""<rect x="${(point.x - 14).svg()}" y="${(point.y - 14).svg()}" width="28" height="28" fill="#fff" stroke="#0f766e" stroke-width="5"/>""")
    }

    private data class Symbol(val point: ProjectedPoint, val type: ProtectedCourseObjectType, val label: String)

    // Use SVG coordinates throughout. Android cannot measure text with desktop AWT, and the
    // browser may substitute fonts. Reserve a little extra room for the white text halo.
    private data class Box(val x: Double, val y: Double, val halfWidth: Double, val halfHeight: Double) {
        fun intersects(other: Box) = abs(x - other.x) < halfWidth + other.halfWidth &&
            abs(y - other.y) < halfHeight + other.halfHeight
    }

    private fun StringBuilder.appendSymbols(symbols: List<Symbol>) {
        val font = when {
            symbols.size > 30 -> 18
            symbols.size > 14 -> 21
            else -> 24
        }
        val reserved = symbols.map { symbol ->
            val p = symbol.point
            val clearance = symbols.filterNot { it === symbol }.minOfOrNull {
                hypot(it.point.x - p.x, it.point.y - p.y)
            } ?: 60.0
            val radius = (clearance * 0.42).coerceIn(6.0, if (font == 24) 23.0 else 13.0)
            Box(p.x, p.y, radius, radius)
        }.toMutableList()
        val text = StringBuilder()
        symbols.forEachIndexed { index, symbol ->
            // The same Sprint beacon can serve as the spectator first. Keep both visit labels
            // on its single marker without exposing the stored station alias.
            val label = when (symbol.type) {
                ProtectedCourseObjectType.BEACON -> if (symbol.label == "Sp, B") symbol.label else "B"
                ProtectedCourseObjectType.SPECTATOR -> "Sp"
                else -> symbol.label
            }
            if (label.isBlank()) return@forEachIndexed
            val anchor = reserved[index]
            val box = placeLabel(anchor, label, font, reserved)
            reserved += box
            val x = anchor.x.coerceIn(box.x - box.halfWidth, box.x + box.halfWidth)
            val y = anchor.y.coerceIn(box.y - box.halfHeight, box.y + box.halfHeight)
            // Offset labels on dense courses get a thin leader. Keep the actual locations fixed.
            if (hypot(x - anchor.x, y - anchor.y) > anchor.halfWidth + 6) {
                append("""<path d="M${anchor.x.svg()} ${anchor.y.svg()} L${x.svg()} ${y.svg()}" stroke="#9077a8" stroke-width="1.5"/>""")
            }
            text.append("""<text class="course-label" x="${box.x.svg()}" y="${(box.y + font * 0.34).svg()}" text-anchor="middle" font-family="Arial,sans-serif" font-size="$font" font-weight="700" fill="#581c87" paint-order="stroke" stroke="#fff" stroke-width="4">${xml(label)}</text>""")
        }
        symbols.forEachIndexed { index, symbol ->
            val p = symbol.point
            append("""<g transform="translate(${p.x.svg()} ${p.y.svg()}) scale(${(reserved[index].halfWidth / 25).svg()})">""")
            val origin = ProjectedPoint(0.0, 0.0)
            when (symbol.type) {
                ProtectedCourseObjectType.START -> appendStart(origin)
                ProtectedCourseObjectType.FINISH -> appendFinish(origin)
                ProtectedCourseObjectType.CONTROL, ProtectedCourseObjectType.BEACON -> appendControl(origin)
                ProtectedCourseObjectType.SPECTATOR, ProtectedCourseObjectType.WAYPOINT -> appendWaypoint(origin)
            }
            append("</g>")
        }
        append(text)
    }

    private fun placeLabel(anchor: Box, label: String, font: Int, reserved: List<Box>): Box {
        val width = minOf(450.0, 4.0 + font * label.sumOf {
            when {
                it.isDigit() -> 0.30
                it in " ,()" -> 0.18
                else -> 0.43
            }
        })
        val height = font * 0.62 + 2
        fun candidate(x: Double, y: Double) = Box(x.coerceIn(34 + width, WIDTH - 34 - width),
            y.coerceIn(102 + height, HEIGHT - 74 - height), width, height)
        // Expand a rectangle around the station, checking the closest offsets first.
        for (extra in 0..600 step 10) {
            val dx = anchor.halfWidth + width + 2 + extra
            val dy = anchor.halfHeight + height + 2 + extra
            for (shift in 0..extra + 20 step 10) {
                for (sign in listOf(-1, 1)) {
                    val offset = shift * sign
                    for (box in listOf(candidate(anchor.x + dx, anchor.y + offset),
                        candidate(anchor.x - dx, anchor.y + offset), candidate(anchor.x + offset, anchor.y - dy),
                        candidate(anchor.x + offset, anchor.y + dy))) {
                        if (reserved.none { it.intersects(box) }) return box
                    }
                    if (shift == 0) break
                }
            }
        }
        return candidate(anchor.x + width, anchor.y)
    }

    private fun Double.svg(): String = "%.2f".format(java.util.Locale.US, this)

    private fun xml(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private data class GeoPoint(val latitude: Double, val longitude: Double)
    private data class ProjectedPoint(val x: Double, val y: Double)
}
