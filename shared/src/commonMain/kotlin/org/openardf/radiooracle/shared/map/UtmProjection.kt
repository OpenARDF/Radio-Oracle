package org.openardf.radiooracle.shared.map

import kotlin.math.*

data class ProjectedPoint(val x: Double, val y: Double)

/** WGS84 Transverse Mercator projection shared by Mapper overlays and georeferenced rasters. */
object UtmProjection {
    fun project(latitude: Double, longitude: Double, zone: Int, north: Boolean): ProjectedPoint {
        require(latitude in -80.0..84.0) { "UTM projection supports latitudes from 80 S to 84 N." }
        val a = 6378137.0
        val f = 1.0 / 298.257223563
        val k0 = 0.9996
        val e2 = f * (2.0 - f)
        val ep2 = e2 / (1.0 - e2)
        val lat = Math.toRadians(latitude)
        val lon = Math.toRadians(longitude)
        val lonOrigin = Math.toRadians((zone - 1) * 6 - 180 + 3.0)
        val n = a / sqrt(1.0 - e2 * sin(lat).pow(2.0))
        val t = tan(lat).pow(2.0)
        val c = ep2 * cos(lat).pow(2.0)
        val aa = cos(lat) * (lon - lonOrigin)
        val m = a * (
            (1.0 - e2 / 4.0 - 3.0 * e2.pow(2.0) / 64.0 - 5.0 * e2.pow(3.0) / 256.0) * lat -
                (3.0 * e2 / 8.0 + 3.0 * e2.pow(2.0) / 32.0 + 45.0 * e2.pow(3.0) / 1024.0) * sin(2.0 * lat) +
                (15.0 * e2.pow(2.0) / 256.0 + 45.0 * e2.pow(3.0) / 1024.0) * sin(4.0 * lat) -
                (35.0 * e2.pow(3.0) / 3072.0) * sin(6.0 * lat)
            )
        val easting = k0 * n * (
            aa + (1.0 - t + c) * aa.pow(3.0) / 6.0 +
                (5.0 - 18.0 * t + t.pow(2.0) + 72.0 * c - 58.0 * ep2) * aa.pow(5.0) / 120.0
            ) + 500_000.0
        var northing = k0 * (
            m + n * tan(lat) * (
                aa.pow(2.0) / 2.0 +
                    (5.0 - t + 9.0 * c + 4.0 * c.pow(2.0)) * aa.pow(4.0) / 24.0 +
                    (61.0 - 58.0 * t + t.pow(2.0) + 600.0 * c - 330.0 * ep2) * aa.pow(6.0) / 720.0
                )
            )
        if (!north && latitude <= 0.0) {
            northing += 10_000_000.0
        }
        return ProjectedPoint(easting, northing)
    }
}
