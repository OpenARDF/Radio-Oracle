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

package org.openardf.radiooracle.ui.sportident

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.content.edit
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.sounds.SoundProcessor
import org.openardf.radiooracle.backend.sportident.AndroidSportIdentTimeSyncInspection
import org.openardf.radiooracle.backend.sportident.AndroidSportIdentTimeSyncResult
import org.openardf.radiooracle.backend.sportident.SIReaderService
import org.openardf.radiooracle.shared.sportident.SportIdentStationBatteryReading
import org.openardf.radiooracle.shared.sportident.StationVoltageNotice
import org.openardf.radiooracle.shared.sportident.StationVoltageSource

/** Station inspection, time synchronization, diagnostics, and sleep controls. */
class SportIdentStationFragment :
    SportIdentToolFragment(R.layout.fragment_sportident_station) {
    private lateinit var computerTimeView: TextView
    private lateinit var stationStatusView: TextView
    private lateinit var progressView: ProgressBar
    private lateinit var inspectButton: Button
    private lateinit var syncButton: Button
    private lateinit var sleepButton: Button
    private lateinit var sleepAfterCheckBox: MaterialCheckBox
    private lateinit var eraseHistoryCheckBox: MaterialCheckBox
    private lateinit var eraseResultView: TextView
    private lateinit var clockAndBatteryView: TextView

    private var operationJob: Job? = null
    private var clockJob: Job? = null
    private var lastInspection: AndroidSportIdentTimeSyncInspection? = null
    private var statusNormalColor: Int = 0
    private var statusErrorColor: Int = 0

    override val navigationBlocked: Boolean
        get() = operationJob?.isActive == true

    override fun onToolViewCreated(view: View, savedInstanceState: Bundle?) {
        configureToolbar(
            view.findViewById<Toolbar>(R.id.sportident_station_toolbar),
            R.string.sportident_station_tools_title
        )
        computerTimeView = view.findViewById(R.id.sportident_time_sync_computer_time)
        stationStatusView = view.findViewById(R.id.sportident_time_sync_station_status)
        progressView = view.findViewById(R.id.sportident_time_sync_progress)
        inspectButton = view.findViewById(R.id.sportident_time_sync_inspect)
        syncButton = view.findViewById(R.id.sportident_time_sync_run)
        sleepButton = view.findViewById(R.id.sportident_station_sleep)
        sleepAfterCheckBox = view.findViewById(R.id.sportident_time_sync_sleep_after)
        eraseHistoryCheckBox = view.findViewById(R.id.sportident_time_sync_erase_history)
        eraseResultView = view.findViewById(R.id.sportident_time_sync_erase_result)
        clockAndBatteryView = view.findViewById(R.id.sportident_time_sync_clock_battery)
        val preferences = PreferenceManager.getDefaultSharedPreferences(requireContext())
        eraseHistoryCheckBox.isChecked = preferences.getBoolean(ERASE_HISTORY_AFTER_SYNC_KEY, false)
        eraseHistoryCheckBox.addOnCheckedStateChangedListener { _, state ->
            preferences.edit { putBoolean(ERASE_HISTORY_AFTER_SYNC_KEY, state == MaterialCheckBox.STATE_CHECKED) }
        }
        statusNormalColor = stationStatusView.currentTextColor
        statusErrorColor = MaterialColors.getColor(
            stationStatusView,
            android.R.attr.colorError
        )

        inspectButton.setOnClickListener { inspectStation(refreshBattery = true) }
        syncButton.setOnClickListener { confirmTimeSync() }
        sleepButton.setOnClickListener { confirmStationSleep() }
    }

    override fun onStart() {
        super.onStart()
        startComputerClock()
    }

    override fun onStop() {
        clockJob?.cancel()
        clockJob = null
        super.onStop()
    }

    override fun onSportIdentBinderChanged(binder: SIReaderService.LocalBinder?) {
        if (binder == null) {
            lastInspection = null
            clockAndBatteryView.visibility = View.GONE
            showStatus(R.string.sportident_time_sync_disconnected, isError = true)
            updateButtons(isBusy = operationJob?.isActive == true)
        } else if (operationJob?.isActive != true) {
            updateButtons(isBusy = false)
            inspectStation()
        }
    }

    private fun startComputerClock() {
        clockJob?.cancel()
        clockJob = viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                computerTimeView.text = getString(
                    R.string.sportident_time_sync_computer_time,
                    LocalDateTime.now().withNano(0).format(DISPLAY_TIME_FORMAT)
                )
                delay(1_000L)
            }
        }
    }

    // Automatic connection and post-sync status checks must not beep the station.
    private fun inspectStation(keepResultForSerial: Int? = null, refreshBattery: Boolean = false) {
        if (keepResultForSerial == null) clockAndBatteryView.visibility = View.GONE
        val activeBinder = sportIdentBinder ?: run {
            showStatus(R.string.sportident_time_sync_disconnected, isError = true)
            return
        }
        operationJob?.cancel()
        operationJob = viewLifecycleOwner.lifecycleScope.launch {
            lastInspection = null
            showStatus(R.string.sportident_time_sync_inspecting)
            updateButtons(isBusy = true)
            runCatching {
                withContext(Dispatchers.IO) { activeBinder.inspectTimeSyncStation(refreshBattery) }
            }.onSuccess { inspection ->
                // The automatic same-station inspection must not replace a post-sync reading with a cached one.
                if (inspection.stationInfo.serialNumber != keepResultForSerial) {
                    showClockAndBattery(inspection.stationMinusComputerMillis, SportIdentStationBatteryReading.inspected(inspection.stationInfo))
                }
                lastInspection = inspection
                showStatus(inspection.summaryText())
            }.onFailure { error ->
                clockAndBatteryView.visibility = View.GONE
                showStatus(
                    getString(
                        R.string.sportident_time_sync_inspection_failed,
                        error.message ?: error::class.simpleName
                    ),
                    isError = true
                )
            }
            operationJob = null
            updateButtons(isBusy = false)
        }
    }

    private fun confirmTimeSync() {
        val inspection = lastInspection ?: return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.sportident_time_sync_confirm_title)
            .setMessage(
                getString(
                    if (eraseHistoryCheckBox.isChecked) R.string.sportident_time_sync_confirm_erase
                    else R.string.sportident_time_sync_confirm_message,
                    inspection.stationInfo.serialNumber
                )
            )
            .setNegativeButton(R.string.general_cancel, null)
            .setPositiveButton(R.string.sportident_time_sync_sync) { _, _ -> runTimeSync() }
            .show()
    }

    private fun runTimeSync() {
        val activeBinder = sportIdentBinder ?: return
        val inspected = lastInspection?.stationInfo ?: return
        val inspectedStationSerialNumber = inspected.serialNumber
        val eraseHistory = eraseHistoryCheckBox.isChecked
        val sleepAfterSync = sleepAfterCheckBox.isChecked
        eraseResultView.visibility = View.GONE
        clockAndBatteryView.visibility = View.GONE
        operationJob?.cancel()
        operationJob = viewLifecycleOwner.lifecycleScope.launch {
            var inspectAgain = false
            lastInspection = null
            showStatus(R.string.sportident_time_sync_syncing)
            updateButtons(isBusy = true)
            runCatching {
                withContext(Dispatchers.IO) {
                    activeBinder.syncTime(
                        writeEnabled = true,
                        putStationToSleepAfterSync = sleepAfterSync,
                        expectedStationSerialNumber = inspectedStationSerialNumber,
                        eraseStationHistory = eraseHistory
                    )
                }
            }.onSuccess { result ->
                showStatus(result.successText())
                showClockAndBattery(
                    result.confirmedStationMinusComputerMillis,
                    SportIdentStationBatteryReading.afterSync(result.stationInfo, result.lastBatteryVoltageAfterSync, inspected)
                )
                // Keep the verification visible when the automatic inspection refreshes station status.
                result.historyEraseConfirmed?.let { confirmed ->
                    eraseResultView.text = getString(
                        if (confirmed) R.string.sportident_history_empty else R.string.sportident_history_unconfirmed,
                        result.stationInfo.serialNumber
                    )
                    eraseResultView.setTextColor(if (confirmed) statusNormalColor else statusErrorColor)
                    eraseResultView.visibility = View.VISIBLE
                }
                inspectAgain = !sleepAfterSync
            }.onFailure { error ->
                showStatus(
                    getString(
                        R.string.sportident_time_sync_failed,
                        error.message ?: error::class.simpleName
                    ),
                    isError = true
                )
            }
            operationJob = null
            updateButtons(isBusy = false)
            if (inspectAgain) inspectStation(keepResultForSerial = inspectedStationSerialNumber)
        }
    }

    private fun confirmStationSleep() {
        val serialNumber = lastInspection?.stationInfo?.serialNumber ?: return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.sportident_station_sleep_confirm_title)
            .setMessage(
                getString(
                    R.string.sportident_station_sleep_confirm_message,
                    serialNumber
                )
            )
            .setNegativeButton(R.string.general_cancel, null)
            .setPositiveButton(R.string.sportident_station_sleep) { _, _ ->
                runStationSleep(serialNumber)
            }
            .show()
    }

    private fun runStationSleep(expectedStationSerialNumber: Int) {
        val activeBinder = sportIdentBinder ?: return
        operationJob?.cancel()
        operationJob = viewLifecycleOwner.lifecycleScope.launch {
            updateButtons(isBusy = true)
            runCatching {
                withContext(Dispatchers.IO) {
                    activeBinder.sleepStation(
                        writeEnabled = true,
                        expectedStationSerialNumber = expectedStationSerialNumber
                    )
                }
            }.onSuccess { result ->
                showStatus(result.message, isError = !result.confirmed)
                if (result.confirmed) lastInspection = null
            }.onFailure { error ->
                showStatus(
                    getString(
                        R.string.sportident_station_sleep_failed,
                        error.message ?: error::class.simpleName
                    ),
                    isError = true
                )
            }
            operationJob = null
            updateButtons(isBusy = false)
        }
    }

    private fun updateButtons(isBusy: Boolean) {
        progressView.visibility = if (isBusy) View.VISIBLE else View.GONE
        inspectButton.isEnabled = sportIdentBinder != null && !isBusy
        syncButton.isEnabled = sportIdentBinder != null && lastInspection != null && !isBusy
        sleepButton.isEnabled = sportIdentBinder != null && lastInspection != null && !isBusy
        sleepAfterCheckBox.isEnabled = !isBusy
        eraseHistoryCheckBox.isEnabled = !isBusy
    }

    private fun showStatus(@StringRes stringResource: Int, isError: Boolean = false) {
        showStatus(getString(stringResource), isError)
    }

    private fun showStatus(text: CharSequence, isError: Boolean = false) {
        stationStatusView.setTextColor(if (isError) statusErrorColor else statusNormalColor)
        stationStatusView.text = text
        if (isError) SoundProcessor.makeErrorSound(requireContext())
    }

    private fun showClockAndBattery(deltaMillis: Long?, reading: SportIdentStationBatteryReading) {
        val volts = reading.formattedVolts(resources.configuration.locales[0]) ?: getString(R.string.sportident_voltage_unavailable)
        val battery = when (reading.source) {
            StationVoltageSource.CACHED -> getString(R.string.sportident_cached_battery, volts)
            StationVoltageSource.REFRESHED -> getString(R.string.sportident_refreshed_battery, volts)
            StationVoltageSource.UNCONFIRMED -> getString(R.string.sportident_battery_unconfirmed)
            StationVoltageSource.POST_SYNC -> getString(R.string.sportident_post_sync_battery, volts)
        }
        val noticeId = when (reading.notice) {
            StationVoltageNotice.LOW -> R.string.sportident_battery_low
            StationVoltageNotice.INTERMEDIATE -> R.string.sportident_battery_borderline
            StationVoltageNotice.EARLIER_LOW -> R.string.sportident_battery_earlier_low
            StationVoltageNotice.NONE -> null
        }
        clockAndBatteryView.text = buildSpannedString {
            append(getString(R.string.sportident_time_error, formatDelta(deltaMillis)))
            append("    ")
            color(if (reading.notice == StationVoltageNotice.LOW) statusErrorColor else clockAndBatteryView.currentTextColor) {
                append(battery)
                noticeId?.let { append(" ("); append(getString(it)); append(")") }
            }
        }
        clockAndBatteryView.visibility = View.VISIBLE
    }

    private fun AndroidSportIdentTimeSyncInspection.summaryText(): String {
        val stationCode = stationInfo.stationCodeNumber
            ?.let { getString(R.string.sportident_time_sync_station_code, it) }
            .orEmpty()
        val summary = getString(
            R.string.sportident_time_sync_station_summary,
            stationInfo.serialNumber,
            stationCode,
            stationTime.format(DISPLAY_TIME_FORMAT),
            formatDelta(stationMinusComputerMillis)
        )
        val details = listOfNotNull(
            stationInfo.modelName?.let { "model $it" },
            stationInfo.firmwareVersion?.let { "firmware $it" },
            stationInfo.memorySizeKb?.let { "memory $it KB" },
            stationInfo.activeTimeMinutes?.let { "active $it min" },
            stationInfo.protocolByte?.let {
                "protocol 0x${it.toString(16).uppercase(Locale.US).padStart(2, '0')}"
            },
            stationInfo.stationModeLabel?.let { "mode $it" },
            if (stationInfo.extendedMode) "extended mode" else "legacy mode"
        ).joinToString(", ")
        return "$summary\n${getString(R.string.sportident_station_diagnostics, details)}"
    }

    private fun AndroidSportIdentTimeSyncResult.successText(): String {
        val attemptsText = if (attempts > 1) {
            getString(R.string.sportident_time_sync_attempts, attempts)
        } else {
            ""
        }
        val powerText = stationPowerStateWrite?.let { " ${it.message}" }.orEmpty()
        return getString(
            R.string.sportident_time_sync_success,
            stationInfo.serialNumber,
            sourceTime.format(DISPLAY_TIME_FORMAT),
            formatDelta(confirmedStationMinusComputerMillis),
            attemptsText + powerText
        )
    }

    private fun formatDelta(deltaMillis: Long?): String {
        if (deltaMillis == null) {
            return getString(R.string.sportident_time_sync_readback_unavailable)
        }
        if (deltaMillis == 0L) return getString(R.string.sportident_time_sync_aligned)
        val duration = if (abs(deltaMillis) < 1_000L) {
            "${abs(deltaMillis)} ms"
        } else {
            String.format(Locale.getDefault(), "%.3f s", abs(deltaMillis) / 1_000.0)
        }
        return getString(
            if (deltaMillis > 0) {
                R.string.sportident_time_sync_ahead
            } else {
                R.string.sportident_time_sync_behind
            },
            duration
        )
    }

    private companion object {
        const val ERASE_HISTORY_AFTER_SYNC_KEY = "sportIdentEraseHistoryAfterSync"
        val DISPLAY_TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
