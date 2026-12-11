package org.openardf.radiooracle.desktop

import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.openardf.radiooracle.desktop.usb.*
import org.openardf.radiooracle.shared.sportident.SportIdentStationInfo
import org.openardf.radiooracle.shared.sportident.SportIdentStationBackupMetadata
import org.openardf.radiooracle.shared.sportident.SportIdentStationBackupSnapshot
import org.openardf.radiooracle.shared.sportident.StationVoltageSource

class DesktopStationActivityLogTest {
    @get:Rule val temporary = TemporaryFolder()
    private val clock = Clock.fixed(Instant.parse("2026-12-01T03:04:05Z"), ZoneId.of("America/New_York"))
    private val now = LocalDateTime.now(clock)
    private val reader = SportIdentStationInfo(554900, true, 14)
    private val target = SportIdentStationInfo(575853, true, 202, firmwareVersion = "656", batteryVoltage = 3.11)

    @Test fun appendsObservationsAcrossRestartsWithoutPollingDuplicatesOrRelaySubstitution() {
        val path = temporary.root.toPath().resolve("app").resolve("SI Station History.txt")
        val history = DesktopStationActivityLog(path, clock)
        assertEquals(path, history.fileForOpening())
        history.readerDetected(reader)
        history.readerDetected(reader)
        val inspection = DesktopSportIdentTimeSyncInspection.disconnected().copy(
            stationInfo = reader, requiresCoupledStation = true,
            coupledStationClock = DesktopSportIdentCoupledStationClock(target, now, now, -25)
        )
        history.inspected(inspection.copy(coupledStationClock = null))
        history.inspected(inspection.copy(coupledStationClock = inspection.coupledStationClock!!.copy(stationInfo = reader)))
        history.inspected(inspection)
        history.inspected(inspection)
        history.readerDetected(null)
        history.readerDetected(reader)
        val reopened = DesktopStationActivityLog(path, clock)
        val sync = DesktopSportIdentTimeSyncResult(target, now, now, now, 2, now, 15, 0, 1, null, null,
            DesktopSportIdentStationPowerStateWriteResult(false, "not confirmed"), true, 3.36)
        reopened.synced(sync)
        // A missed post-sync reading must never look like a successful measurement of the pre-sync voltage.
        reopened.synced(sync.copy(lastBatteryVoltageAfterSync = null))
        reopened.backupRead(SportIdentStationBackupSnapshot(target, SportIdentStationBackupMetadata(256, false, 32768, true, 2), emptyList()))
        val lines = Files.readAllLines(reopened.fileForOpening())
        assertEquals(8, lines.size)
        val headers = lines.first().split('\t')
        val rows = lines.drop(1).map { headers.zip(it.split('\t')).toMap() }
        assertEquals(listOf("Reader detected", "Inspect", "Inspect", "Reader detected", "Time sync", "Time sync", "Read history"),
            rows.map { it["Operation"] })
        assertEquals("2026-11-30", rows[0]["Date"])
        assertEquals("22:04:05-05:00", rows[0]["Local time (UTC offset)"])
        assertEquals("575853", rows[1]["Station ID (serial)"])
        assertEquals("202", rows[1]["SI code"])
        assertEquals("3.11", rows[1]["Battery (V)"])
        assertEquals("Cached settings", rows[1]["Voltage source"])
        assertEquals("-25", rows[1]["Time error (ms, station - computer)"])
        assertEquals("3.36", rows[4]["Battery (V)"])
        assertEquals("Post-sync read", rows[4]["Voltage source"])
        assertEquals("Confirmed", rows[4]["History erase"])
        assertEquals("Unconfirmed", rows[4]["Sleep"])
        assertEquals("-", rows[5]["Battery (V)"])
        assertEquals("0", rows[6]["Punches read"])
    }

    @Test fun recordsInspectionSourceAndNeverLogsThePlaceholderOnFailure() {
        val history = DesktopStationActivityLog(temporary.root.toPath().resolve("history.txt"), clock)
        fun record(volts: Double?, source: StationVoltageSource) {
            val station = target.copy(batteryVoltage = volts, batteryVoltageSource = source)
            history.inspected(DesktopSportIdentTimeSyncInspection.disconnected().copy(
                coupledStationClock = DesktopSportIdentCoupledStationClock(station, now, now, 1)
            ))
        }
        record(3.40, StationVoltageSource.REFRESHED)
        record(null, StationVoltageSource.UNCONFIRMED)
        val rows = Files.readAllLines(history.fileForOpening()).drop(1).map { it.split('\t').slice(5..6) }
        assertEquals(listOf(listOf("3.40", "Inspection reread"), listOf("-", "Unconfirmed")), rows)
    }

    @Test fun reportsStorageFailureAndRetriesTheReaderOnceStorageRecovers() {
        val parent = temporary.newFile("unavailable").toPath()
        val history = DesktopStationActivityLog(parent.resolve("history.txt"), clock)
        history.readerDetected(reader)
        assertNotNull(history.error.value)
        Files.delete(parent)
        history.readerDetected(reader)
        assertNull(history.error.value)
        assertEquals(2, Files.readAllLines(history.fileForOpening()).size)
    }
}
