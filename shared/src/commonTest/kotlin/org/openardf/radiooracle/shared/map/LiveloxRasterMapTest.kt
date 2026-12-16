package org.openardf.radiooracle.shared.map

import org.openardf.radiooracle.shared.files.LiveloxStation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveloxRasterMapTest {
    // On zone 17's central meridian, easting is the false origin. Independently integrate
    // the WGS84 meridian radius of curvature from 0° to 39° and multiply by 0.9996 for northing.
    private val checkpoint = LiveloxStation("31", "Fox 1", 39.0, -81.0)
    private val northing = 4316776.58321

    @Test
    fun worldCoordinatesReferToPixelCenters() {
        val map = LiveloxRasterMap.fromWorldFile(100, 100, 32617, 10000, "2\n0\n0\n-2\n499980\n${northing + 20}")
        val marker = map.locate(checkpoint)
        assertEquals(10.5, marker.pixel.x, 0.001)
        assertEquals(10.5, marker.pixel.y, 0.001)
        assertTrue(marker.onMap)
        assertEquals(2.0, map.metersPerColumn)
        assertEquals(2.0, map.metersPerRow)
        assertFalse(map.locate(checkpoint.copy(longitude = -80.99)).onMap)
    }

    @Test
    fun rotatedWorldFileUsesBothOffDiagonalCoefficients() {
        // The checkpoint is at column 2, row 3 in this affine image.
        val rotated = LiveloxRasterMap.fromWorldFile(30, 30, 32617, 10000, "2\n1\n2\n-2\n499990\n${northing + 4}")
        val marker = rotated.locate(checkpoint)
        assertEquals(2.5, marker.pixel.x, 0.001)
        assertEquals(3.5, marker.pixel.y, 0.001)
        assertTrue(marker.onMap)
    }

    @Test
    fun reversedGridOrUnsupportedCrsFailsBeforeReview() {
        assertFailsWith<IllegalArgumentException> {
            LiveloxRasterMap.fromWorldFile(30, 30, 4326, 10000, "1\n0\n0\n-1\n500000\n1000")
        }
        assertFailsWith<IllegalArgumentException> {
            LiveloxRasterMap.fromWorldFile(30, 30, 32617, 10000, "1\n0\n0\n-1\n4000000\n500000")
        }
        assertFailsWith<IllegalArgumentException> {
            LiveloxRasterMap.fromWorldFile(30, 30, 32617, 10000, "1\n1\n2\n2\n500000\n1000")
        }
        assertFailsWith<IllegalArgumentException> {
            LiveloxRasterMap.fromWorldFile(30, 30, 32617, 10000, "1\n0\n0\nNaN\n500000\n1000")
        }
    }

    @Test
    fun wrongZoneOrHemisphereCannotPassMapCheck() {
        val map = LiveloxRasterMap.fromWorldFile(100, 100, 32616, 10000, "2\n0\n0\n-2\n499980\n${northing + 20}")
        assertFalse(map.locate(checkpoint).onMap)
        assertFailsWith<IllegalArgumentException> { map.locate(checkpoint.copy(latitude = -39.0)) }
        val south = LiveloxRasterMap.fromWorldFile(
            100, 100, 32717, 10000, "2\n0\n0\n-2\n499980\n${10_000_000 - northing + 20}"
        )
        val marker = south.locate(checkpoint.copy(latitude = -39.0))
        assertTrue(marker.onMap)
        assertEquals(10.5, marker.pixel.y, 0.001)
    }
}
