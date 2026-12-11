package org.openardf.radiooracle.desktop

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.time.Clock
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.openardf.radiooracle.desktop.usb.DesktopSportIdentTimeSyncInspection
import org.openardf.radiooracle.desktop.usb.DesktopSportIdentTimeSyncResult
import org.openardf.radiooracle.shared.sportident.SportIdentStationBackupSnapshot
import org.openardf.radiooracle.shared.sportident.SportIdentStationBatteryReading
import org.openardf.radiooracle.shared.sportident.SportIdentStationInfo
import org.openardf.radiooracle.shared.sportident.StationVoltageSource

/** Operator-owned permanent history, separate from rotating debug logs and race files. */
internal class DesktopStationActivityLog(val path: Path, private val clock: Clock = Clock.systemDefaultZone()) {
    companion object {
        val current by lazy { DesktopStationActivityLog(DesktopAppDirectories.appDataDirectory().resolve("SI Station History.txt")) }
        private const val HEADER = "Date\tLocal time (UTC offset)\tOperation\tStation ID (serial)\tSI code\tBattery (V)\tVoltage source\tModel\tFirmware\tBattery installed\tTime error (ms, station - computer)\tHistory erase\tSleep\tPunches read"
        private val localTime = DateTimeFormatter.ofPattern("HH:mm:ssXXX", Locale.ROOT)
    }

    private val writeError = MutableStateFlow<String?>(null)
    val error = writeError.asStateFlow()
    private var attached: Pair<Int, Int?>? = null

    // The reader monitor polls continuously. A disconnect, serial change, or reprogrammed
    // code starts a new entry; explicit inspections and syncs are never deduplicated.
    @Synchronized
    fun readerDetected(info: SportIdentStationInfo?) {
        if (info == null) {
            attached = null
            return
        }
        val key = info.serialNumber to info.stationCodeNumber
        if (key != attached && append("Reader detected", info)) attached = key
    }

    fun inspected(result: DesktopSportIdentTimeSyncInspection) {
        val target = result.coupledStationClock
        // A relay can answer for a missing or sleeping target. Do not call it an inspected field station.
        if (result.requiresCoupledStation && (target == null || target.stationInfo.serialNumber == result.stationInfo?.serialNumber)) return
        val info = target?.stationInfo ?: result.stationInfo ?: return
        val reading = SportIdentStationBatteryReading.inspected(info)
        append("Inspect", info, volts = reading.volts, source = reading.source, delta = target?.stationMinusComputerMillis)
    }

    fun synced(result: DesktopSportIdentTimeSyncResult) {
        append("Time sync", result.stationInfo, volts = result.lastBatteryVoltageAfterSync,
            source = StationVoltageSource.POST_SYNC, delta = result.confirmedStationMinusComputerMillis,
            erase = confirmation(result.historyEraseConfirmed),
            sleep = result.stationPowerStateWrite?.let { confirmation(it.confirmed) ?: "Unconfirmed" })
    }

    fun backupRead(snapshot: SportIdentStationBackupSnapshot) {
        append("Read history", snapshot.stationInfo, punches = snapshot.records.size)
    }

    private fun confirmation(value: Boolean?): String? = value?.let { if (it) "Confirmed" else "Unconfirmed" }

    // Logging is secondary: a disk error must never turn a successful sync into an invitation to repeat it.
    private fun append(operation: String, info: SportIdentStationInfo, volts: Double? = info.batteryVoltage,
                       source: StationVoltageSource = StationVoltageSource.CACHED, delta: Long? = null, erase: String? = null,
                       sleep: String? = null, punches: Int? = null): Boolean {
        val now = OffsetDateTime.now(clock)
        // Keep the existing columns so older rows and their original precision remain readable.
        val sourceLabel = when (source) {
            StationVoltageSource.CACHED -> "Cached settings"
            StationVoltageSource.REFRESHED -> "Inspection reread"
            StationVoltageSource.UNCONFIRMED -> "Unconfirmed"
            StationVoltageSource.POST_SYNC -> "Post-sync read"
        }
        val fields = listOf(now.toLocalDate(), localTime.format(now), operation, info.serialNumber,
            info.stationCodeNumber, volts?.let { String.format(Locale.ROOT, "%.2f", it) }, sourceLabel,
            info.modelName, info.firmwareVersion, info.batteryDate, delta, erase, sleep, punches)
        return try {
            write(fields.joinToString("\t") { it?.toString() ?: "-" })
            writeError.value = null
            true
        } catch (e: Exception) {
            if (e !is IOException && e !is SecurityException) throw e
            val message = "Could not save $operation for station ${info.serialNumber}: ${e.message}"
            if (message != writeError.value) DesktopDebugLog.warn("SI history", message)
            writeError.value = message
            false
        }
    }

    fun fileForOpening(): Path = path.also { if (!Files.isRegularFile(it) || Files.size(it) == 0L) write(null) }

    @Synchronized
    private fun write(row: String?) {
        Files.createDirectories(path.parent)
        // Initialize the header under the same lock as appends, including on first open from Settings.
        FileChannel.open(path, CREATE, WRITE).use { channel ->
            channel.lock().use {
                val end = channel.size()
                val text = buildString {
                    if (end == 0L) appendLine(HEADER)
                    if (row != null) appendLine(row)
                }
                channel.position(end)
                val bytes = ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8))
                while (bytes.hasRemaining()) channel.write(bytes)
            }
        }
    }
}
