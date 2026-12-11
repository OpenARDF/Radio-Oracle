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

package org.openardf.radiooracle.backend.sportident

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openardf.radiooracle.shared.sportident.SportIdentCommandResult
import org.openardf.radiooracle.shared.sportident.SportIdentFrame
import org.openardf.radiooracle.shared.sportident.SportIdentProtocol
import org.openardf.radiooracle.shared.sportident.SportIdentStationInfo
import org.openardf.radiooracle.shared.sportident.SportIdentStationTimeCodec
import org.openardf.radiooracle.shared.sportident.SportIdentTimeSyncCommandStep
import org.openardf.radiooracle.shared.sportident.SportIdentTimeSyncProtocol
import org.openardf.radiooracle.shared.sportident.StationVoltageSource

class AndroidSportIdentTimeSyncControllerTest {
    @Test
    fun inspectionUsesRemoteModeForConnectedDownloadStationAndReadsTargetClock() {
        val computerTime = LocalDateTime.parse("2026-09-01T10:00:00")
        val stationTime = computerTime.plusSeconds(2)
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, stationTime, tick = 0),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val controller = controller(transport, listOf(computerTime))

        val inspection = controller.inspectDownloadStation()

        assertEquals(781234, inspection.stationInfo.serialNumber)
        assertEquals(45, inspection.stationInfo.stationCodeNumber)
        assertEquals(stationTime, inspection.stationTime)
        assertEquals(2_000L, inspection.stationMinusComputerMillis)
        assertTrue(inspection.requiresCoupledStation)
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
    }

    @Test
    fun manualInspectionRefreshesBatteryWithoutRepeatingTheInspectionOnFailure() {
        val now = LocalDateTime.parse("2026-11-30T14:33:46")
        fun settings(word: Int, serial: Int = 575853): SportIdentFrame {
            val data = systemInfoFrame(serial, 202).data.copyOf(131)
            data[3 + 0x0b] = 0x81.toByte()
            data[3 + 0x0c] = 0x9e.toByte()
            data[3 + 0x50] = (word ushr 8).toByte()
            data[3 + 0x51] = word.toByte()
            return frame(SportIdentProtocol.GET_SYSTEM_INFO, data)
        }
        for (newSerial in listOf(575853, 554896, null)) {
            val replies = buildList {
                add(frame(SportIdentProtocol.PROBE_COMMAND))
                add(settings(0x9984))
                add(stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, now, 0))
                if (newSerial != null) {
                    add(frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND, byteArrayOf(0, 1, 1)))
                    add(settings(0xae74, newSerial))
                }
                add(frame(SportIdentProtocol.PROBE_COMMAND))
            }
            val transport = FakeTransport(*replies.toTypedArray())
            val inspection = controller(transport, listOf(now)).inspectDownloadStation(refreshBattery = newSerial != null)
            assertEquals(575853, inspection.stationInfo.serialNumber)
            assertEquals(0L, inspection.stationMinusComputerMillis)
            assertEquals(if (newSerial == null) listOf(0xf0, 0x83, 0xf7, 0xf0) else listOf(0xf0, 0x83, 0xf7, 0xf9, 0x83, 0xf0),
                transport.commands.map { it.toInt() and 0xff })
            when (newSerial) {
                null -> assertEquals(StationVoltageSource.CACHED, inspection.stationInfo.batteryVoltageSource)
                575853 -> assertEquals(3.40, inspection.stationInfo.batteryVoltage)
                else -> assertEquals(StationVoltageSource.UNCONFIRMED, inspection.stationInfo.batteryVoltageSource)
            }
        }
    }

    @Test
    fun inspectionWaitsForCoupledStationReadinessAndBacksOffMetadataNaks() {
        val computerTime = LocalDateTime.parse("2026-09-01T10:00:00")
        val stationTime = computerTime.plusSeconds(2)
        val sleeps = mutableListOf<Long>()
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, stationTime, tick = 0),
            frame(SportIdentProtocol.PROBE_COMMAND),
            negativeAcknowledgementCommandIndices = setOf(1, 2)
        )
        val controller = controller(
            transport = transport,
            currentTimes = listOf(computerTime),
            sleepMillis = { sleeps += it }
        )

        val inspection = controller.inspectDownloadStation()

        assertEquals(781234, inspection.stationInfo.serialNumber)
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
        assertEquals(listOf(250L, 150L, 150L, 75L), sleeps)
    }

    @Test
    fun syncRequiresExplicitConfirmationBeforeSendingAnyCommand() {
        val transport = FakeTransport()
        val controller = controller(transport, emptyList())

        val error = assertThrows(IllegalArgumentException::class.java) {
            controller.syncTime(writeEnabled = false)
        }

        assertEquals("SPORTident time sync writes require explicit user confirmation.", error.message)
        assertTrue(transport.commands.isEmpty())
    }

    @Test
    fun standaloneSleepRequiresConfirmationAndRechecksStationIdentity() {
        val unconfirmedTransport = FakeTransport()
        val unconfirmed = controller(unconfirmedTransport, emptyList())
        assertThrows(IllegalArgumentException::class.java) {
            unconfirmed.sleepStation(
                writeEnabled = false,
                expectedStationSerialNumber = 781234
            )
        }
        assertTrue(unconfirmedTransport.commands.isEmpty())

        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentTimeSyncProtocol.POWER_OFF_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val result = controller(transport, emptyList()).sleepStation(
            writeEnabled = true,
            expectedStationSerialNumber = 781234
        )

        assertTrue(result.confirmed)
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.POWER_OFF_COMMAND,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
    }

    @Test
    fun syncWritesAppliesVerifiesAndSleepsBeforeLeavingRemoteMode() {
        val targetTime = LocalDateTime.parse("2026-09-01T10:00:00.500")
        val computerAfter = LocalDateTime.parse("2026-09-01T10:00:00.550")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                targetTime.minusMinutes(1),
                tick = 0
            ),
            stationTimeFrame(SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND, targetTime, tick = 128),
            frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND),
            stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, targetTime, tick = 128),
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentProtocol.PROBE_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentTimeSyncProtocol.POWER_OFF_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val controller = controller(transport, listOf(targetTime, computerAfter))

        val result = controller.syncTime(
            writeEnabled = true,
            putStationToSleepAfterSync = true
        )

        assertEquals(targetTime, result.sourceTime)
        assertEquals(targetTime.minusMinutes(1).withNano(0), result.beforeTime)
        assertEquals(targetTime.withNano(0), result.confirmedTime)
        assertEquals(-50L, result.confirmedStationMinusComputerMillis)
        assertEquals(true, result.stationPowerStateWrite?.confirmed)
        assertEquals(1, result.attempts)
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.POWER_OFF_COMMAND,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
    }

    @Test
    fun syncErasesCoupledStationHistoryAndVerifiesBeforeSleep() {
        val time = LocalDateTime.parse("2026-09-01T10:00:00")
        val erase = 0xF5.toByte()
        val select = frame(SportIdentProtocol.PROBE_COMMAND)
        val target = systemInfoFrame(serial = 781234, stationCode = 45)
        val emptyBackup = target.data.copyOf(120).also {
            it[3 + 0x0D] = 32
            it[3 + 0x21] = 1
        }
        val usedBackup = emptyBackup.copyOf().also { it[3 + 0x22] = 8 }
        val readTime = stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, time, 0)
        val transport = FakeTransport(
            select, target, readTime, stationTimeFrame(SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND, time, 0),
            frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND), readTime,
            frame(SportIdentProtocol.GET_SYSTEM_INFO, emptyBackup.copyOf().also { it[3 + 0x50] = 0xa8.toByte() }), select,
            select, frame(SportIdentProtocol.GET_SYSTEM_INFO, usedBackup), frame(erase),
            frame(SportIdentProtocol.GET_SYSTEM_INFO, emptyBackup), select,
            select, target, frame(SportIdentTimeSyncProtocol.POWER_OFF_COMMAND), select
        )
        val result = controller(transport, listOf(time, time)).syncTime(writeEnabled = true, eraseStationHistory = true)
        assertEquals(3.28, result.lastBatteryVoltageAfterSync)
        assertEquals(true, result.historyEraseConfirmed)
        assertEquals(true, result.stationPowerStateWrite?.confirmed)
        assertEquals(1, transport.commands.count { it == erase })
        assertTrue(transport.commands.indexOf(erase) < transport.commands.indexOf(SportIdentTimeSyncProtocol.POWER_OFF_COMMAND))
    }

    @Test
    fun syncKeepsWriteAndApplyContiguousWhilePacingReadOnlyCommands() {
        val targetTime = LocalDateTime.parse("2026-09-01T10:00:00.500")
        val computerAfter = LocalDateTime.parse("2026-09-01T10:00:00.550")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                targetTime.minusMinutes(1),
                tick = 0
            ),
            stationTimeFrame(SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND, targetTime, tick = 128),
            frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND),
            stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, targetTime, tick = 128),
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val sleepsAfterCommand = mutableListOf<Pair<Int, Long>>()
        val controller = controller(
            transport = transport,
            currentTimes = listOf(targetTime, computerAfter),
            sleepMillis = { delay -> sleepsAfterCommand += transport.commands.size to delay }
        )

        controller.syncTime(
            writeEnabled = true,
            putStationToSleepAfterSync = false,
            expectedStationSerialNumber = 781234
        )

        assertEquals(
            listOf(
                1 to 250L,
                2 to 75L,
                5 to 75L,
                6 to 1_000L
            ),
            sleepsAfterCommand
        )
        assertFalse(sleepsAfterCommand.any { (commandCount, _) -> commandCount == 3 || commandCount == 4 })
    }

    @Test
    fun syncUsesFreshReadbackAndSeparateSleepWhenImmediatePostApplyReadTimesOut() {
        val targetTime = LocalDateTime.parse("2026-09-01T10:00:00.500")
        val computerAfterApply = LocalDateTime.parse("2026-09-01T10:00:00.525")
        val fallbackComputerTime = LocalDateTime.parse("2026-09-01T10:00:00.550")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                targetTime.minusMinutes(1),
                tick = 0
            ),
            stationTimeFrame(SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND, targetTime, tick = 128),
            frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND),
            null,
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentProtocol.PROBE_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND, targetTime, tick = 128),
            frame(SportIdentProtocol.PROBE_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentTimeSyncProtocol.POWER_OFF_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val controller = controller(
            transport,
            listOf(targetTime, computerAfterApply, fallbackComputerTime)
        )

        val result = controller.syncTime(
            writeEnabled = true,
            putStationToSleepAfterSync = true,
            expectedStationSerialNumber = 781234
        )

        assertEquals(-50L, result.confirmedStationMinusComputerMillis)
        assertEquals(true, result.stationPowerStateWrite?.confirmed)
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.POWER_OFF_COMMAND,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
    }

    @Test
    fun syncStillSucceedsWhenImmediateAndFallbackPostApplyReadsTimeOut() {
        val targetTime = LocalDateTime.parse("2026-09-01T10:00:00.500")
        val computerAfterApply = LocalDateTime.parse("2026-09-01T10:00:00.525")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                targetTime.minusMinutes(1),
                tick = 0
            ),
            stationTimeFrame(SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND, targetTime, tick = 128),
            frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND),
            null,
            systemInfoFrame(serial = 781234, stationCode = 45),
            null
        )
        val controller = controller(
            transport = transport,
            currentTimes = listOf(targetTime, computerAfterApply),
            readerStationModeCode = 5
        )

        val result = controller.syncTime(
            writeEnabled = true,
            putStationToSleepAfterSync = false,
            expectedStationSerialNumber = 781234
        )

        assertEquals(targetTime.withNano(0), result.confirmedTime)
        assertEquals(null, result.confirmedStationMinusComputerMillis)
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
    }

    @Test
    fun syncDoesNotApplyWhenWriteAcknowledgementIsOutsideTolerance() {
        val targetTime = LocalDateTime.parse("2026-09-01T10:00:00")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                targetTime.minusMinutes(1),
                tick = 0
            ),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                targetTime.plusMinutes(1),
                tick = 0
            ),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val controller = controller(transport, listOf(targetTime))

        assertThrows(IllegalStateException::class.java) {
            controller.syncTime(writeEnabled = true, putStationToSleepAfterSync = false)
        }

        assertFalse(transport.commands.contains(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND))
        assertEquals(SportIdentProtocol.PROBE_COMMAND, transport.commands.last())
    }

    @Test
    fun syncRetriesExplicitWriteNegativeAcknowledgementInFreshVerifiedTransaction() {
        val firstTargetTime = LocalDateTime.parse("2026-09-01T10:00:00.125")
        val retryTargetTime = LocalDateTime.parse("2026-09-01T10:00:00.500")
        val computerAfter = LocalDateTime.parse("2026-09-01T10:00:00.550")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                firstTargetTime.minusMinutes(1),
                tick = 0
            ),
            frame(SportIdentProtocol.PROBE_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                retryTargetTime.minusMinutes(1),
                tick = 0
            ),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                retryTargetTime,
                tick = 128
            ),
            frame(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                retryTargetTime,
                tick = 128
            ),
            systemInfoFrame(serial = 781234, stationCode = 45),
            frame(SportIdentProtocol.PROBE_COMMAND),
            negativeAcknowledgementCommandIndices = setOf(3)
        )
        val controller = controller(
            transport,
            listOf(firstTargetTime, retryTargetTime, computerAfter)
        )

        val result = controller.syncTime(
            writeEnabled = true,
            putStationToSleepAfterSync = false,
            expectedStationSerialNumber = 781234
        )

        assertEquals(2, result.attempts)
        assertEquals(retryTargetTime, result.sourceTime)
        assertEquals(
            2,
            transport.commands.count { it == SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND }
        )
        assertEquals(
            listOf(
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.PROBE_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND,
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                SportIdentProtocol.GET_SYSTEM_INFO,
                SportIdentProtocol.PROBE_COMMAND
            ),
            transport.commands
        )
    }

    @Test
    fun syncStopsAfterSecondExplicitWriteNegativeAcknowledgement() {
        val firstTargetTime = LocalDateTime.parse("2026-09-01T10:00:00.125")
        val retryTargetTime = LocalDateTime.parse("2026-09-01T10:00:00.500")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                firstTargetTime.minusMinutes(1),
                tick = 0
            ),
            frame(SportIdentProtocol.PROBE_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                retryTargetTime.minusMinutes(1),
                tick = 0
            ),
            frame(SportIdentProtocol.PROBE_COMMAND),
            negativeAcknowledgementCommandIndices = setOf(3, 8)
        )
        val controller = controller(transport, listOf(firstTargetTime, retryTargetTime))

        val error = assertThrows(IllegalStateException::class.java) {
            controller.syncTime(
                writeEnabled = true,
                putStationToSleepAfterSync = false,
                expectedStationSerialNumber = 781234
            )
        }

        assertTrue(error.message.orEmpty().contains("Reseat the station on the coupling stick"))
        assertEquals(
            2,
            transport.commands.count { it == SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND }
        )
        assertFalse(transport.commands.contains(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND))
    }

    @Test
    fun syncDoesNotRetryAmbiguousWriteTimeout() {
        val targetTime = LocalDateTime.parse("2026-09-01T10:00:00.125")
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 781234, stationCode = 45),
            stationTimeFrame(
                SportIdentTimeSyncProtocol.GET_STATION_TIME_COMMAND,
                targetTime.minusMinutes(1),
                tick = 0
            ),
            null,
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val controller = controller(transport, listOf(targetTime))

        val error = assertThrows(IllegalStateException::class.java) {
            controller.syncTime(
                writeEnabled = true,
                putStationToSleepAfterSync = false,
                expectedStationSerialNumber = 781234
            )
        }

        assertEquals("SPORTident station did not reply to Write station time.", error.message)
        assertEquals(
            1,
            transport.commands.count { it == SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND }
        )
        assertFalse(transport.commands.contains(SportIdentTimeSyncProtocol.APPLY_STATION_TIME_COMMAND))
    }

    @Test
    fun syncRefusesToWriteWhenTargetChangedAfterInspection() {
        val transport = FakeTransport(
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 999999, stationCode = 46),
            frame(SportIdentProtocol.PROBE_COMMAND),
            frame(SportIdentProtocol.PROBE_COMMAND),
            systemInfoFrame(serial = 999999, stationCode = 46),
            frame(SportIdentProtocol.PROBE_COMMAND)
        )
        val controller = controller(transport, emptyList())

        val error = assertThrows(IllegalStateException::class.java) {
            controller.syncTime(
                writeEnabled = true,
                putStationToSleepAfterSync = false,
                expectedStationSerialNumber = 781234
            )
        }

        assertTrue(error.message.orEmpty().contains("target changed after inspection"))
        assertFalse(transport.commands.contains(SportIdentTimeSyncProtocol.SET_STATION_TIME_COMMAND))
    }

    private fun controller(
        transport: FakeTransport,
        currentTimes: List<LocalDateTime>,
        readerStationModeCode: Int = 8,
        sleepMillis: (Long) -> Unit = {}
    ): AndroidSportIdentTimeSyncController {
        val times = ArrayDeque(currentTimes)
        return AndroidSportIdentTimeSyncController(
            transport = transport,
            readerStationInfo = {
                SportIdentStationInfo(
                    serialNumber = 554896,
                    extendedMode = true,
                    stationCodeNumber = 1,
                    stationModeCode = readerStationModeCode
                )
            },
            currentTime = { times.removeFirst() },
            sleepMillis = sleepMillis
        )
    }

    private class FakeTransport(
        vararg replies: SportIdentFrame?,
        private val negativeAcknowledgementCommandIndices: Set<Int> = emptySet()
    ) : AndroidSportIdentCommandTransport {
        private val replies = replies.toMutableList()
        val commands = mutableListOf<Byte>()

        override fun sendWakePulse(): Boolean = true

        override fun sendCommand(step: SportIdentTimeSyncCommandStep): SportIdentCommandResult {
            val commandIndex = commands.size
            commands += step.command
            if (commandIndex in negativeAcknowledgementCommandIndices) {
                return SportIdentCommandResult.NegativeAcknowledgement
            }
            val frame = if (replies.isEmpty()) null else replies.removeAt(0)
            return frame?.let(SportIdentCommandResult::Reply)
                ?: SportIdentCommandResult.NoReply
        }
    }

    private companion object {
        fun frame(command: Byte, data: ByteArray = byteArrayOf()) =
            SportIdentFrame(command, data, byteArrayOf(), extended = true, crcValid = true)

        fun systemInfoFrame(serial: Int, stationCode: Int): SportIdentFrame {
            val data = ByteArray(21)
            data[1] = stationCode.toByte()
            data[3] = ((serial ushr 24) and 0xff).toByte()
            data[4] = ((serial ushr 16) and 0xff).toByte()
            data[5] = ((serial ushr 8) and 0xff).toByte()
            data[6] = (serial and 0xff).toByte()
            data[20] = 0x05
            return frame(SportIdentProtocol.GET_SYSTEM_INFO, data)
        }

        fun stationTimeFrame(
            command: Byte,
            time: LocalDateTime,
            tick: Int
        ): SportIdentFrame {
            val payload = SportIdentStationTimeCodec.encodePayload(time).also {
                it[6] = tick.toByte()
            }
            return frame(command, byteArrayOf(0x00, 0x01) + payload)
        }
    }
}
