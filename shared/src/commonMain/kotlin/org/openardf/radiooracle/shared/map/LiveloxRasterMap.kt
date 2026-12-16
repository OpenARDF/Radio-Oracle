package org.openardf.radiooracle.shared.map

import org.openardf.radiooracle.shared.files.LiveloxStation
import kotlin.math.abs
import kotlin.math.hypot

/** Pixel coordinates use the raster's outside edges as the origin for drawing and coverage checks. */
data class RasterPixel(val x: Double, val y: Double)

data class LiveloxMapMarker(val station: LiveloxStation, val pixel: RasterPixel, val onMap: Boolean)

class LiveloxRasterMap private constructor(
    val width: Int,
    val height: Int,
    val epsg: Int,
    val scale: Int,
    private val columnX: Double,
    private val columnY: Double,
    private val rowX: Double,
    private val rowY: Double,
    private val firstCenterX: Double,
    private val firstCenterY: Double
) {
    val metersPerColumn: Double get() = hypot(columnX, columnY)
    val metersPerRow: Double get() = hypot(rowX, rowY)

    fun locate(station: LiveloxStation): LiveloxMapMarker {
        val north = epsg < 32700
        require(if (north) station.latitude >= 0 else station.latitude <= 0) {
            "${station.label} (${station.code}) is in the opposite hemisphere from EPSG:$epsg."
        }
        val p = UtmProjection.project(station.latitude, station.longitude, epsg % 100, north)
        val east = p.x - firstCenterX
        val northing = p.y - firstCenterY
        val determinant = columnX * rowY - rowX * columnY
        // World-file offsets locate the first pixel's center. The visible raster extends half a pixel beyond it.
        val x = (rowY * east - rowX * northing) / determinant + 0.5
        val y = (columnX * northing - columnY * east) / determinant + 0.5
        val pixel = RasterPixel(x, y)
        return LiveloxMapMarker(station, pixel, x in 0.0..width.toDouble() && y in 0.0..height.toDouble())
    }

    companion object {
        fun fromWorldFile(width: Int, height: Int, epsg: Int, scale: Int, contents: String): LiveloxRasterMap {
            require(width > 0 && height > 0) { "Map image dimensions must be positive." }
            require(epsg in 32601..32660 || epsg in 32701..32760) { "Enter a WGS84 UTM EPSG code (32601–32660 or 32701–32760)." }
            require(scale > 0) { "Enter the map scale denominator, such as 10000." }
            val values = contents.removePrefix("\uFEFF").trim().lines().map { it.trim().toDoubleOrNull() }
            require(values.size == 6 && values.all { it != null && it.isFinite() }) {
                "The world file must contain six finite numbers, one per line."
            }
            // The standard line order is A, D, B, E, C, F. Retain both rotation/shear terms.
            val (a, d, b, e) = values.map { requireNotNull(it) }
            val c = requireNotNull(values[4])
            val f = requireNotNull(values[5])
            val axisProduct = hypot(a, d) * hypot(b, e)
            require(axisProduct.isFinite() && axisProduct > 0 && abs(a * e - b * d) / axisProduct > 1e-10) {
                "The world file has a singular or nearly singular map transform."
            }
            val map = LiveloxRasterMap(width, height, epsg, scale, a, d, b, e, c, f)
            // Check all four edges, including rotated images, against the numeric UTM grid.
            for (x in listOf(-0.5, width - 0.5)) for (y in listOf(-0.5, height - 0.5)) {
                require(c + a * x + b * y in 0.0..1_000_000.0 && f + d * x + e * y in 0.0..10_000_000.0) {
                    "The world file places the image outside the UTM grid. Check its CRS and coordinate order."
                }
            }
            return map
        }
    }
}
