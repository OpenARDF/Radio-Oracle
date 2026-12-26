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

package org.openardf.radiooracle.ui.settings

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflareTransfer
import org.openardf.radiooracle.shared.publicresults.CloudflareSettingsTransfer
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflarePagesSettingsStore

class CloudflareSettingsFragment : PreferenceFragmentCompat() {
    private var confirmation: AlertDialog? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        // Migrate before inflating defaults so they cannot shadow a saved project or branch.
        AndroidCloudflarePagesSettingsStore.preferences(requireContext())
        preferenceManager.sharedPreferencesName = AndroidCloudflarePagesSettingsStore.FILE_NAME
        setPreferencesFromResource(R.xml.preferences_cloudflare, rootKey)
        bindPreferences()
    }

    private fun bindPreferences() {
        findPreference<Preference>("cloudflareTransfer")?.setOnPreferenceClickListener {
            scanSettings(it)
            true
        }
        listOf(
            AndroidCloudflarePagesSettingsStore.PROJECT_NAME_KEY,
            AndroidCloudflarePagesSettingsStore.BRANCH_KEY,
            AndroidCloudflarePagesSettingsStore.ACCOUNT_ID_KEY,
            AndroidCloudflarePagesSettingsStore.API_TOKEN_KEY
        ).forEach { key ->
            findPreference<Preference>(key)?.setOnPreferenceChangeListener { _, _ ->
                AndroidCloudflarePagesSettingsStore.clearRejection(requireContext())
                true
            }
        }
        val token = findPreference<EditTextPreference>(
            AndroidCloudflarePagesSettingsStore.API_TOKEN_KEY
        )
        token?.setOnBindEditTextListener { editText ->
            editText.isSaveEnabled = false
            editText.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            editText.inputType =
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        token?.summaryProvider = androidx.preference.Preference.SummaryProvider<EditTextPreference> {
            if (it.text.isNullOrBlank()) {
                getString(R.string.cloudflare_api_token_missing)
            } else {
                getString(R.string.cloudflare_api_token_saved)
            }
        }
    }

    private fun scanSettings(action: Preference) {
        val owner = viewLifecycleOwner
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        action.isEnabled = false
        GmsBarcodeScanning.getClient(requireActivity(), options).startScan()
            .addOnCompleteListener { task ->
                if (viewLifecycleOwnerLiveData.value !== owner) return@addOnCompleteListener
                if (task.isCanceled) {
                    action.isEnabled = true
                    return@addOnCompleteListener
                }
                val code = if (task.isSuccessful) task.result?.rawValue.orEmpty() else ""
                owner.lifecycleScope.launch {
                    // Neither the scanned code nor exception details belong in saved state or diagnostics.
                    val pending = withContext(Dispatchers.IO) {
                        runCatching { AndroidCloudflareTransfer.download(code) }.getOrNull()
                    }
                    action.isEnabled = true
                    if (pending == null) transferFailed() else askToReplace(pending)
                }
            }
    }

    private fun transferFailed() {
        Toast.makeText(requireContext(), R.string.cloudflare_transfer_failed, Toast.LENGTH_LONG).show()
    }

    internal fun askToReplace(pending: CloudflareSettingsTransfer.Pending) {
        val mode = getString(if (pending.replacePrevious) R.string.cloudflare_transfer_replace
            else R.string.cloudflare_transfer_retain)
        confirmation = AlertDialog.Builder(requireContext())
            .setTitle(R.string.cloudflare_transfer_confirm)
            .setMessage(getString(R.string.cloudflare_transfer_destination, pending.project, pending.branch, mode))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.cloudflare_transfer_save) { _, _ ->
                if (AndroidCloudflareTransfer.finish(requireContext(), pending, true)) {
                    // Rebind all preferences together so editing a field cannot restore the old token.
                    setPreferencesFromResource(R.xml.preferences_cloudflare, null)
                    bindPreferences()
                    Toast.makeText(requireContext(), R.string.cloudflare_transfer_saved, Toast.LENGTH_SHORT).show()
                } else transferFailed()
            }
            .setOnDismissListener { pending.consume(false) }
            .show()
    }

    override fun onDestroyView() {
        confirmation?.dismiss()
        confirmation = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<Toolbar>(R.id.settings_toolbar)?.let { toolbar ->
            toolbar.title = getString(R.string.global_settings)
            toolbar.subtitle = getString(R.string.preferences_cloudflare)
            val color = ContextCompat.getColor(requireContext(), R.color.white)
            toolbar.setTitleTextColor(color)
            toolbar.setSubtitleTextColor(color)
        }
    }
}
