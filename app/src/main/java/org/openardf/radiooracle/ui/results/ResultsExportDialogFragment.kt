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

package org.openardf.radiooracle.ui.results

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import org.openardf.radiooracle.backend.shared.toEventReadoutData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.sounds.SoundProcessor
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.files.constants.DataFormat
import org.openardf.radiooracle.backend.files.constants.DataType
import org.openardf.radiooracle.ui.SelectedRaceViewModel
import java.util.UUID

class ResultsExportDialogFragment : DialogFragment() {

    private val selectedRaceViewModel: SelectedRaceViewModel by activityViewModels()
    val dataProcessor = DataProcessor.get()
    private lateinit var dataTypePicker: MaterialAutoCompleteTextView
    private lateinit var dataFormatPicker: MaterialAutoCompleteTextView
    private lateinit var errorText: TextView
    private lateinit var omitMispunches: CheckBox
    private lateinit var exportButton: Button
    private lateinit var cancelButton: Button
    private lateinit var csvFormatPanel: org.openardf.radiooracle.ui.data.CsvFormatPanel
    private var pendingExport: Bundle? = null
    private var checkboxRaceId: String? = null
    private var csvGuideJob: kotlinx.coroutines.Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_share_results, container, false)
    }

    private val getResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val request = pendingExport
        pendingExport = null
        if (it.resultCode == Activity.RESULT_OK && request != null) {
            it.data?.data?.let { uri -> exportData(uri, request) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle("pendingExport", pendingExport)
        outState.putString("checkboxRaceId", checkboxRaceId)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.add_dialog)
        dialog?.setTitle(R.string.results_share)

        dataTypePicker = view.findViewById(R.id.results_data_type_picker)
        dataFormatPicker = view.findViewById(R.id.results_data_format_picker)
        errorText = view.findViewById(R.id.results_error_view)

        exportButton = view.findViewById(R.id.results_file_export_button)
        cancelButton = view.findViewById(R.id.results_file_cancel)
        csvFormatPanel = view.findViewById(R.id.csv_format_panel)

        omitMispunches = view.findViewById(R.id.results_omit_mispunches)
        pendingExport = savedInstanceState?.getBundle("pendingExport")
        checkboxRaceId = savedInstanceState?.getString("checkboxRaceId")
        setButtons()
        selectedRaceViewModel.race.observe(viewLifecycleOwner) { race ->
            exportButton.isEnabled = race != null
            if (race != null && checkboxRaceId != race.id.toString()) {
                checkboxRaceId = race.id.toString()
                omitMispunches.isChecked = race.omitMispunchesFromResults
            }
            omitMispunches.visibility = if (getCurrentType() == DataType.READOUT_DATA) View.GONE else View.VISIBLE
        }
    }

    private fun setButtons() {
        dataTypePicker.setText(getString(R.string.data_type_results), false)
        dataFormatPicker.setText(getText(R.string.data_format_txt), false)

        // Filter data formats based on the selected data type
        dataTypePicker.setOnItemClickListener { _, _, _, _ ->
            val selectedType = getCurrentType()
            omitMispunches.visibility = if (selectedType == DataType.READOUT_DATA) View.GONE else View.VISIBLE
            when (selectedType) {
                DataType.RESULTS_LIVE -> {
                    dataFormatPicker.setSimpleItems(R.array.results_data_formats)
                    dataFormatPicker.setText(getString(R.string.data_format_txt), false)
                }

                DataType.READOUT_DATA -> {
                    dataFormatPicker.setSimpleItems(R.array.readout_data_data_formats)
                    dataFormatPicker.setText(getString(R.string.data_format_csv), false)
                }

                else -> {
                    //safeguard against unsupported types
                }
            }
            updateCsvFormatGuide()
        }

        dataFormatPicker.setOnItemClickListener { _, _, _, _ -> updateCsvFormatGuide() }
        updateCsvFormatGuide()

        exportButton.setOnClickListener {
            val race = selectedRaceViewModel.getCurrentRace() ?: return@setOnClickListener
            // A card can select another race while the system picker is open.
            pendingExport = Bundle().apply {
                putString("race", race.id.toString())
                putString("type", getCurrentType().name)
                putString("format", getCurrentFormat().name)
                putBoolean("omit", omitMispunches.isChecked)
            }
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            setFlags(intent, getCurrentFormat())
            getResult.launch(intent)
        }


        cancelButton.setOnClickListener {
            dialog?.cancel()
        }
    }

    private fun setFlags(intent: Intent, dataFormat: DataFormat) {
        when (dataFormat) {

            DataFormat.TXT -> {
                intent.type = "text/txt"
                intent.putExtra(Intent.EXTRA_TITLE, "results.txt")
            }

            DataFormat.CSV -> {
                intent.type = "text/csv"
                intent.putExtra(
                    Intent.EXTRA_TITLE,
                    if (getCurrentType() in setOf(DataType.RESULTS_FINAL, DataType.RESULTS_LIVE)) {
                        "split-results.csv"
                    } else {
                        "results.csv"
                    }
                )
            }

            DataFormat.JSON -> {
                intent.type = "text/*"
                intent.putExtra(Intent.EXTRA_TITLE, "results.json")
            }

            DataFormat.IOF_XML -> {
                intent.type = "text/xml"
                intent.putExtra(Intent.EXTRA_TITLE, "results.iof.xml")
            }

            DataFormat.HTML -> {
                intent.type = "text/html"
                intent.putExtra(Intent.EXTRA_TITLE, "results.html")
            }
        }
    }

    private fun updateCsvFormatGuide() {
        csvGuideJob?.cancel()
        csvFormatPanel.showGuide(null)
        if (getCurrentFormat() != DataFormat.CSV) return
        val type = getCurrentType()
        val race = selectedRaceViewModel.getCurrentRace() ?: return
        csvGuideJob = viewLifecycleOwner.lifecycleScope.launch {
            val guide = runCatching {
                if (type == DataType.READOUT_DATA) {
                    val readouts = dataProcessor.getResultDataFlowByRace(race.id).first().map { it.toEventReadoutData() }
                    org.openardf.radiooracle.shared.files.CsvFormatGuides.readouts(
                        org.openardf.radiooracle.shared.files.EventCsvExports.readoutPunchColumnCount(readouts))
                } else org.openardf.radiooracle.shared.files.CsvFormatGuides.splits()
            }.getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                errorText.text = getString(
                    R.string.results_csv_format_error,
                    it.message ?: it::class.simpleName
                )
                null
            }
            if (isActive) csvFormatPanel.showGuide(guide)
        }
    }

    private fun getCurrentType(): DataType {
        val text = dataTypePicker.text.toString()
        return dataProcessor.dataTypeFromString(text)
    }

    private fun getCurrentFormat(): DataFormat {
        val text = dataFormatPicker.text.toString()
        return dataProcessor.dataFormatFromString(text)
    }

    private fun exportData(uri: Uri, request: Bundle) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val race = requireNotNull(dataProcessor.getRace(UUID.fromString(request.getString("race")))) {
                    getString(R.string.results_export_race_missing)
                }
                val type = DataType.valueOf(requireNotNull(request.getString("type")))
                val format = DataFormat.valueOf(requireNotNull(request.getString("format")))
                // Raw card readouts use their own export and retain every station.
                val exportRace = if (type == DataType.READOUT_DATA) race else {
                    selectedRaceViewModel.rememberResultExportChoice(race, request.getBoolean("omit"))
                }
                selectedRaceViewModel.exportData(uri, type, format, exportRace)
                errorText.text = ""
                startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                SoundProcessor.makeErrorSound(requireContext())
                Log.e("Result export", "Failed to export or open results", error)
                errorText.text = getString(R.string.results_export_error, (error.message ?: error.toString()).take(100))
            }
        }
    }
}
