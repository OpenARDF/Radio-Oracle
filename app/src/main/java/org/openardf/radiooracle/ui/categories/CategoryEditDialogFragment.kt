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

package org.openardf.radiooracle.ui.categories

import android.content.res.Resources
import android.graphics.Rect
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import org.openardf.radiooracle.backend.shared.toEventCategory
import org.openardf.radiooracle.backend.shared.toRoomCategory
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.FootCourseForm
import android.widget.Button
import android.widget.CheckBox
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.setFragmentResult
import androidx.navigation.fragment.navArgs
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.sounds.SoundProcessor
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.helpers.ControlPointsHelper
import org.openardf.radiooracle.backend.room.entity.Alias
import org.openardf.radiooracle.backend.room.entity.Category
import org.openardf.radiooracle.backend.room.entity.gender
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.event.CategoryGender
import org.openardf.radiooracle.shared.event.StandardCategoryRules
import org.openardf.radiooracle.backend.room.enums.RaceType
import org.openardf.radiooracle.ui.SelectedRaceViewModel
import org.openardf.radiooracle.ui.setInvariantNumber
import kotlinx.coroutines.runBlocking
import java.util.UUID


class CategoryEditDialogFragment : DialogFragment() {

    private val args: CategoryEditDialogFragmentArgs by navArgs()
    private lateinit var selectedRaceViewModel: SelectedRaceViewModel
    private val dataProcessor = DataProcessor.get()
    private lateinit var category: Category
    private lateinit var customGender: CategoryGender

    private lateinit var nameEditText: TextInputEditText
    private lateinit var samePropertiesCheckBox: CheckBox
    private lateinit var raceTypeLayout: TextInputLayout
    private lateinit var raceTypePicker: MaterialAutoCompleteTextView
    private lateinit var limitEditText: TextInputEditText
    private lateinit var limitLayout: TextInputLayout
    private lateinit var genderPicker: MaterialAutoCompleteTextView
    private lateinit var bandLayout: TextInputLayout
    private lateinit var bandPicker: MaterialAutoCompleteTextView
    private lateinit var maxAgeLayout: TextInputLayout
    private lateinit var maxAgeEditText: TextInputEditText
    private lateinit var lengthEditText: TextInputEditText
    private lateinit var climbEditText: TextInputEditText
    private lateinit var controlPointsLayout: TextInputLayout
    private lateinit var controlPointsEditText: TextInputEditText

    private lateinit var okButton: Button
    private lateinit var cancelButton: Button

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_edit_category, container, false)
    }

    private fun DialogFragment.setWidthPercent(percentage: Int) {
        val percent = percentage.toFloat() / 100
        val dm = Resources.getSystem().displayMetrics
        val rect = dm.run { Rect(0, 0, widthPixels, heightPixels) }
        val percentWidth = rect.width() * percent
        dialog?.window?.setLayout(percentWidth.toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.add_dialog)
        setWidthPercent(95)

        val sl: SelectedRaceViewModel by activityViewModels()
        selectedRaceViewModel = sl

        nameEditText = view.findViewById(R.id.category_dialog_name)
        samePropertiesCheckBox = view.findViewById(R.id.category_dialog_same_properties_checkbox)
        raceTypeLayout = view.findViewById(R.id.category_dialog_type_layout)
        limitEditText = view.findViewById(R.id.category_dialog_limit)
        limitLayout = view.findViewById(R.id.category_dialog_limit_layout)
        raceTypePicker = view.findViewById(R.id.category_dialog_type)
        bandLayout = view.findViewById(R.id.category_dialog_band_layout)
        bandPicker = view.findViewById(R.id.category_dialog_band)
        genderPicker = view.findViewById(R.id.category_gender)
        maxAgeLayout = view.findViewById(R.id.category_dialog_max_age_layout)
        maxAgeEditText = view.findViewById(R.id.category_dialog_max_age)
        lengthEditText = view.findViewById(R.id.category_dialog_length)
        climbEditText = view.findViewById(R.id.category_dialog_climb)
        controlPointsLayout = view.findViewById(R.id.category_dialog_control_points_layout)
        controlPointsEditText =
            view.findViewById(R.id.category_dialog_control_points)

        cancelButton = view.findViewById(R.id.category_dialog_cancel)
        okButton = view.findViewById(R.id.category_dialog_ok)

        populateFields(savedInstanceState)
        if (canEditFootSettings()) showFootSettings(view)
        setButtons()
    }

    /**
     * Populate the data fields - text views, pickers
     */
    private fun populateFields(savedInstanceState: Bundle?) {
        val race = args.race

        if (args.create) {
            val order = selectedRaceViewModel.getHighestCategoryOrder(race.id) + 1

            dialog?.setTitle(R.string.category_create)
            category = Category(
                UUID.randomUUID(),
                race.id,
                "", isMan = false,
                null,
                0,
                0,
                order,
                false,
                null,
                null,
                null,
                if (race.raceType.courseEditRestriction == null) args.controlPoints else "",
                isOpen = race.raceLevel == RaceLevel.PRACTICE
            )

            //Preset the data from the race
            raceTypePicker.setText(
                dataProcessor.raceTypeToString(race.raceType),
                false
            )
            bandPicker.setText(
                dataProcessor.raceBandToString(race.raceBand),
                false
            )
            limitEditText.setInvariantNumber(race.timeLimit.toMinutes())

            raceTypeLayout.isEnabled = false
            bandLayout.isEnabled = false
            limitLayout.isEnabled = false
        }

        //Edit category
        else {
            dialog?.setTitle(R.string.category_edit)
            category = args.category!!.copy()
            nameEditText.setText(category.name)

            if (category.maxAge != null) {
                maxAgeEditText.setInvariantNumber(category.maxAge)
            }

            if (category.length != 0) {
                lengthEditText.setInvariantNumber(category.length)
            }

            if (category.climb != 0) {
                climbEditText.setInvariantNumber(category.climb)
            }

            raceTypePicker.setText(
                dataProcessor.raceTypeToString(race.raceType),
                false
            )
            bandPicker.setText(
                dataProcessor.raceBandToString(race.raceBand),
                false
            )
            limitEditText.setInvariantNumber(race.timeLimit.toMinutes())
        }

        samePropertiesCheckBox.isChecked = true
        // Legacy category-level race settings remain in the layout for compatibility, but the app
        // now inherits race type, band, and time limit from the Race and clears category overrides.
        samePropertiesCheckBox.visibility = View.GONE
        raceTypeLayout.visibility = View.GONE
        bandLayout.visibility = View.GONE
        limitLayout.visibility = View.GONE

        // Remember a custom choice while typing; a standard name always supplies its own gender.
        customGender = savedInstanceState?.getString("customGender")?.let(CategoryGender::valueOf) ?: category.gender
        val choices = CategoryGender.choicesFor(race.raceLevel)
        genderPicker.setSimpleItems(choices.map(dataProcessor::categoryGenderToString).toTypedArray())
        genderPicker.setOnItemClickListener { _, _, position, _ -> customGender = choices[position] }
        fun showGender(name: String) {
            val gender = StandardCategoryRules.genderForName(name, customGender)
            genderPicker.setText(dataProcessor.categoryGenderToString(gender), false)
            genderPicker.isEnabled = StandardCategoryRules.inferIsManFromName(name) == null
        }
        showGender(category.name)
        nameEditText.doAfterTextChanged { showGender(it.toString()) }
        controlPointsLayout.isEnabled = race.raceType.courseEditRestriction == null
        controlPointsEditText.setText(getEditableControlPointsString())

        //TODO: Process the saving - this is just to preserve the filtering after screen rotation
        raceTypePicker.isSaveEnabled = false
    }


    private var assignedCodes = emptySet<Int>()

    // Preserve imported mixed-event radio classes when editing a name or category.
    private fun canEditFootSettings() = args.race.raceType == RaceType.ORIENTEERING &&
        category.toEventCategory().format?.radio != true

    private fun showFootSettings(root: View) {
        root.findViewById<View>(R.id.foot_settings).visibility = View.VISIBLE
        assignedCodes = selectedRaceViewModel.getControlPointsByCategory(category.id).map { it.siCode }.toSet()
        val form = FootCourseForm.from(category.toEventCategory(), assignedCodes, args.race.timeLimit.seconds)
        val picker = root.findViewById<Spinner>(R.id.foot_format)
        val choices = FootCourseForm.formats
        picker.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, choices.map { it.title })
        picker.setSelection(choices.indexOf(form.format).coerceAtLeast(0))
        picker.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, item: View?, position: Int, id: Long) {
                root.findViewById<View>(R.id.score_settings).visibility =
                    if (choices[position] == CourseFormat.SCORE_O) View.VISIBLE else View.GONE
            }
        }
        root.findViewById<EditText>(R.id.score_values).setText(form.values)
        root.findViewById<EditText>(R.id.score_duration).setText(form.duration)
        root.findViewById<EditText>(R.id.score_interval).setText(form.interval)
        root.findViewById<EditText>(R.id.score_deduction).setText(form.deduction)
        root.findViewById<CheckBox>(R.id.score_mass).isChecked = form.massStart
        root.findViewById<CheckBox>(R.id.score_ties).isChecked = form.breakTiesByTime
    }

    private fun saveFootSettings(): Boolean {
        if (!canEditFootSettings()) return true
        val root = requireView()
        fun text(id: Int) = root.findViewById<EditText>(id).text.toString()
        val format = FootCourseForm.formats[root.findViewById<Spinner>(R.id.foot_format).selectedItemPosition]
        val form = FootCourseForm(format, text(R.id.score_duration), text(R.id.score_deduction),
            text(R.id.score_interval), text(R.id.score_values), root.findViewById<CheckBox>(R.id.score_mass).isChecked,
            root.findViewById<CheckBox>(R.id.score_ties).isChecked)
        // Keep Room keys and encrypted geometry. Only copy the validated scoring settings.
        val saved = runCatching { form.applyTo(category.toEventCategory(), assignedCodes).toRoomCategory() }
            .getOrElse {
                val field = root.findViewById<EditText>(R.id.score_values)
                field.requestFocus()
                field.error = it.message
                return false
            }
        category.courseFormat = saved.courseFormat
        category.scoreValues = saved.scoreValues
        category.scoreRules = saved.scoreRules
        return true
    }

    private fun checkFields(): Boolean {
        var valid = true

        if (nameEditText.text?.isBlank() == true) {
            nameEditText.error = getString(R.string.general_required)
            valid = false
        }
        //Check if the name is unique
        else {
            val name = nameEditText.text.toString()
            val orig = selectedRaceViewModel.getCategoryByName(name, args.race.id)
            if (orig != null && orig.id != category.id) {
                valid = false
                nameEditText.error = getString(R.string.category_exists)
            }
        }

        if (args.race.raceType.courseEditRestriction == null && controlPointsEditText.text.toString().isNotBlank()) {
            val text = controlPointsEditText.text.toString().trim()

            try {
                getControlPointsFromEditorString(
                    text,
                    category.id
                )
            } catch (e: Exception) {
                controlPointsLayout.error = e.message
                valid = false
            }
        }
        if (!valid) SoundProcessor.makeErrorSound(requireContext())
        return valid
    }

    private fun setButtons() {
        controlPointsEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                controlPointsLayout.error = ""
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        okButton.setOnClickListener {
            if (checkFields() && saveFootSettings()) {
                category.name = nameEditText.text.toString().trim()

                if (maxAgeEditText.text.toString().isNotBlank()) {
                    category.maxAge = (maxAgeEditText.text.toString().trim()).toInt()
                } else {
                    category.maxAge = null
                }

                if (lengthEditText.text?.isBlank() == false) {
                    category.length = lengthEditText.text.toString().trim().toInt()
                }
                if (climbEditText.text?.isBlank() == false) {
                    category.climb = climbEditText.text.toString().trim().toInt()
                }

                //Set the data from pickers
                category.gender = StandardCategoryRules.genderForName(category.name, customGender)

                category.differentProperties = false
                category.raceType = null
                category.categoryBand = null
                category.timeLimit = null
                val controlPointsString =
                    controlPointsEditText.text.toString().trim()
                // A metadata edit must leave imported visit rows and their identities intact.
                val controlPoints = if (args.race.raceType.courseEditRestriction != null) null else getControlPointsFromEditorString(
                    controlPointsString,
                    category.id
                )
                selectedRaceViewModel.createOrUpdateCategory(category, controlPoints, manualEdit = true)

                setFragmentResult(
                    REQUEST_CATEGORY_MODIFICATION,
                    Bundle().apply {
                        putBoolean(BUNDLE_KEY_CREATE, args.create)
                        putInt(BUNDLE_KEY_POSITION, args.position)
                        putString(BUNDLE_KEY_CATEGORY_ID, category.id.toString())
                    }
                )
                dialog?.dismiss()
            }
        }

        cancelButton.setOnClickListener {
            dialog?.cancel()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("customGender", customGender.name)
    }

    private fun getEditableControlPointsString(): String {
        if (!args.create && args.race.raceType.courseEditRestriction != null) {
            return ControlPointsHelper.prescribedVisitText(selectedRaceViewModel.getControlPointsByCategory(category.id))
        }
        if (!shouldUseAliasEditor() || args.create) {
            return category.controlPointsString
        }
        val controlPointAliases = runBlocking {
            dataProcessor.getControlPointAliasesByCategory(category.id)
        }
        return if (controlPointAliases.isEmpty()) {
            category.controlPointsString
        } else {
            ControlPointsHelper.getEditableStringFromControlPointAliases(
                controlPointAliases,
                requireContext()
            )
        }
    }

    private fun getControlPointsFromEditorString(
        input: String,
        categoryId: UUID
    ) =
        ControlPointsHelper.getControlPointsFromDisplayString(
            input, categoryId, args.race.raceType, getRaceAliases(), requireContext()
        )

    private fun shouldUseAliasEditor(): Boolean =
        args.race.raceType != RaceType.ORIENTEERING &&
                ControlPointsHelper.shouldUseAliases(requireContext())

    private fun getRaceAliases(): List<Alias> =
        selectedRaceViewModel.getAliasesByRace(args.race.id)

    companion object {
        const val REQUEST_CATEGORY_MODIFICATION = "REQUEST_CATEGORY_MODIFICATION"
        const val BUNDLE_KEY_CREATE = "BUNDLE_KEY_CREATE"
        const val BUNDLE_KEY_POSITION = "BUNDLE_KEY_POSITION"
        const val BUNDLE_KEY_CATEGORY_ID = "BUNDLE_KEY_CATEGORY_ID"
    }
}
