/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.ResultStatus
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.ResultRouteLength
import org.openardf.radiooracle.shared.files.SplitResultCategory
import org.openardf.radiooracle.shared.files.SplitResultCompetitor
import org.openardf.radiooracle.shared.files.SplitResultLeg
import org.openardf.radiooracle.shared.files.SplitResultPointType
import org.openardf.radiooracle.shared.results.CourseEvaluator
import org.openardf.radiooracle.shared.results.evaluationControlPoints
import org.openardf.radiooracle.shared.time.DurationFormatter

/** Compute comparisons once, before filtering. Only opaque category-local leg numbers reach the DOM. */
internal class PublicResultsStandings(private val data: EventRaceData) {
    private val results = data.competitorData.mapNotNull { it.readoutData?.result }.associateBy { it.id }
    private val controls = data.controls.associateBy { it.siCode }
    private val categories = data.categories.associateBy { it.category.id }

    fun category(group: SplitResultCategory): PublicResultsDocument.Category {
        val course = categories[group.id]
        val format = if (group.results.any { results[it.resultId]?.score != null }) CourseFormat.SCORE_O
            else course?.category?.format ?: CourseFormat.default(data.race.raceType)
        val visits = course?.let { data.evaluationControlPoints(it) }.orEmpty()
        val sprint = if (format == CourseFormat.RADIO_SPRINT) CourseEvaluator.SprintCourse.from(visits) else null
        val leader = group.results.firstNotNullOfOrNull { row ->
            results[row.resultId]?.takeIf { format.ordered && row.placeText == "1" && it.resultStatus == ResultStatus.OK }
        }?.runTimeSeconds
        val all = group.results.flatMap { it.splits }
        val keys = all.map { it.key }.distinct().withIndex().associate { it.value to it.index }
        val rows = group.results.map { runner ->
            val result = results.getValue(runner.resultId)
            val length = runner.routeLength
            val splits = splits(runner, format, sprint) { leg -> keys[leg.key] }
            val behind = leader?.let { result.runTimeSeconds - it }?.takeIf { it > 0 && result.resultStatus == ResultStatus.OK }
            // The radio summary shows the route, including wrong-loop visits and timed checkpoints.
            // Keep duplicate and additional fox punches in the detailed chronological record only.
            val order = splits.filter { leg ->
                leg.station != null && (!format.radio || leg.status == "OK" || leg.status == "Wrong loop" ||
                    leg.control == "Sp" || leg.control == "B")
            }.joinToString(", ") { it.control }
            PublicResultsDocument.Row(
                runner.placeText, runner.bibNumber, runner.name, runner.club, runner.statusText,
                runner.pointsText, runner.runTimeText, order, splits, length?.effectiveMeters, length?.idealEffectiveMeters,
                length?.let { "${ResultRouteLength.LABEL}: ${it.text}" }, behind?.let { "+" + clock(it) }, result.score
            )
        }
        val fixed = format.ordered && visits.isNotEmpty() && visits.none { it.randomOrder }
        val ideal = if (fixed) ideal(all, visits.size) else null
        val meta = course?.category?.takeIf { format.ordered }?.let {
            listOfNotNull(it.lengthMeters.takeIf { m -> m > 0 }?.let { m -> "${m / 1000.0} km" },
                it.climbMeters.takeIf { m -> m > 0 }?.let { m -> "$m m climb" },
                visits.size.takeIf { n -> n > 0 }?.let { n -> "$n controls" }).joinToString(" · ").ifBlank { null }
        }
        return PublicResultsDocument.Category(group.id, group.name, rows,
            group.displayName.takeIf { it != group.name }, format, ideal, meta)
    }

    // Never combine a shortcut or detour with a prescribed leg. Repeated stations have distinct visits.
    private fun ideal(legs: List<SplitResultLeg>, count: Int): String? {
        val minima = mutableMapOf<Int, Long>()
        for (leg in legs) {
            val from = if (leg.from.type == SplitResultPointType.START) 0 else leg.from.visitNumber ?: continue
            val to = if (leg.control.type == SplitResultPointType.FINISH) count + 1 else leg.control.visitNumber ?: continue
            if (to == from + 1 && leg.legPlace != null && leg.legSeconds >= 0) {
                minima[to] = minOf(minima[to] ?: Long.MAX_VALUE, leg.legSeconds)
            }
        }
        return if (minima.size == count + 1) clock(minima.values.sum()) else null
    }

    private fun splits(
        runner: SplitResultCompetitor, format: CourseFormat, sprint: CourseEvaluator.SprintCourse?,
        key: (SplitResultLeg) -> Int?
    ): List<PublicResultsDocument.Split> {
        val transition = sprint?.transitionControl?.let { role ->
            runner.splits.indexOfFirst { it.control.siCode == role.siCode }
        } ?: -1
        var previous = "Start"
        return runner.splits.mapIndexed { index, leg ->
            val code = leg.control.siCode
            val label = when {
                !format.radio || code == null -> leg.control.label
                transition == index -> "Sp"
                code == sprint?.finishBeacon?.siCode || controls[code]?.type == ControlPointType.BEACON -> "B"
                controls[code]?.type == ControlPointType.SEPARATOR -> "Sp"
                else -> leg.control.label
            }
            val loop = when {
                transition < 0 || code == null -> null
                index == transition -> "Spectator"
                code == sprint?.finishBeacon?.siCode -> "Beacon"
                index < transition -> "Slow"
                else -> "Fast"
            }
            // A wrong-loop punch stays in the actual route but earns no comparison place.
            val wrong = (loop == "Slow" && sprint?.fastControls?.any { it.siCode == code } == true) ||
                (loop == "Fast" && sprint?.slowControls?.any { it.siCode == code } == true)
            val place = if (wrong) "" else leg.legPlaceText
            PublicResultsDocument.Split(previous, label, if (wrong) "Wrong loop" else leg.punchStatusText,
                leg.legTime, leg.cumulativeTime, place, if (place.isEmpty()) null else key(leg), code, loop)
                .also { previous = label }
        }
    }

    private fun clock(seconds: Long) =
        DurationFormatter.secondsToFormattedString(seconds, false).removePrefix("00:").removePrefix("0")
}
