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

package org.openardf.radiooracle.shared.printing

import org.openardf.radiooracle.shared.event.resultCompetitorData
import org.openardf.radiooracle.shared.results.prescribedVisitNumbers
import org.openardf.radiooracle.shared.results.prescribedPunchLabel
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.domain.toResultStatusCode
import org.openardf.radiooracle.shared.event.EventAliasPunch
import org.openardf.radiooracle.shared.event.EventControl
import org.openardf.radiooracle.shared.event.EventCompetitorCategory
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.EventReadoutData
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.effectiveLengthMeters
import org.openardf.radiooracle.shared.event.toDisplayLabel
import org.openardf.radiooracle.shared.time.DurationFormatter

/** Shared ESC/POS-formatted finish-ticket text, independent of printer transport. */
object FinishTicketRenderer {
    fun render(
        raceData: EventRaceData,
        resultId: String,
        charactersPerLine: Int = DEFAULT_CHARACTERS_PER_LINE,
        useMinuteTimeFormat: Boolean = false,
        useAliases: Boolean = true,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo>? = null
    ): String {
        val readoutContext = raceData.findReadoutContext(resultId)
            ?: error("No readout found for result $resultId.")
        val result = readoutContext.readoutData.result
        val competitor = readoutContext.competitorCategory
        val competitorName = (
            competitor?.competitor?.fullName() ?: result.cardName ?: "?"
            ).truncate(charactersPerLine)
        val categoryName = competitor?.category?.name ?: "?"
        val siNumber = "SI: ${result.siNumber ?: "?"}"
        val bibNumber = competitor?.competitor?.bibNumber?.takeIf { it.isNotBlank() }
        // Score-O shows the deduction and net separately, including a net of zero.
        val score = result.score?.display()?.replace(" · ", "\n[R]") ?: "Score: ${result.points}"
        val status = "Status: ${result.resultStatus.toResultStatusCode()}"
        val protectedCourseInfo = competitor?.category?.id?.let { categoryId ->
            protectedCourseInfoByCategoryId?.get(categoryId)
        }
        val effectiveLengthText = protectedCourseInfo?.effectiveLengthMeters()?.let { effectiveLength ->
            "Effective length: ${effectiveLength / 1000.0} km"
        }
        val runTime = "Run time: " +
            DurationFormatter.secondsToFormattedString(result.runTimeSeconds, useMinuteTimeFormat)

        return buildString {
            append("[C]<b>${raceData.race.name}</b>\n")
            append("[L]\n")
            append("[L]$competitorName\n")
            append("[L]$siNumber\n")
            bibNumber?.let { append("[L]Bib: $it\n") }
            append("[L]Category: $categoryName\n\n")
            append(
                readoutContext.readoutData.punches.formatPunches(
                    raceType = raceData.race.raceType,
                    controls = raceData.controls,
                    visits = raceData.prescribedVisitNumbers(result.categoryId ?: competitor?.category?.id, readoutContext.readoutData.punches),
                    useMinuteTimeFormat = useMinuteTimeFormat,
                    useAliases = useAliases,
                    charactersPerLine = charactersPerLine
                )
            )
            append("\n\n")
            effectiveLengthText?.let { append("[R]$it\n") }
            append("[R]<b>$runTime</b>\n")
            append("[R]$score\n")
            append("[R]$status\n")
        }
    }

    private fun EventRaceData.findReadoutContext(resultId: String): ReadoutContext? {
        resultCompetitorData().forEach { competitorData ->
            val readoutData = competitorData.readoutData
            if (readoutData?.result?.id == resultId) {
                return ReadoutContext(readoutData, competitorData.competitorCategory)
            }
        }
        unmatchedReadoutData.forEach { readoutData ->
            if (readoutData.result.id == resultId) {
                return ReadoutContext(readoutData, null)
            }
        }
        return null
    }

    private fun List<EventAliasPunch>.formatPunches(
        raceType: RaceType,
        controls: List<EventControl>,
        visits: List<Int?>,
        useMinuteTimeFormat: Boolean,
        useAliases: Boolean,
        charactersPerLine: Int
    ): String {
        val controlLabelsByCode = controls.associateBy(
            keySelector = { it.siCode },
            valueTransform = { it.publicLabel?.takeIf(String::isNotBlank) ?: it.label }
        )
        return mapIndexed { index, aliasPunch ->
            aliasPunch.format(visits.getOrNull(index), raceType, controlLabelsByCode, useMinuteTimeFormat, useAliases, charactersPerLine)
        }.joinToString("\n")
    }

    private fun EventAliasPunch.format(
        visitNumber: Int?,
        raceType: RaceType,
        controlLabelsByCode: Map<Int, String>,
        useMinuteTimeFormat: Boolean,
        useAliases: Boolean,
        charactersPerLine: Int
    ): String =
        when (punch.punchType) {
            SIRecordType.START ->
                "[L]${
                    FinishTicketTimeRowFormatter.format(
                        "Start",
                        punch.siTimeSeconds.toTimeOfDay(),
                        null,
                        charactersPerLine
                    )
                }"
            SIRecordType.FINISH ->
                "[L]${
                    FinishTicketTimeRowFormatter.format(
                        "Finish",
                        punch.siTimeSeconds.toTimeOfDay(),
                        punch.splitSeconds.toDuration(useMinuteTimeFormat),
                        charactersPerLine
                    )
                }"
            SIRecordType.CONTROL ->
                "[L]${
                    FinishTicketTimeRowFormatter.format(
                        formatCode(visitNumber, raceType, controlLabelsByCode, useAliases),
                        punch.siTimeSeconds.toTimeOfDay(),
                        punch.splitSeconds.toDuration(useMinuteTimeFormat),
                        charactersPerLine
                    )
                }"
            SIRecordType.CHECK -> ""
        }

    private fun EventAliasPunch.formatCode(
        visitNumber: Int?,
        raceType: RaceType,
        controlLabelsByCode: Map<Int, String>,
        useAliases: Boolean
    ): String {
        val displayCode = if (useAliases) {
            controlLabelsByCode[punch.siCode] ?: alias?.name ?: punch.siCode.toString()
        } else {
            punch.siCode.toString()
        }
        val code = if (raceType == RaceType.ORIENTEERING) prescribedPunchLabel(visitNumber, punch.siCode) else if (useAliases) {
            "${punch.order} ($displayCode)"
        } else {
            punch.siCode.toString()
        }
        return "$code${FinishTicketTimeRowFormatter.statusSuffix(punch.punchStatus)}"
    }

    private fun Long.toDuration(useMinuteTimeFormat: Boolean): String =
        DurationFormatter.secondsToFormattedString(this, useMinuteTimeFormat)

    private fun Long.toTimeOfDay(): String {
        val secondsInDay = 24 * 60 * 60
        val normalized = ((this % secondsInDay) + secondsInDay) % secondsInDay
        val hours = normalized / 3600
        val minutes = (normalized % 3600) / 60
        val seconds = normalized % 60
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }

    private fun String.truncate(maxLength: Int): String =
        if (maxLength > 0 && length > maxLength) take(maxLength) else this

    private data class ReadoutContext(
        val readoutData: EventReadoutData,
        val competitorCategory: EventCompetitorCategory?
    )

    private const val DEFAULT_CHARACTERS_PER_LINE = 32
}
