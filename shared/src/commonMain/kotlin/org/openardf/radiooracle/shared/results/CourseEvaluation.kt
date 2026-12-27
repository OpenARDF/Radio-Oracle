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

package org.openardf.radiooracle.shared.results

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.PunchStatus
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.domain.ResultStatus
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.event.ControlRoleLabelRules
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.EventCategory
import org.openardf.radiooracle.shared.event.ScoreBreakdown
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventAliasPunch
import org.openardf.radiooracle.shared.event.EventRaceData

/** Control definition reduced to the fields needed by the course evaluator. */
data class EvaluationControlPoint(
    val siCode: Int,
    val type: ControlPointType,
    /**
     * True for an elective radio-o control worth one point when punched.
     *
     * False for a required zero-point radio-o control, such as a Beacon or
     * Spectator control. This flag is intentionally ignored for orienteering,
     * where every course control is required and scoring follows ordered-course
     * completion rules. Radio-o CONTROL role entries are treated as scored
     * foxes even when imported legacy data incorrectly stores scored=false.
     */
    val scored: Boolean = type == ControlPointType.CONTROL,
    /** Public or display label used to distinguish sprint S, B, and fast-loop controls. */
    val label: String? = null,
    val randomOrder: Boolean = false
)

/** Share the scorer's occurrence matching with readout displays and finish tickets. */
fun EventRaceData.prescribedVisitNumbers(categoryId: String?, punches: List<EventAliasPunch>): List<Int?> {
    val category = categories.firstOrNull { it.category.id == categoryId } ?: return emptyList()
    if (category.category.effectiveRaceType(race) != RaceType.ORIENTEERING ||
        category.category.format == org.openardf.radiooracle.shared.event.CourseFormat.SCORE_O) return emptyList()
    return CourseEvaluator.evaluate(RaceType.ORIENTEERING, punches.map { EvaluationPunch(it.punch.siCode, it.punch.punchType) },
        evaluationControlPoints(category)).visitNumbers
}

fun prescribedPunchLabel(visit: Int?, siCode: Int): String = visit?.let { "$it ($siCode)" } ?: siCode.toString()

/** Punch definition reduced to the fields needed by the course evaluator. */
data class EvaluationPunch(
    val siCode: Int,
    val type: SIRecordType
)

/** Builds evaluator inputs from the race-level catalog, the authoritative source for station code and role. */
fun EventRaceData.evaluationControlPoints(categoryData: EventCategoryData): List<EvaluationControlPoint> =
    EventControlCatalog.mapAssignedVisits(categoryData, controls) { visit, control ->
        EvaluationControlPoint(
            siCode = control.siCode,
            type = control.type,
            scored = control.scored,
            label = control.publicLabel ?: control.label,
            randomOrder = visit.randomOrder
        )
    }

/** Course evaluation output: point total, final result status, and per-punch statuses. */
data class CourseEvaluation(
    val points: Int,
    val resultStatus: ResultStatus,
    val punchStatuses: List<PunchStatus>,
    /** One-based imported visit matched by each punch. Extra punches have no course number. */
    val visitNumbers: List<Int?> = emptyList(),
    val score: ScoreBreakdown? = null
)

/** Shared evaluator for ARDF/orienteering course completion rules. */
object CourseEvaluator {
    // Only assigned stations can earn points, once each. Unknowns and repeats remain
    // in the readout. Incomplete rules must never produce a plausible zero-point score.
    private fun scoreO(
        course: EventCategory, punches: List<EvaluationPunch>, controls: List<EvaluationControlPoint>, elapsed: Long
    ): CourseEvaluation {
        val rules = course.scoreRules
        val assigned = controls.map { it.siCode }.toSet()
        val claimed = mutableSetOf<Int>()
        val statuses = punches.map { punch ->
            when {
                punch.type != SIRecordType.CONTROL -> PunchStatus.VALID
                punch.siCode !in assigned -> PunchStatus.INVALID
                !claimed.add(punch.siCode) -> PunchStatus.DUPLICATE
                else -> PunchStatus.VALID
            }
        }
        if (rules == null || assigned.isEmpty() || assigned.any { (course.scoreValues[it] ?: -1) < 0 }) {
            return CourseEvaluation(0, ResultStatus.ERROR, statuses)
        }
        val gross = claimed.sumOf { course.scoreValues.getValue(it).toLong() }
        if (gross > Int.MAX_VALUE) return CourseEvaluation(0, ResultStatus.ERROR, statuses)
        val late = elapsed.coerceAtLeast(0) - rules.limitSeconds
        val intervals = if (late <= 0) 0 else 1 + (late - 1) / rules.intervalSeconds
        val deduction = (intervals.coerceAtMost(Int.MAX_VALUE.toLong()) * rules.penalty).coerceAtMost(gross)
        val score = ScoreBreakdown(gross.toInt(), deduction.toInt(), (gross - deduction).toInt(), rules.breakTiesByTime)
        return CourseEvaluation(requireNotNull(score.net), ResultStatus.OK, statuses, score = score)
    }

    /** Evaluates punches against a course for the selected race type. */
    fun evaluate(
        raceType: RaceType,
        punches: List<EvaluationPunch>,
        controlPoints: List<EvaluationControlPoint>,
        category: EventCategory? = null,
        runTimeSeconds: Long = 0
    ): CourseEvaluation {
        if (category?.format == CourseFormat.SCORE_O) return scoreO(category, punches, controlPoints, runTimeSeconds)
        return when (raceType) {
            RaceType.CLASSIC, RaceType.SHORT, RaceType.FOXORING -> evaluateClassics(punches, controlPoints)
            RaceType.SPRINT -> evaluateSprint(punches, controlPoints)
            RaceType.ORIENTEERING -> evaluateOrienteering(punches, controlPoints)
        }
    }

    private fun evaluateClassics(
        punches: List<EvaluationPunch>,
        controlPoints: List<EvaluationControlPoint>
    ): CourseEvaluation {
        val loop = evaluateLoop(punches, controlPoints)
        // A finish-beacon punch alone does not qualify a competitor for a result.
        val didNotFinish = loop.missingRequiredControl || loop.points == 0
        return CourseEvaluation(
            loop.points,
            statusForRadioO(controlPoints, didNotFinish),
            loop.statuses
        )
    }

    private fun evaluateSprint(
        punches: List<EvaluationPunch>,
        controlPoints: List<EvaluationControlPoint>
    ): CourseEvaluation {
        val statuses = MutableList(punches.size) { PunchStatus.UNKNOWN }
        if (controlPoints.isEmpty()) {
            return CourseEvaluation(0, ResultStatus.NO_RANKING, statuses)
        }

        val course = SprintCourse.from(controlPoints)
        val transitionIndex = course.transitionControl?.let { transition ->
            punches.indexOfFirst { it.type == SIRecordType.CONTROL && it.siCode == transition.siCode }
        } ?: -1
        val hasTransition = transitionIndex >= 0
        val finalBeaconIndex = if (hasTransition && course.finishBeacon != null) {
            punches.indexOfLast { punch ->
                punch.type == SIRecordType.CONTROL && punch.siCode == course.finishBeacon.siCode
            }.takeIf { it > transitionIndex && it == punches.lastIndex }
        } else {
            null
        }

        val slowLoop = evaluateLoopWithControls(
            punches,
            statuses,
            punchRange = if (hasTransition) 0..<transitionIndex else punches.indices,
            loopControls = course.slowControls
        )
        if (hasTransition) {
            statuses[transitionIndex] = PunchStatus.VALID
        }

        val fastLoop = if (hasTransition) {
            evaluateLoopWithControls(
                punches,
                statuses,
                punchRange = closedRangeOrEmpty(transitionIndex + 1, (finalBeaconIndex ?: punches.size) - 1),
                loopControls = course.fastControls
            )
        } else {
            LoopEvaluation(0, statuses, missingRequiredControl = true)
        }
        if (finalBeaconIndex != null) {
            statuses[finalBeaconIndex] = PunchStatus.VALID
        }

        val missingRequiredControl =
            course.transitionControl == null ||
                !hasTransition ||
                course.slowControls.isEmpty() ||
                course.fastControls.isEmpty() ||
                slowLoop.points == 0 ||
                fastLoop.points == 0

        return CourseEvaluation(
            points = slowLoop.points + fastLoop.points,
            resultStatus = statusForRadioO(controlPoints, missingRequiredControl),
            punchStatuses = statuses
        )
    }

    private fun closedRangeOrEmpty(start: Int, endInclusive: Int): IntRange =
        if (start <= endInclusive) start..endInclusive else IntRange.EMPTY

    private fun evaluateOrienteering(
        punches: List<EvaluationPunch>,
        controlPoints: List<EvaluationControlPoint>
    ): CourseEvaluation {
        val statuses = MutableList(punches.size) { PunchStatus.UNKNOWN }
        var nextVisit = 0
        var points = 0
        // Count visits, not distinct stations. A punch can satisfy only the current section.
        val visitNumbers = MutableList<Int?>(punches.size) { null }
        val remaining = mutableMapOf<Int, ArrayDeque<Int>>()
        fun queueVisit() {
            val visit = controlPoints[nextVisit++]
            remaining.getOrPut(visit.siCode) { ArrayDeque() }.addLast(nextVisit)
        }
        for ((punchIndex, punch) in punches.withIndex()) {
            if (remaining.isEmpty()) {
                if (nextVisit == controlPoints.size) break
                val first = controlPoints[nextVisit]
                queueVisit()
                while (first.randomOrder && controlPoints.getOrNull(nextVisit)?.randomOrder == true) {
                    queueVisit()
                }
            }
            val queue = remaining[punch.siCode]
            val visit = queue?.firstOrNull()
            if (visit != null && controlPoints[visit - 1].type == ControlPointType.CONTROL && punch.type == SIRecordType.CONTROL) {
                visitNumbers[punchIndex] = queue.removeFirst()
                if (queue.isEmpty()) remaining.remove(punch.siCode)
                points++
                statuses[punchIndex] = PunchStatus.VALID
            } else {
                statuses[punchIndex] = PunchStatus.INVALID
            }
        }

        return CourseEvaluation(
            points = points,
            resultStatus = if (points == controlPoints.size) ResultStatus.OK else ResultStatus.MISPUNCHED,
            punchStatuses = statuses,
            visitNumbers = visitNumbers
        )
    }

    private fun evaluateLoop(
        punches: List<EvaluationPunch>,
        controlPoints: List<EvaluationControlPoint>
    ): LoopEvaluation {
        val statuses = MutableList(punches.size) { PunchStatus.UNKNOWN }
        return evaluateLoopInto(punches, controlPoints, statuses, punches.indices, controlPoints.indices)
    }

    private fun evaluateLoopInto(
        punches: List<EvaluationPunch>,
        controlPoints: List<EvaluationControlPoint>,
        statuses: MutableList<PunchStatus>,
        punchRange: IntRange,
        controlRange: IntRange
    ): LoopEvaluation {
        val loopControls = controlRange.map { controlPoints[it] }
        return evaluateLoopWithControls(punches, statuses, punchRange, loopControls)
    }

    private fun evaluateLoopWithControls(
        punches: List<EvaluationPunch>,
        statuses: MutableList<PunchStatus>,
        punchRange: IntRange,
        loopControls: List<EvaluationControlPoint>
    ): LoopEvaluation {
        val controlsByCode = loopControls.groupBy { it.siCode }
        val takenScored = mutableSetOf<Int>()
        val fulfilledRequired = mutableSetOf<Int>()
        var points = 0
        /*
         * Radio-o beacons keep their role-specific "last punch in the loop"
         * constraint whether or not an organizer manually marks one as scored.
         * Normally Beacon is not scored, but retaining the role rule makes a
         * mistimed beacon visibly invalid instead of silently accepting it.
         */
        val beacon = if (loopControls.isNotEmpty() && loopControls.last().type == ControlPointType.BEACON) {
            loopControls.last().siCode
        } else {
            -1
        }

        for (punchIndex in punchRange) {
            val punch = punches[punchIndex]
            val matchingControl = controlsByCode[punch.siCode]?.firstOrNull()
            if (punch.type == SIRecordType.CONTROL && matchingControl != null) {
                if (punch.siCode == beacon) {
                    if (punchIndex == punchRange.last) {
                        statuses[punchIndex] = PunchStatus.VALID
                        if (matchingControl.scored && takenScored.add(punch.siCode)) {
                            points++
                        }
                        if (!matchingControl.scored) {
                            fulfilledRequired.add(punch.siCode)
                        }
                    } else {
                        statuses[punchIndex] = PunchStatus.INVALID
                    }
                } else if (matchingControl.effectiveScored) {
                    if (takenScored.add(punch.siCode)) {
                        statuses[punchIndex] = PunchStatus.VALID
                        points++
                    } else {
                        statuses[punchIndex] = PunchStatus.DUPLICATE
                    }
                } else {
                    if (fulfilledRequired.add(punch.siCode)) {
                        statuses[punchIndex] = PunchStatus.VALID
                    } else {
                        statuses[punchIndex] = PunchStatus.DUPLICATE
                    }
                }
            } else {
                statuses[punchIndex] = PunchStatus.UNKNOWN
            }
        }
        return LoopEvaluation(
            points = points,
            statuses = statuses,
            missingRequiredControl = loopControls.any { !it.effectiveScored && !fulfilledRequired.contains(it.siCode) }
        )
    }

    private fun statusForRadioO(
        controlPoints: List<EvaluationControlPoint>,
        didNotFinish: Boolean
    ): ResultStatus =
        when {
            controlPoints.isEmpty() -> ResultStatus.NO_RANKING
            didNotFinish -> ResultStatus.DID_NOT_FINISH
            else -> ResultStatus.OK
        }

    private data class LoopEvaluation(
        val points: Int,
        val statuses: List<PunchStatus>,
        val missingRequiredControl: Boolean
    )

    // Publishing must resolve shared transition stations and fast foxes exactly as scoring does.
    internal data class SprintCourse(
        val slowControls: List<EvaluationControlPoint>,
        val fastControls: List<EvaluationControlPoint>,
        val transitionControl: EvaluationControlPoint?,
        val finishBeacon: EvaluationControlPoint?
    ) {
        companion object {
            fun from(controlPoints: List<EvaluationControlPoint>): SprintCourse {
                val spectator = controlPoints.firstOrNull { it.isSprintSpectator }
                val beacon = controlPoints.lastOrNull { it.isSprintBeacon }
                val spectatorIndex = spectator?.let { controlPoints.indexOf(it) } ?: -1
                val controls = controlPoints.withIndex().filter { (_, control) ->
                    control.type == ControlPointType.CONTROL &&
                        !control.isSprintSpectator &&
                        !control.isSprintBeacon
                }
                // When fast-loop labels are available, they are the reliable loop boundary even if import order differs.
                val hasFastLabels = controls.any { it.value.hasSprintFastLabel }

                val slowControls = controls.filter { (index, control) ->
                    !control.hasSprintFastLabel &&
                        when {
                            hasFastLabels -> true
                            spectatorIndex >= 0 -> index < spectatorIndex
                            else -> !control.isSprintFastFoxByCode()
                        }
                }.map { it.value }
                val fastControls = controls.filter { (index, control) ->
                    control.hasSprintFastLabel ||
                        when {
                            hasFastLabels -> false
                            spectatorIndex >= 0 -> index > spectatorIndex
                            else -> control.isSprintFastFoxByCode()
                        }
                }.map { it.value }
                return SprintCourse(
                    slowControls = slowControls,
                    fastControls = fastControls,
                    transitionControl = spectator ?: beacon,
                    finishBeacon = beacon
                )
            }
        }
    }

    private val EvaluationControlPoint.effectiveScored: Boolean
        get() = type == ControlPointType.CONTROL || scored

    private val EvaluationControlPoint.normalizedLabel: String
        get() = label?.trim()?.uppercase().orEmpty()

    private val EvaluationControlPoint.isSprintSpectator: Boolean
        get() = type == ControlPointType.SEPARATOR ||
            normalizedLabel in setOf("S", "SP", "SPEC", "SPECTATOR", "SEP", "SEPARATOR")

    private val EvaluationControlPoint.isSprintBeacon: Boolean
        get() = type == ControlPointType.BEACON ||
            normalizedLabel in setOf("B", "BB", "M", "MO", "BEACON", "FINISH BEACON")

    private val EvaluationControlPoint.hasSprintFastLabel: Boolean
        get() = ControlRoleLabelRules.sprintFastFoxNumber(label) != null

    private fun EvaluationControlPoint.isSprintFastFoxByCode(): Boolean =
        type == ControlPointType.CONTROL && siCode >= 40
}
