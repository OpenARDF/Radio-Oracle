package org.openardf.radiooracle.backend.shared

import org.openardf.radiooracle.backend.DataProcessor
import kotlinx.coroutines.flow.first
import org.openardf.radiooracle.backend.results.ResultsProcessor
import org.openardf.radiooracle.backend.results.ResultsProcessor.toDisplayResultWrappers
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.backend.room.entity.embeddeds.RaceData
import org.openardf.radiooracle.backend.wrappers.ResultWrapper
import org.openardf.radiooracle.shared.files.forResultExport

/** The Android templates and Moshi adapters need Room rows, including their transient places. */
internal fun RaceData.forNativeResultExport(omitMispunches: Boolean): RaceData {
    if (!omitMispunches) return this
    val projected = toEventRaceData().forResultExport(omitMispunches)
    return copy(competitorData = competitorData.zip(projected.competitorData) { row, exported ->
        row.copy(readoutData = exported.readoutData?.let { readout ->
            requireNotNull(row.readoutData).copy(punches = readout.punches.map { it.toRoomAliasPunch() })
        })
    })
}

internal suspend fun DataProcessor.resultFileGroups(race: Race): List<ResultWrapper> {
    if (!race.omitMispunchesFromResults) return ResultsProcessor.getResultWrapperFlowByRace(race.id, this).first()
    val snapshot = getRaceData(race.id).forNativeResultExport(race.omitMispunchesFromResults)
    return snapshot.competitorData.toDisplayResultWrappers(race.raceLevel)
}
