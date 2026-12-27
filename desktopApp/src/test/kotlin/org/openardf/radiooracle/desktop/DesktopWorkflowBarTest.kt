// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import java.nio.file.Files
import java.nio.file.Path
import org.jetbrains.skia.Image
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.domain.RaceType

class DesktopWorkflowBarTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun brightFrameFollowsOnlyTheSelectedRaceWorkflow() {
        val selected = mutableStateOf(DesktopWorkflow.Setup)
        val ready = DesktopNavigationReadiness(
            hasEventFile = true, hasRaceOpsData = true, hasSeriesContext = true,
            raceType = RaceType.CLASSIC, raceLevel = RaceLevel.PRACTICE, raceBand = RaceBand.M80
        )
        rule.setContent {
            MaterialTheme {
                WorkflowBar(selected.value, ready, null) { workflow, _ -> selected.value = workflow }
            }
        }

        val buttons = listOf("Setup", "Race Ops", "Results").map { rule.onNodeWithText("80m Classic\n$it") }
        val bar = rule.onRoot().captureToImage()
        val path = Path.of("build/reports/workflow-selection.png")
        Files.createDirectories(path.parent)
        Files.write(path, Image.makeFromBitmap(bar.asSkiaBitmap()).encodeToData()!!.bytes)
        for (active in buttons) {
            active.performClick()
            for (button in buttons) {
                // Sample away from rounded corners and the two-line label, in display units.
                val pixels = button.captureToImage().toPixelMap()
                val whitePixels = (0 until with(rule.density) { 8.dp.roundToPx() }).count { y ->
                    pixels[pixels.width / 4, y] == DesktopPalette.White
                }
                assertEquals("Only the active button should have a broad white frame",
                    button === active, whitePixels >= with(rule.density) { 3.dp.roundToPx() })
                if (button === active) button.assertIsSelected() else button.assertIsNotSelected()
            }
        }
    }

    @Test
    fun exploringADisabledWorkflowPreservesItsWarningAndDoesNotEnableIt() {
        rule.setContent {
            MaterialTheme {
                WorkflowBar(DesktopWorkflow.RaceOps, DesktopNavigationReadiness(), DesktopWorkflow.RaceOps) { _, _ -> }
            }
        }
        val ops = rule.onNodeWithText("Race Ops").assertIsSelected().assertIsNotEnabled()
        val pixels = ops.captureToImage().toPixelMap()
        assertEquals(DesktopPalette.Warning, pixels[pixels.width / 4, pixels.height / 2])
        rule.onNodeWithText("Setup").assertIsNotSelected().assertIsEnabled()
        rule.onNodeWithText("Results").assertIsNotSelected().assertIsNotEnabled()
    }
}
