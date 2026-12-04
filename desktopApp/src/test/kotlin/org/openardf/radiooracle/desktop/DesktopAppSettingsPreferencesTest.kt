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

package org.openardf.radiooracle.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus

class DesktopAppSettingsPreferencesTest {
    @Test
    fun eraseHistoryDefaultsOffAndRestoresEitherOperatorChoice() {
        // Never touch the operator's actual erase preference from the test process.
        val root = java.util.prefs.Preferences.userRoot()
        val name = "radio-oracle-test-" + java.util.UUID.randomUUID()
        val store = root.node(name)
        try {
            assertEquals(false, DesktopAppSettingsPreferences.eraseHistoryAfterSync(store))
            for (enabled in listOf(true, false)) {
                DesktopAppSettingsPreferences.setEraseHistoryAfterSync(enabled, store)
                store.flush()
                assertEquals(enabled, DesktopAppSettingsPreferences.eraseHistoryAfterSync(root.node(name)))
            }
        } finally {
            store.removeNode()
        }
    }

    @Test
    fun normalizesTinyWindowBoundsToMinimumUsableSize() {
        val bounds = DesktopWindowBounds(x = 40, y = 50, width = 320, height = 240).normalized()

        assertEquals(
            DesktopWindowBounds(
                x = 40,
                y = 50,
                width = DesktopWindowBounds.MIN_WIDTH,
                height = DesktopWindowBounds.MIN_HEIGHT
            ),
            bounds
        )
    }

    @Test
    fun rejectsInvalidWindowLocations() {
        assertNull(DesktopWindowBounds(x = 40_000, y = 50, width = 1200, height = 800).normalized())
    }

    @Test
    fun restoresSavedPublicResultsRetentionModeWithSafeDefault() {
        assertEquals(
            DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS,
            desktopPublicResultsRetentionMode(DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS.name)
        )
        assertEquals(
            DesktopPublicResultsRetentionMode.RETAIN_PREVIOUS,
            desktopPublicResultsRetentionMode("unknown")
        )
        assertEquals(
            DesktopPublicResultsRetentionMode.RETAIN_PREVIOUS,
            desktopPublicResultsRetentionMode(null)
        )
    }

    @Test
    fun restoresSavedPublicationStatusWithPreliminaryAsSafeDefault() {
        assertEquals(
            PublicResultsPublicationStatus.OFFICIAL,
            desktopPublicResultsPublicationStatus(PublicResultsPublicationStatus.OFFICIAL.name)
        )
        assertEquals(
            PublicResultsPublicationStatus.PRELIMINARY,
            desktopPublicResultsPublicationStatus("unknown")
        )
        assertEquals(
            PublicResultsPublicationStatus.PRELIMINARY,
            desktopPublicResultsPublicationStatus(null)
        )
    }
}
