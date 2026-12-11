package org.openardf.radiooracle.shared.sportident

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SportIdentStationBatteryReadingTest {
    private val target = SportIdentStationInfo(serialNumber = 575853, extendedMode = true, modelId = 0x819E)

    @Test fun distinguishesAmbiguousCachedValuesFromActualLowReadbacks() {
        fun cached(v: Double?) = SportIdentStationBatteryReading.inspected(target.copy(batteryVoltage = v))
        assertEquals(StationVoltageNotice.LOW, cached(2.98).notice)
        assertEquals("2.98 V", cached(2.98).formattedVolts(Locale.US))
        for (value in listOf(2.99, 3.00, 3.01)) {
            assertEquals(StationVoltageSource.UNCONFIRMED, cached(value).source)
            assertNull(cached(value).volts)
            assertEquals(StationVoltageNotice.NONE, cached(value).notice)
        }
        assertEquals(StationVoltageNotice.INTERMEDIATE, cached(3.02).notice)
        assertEquals(StationVoltageNotice.INTERMEDIATE, cached(3.19).notice)
        assertEquals(StationVoltageNotice.NONE, cached(3.2).notice)
        for (invalid in listOf(null, 0.0, Double.NaN)) {
            assertNull(cached(invalid).volts)
            assertEquals(StationVoltageNotice.NONE, cached(invalid).notice)
        }
        assertEquals(StationVoltageNotice.NONE, SportIdentStationBatteryReading.inspected(
            target.copy(modelId = 0x9D9A, batteryVoltage = 2.9)
        ).notice)
    }

    @Test fun keepsConflictingReadingsDistinctAndDoesNotCarryWarningsBetweenStations() {
        val cached = target.copy(batteryVoltage = 2.99)
        assertEquals(StationVoltageNotice.NONE, SportIdentStationBatteryReading.afterSync(cached, 3.40, cached).notice)
        val low = cached.copy(batteryVoltageSource = StationVoltageSource.REFRESHED)
        val rebound = SportIdentStationBatteryReading.afterSync(low, 3.40)
        assertEquals(3.40, rebound.volts)
        assertEquals(StationVoltageSource.POST_SYNC, rebound.source)
        assertEquals(StationVoltageNotice.EARLIER_LOW, rebound.notice)
        assertEquals(StationVoltageNotice.EARLIER_LOW, SportIdentStationBatteryReading.afterSync(target, 3.40, low).notice)
        assertEquals(StationVoltageNotice.NONE, SportIdentStationBatteryReading.afterSync(target, 3.40, low.copy(serialNumber = 2)).notice)
        assertEquals(StationVoltageNotice.LOW, SportIdentStationBatteryReading.afterSync(low, 2.95).notice)
        val missed = SportIdentStationBatteryReading.afterSync(low, null)
        assertNull(missed.volts)
        assertEquals(StationVoltageNotice.EARLIER_LOW, missed.notice)
    }
}
