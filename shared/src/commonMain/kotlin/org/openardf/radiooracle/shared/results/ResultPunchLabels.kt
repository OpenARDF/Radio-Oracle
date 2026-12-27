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
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.event.EventAliasPunch
import org.openardf.radiooracle.shared.event.EventCategoryData
import org.openardf.radiooracle.shared.event.EventControl
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventRaceData

/** Tickets and split reports must agree even when a mixed event assigns different roles to one station. */
internal class ResultPunchLabels(
    race: EventRaceData,
    category: EventCategoryData?,
    private val controlsByCode: Map<Int, EventControl> = race.controls.associateBy { it.siCode }
) {
    val raceType = category?.category?.effectiveRaceType(race.race) ?: race.race.raceType
    val sprint = if (raceType == RaceType.SPRINT && category != null) {
        CourseEvaluator.SprintCourse.from(race.evaluationControlPoints(category))
    } else null

    // Only the first control punch at the transition is the spectator. Keep the original
    // indices so check and start records cannot shift the role on either output.
    fun transitionIndex(punches: List<EventAliasPunch>): Int = sprint?.transitionControl?.let { role ->
        punches.indexOfFirst { it.punch.punchType == SIRecordType.CONTROL && it.punch.siCode == role.siCode }
    } ?: -1

    fun controlLabel(entry: EventAliasPunch, visitNumber: Int?, spectator: Boolean): String {
        val code = entry.punch.siCode
        val control = controlsByCode[code]
        return when {
            raceType == RaceType.ORIENTEERING -> prescribedPunchLabel(visitNumber, code)
            spectator -> "Sp"
            code == sprint?.finishBeacon?.siCode || control?.type == ControlPointType.BEACON -> "B"
            control?.type == ControlPointType.SEPARATOR -> "Sp"
            control != null -> EventControlCatalog.resultLabel(control, raceType)
            // Legacy punches may have only an alias, before the race had a control catalog.
            else -> entry.alias?.name ?: code.toString()
        }
    }
}
