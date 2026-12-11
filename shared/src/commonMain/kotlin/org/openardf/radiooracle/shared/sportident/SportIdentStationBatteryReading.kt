package org.openardf.radiooracle.shared.sportident

import java.util.Locale

enum class StationVoltageNotice { LOW, INTERMEDIATE, EARLIER_LOW, NONE }
enum class StationVoltageSource { CACHED, REFRESHED, UNCONFIRMED, POST_SYNC }

/** A voltage observation, not an estimate of remaining capacity or battery life. */
class SportIdentStationBatteryReading private constructor(
    val volts: Double?,
    val source: StationVoltageSource,
    val notice: StationVoltageNotice
) {
    fun formattedVolts(locale: Locale): String? = volts?.let { String.format(locale, "%.2f V", it) }

    companion object {
        // Config+ bands for classic BS7/8/9 stations, not SIACs or rechargeable BS11 units.
        private const val LOW = 3.00
        private const val INTERMEDIATE = 3.20
        // SDK GetSystemData refresh list. The USB BSM8 and older model codes
        // can display a warning without being sent an unsolicited beep.
        private val refreshModels = setOf(
            0x8188, 0x8190, 0x8197, 0x8198, 0x819E, 0x9197, 0x919F, 0x9597, 0xB197
        )
        private val classicModels = refreshModels + setOf(0x8117, 0x8118, 0x8187, 0x9198, 0xB198, 0xB897)

        // The SDK treats this band as ambiguous on the first read only. A real
        // low battery can still return the same value after the beep.
        internal fun needsRefresh(info: SportIdentStationInfo): Boolean =
            info.batteryVoltageSource == StationVoltageSource.CACHED &&
                info.modelId in refreshModels && info.batteryVoltage?.let { it in 2.99..3.01 } == true

        fun inspected(info: SportIdentStationInfo): SportIdentStationBatteryReading =
            if (needsRefresh(info)) reading(info, null, StationVoltageSource.UNCONFIRMED)
            else reading(info, info.batteryVoltage, info.batteryVoltageSource)

        // The caller's sync result pairs the pre-write settings and serial-checked post-beep read.
        // A missing new value must not be silently replaced with the cached value.
        fun afterSync(info: SportIdentStationInfo, volts: Double?, lastInspection: SportIdentStationInfo? = null) =
            reading(info, volts, StationVoltageSource.POST_SYNC,
                earlierLow = inspected(info).notice == StationVoltageNotice.LOW ||
                    (lastInspection?.serialNumber == info.serialNumber && inspected(lastInspection).notice == StationVoltageNotice.LOW)
            )

        private fun reading(
            info: SportIdentStationInfo,
            value: Double?,
            source: StationVoltageSource,
            earlierLow: Boolean = false
        ): SportIdentStationBatteryReading {
            val volts = value?.takeIf { it.isFinite() && it > 0 }
            val notice = when {
                info.modelId !in classicModels -> StationVoltageNotice.NONE
                volts != null && volts < LOW -> StationVoltageNotice.LOW
                earlierLow -> StationVoltageNotice.EARLIER_LOW
                volts != null && volts < INTERMEDIATE -> StationVoltageNotice.INTERMEDIATE
                else -> StationVoltageNotice.NONE
            }
            return SportIdentStationBatteryReading(volts, source, notice)
        }
    }
}
