package org.openardf.radiooracle.shared.files

import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.EventReadoutData

/** Work on a display copy so a later unfiltered export can recover every recorded punch. */
fun EventRaceData.forResultExport(omitMispunches: Boolean = race.omitMispunchesFromResults): EventRaceData {
    if (!omitMispunches) return this

    // All applied courses count, including named courses with no entrants. Unused catalog
    // stations and proposed visits in the course draft are outside the race.
    val stations = (categories + courseMappings).flatMap { course ->
        EventControlCatalog.assignedControls(course, controls).map { it.siCode }
    }.toSet()
    return copy(
        competitorData = competitorData.map { row ->
            row.copy(readoutData = row.readoutData?.withCoursePunches(stations))
        },
        unmatchedReadoutData = unmatchedReadoutData.map { it.withCoursePunches(stations) }
    )
}

private fun EventReadoutData.withCoursePunches(stations: Set<Int>): EventReadoutData {
    var skippedSeconds = 0L
    val retained = punches.mapNotNull { entry ->
        val punch = entry.punch
        when {
            punch.punchType == SIRecordType.CONTROL && punch.siCode !in stations -> {
                skippedSeconds += punch.splitSeconds
                null
            }
            punch.punchType == SIRecordType.CONTROL || punch.punchType == SIRecordType.FINISH -> {
                // Each leg starts at the previous displayed punch. Keep its elapsed time,
                // including time spent visiting any omitted stations along the way.
                if (skippedSeconds == 0L) return@mapNotNull entry
                val leg = punch.splitSeconds + skippedSeconds
                skippedSeconds = 0L
                entry.copy(punch = punch.copy(splitSeconds = leg))
            }
            else -> {
                if (punch.punchType == SIRecordType.START) skippedSeconds = 0L
                entry
            }
        }
    }
    return copy(punches = retained)
}
