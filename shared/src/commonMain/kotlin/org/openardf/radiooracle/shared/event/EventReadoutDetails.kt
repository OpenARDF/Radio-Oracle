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

package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.PunchStatus
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.results.prescribedPunchLabel
import org.openardf.radiooracle.shared.results.prescribedVisitNumbers
import org.openardf.radiooracle.shared.domain.ResultStatus
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.domain.toResultStatusCode
import org.openardf.radiooracle.shared.sportident.SportIdentReadoutTiming
import org.openardf.radiooracle.shared.sportident.SportIdentRunTimingStatus
import org.openardf.radiooracle.shared.sportident.SportIdentTimingIssue
import org.openardf.radiooracle.shared.time.DurationFormatter

/** Shared read-only readout row for matched and unmatched SI-card data. */
data class EventReadoutDetails(
    val id: String,
    val siNumberText: String,
    val competitorName: String,
    val matched: Boolean,
    val resultStatus: ResultStatus,
    val automaticStatus: Boolean,
    val statusLabel: String,
    val pointsText: String,
    val runTimeText: String,
    val punchCodesText: String,
    val hasWarning: Boolean,
    val issueExplanation: String?,
    val isRentedSiCard: Boolean
) {
    companion object {
        /** Builds readout display rows for competitor-linked and unmatched readouts. */
        fun from(raceData: EventRaceData, useAliases: Boolean = true): List<EventReadoutDetails> {
            val controlLabelsByCode = raceData.controls.associateBy(
                keySelector = { it.siCode },
                valueTransform = { it.publicLabel?.takeIf(String::isNotBlank) ?: it.label }
            )
            val matched = raceData.resultCompetitorData().mapNotNull { competitorData ->
                val readoutData = competitorData.readoutData ?: return@mapNotNull null
                fromReadout(
                    readoutData = readoutData,
                    competitorName = competitorData.competitorCategory.competitor.fullName(),
                    visits = raceData.prescribedVisitNumbers(readoutData.result.categoryId ?: competitorData.competitorCategory.competitor.categoryId, readoutData.punches),
                    matched = true,
                    isRentedSiCard = competitorData.competitorCategory.competitor.siRent,
                    raceType = raceData.race.raceType,
                    useAliases = useAliases,
                    controlLabelsByCode = controlLabelsByCode
                )
            }
            val unmatched = raceData.unmatchedReadoutData.map { readoutData ->
                fromReadout(
                    readoutData = readoutData,
                    competitorName = readoutData.result.cardName ?: "",
                    matched = false,
                    isRentedSiCard = false,
                    raceType = raceData.race.raceType,
                    useAliases = useAliases,
                    controlLabelsByCode = controlLabelsByCode
                )
            }
            return matched + unmatched
        }

        private fun fromReadout(
            readoutData: EventReadoutData,
            competitorName: String,
            matched: Boolean,
            isRentedSiCard: Boolean,
            raceType: RaceType,
            useAliases: Boolean,
            controlLabelsByCode: Map<Int, String>,
            visits: List<Int?> = emptyList()
        ): EventReadoutDetails {
            val result = readoutData.result
            val blocksScoreAndRunTime = readoutData.blocksScoreAndRunTimeDisplay()
            return EventReadoutDetails(
                id = result.id,
                siNumberText = result.siNumber?.toString() ?: "",
                competitorName = competitorName,
                matched = matched,
                resultStatus = result.resultStatus,
                automaticStatus = result.automaticStatus,
                statusLabel = result.resultStatus.toDisplayLabel(),
                pointsText = if (blocksScoreAndRunTime) "" else result.points.toString(),
                runTimeText = if (blocksScoreAndRunTime) {
                    readoutData.blockedRunTimeStatusCode()
                } else {
                    DurationFormatter.secondsToFormattedString(result.runTimeSeconds, useMinutes = false)
                },
                punchCodesText = readoutData.displayPunchCodes(" ", raceType, useAliases, controlLabelsByCode, visits),
                hasWarning = readoutData.hasReadoutWarning(),
                issueExplanation = readoutData.readoutIssueExplanation(),
                isRentedSiCard = isRentedSiCard
            )
        }
    }
}

/** Raw card codes remain available even when a punch has no matching course visit. */
internal fun EventReadoutData.displayPunchCodes(separator: String, raceType: RaceType, useAliases: Boolean,
                                               labels: Map<Int, String>, visits: List<Int?>): String =
    punches.mapIndexedNotNull { index, entry ->
        val punch = entry.punch
        if (punch.punchType != SIRecordType.CONTROL) return@mapIndexedNotNull null
        when {
            raceType == RaceType.ORIENTEERING -> prescribedPunchLabel(visits.getOrNull(index), punch.siCode)
            useAliases -> labels[punch.siCode] ?: entry.alias?.name ?: punch.siCode.toString()
            else -> punch.siCode.toString()
        }
    }.joinToString(separator)

/** Shared status/warning decisions for readout and result displays on every platform. */
data class EventReadoutDisplayState(
    val blocksScoreAndRunTime: Boolean,
    val hasWarning: Boolean,
    val blockedRunTimeStatusCode: String,
    val issueExplanation: String?
)

/** Builds platform-neutral readout display state from the shared event model. */
fun EventReadoutData.toDisplayState(): EventReadoutDisplayState =
    EventReadoutDisplayState(
        blocksScoreAndRunTime = blocksScoreAndRunTimeDisplay(),
        hasWarning = hasReadoutWarning(),
        blockedRunTimeStatusCode = blockedRunTimeStatusCode(),
        issueExplanation = readoutIssueExplanation()
    )

internal fun EventReadoutData.blocksScoreAndRunTimeDisplay(): Boolean =
    // IOF permits elapsed times without card clock timestamps.
    result.resultStatus == ResultStatus.ERROR ||
        (result.sourcePosition == null && hasTimingOrPunches() && readoutTiming().blocksResult)

internal fun EventReadoutData.hasReadoutWarning(): Boolean =
    blocksScoreAndRunTimeDisplay() ||
        (hasTimingOrPunches() && readoutTiming().issues.isNotEmpty()) ||
        punches.any { it.punch.punchStatus == PunchStatus.INVALID }

internal fun EventReadoutData.blockedRunTimeStatusCode(): String =
    if (hasTimingOrPunches() && readoutTiming().blocksResult) {
        ResultStatus.ERROR.toResultStatusCode()
    } else {
        result.resultStatus.toResultStatusCode()
    }

fun EventReadoutData.readoutIssueExplanation(): String? {
    val explanations = buildList {
        val timingIssues = if (hasTimingOrPunches()) {
            readoutTiming().issues
        } else {
            emptyList()
        }
        if (hasTimingOrPunches()) {
            addAll(timingIssues.toDisplayExplanations())
        }
        val timingInvalidControlIndices = timingIssues.timingInvalidControlIndices()
        val invalidControlIndices = punches
            .filter { it.punch.punchType == SIRecordType.CONTROL }
            .mapIndexedNotNull { index, aliasPunch ->
                if (aliasPunch.punch.punchStatus == PunchStatus.INVALID &&
                    index + 1 !in timingInvalidControlIndices
                ) {
                    index + 1
                } else {
                    null
                }
            }
        if (invalidControlIndices.isNotEmpty()) {
            add(invalidControlIndices.toInvalidControlExplanation())
        }
        if (isEmpty() && result.resultStatus == ResultStatus.ERROR) {
            add("The result status is set to Error manually.")
        }
    }
    return explanations.takeIf { it.isNotEmpty() }?.joinToString(" ")
}

private fun EventReadoutData.hasTimingOrPunches(): Boolean =
    result.startTimeSeconds != null ||
        result.finishTimeSeconds != null ||
        punches.isNotEmpty()

private fun EventReadoutData.readoutTiming() =
    SportIdentReadoutTiming.calculate(
        startSeconds = result.startTimeSeconds,
        finishSeconds = result.finishTimeSeconds,
        controlSeconds = controlPunchSeconds()
    )

private fun EventReadoutData.controlPunchSeconds(): List<Long> =
    punches
        .filter { it.punch.punchType == SIRecordType.CONTROL }
        .map { it.punch.siTimeSeconds }

private fun List<SportIdentTimingIssue>.toDisplayExplanations(): List<String> =
    buildList {
        if (this@toDisplayExplanations.any { it.status == SportIdentRunTimingStatus.MISSING_START_OR_FINISH }) {
            add("The card is missing a start or finish time.")
        }

        val finishBeforeControlIndices = controlIndicesFor(SportIdentRunTimingStatus.FINISH_BEFORE_CONTROL)
        val finishTargets = buildList {
            if (finishBeforeControlIndices.isNotEmpty()) {
                add(finishBeforeControlIndices.toControlPunchText())
            }
            if (this@toDisplayExplanations.any { it.status == SportIdentRunTimingStatus.FINISH_BEFORE_START }) {
                add("Start SI Time")
            }
        }
        if (finishTargets.isNotEmpty()) {
            add("Finish time is before ${finishTargets.toSentenceList()}.")
        }

        val controlsNotAfterStart = controlIndicesFor(SportIdentRunTimingStatus.CONTROL_NOT_AFTER_START)
        if (controlsNotAfterStart.isNotEmpty()) {
            val verb = if (controlsNotAfterStart.size == 1) "is" else "are"
            add("${controlsNotAfterStart.toControlPunchText().capitalizeFirst()} $verb not after Start SI Time.")
        }

        val controlsNotAfterPrevious = controlIndicesFor(SportIdentRunTimingStatus.CONTROL_NOT_AFTER_PREVIOUS_CONTROL)
        if (controlsNotAfterPrevious.isNotEmpty()) {
            val verb = if (controlsNotAfterPrevious.size == 1) "is" else "are"
            add("${controlsNotAfterPrevious.toControlPunchText().capitalizeFirst()} $verb not after the previous control punch.")
        }
    }

private fun List<SportIdentTimingIssue>.controlIndicesFor(status: SportIdentRunTimingStatus): List<Int> =
    filter { it.status == status }
        .mapNotNull { it.controlIndex }
        .map { it + 1 }
        .distinct()
        .sorted()

private fun List<SportIdentTimingIssue>.timingInvalidControlIndices(): Set<Int> =
    filter { issue ->
        issue.status == SportIdentRunTimingStatus.CONTROL_NOT_AFTER_START ||
            issue.status == SportIdentRunTimingStatus.CONTROL_NOT_AFTER_PREVIOUS_CONTROL
    }
        .mapNotNull { it.controlIndex }
        .map { it + 1 }
        .toSet()

private fun List<Int>.toInvalidControlExplanation(): String {
    val controlPunchText = toControlPunchText().capitalizeFirst()
    val verb = if (size == 1) "is" else "are"
    return "$controlPunchText $verb marked invalid for this course."
}

private fun List<Int>.toControlPunchText(): String {
    val noun = if (size == 1) "control punch" else "control punches"
    return "$noun ${toCompactIndexText()}"
}

private fun List<Int>.toCompactIndexText(): String {
    val sortedIndices = distinct().sorted()
    val segments = mutableListOf<String>()
    var rangeStart: Int? = null
    var previous: Int? = null
    sortedIndices.forEach { index ->
        val currentRangeStart = rangeStart
        val currentPrevious = previous
        if (currentRangeStart == null) {
            rangeStart = index
        } else if (currentPrevious != null && index != currentPrevious + 1) {
            segments += compactRangeSegments(currentRangeStart, currentPrevious)
            rangeStart = index
        }
        previous = index
    }
    val finalRangeStart = rangeStart
    val finalPrevious = previous
    if (finalRangeStart != null && finalPrevious != null) {
        segments += compactRangeSegments(finalRangeStart, finalPrevious)
    }
    return segments.toSentenceList()
}

private fun compactRangeSegments(start: Int, end: Int): List<String> =
    when {
        start == end -> listOf(start.toString())
        // "1 and 2" reads better than a range, while longer consecutive groups stay compact.
        end == start + 1 -> listOf(start.toString(), end.toString())
        else -> listOf("$start-$end")
    }

private fun List<String>.toSentenceList(): String =
    when (size) {
        0 -> ""
        1 -> first()
        2 -> joinToString(" and ")
        else -> dropLast(1).joinToString(", ") + ", and " + last()
    }

private fun String.capitalizeFirst(): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

/** English result-status labels matching the existing Android default resources. */
fun ResultStatus.toDisplayLabel(): String =
    when (this) {
        ResultStatus.OK -> "OK"
        ResultStatus.MISPUNCHED -> "Mispunched"
        ResultStatus.NO_RANKING -> "No ranking"
        ResultStatus.DISQUALIFIED -> "Disqualified"
        ResultStatus.DID_NOT_START -> "Did not start"
        ResultStatus.DID_NOT_FINISH -> "Did not finish"
        ResultStatus.OVER_TIME_LIMIT -> "Over time limit"
        ResultStatus.UNOFFICIAL -> "Unofficial"
        ResultStatus.ERROR -> "Error"
    }
