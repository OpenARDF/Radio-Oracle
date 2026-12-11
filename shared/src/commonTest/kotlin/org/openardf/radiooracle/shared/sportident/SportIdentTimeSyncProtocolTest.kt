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
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SportIdentTimeSyncProtocolTest {
    private val station = SportIdentStationInfo(42, true, modelId = 0x819E, batteryVoltage = 3.00)
    private val beep = SportIdentFrame(0xf9.toByte(), byteArrayOf(0, 1, 1), byteArrayOf(), extended = true, crcValid = true)

    private fun settings(word: Int, serial: Int = 42, model: Int = 0x819E, offset: Int = 0): SportIdentFrame {
        val data = ByteArray(3 + 0x80)
        data[2] = offset.toByte()
        data[6] = serial.toByte()
        data[3 + 0x0b] = (model ushr 8).toByte()
        data[3 + 0x0c] = model.toByte()
        data[3 + 0x50] = (word ushr 8).toByte()
        data[3 + 0x51] = word.toByte()
        return SportIdentFrame(SportIdentProtocol.GET_SYSTEM_INFO, data, byteArrayOf(), extended = true, crcValid = true)
    }

    @Test
    fun inspectionBeepsOnlyOnceForTheSdkBandAndRetainsValidLowRereads() {
        for (initial in listOf(2.99, 3.00, 3.01)) {
            val actions = mutableListOf<String>()
            val result = SportIdentTimeSyncProtocol.refreshInspectionBattery(
                station.copy(batteryVoltage = initial), { actions += "wait $it" }
            ) { step ->
                actions += (byteArrayOf(step.command) + step.payload).joinToString(" ") { "%02X".format(it) }
                if (step.command == beep.command) beep else settings(0x9983)
            }
            assertEquals(listOf("F9 01", "wait 1000", "83 00 80"), actions)
            assertEquals(StationVoltageSource.REFRESHED, result.batteryVoltageSource)
            assertEquals(2.99, result.batteryVoltage)
            assertEquals(StationVoltageNotice.LOW, SportIdentStationBatteryReading.inspected(result).notice)
            assertEquals(result, SportIdentTimeSyncProtocol.refreshInspectionBattery(result, {}) { error("duplicate beep") })
        }
    }

    @Test
    fun inspectionSkipsOrdinaryMissingAndUnsupportedReadings() {
        val unchanged = listOf(null, 2.98, 3.02, 3.40).map { station.copy(batteryVoltage = it) } +
            listOf(null, 0x9d9a, 0x9198).map { station.copy(modelId = it) }
        unchanged.forEach { info ->
            assertEquals(info, SportIdentTimeSyncProtocol.refreshInspectionBattery(info, { error("wait") }) { error("beep") })
        }
        val usb = station.copy(modelId = 0x9197)
        assertEquals(usb, SportIdentTimeSyncProtocol.refreshInspectionBattery(usb, {}, directUsb = true) { error("USB beep") })
    }

    @Test
    fun failedRefreshIsUnconfirmedInsteadOfUsingTheInitialWordOrAnotherStation() {
        fun unconfirmed(send: (SportIdentTimeSyncCommandStep) -> SportIdentFrame?) {
            val result = SportIdentTimeSyncProtocol.refreshInspectionBattery(station, {}, send = send)
            assertEquals(station.copy(batteryVoltage = null, batteryVoltageSource = StationVoltageSource.UNCONFIRMED), result)
            assertEquals(StationVoltageNotice.NONE, SportIdentStationBatteryReading.inspected(result).notice)
        }
        unconfirmed { null }
        unconfirmed { beep.copy(crcValid = false) }
        unconfirmed { throw java.io.IOException("beep failed") }
        unconfirmed { if (it.command == beep.command) beep else throw java.io.IOException("read failed") }
        for (reply in listOf(null, settings(0), settings(0xffff), settings(300, serial = 43), settings(300, model = 0x8198),
            settings(300, offset = 1), settings(300).copy(crcValid = false), settings(300).copy(data = ByteArray(8)))) {
            unconfirmed { if (it.command == beep.command) beep else reply }
        }
    }

    @Test
    fun lastBatteryReadAcceptsOnlyValidDataFromTheSyncedSerial() {
        fun voltage(word: Int = 0xa800, serial: Int = 42, offset: Int = 0, length: Int = 0x52, crc: Boolean = true) =
            SportIdentTimeSyncProtocol.readLastBatteryVoltage(42, { assertEquals(1_000L, it) }) { step ->
                assertEquals(SportIdentProtocol.GET_SYSTEM_INFO, step.command)
                assertContentEquals(byteArrayOf(0, 0x52), step.payload)
                val data = ByteArray(3 + 0x52)
                data[2] = offset.toByte()
                data[6] = serial.toByte()
                data[3 + 0x50] = (word ushr 8).toByte()
                data[3 + 0x51] = word.toByte()
                SportIdentFrame(step.command, data.copyOf(3 + length), byteArrayOf(), extended = true, crcValid = crc)
            }
        assertEquals(3.28, voltage())
        assertNull(voltage(serial = 43))
        assertNull(voltage(offset = 1))
        assertNull(voltage(length = 0x51))
        assertNull(voltage(crc = false))
        assertNull(voltage(word = 0))
        assertNull(voltage(word = 0xffff))
        assertNull(SportIdentTimeSyncProtocol.readLastBatteryVoltage(42, {}) { null })
        assertNull(SportIdentTimeSyncProtocol.readLastBatteryVoltage(42, {}) { throw java.io.IOException("disconnected") })
    }

    @Test
    fun sharedProtocolBuildsCapturedRemoteTimeSyncFrames() {
        assertContentEquals(
            hex("FF 02 F0 01 53 73 0A 03"),
            SportIdentTimeSyncProtocol.enterRemoteModeStep().frameBytes
        )
        assertContentEquals(
            hex("FF 02 83 02 00 75 BD 29 03"),
            SportIdentTimeSyncProtocol.readCompatibleSystemInfoStep().frameBytes
        )
        assertContentEquals(
            hex("FF 02 F7 00 F7 00 03"),
            SportIdentTimeSyncProtocol.readStationTimeStep("read").frameBytes
        )
        assertContentEquals(
            hex("FF 02 F6 07 1A 06 1B 0D 44 04 00 10 91 03"),
            SportIdentTimeSyncProtocol.writeStationTimeStep(
                LocalDateTime.parse("2026-06-27T16:50:12")
            ).frameBytes
        )
        assertContentEquals(
            hex("FF 02 F9 01 01 17 0A 03"),
            SportIdentTimeSyncProtocol.applyStationTimeStep().frameBytes
        )
        assertContentEquals(
            hex("FF 02 F0 01 4D 6D 0A 03"),
            SportIdentTimeSyncProtocol.exitRemoteModeStep().frameBytes
        )
    }

    @Test
    fun stationClockCodecRoundTripsFractionalTicksAndReplyPrefixes() {
        val source = LocalDateTime.parse("2026-06-27T03:10:18.500")
        val payload = SportIdentStationTimeCodec.encodePayload(source)
        val decoded = assertNotNull(SportIdentStationTimeCodec.decodePayload(byteArrayOf(0, 1) + payload))

        assertEquals(source.withNano(0), decoded.dateTime)
        assertEquals(128, decoded.tick)
        assertEquals(source, decoded.preciseDateTime)
        assertEquals("AM", decoded.halfDayLabel)
    }

    @Test
    fun stationClockCodecRejectsYearsOutsideStationRange() {
        assertFailsWith<IllegalArgumentException> {
            SportIdentStationTimeCodec.encodePayload(LocalDateTime.parse("2100-01-01T00:00:00"))
        }
    }

    private fun hex(value: String): ByteArray =
        value.split(' ').map { it.toInt(16).toByte() }.toByteArray()
}
