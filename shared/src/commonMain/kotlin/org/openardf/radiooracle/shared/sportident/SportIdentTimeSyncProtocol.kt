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

package org.openardf.radiooracle.shared.sportident

import java.time.LocalDateTime

data class SportIdentTimeSyncCommandStep(
    val label: String,
    val command: Byte,
    val payload: ByteArray
) {
    val frameBytes: ByteArray
        get() = SportIdentProtocol.buildExtendedMessage(command, payload)
}

/** Shared command catalog for the validated desktop and Android time-sync transaction. */
object SportIdentTimeSyncProtocol {
    val SET_STATION_TIME_COMMAND: Byte = 0xF6.toByte()
    val GET_STATION_TIME_COMMAND: Byte = 0xF7.toByte()
    val POWER_OFF_COMMAND: Byte = 0xF8.toByte()
    val APPLY_STATION_TIME_COMMAND: Byte = 0xF9.toByte()

    fun enterRemoteModeStep() = SportIdentTimeSyncCommandStep(
        label = "Enter remote/config mode",
        command = SportIdentProtocol.PROBE_COMMAND,
        payload = byteArrayOf(0x53)
    )

    fun selectDirectStationStep() = SportIdentTimeSyncCommandStep(
        label = "Select direct station mode",
        command = SportIdentProtocol.PROBE_COMMAND,
        payload = byteArrayOf(0x4D)
    )

    fun readSystemInfoStep() = SportIdentTimeSyncCommandStep(
        label = "Read long system information",
        command = SportIdentProtocol.GET_SYSTEM_INFO,
        payload = byteArrayOf(0x00, 0x80.toByte())
    )

    fun readCompatibleSystemInfoStep() = SportIdentTimeSyncCommandStep(
        label = "Read compatible system information",
        command = SportIdentProtocol.GET_SYSTEM_INFO,
        payload = byteArrayOf(0x00, 0x75)
    )

    fun readStationTimeStep(label: String) = SportIdentTimeSyncCommandStep(
        label = label,
        command = GET_STATION_TIME_COMMAND,
        payload = byteArrayOf()
    )

    // Start at zero to get the serial number and the last battery ADC word in the same reply.
    // Reading SYS_VAL is not evidence that the firmware performed a new conversion.
    fun readLastBatteryStep() = SportIdentTimeSyncCommandStep(
        label = "Read last station battery voltage",
        command = SportIdentProtocol.GET_SYSTEM_INFO,
        payload = byteArrayOf(0x00, 0x52)
    )

    fun readLastBatteryVoltage(
        expectedSerial: Int,
        sleepMillis: (Long) -> Unit,
        send: (SportIdentTimeSyncCommandStep) -> SportIdentFrame?
    ): Double? = readAfterBeep(expectedSerial, readLastBatteryStep(), sleepMillis, send)?.batteryVoltage

    /** Called only on the selected target after its clock was read. No time write or power change. */
    fun refreshInspectionBattery(
        info: SportIdentStationInfo,
        sleepMillis: (Long) -> Unit,
        relaySerial: Int? = null,
        directUsb: Boolean = false,
        send: (SportIdentTimeSyncCommandStep) -> SportIdentFrame?
    ): SportIdentStationInfo {
        // A relay can answer for a sleeping station. The SDK also excludes
        // a USB-powered BSM7, but not the same model attached via RS232.
        if (info.serialNumber == relaySerial || (directUsb && info.modelId == 0x9197)) return info
        if (!SportIdentStationBatteryReading.needsRefresh(info)) return info

        // Communication SDK 2.59 GetSystemData: one F9 01, then 83 00 80.
        // Never retry the beep or replace the inspected identity with the reread.
        val reply = try {
            send(beepStep())
        } catch (_: java.io.IOException) {
            null
        }
        val volts = if (reply?.command == APPLY_STATION_TIME_COMMAND && reply.crcValid == true) {
            readAfterBeep(info.serialNumber, readSystemInfoStep(), sleepMillis, send)
                ?.takeIf { it.modelId == info.modelId }?.batteryVoltage
        } else null
        return info.copy(
            batteryVoltage = volts,
            batteryVoltageSource = if (volts == null) StationVoltageSource.UNCONFIRMED else StationVoltageSource.REFRESHED
        )
    }

    private fun readAfterBeep(
        expectedSerial: Int,
        step: SportIdentTimeSyncCommandStep,
        sleepMillis: (Long) -> Unit,
        send: (SportIdentTimeSyncCommandStep) -> SportIdentFrame?
    ): SportIdentStationInfo? =
        try {
            // FW 656 NAKed a read 150 ms after the beep. Keep this delay after
            // the timing-sensitive F7; sync already supplied its own F9 01.
            sleepMillis(1_000L)
            send(step)
                ?.takeIf { it.crcValid == true && it.data.getOrNull(2) == 0.toByte() }
                ?.let(SportIdentStationInfoParser::fromSystemInfoFrame)
                ?.takeIf { it.serialNumber == expectedSerial }
        } catch (_: java.io.IOException) {
            // Optional diagnostics must not retry the write or discard a successful clock sync.
            null
        }

    fun writeStationTimeStep(sourceTime: LocalDateTime) = SportIdentTimeSyncCommandStep(
        label = "Write station time",
        command = SET_STATION_TIME_COMMAND,
        payload = SportIdentStationTimeCodec.encodePayload(sourceTime)
    )

    fun applyStationTimeStep() = beepStep().copy(label = "Apply station time write")

    private fun beepStep() = SportIdentTimeSyncCommandStep(
        label = "Beep for station battery measurement",
        command = APPLY_STATION_TIME_COMMAND,
        payload = byteArrayOf(0x01)
    )

    fun powerOffStep() = SportIdentTimeSyncCommandStep(
        label = "Put station to sleep",
        command = POWER_OFF_COMMAND,
        payload = byteArrayOf()
    )

    fun exitRemoteModeStep() = SportIdentTimeSyncCommandStep(
        label = "Exit remote/config mode",
        command = SportIdentProtocol.PROBE_COMMAND,
        payload = byteArrayOf(0x4D)
    )
}
