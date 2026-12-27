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

package org.openardf.radiooracle.backend.prints

import android.app.Application
import android.content.Context
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.room.entity.Category
import org.openardf.radiooracle.backend.room.entity.Competitor
import org.openardf.radiooracle.backend.room.entity.ControlPoint
import org.openardf.radiooracle.backend.room.entity.Punch
import org.openardf.radiooracle.backend.room.entity.embeddeds.AliasPunch
import org.openardf.radiooracle.backend.room.entity.embeddeds.CompetitorCategory
import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.PunchStatus
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.backend.room.entity.Result
import org.openardf.radiooracle.backend.room.entity.embeddeds.ResultData
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.domain.RaceType
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class PrintProcessorTest {
    @Test
    fun retainsApplicationContextInsteadOfTransientActivityContext() {
        val application: Application = RuntimeEnvironment.getApplication()
        val activityContext = mock(Context::class.java)
        `when`(activityContext.applicationContext).thenReturn(application)

        val processor = PrintProcessor(activityContext, mock(DataProcessor::class.java))

        val retainedContext = processor.javaClass.getDeclaredField("appContext").run {
            isAccessible = true
            get(processor)
        }
        assertSame(application, retainedContext)
    }

    @Test
    fun finishTicketUsesRaceOwnedByResult() = runTest {
        val resultRaceId = UUID.fromString("00000000-0000-0000-0000-000000000002")
        val dataProcessor = mock(DataProcessor::class.java)
        `when`(dataProcessor.getRace(resultRaceId)).thenReturn(
            race(id = resultRaceId, name = "Series Day 2")
        )
        val processor = PrintProcessor(RuntimeEnvironment.getApplication(), dataProcessor)
        val resultData = ResultData(
            result = Result().copy(raceId = resultRaceId),
            punches = emptyList(),
            competitorCategory = null
        )

        val formatted = processor.formatFinishTicket(resultData)

        assertTrue(formatted?.startsWith("[C]<b>Series Day 2</b>\n") == true)
    }

    @Test
    fun sprintTicketResolvesTheSharedStationFromTheResultsCategory() = runTest {
        val event = race().copy(raceType = RaceType.SPRINT, raceLevel = RaceLevel.REGIONAL)
        val category = Category("Sprint").copy(raceId = event.id)
        val data = mock(DataProcessor::class.java)
        `when`(data.getRace(event.id)).thenReturn(event)
        `when`(data.getAliasesByRace(event.id)).thenReturn(emptyList())
        // Room stores the beacon once even though the runner punches it twice.
        val course = listOf(31, 41, 99).mapIndexed { i, code ->
            ControlPoint(code).copy(categoryId = category.id, order = i + 1,
                type = if (code == 99) ControlPointType.BEACON else ControlPointType.CONTROL)
        }
        `when`(data.getControlPointsByCategory(category.id)).thenReturn(course)
        val punches = listOf(31, 99, 41, 99).mapIndexed { i, code ->
            AliasPunch(Punch().copy(siCode = code, order = i + 1, punchStatus = PunchStatus.VALID))
        }
        val result = ResultData(Result().copy(raceId = event.id), punches.reversed(), CompetitorCategory(Competitor(), category))
        val ticket = requireNotNull(PrintProcessor(RuntimeEnvironment.getApplication(), data).formatFinishTicket(result))
        // A Room relation may return rows in any order, even on a reprint.
        assertEquals(listOf("1 (1)", "2 (Sp)", "3 (1F)", "4 (B)"),
            ticket.lines().filter { " (" in it }.map { it.removePrefix("[L]").take(14).trimEnd() })
    }

    @Test
    fun printResultsFailsInsteadOfThrowingWhenReadyFlagHasNoPrinter() = runTest {
        val processor = PrintProcessor(RuntimeEnvironment.getApplication(), mock(DataProcessor::class.java))
        processor.javaClass.getDeclaredField("printerReady").apply {
            isAccessible = true
            set(processor, true)
        }

        val result = processor.printResults(emptyList(), race())

        assertEquals(PrintAttemptResult.FAILED, result)
    }

    private fun race(
        id: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001"),
        name: String = "Test Race"
    ): Race =
        Race(
            id = id,
            name = name,
            apiKey = "",
            startDateTime = LocalDateTime.of(2026, 1, 1, 9, 0),
            raceType = RaceType.CLASSIC,
            raceLevel = RaceLevel.PRACTICE,
            raceBand = RaceBand.M80,
            timeLimit = Duration.ofHours(2)
        )
}
