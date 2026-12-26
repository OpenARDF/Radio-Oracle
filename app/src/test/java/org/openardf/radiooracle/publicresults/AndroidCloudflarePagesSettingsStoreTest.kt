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

package org.openardf.radiooracle.publicresults

import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflarePagesPublishSettings
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflarePagesSettingsStore
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflareTransfer
import org.openardf.radiooracle.backend.publicresults.AndroidPublicResultsRetentionMode
import org.openardf.radiooracle.shared.publicresults.CloudflareSettingsTransfer
import org.openardf.radiooracle.shared.publicresults.TransferSettings
import org.openardf.radiooracle.ui.settings.CloudflareSettingsFragment
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class AndroidCloudflarePagesSettingsStoreTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun clearPreferences() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        context.getSharedPreferences("cloudflare_pages", 0).edit().clear().commit()
    }

    @After
    fun cleanUpPreferences() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        context.getSharedPreferences("cloudflare_pages", 0).edit().clear().commit()
    }

    @Test
    fun upgradeMovesOnlyCloudflareSettingsToBackupExcludedPreferences() {
        val old = PreferenceManager.getDefaultSharedPreferences(context)
        val key = AndroidCloudflarePagesSettingsStore.API_TOKEN_KEY
        old.edit().putString(key, "canary").putString("unrelated", "keep").commit()
        assertEquals("canary", AndroidCloudflarePagesSettingsStore.read(context).apiToken)
        assertFalse(old.contains(key))
        assertEquals("keep", old.getString("unrelated", null))
        // Neither device migration nor cloud backup should act as a second transfer channel.
        val files = listOf(R.xml.backup_rules to 1,
            R.xml.data_extraction_rules to 2)
        for ((resource, count) in files) {
            var excluded = 0
            context.resources.getXml(resource).use { parser ->
                while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "exclude" &&
                        parser.getAttributeValue(null, "domain") == "sharedpref" &&
                        parser.getAttributeValue(null, "path") == "cloudflare_pages.xml") excluded++
                }
            }
            assertEquals(count, excluded)
        }
        AndroidCloudflarePagesSettingsStore.write(context, AndroidCloudflarePagesPublishSettings(apiToken = "new"))
        old.edit().putString(key, "stale").commit()
        assertEquals("new", AndroidCloudflarePagesSettingsStore.read(context).apiToken)
        assertFalse(old.contains(key))
    }

    private fun pending(): CloudflareSettingsTransfer.Pending {
        val offer = CloudflareSettingsTransfer.Offer(
            TransferSettings("openardf-results-staging", "trial", "b".repeat(32), "synthetic", true), "10.0.0.2", 8080)
        val phone = CloudflareSettingsTransfer.Receiver(offer.qr)
        return phone.open(offer.respond(phone.request))
    }

    @Test
    fun confirmationShowsTheDestinationAndRemovalWarningWithoutTheToken() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Theme_RadioOracle)
        val activity = controller.setup().get()
        try {
            val screen = CloudflareSettingsFragment()
            activity.supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
            fun prompt(): AlertDialog {
                screen.askToReplace(pending())
                return ShadowDialog.getLatestDialog() as AlertDialog
            }
            val dialog = prompt()
            val message = requireNotNull(dialog.findViewById<TextView>(android.R.id.message)).text.toString()
            assertTrue(message.contains("openardf-results-staging\nBranch: trial\n"))
            assertTrue(message.contains("remove previous events"))
            assertFalse(message.contains("synthetic") || message.contains("b".repeat(32)))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(AndroidCloudflarePagesSettingsStore.read(context).apiToken.isEmpty())
            prompt().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val key = AndroidCloudflarePagesSettingsStore.API_TOKEN_KEY
            val saved = requireNotNull(screen.findPreference<EditTextPreference>(key))
            assertEquals(context.getString(R.string.cloudflare_api_token_saved), saved.summary)
            assertEquals("synthetic", AndroidCloudflarePagesSettingsStore.read(context).apiToken)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun cancelLeavesExistingSettingsAloneAndConfirmationReplacesAllFiveFieldsOnce() {
        val original = AndroidCloudflarePagesPublishSettings(accountId = "original", apiToken = "existing")
        AndroidCloudflarePagesSettingsStore.write(context, original)
        val cancelled = pending()
        assertTrue(!AndroidCloudflareTransfer.finish(context, cancelled, false))
        assertTrue(!AndroidCloudflareTransfer.finish(context, cancelled, true))
        assertEquals(original, AndroidCloudflarePagesSettingsStore.read(context))
        val accepted = pending()
        assertTrue(AndroidCloudflareTransfer.finish(context, accepted, true))
        assertEquals(AndroidCloudflarePagesPublishSettings("openardf-results-staging", "trial", "b".repeat(32),
            "synthetic", AndroidPublicResultsRetentionMode.REPLACE_PREVIOUS), AndroidCloudflarePagesSettingsStore.read(context))
        assertTrue(!AndroidCloudflareTransfer.finish(context, accepted, true))
    }

    @Test
    fun diagnosticTextNeverExposesCloudflareCredentials() {
        val settings = AndroidCloudflarePagesPublishSettings(accountId = "secret-account", apiToken = "secret-token")
        assertTrue("secret-" !in settings.toString())
    }

    @Test
    fun rejectionAppliesOnlyToTheRejectedSettingsAndCanBeClearedForRetry() {
        val rejected = AndroidCloudflarePagesPublishSettings(
            accountId = "account",
            apiToken = "token"
        )
        AndroidCloudflarePagesSettingsStore.recordRejection(context, rejected)

        assertTrue(AndroidCloudflarePagesSettingsStore.isRejected(context, rejected))
        assertFalse(
            AndroidCloudflarePagesSettingsStore.isRejected(
                context,
                rejected.copy(apiToken = "replacement-token")
            )
        )

        AndroidCloudflarePagesSettingsStore.clearRejection(context)

        assertFalse(AndroidCloudflarePagesSettingsStore.isRejected(context, rejected))
    }
}
