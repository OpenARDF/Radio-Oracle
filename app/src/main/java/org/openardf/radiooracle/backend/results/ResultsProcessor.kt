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

package org.openardf.radiooracle.backend.results

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.google.android.material.snackbar.Snackbar
import java.time.Duration
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import org.openardf.radiooracle.backend.shared.withPracticeDisplayNames
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openardf.radiooracle.R
import org.openardf.radiooracle.backend.DataProcessor
import org.openardf.radiooracle.backend.helpers.TimeProcessor
import org.openardf.radiooracle.backend.logging.DebugLog
import org.openardf.radiooracle.backend.room.entity.Category
import org.openardf.radiooracle.backend.room.entity.Competitor
import org.openardf.radiooracle.backend.room.entity.ControlPoint
import org.openardf.radiooracle.backend.room.entity.Punch
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.backend.room.entity.Result
import org.openardf.radiooracle.backend.room.entity.embeddeds.CompetitorData
import org.openardf.radiooracle.backend.room.entity.embeddeds.ControlPointAlias
import org.openardf.radiooracle.backend.room.enums.PunchStatus
import org.openardf.radiooracle.backend.room.enums.RaceType
import org.openardf.radiooracle.backend.room.enums.ResultStatus
import org.openardf.radiooracle.backend.room.enums.SIRecordType
import org.openardf.radiooracle.backend.shared.toEventCompetitorData
import org.openardf.radiooracle.backend.shared.toEventCompetitor
import org.openardf.radiooracle.backend.shared.toEventRace
import org.openardf.radiooracle.backend.shared.toEventCategory
import org.openardf.radiooracle.shared.event.EventCategory
import org.openardf.radiooracle.shared.event.CourseFormat
import kotlinx.serialization.json.Json
import org.openardf.radiooracle.backend.shared.toEventRaceData
import org.openardf.radiooracle.backend.shared.toRoomCompetitor
import org.openardf.radiooracle.backend.sounds.SoundProcessor
import org.openardf.radiooracle.backend.sportident.SIConstants
import org.openardf.radiooracle.backend.sportident.SIPort.CardData
import org.openardf.radiooracle.backend.sportident.SITime
import org.openardf.radiooracle.backend.wrappers.ResultWrapper
import org.openardf.radiooracle.backend.wrappers.StatisticsWrapper
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.event.EventCategorySort
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.EventReadoutData
import org.openardf.radiooracle.shared.event.PracticeReadoutPolicy
import org.openardf.radiooracle.shared.results.CourseEvaluator
import org.openardf.radiooracle.shared.results.EvaluationControlPoint
import org.openardf.radiooracle.shared.results.EvaluationPunch
import org.openardf.radiooracle.shared.results.EventResultPlacement
import org.openardf.radiooracle.shared.sound.SoundType
import org.openardf.radiooracle.shared.sportident.SportIdentCardPunch
import org.openardf.radiooracle.shared.sportident.SportIdentCardReadout
import org.openardf.radiooracle.shared.sportident.SportIdentReadoutTiming
import org.openardf.radiooracle.shared.sportident.SportIdentReadoutTimingRepair
import org.openardf.radiooracle.shared.sportident.SportIdentTime


object ResultsProcessor {
    internal const val PRINT_AUTOMATIC_MANUALLY_VALUE = "manually"
    internal const val PRINT_AUTOMATIC_CATEGORY_MATCHED_VALUE = "category_matched"
    internal const val PRINT_AUTOMATIC_COMPETITOR_MATCHED_VALUE = "competitor_matched"
    internal const val PRINT_AUTOMATIC_ALWAYS_VALUE = "always"
    internal const val PRINT_AUTOMATIC_ALWAYS_LEGACY_VALUE = "allways"

    internal fun calculateReadoutRunTiming(
        startTime: SITime?,
        finishTime: SITime?,
        controlTimes: List<SITime> = emptyList()
    ) = SportIdentReadoutTiming.calculate(
        startSeconds = startTime?.getSeconds(),
        finishSeconds = finishTime?.getSeconds(),
        controlSeconds = controlTimes.map { it.getSeconds() }
    )

    private fun adjustTime(previous: SITime, current: SITime): SITime {
        if (current.isAtOrAfter(previous)) {
            return current
        }

        val cmp = SITime(current)
        cmp.addHalfDay()

        if (cmp.isAtOrAfter(previous)) {
            return cmp
        }

        current.addDay()
        return current
    }

    /**
     * Adjust the times for the SI_CARD5, because it operates on 12h mode instead of 24h
     */
    private fun card5TimeAdjust(
        result: Result,
        punches: List<Punch>,
        adjustStart: Boolean,
        zeroTimeBase: LocalTime
    ) {
        //Solve start and check
        if (result.startTime != null && adjustStart) {
            result.startTime = adjustTime(SITime(zeroTimeBase), result.startTime!!)
        }

        //Adjust the punches
        for (punch in punches.withIndex()) {

            val previousTime = if (punch.index == 0) {
                if (result.startTime != null) {
                    result.startTime!!
                } else {
                    SITime(zeroTimeBase)
                }
            } else {
                punches[punch.index - 1].siTime
            }

            val currentTime = punch.value.siTime
            currentTime.setDayOfWeek(previousTime.getDayOfWeek())
            currentTime.setWeek(previousTime.getWeek())
            punches[punch.index].siTime = adjustTime(previousTime, currentTime)
        }

        if (result.finishTime != null) {

            val preFinishTime = if (punches.isEmpty()) {
                if (result.startTime != null) {
                    result.startTime!!
                } else {
                    SITime(zeroTimeBase)
                }
            } else {
                punches.last().siTime
            }

            val finishTime = result.finishTime!!
            finishTime.setDayOfWeek(preFinishTime.getDayOfWeek())
            finishTime.setWeek(preFinishTime.getWeek())

            result.finishTime = adjustTime(preFinishTime, finishTime)
        }
    }

    private fun removeStartAndFinishPunch(result: Result, punches: ArrayList<Punch>) {
        if (punches.firstOrNull()?.punchType == SIRecordType.START) {
            result.startTime = punches.first().siTime
            punches.removeAt(0)
        }
        if (punches.lastOrNull()?.punchType == SIRecordType.FINISH) {
            result.finishTime = punches.last().siTime
            punches.removeAt(punches.lastIndex)
        }
    }

    /**
     * Processes the punches - converts PunchData to Punch entity
     */
    fun processCardPunches(
        cardData: CardData,
        raceId: UUID,
        result: Result,
        adjustStart: Boolean,
        zeroTimeBase: LocalTime
    ): ArrayList<Punch> {
        val punches = ArrayList<Punch>()

        var orderCounter = 1
        cardData.punchData.forEach { punchData ->
            val punch = Punch(
                UUID.randomUUID(),
                raceId,
                result.id,
                cardData.siNumber,
                punchData.siCode,
                punchData.siTime,
                punchData.siTime,
                SIRecordType.CONTROL,
                orderCounter,
                PunchStatus.UNKNOWN,
                Duration.ZERO
            )
            punches.add(punch)
            orderCounter++
        }

        if (cardData.cardType == SIConstants.SI_CARD5) {
            card5TimeAdjust(result, punches, adjustStart, zeroTimeBase)
        }
        return punches
    }

    fun calculateSplits(punches: ArrayList<Punch>) {
        //Calculate splits
        punches.forEachIndexed { index, punch ->
            if (index != 0) {
                punch.split = SITime.split(punches[index - 1].siTime, punch.siTime)
            }
        }
    }

    // Attempt to get the start time from the competitor's drawn start time
    // Returns true if start time was found and set, false otherwise
    suspend fun getStartTimeFromStartList(
        result: Result,
        race: Race,
        dataProcessor: DataProcessor
    ): Boolean {
        if (result.competitorId != null) {
            dataProcessor.getCompetitor(result.competitorId!!)?.drawnRelativeStartTime?.let { relativeStartTime ->
                val raceStart = race.startDateTime
                val startTime =
                    TimeProcessor.getAbsoluteDateTimeFromRelativeTime(raceStart, relativeStartTime)
                result.startTime =
                    SITime(startTime.toLocalTime(), SITime.dayOfWeekToSIIndex(startTime.dayOfWeek))
                return true
            }
        }
        return false
    }

    /**
     * Transforms cardData into format for further processing
     */
    suspend fun processCardData(
        cardData: CardData,
        race: Race,
        context: Context,
        dataProcessor: DataProcessor
    ): Boolean {

        val isPractice = race.raceLevel == RaceLevel.PRACTICE
        val practiceRaceData = if (isPractice) dataProcessor.getRaceData(race.id).toEventRaceData() else null
        val identical = practiceRaceData?.let { PracticeReadoutPolicy.identicalReadout(it, cardData.toSharedReadout()) }
        if (identical != null) {
            if (repairPracticeReadout(practiceRaceData, identical, race, dataProcessor)) {
                return true
            }
            DebugLog.warn("SI", "Duplicate Practice card read detected reason=unchanged-data si=${cardData.siNumber} race=${race.id} existingResult=${identical.result.id}")
            showDuplicateReadoutFeedback(context, cardData.siNumber)
            return false
        }

        val sharedPref = PreferenceManager.getDefaultSharedPreferences(context)
        val preference =
            sharedPref.getString(
                context.getString(R.string.key_readout_duplicate),
                context.getString(R.string.preferences_readout_duplicate_ignore_value)
            ).normalizeDuplicatePreference(context)
        val existingResult = dataProcessor.getResultBySINumber(cardData.siNumber, race.id)
        val exist = (existingResult != null)
        var createNewReadout = false

        // Select action if the readout already exists
        if (exist && !isPractice) {
            when (preference) {

                // Create new readout
                context.getString(R.string.preferences_readout_duplicate_new_value) -> {
                    createNewReadout = true
                    DebugLog.info(
                        "SI",
                        "Duplicate card read will create a new unmatched readout " +
                            "id=${cardData.siNumber} race=${race.id} existingResult=${existingResult.id}"
                    )
                }

                // Replace duplicate
                context.getString(R.string.preferences_readout_duplicate_replace_value) -> {
                    DebugLog.info(
                        "SI",
                        "Duplicate card read will replace existing readout " +
                            "id=${cardData.siNumber} race=${race.id} existingResult=${existingResult.id}"
                    )
                    dataProcessor.deleteResult(existingResult.id)
                }

                // Warn about existing readout
                else -> {
                    val namedUnmatchedReadout =
                        existingResult.competitorId == null && !existingResult.cardName.isNullOrBlank()
                    val duplicateReason = if (namedUnmatchedReadout) {
                        "named-unmatched-readout-exists"
                    } else {
                        "readout-already-exists"
                    }
                    DebugLog.warn(
                        "SI",
                        "Duplicate card read ignored reason=$duplicateReason " +
                            "id=${cardData.siNumber} race=${race.id} existingResult=${existingResult.id}"
                    )
                    showDuplicateReadoutFeedback(context, cardData.siNumber, namedUnmatchedReadout)
                    return false
                }
            }
        }

        val competitor = when {
            isPractice -> dataProcessor.ensurePracticeCompetitorForCard(cardData, race)
            !createNewReadout -> dataProcessor.getCompetitorBySINumber(cardData.siNumber, race.id)
            else -> null
        }

        val category = competitor?.categoryId?.let { dataProcessor.getCategory(it) }

        var drawnTime = false

        //Create the result
        val result =
            Result(
                UUID.randomUUID(),
                race.id,
                competitor?.id,
                // A duplicate is unmatched, but still belongs to the downloaded SI card.
                cardData.siNumber,
                cardData.cardType,
                cardData.checkTime,
                cardData.startTime,
                cardData.finishTime,
                automaticStatus = false,
                resultStatus = ResultStatus.NO_RANKING,
                runTime = Duration.ZERO,
                modified = false,
                sent = false,
                cardName = cardData.cardName?.takeIf { it.isNotBlank() }
            )

        if (result.startTime == null) {
            drawnTime = getStartTimeFromStartList(result, race, dataProcessor)
        }

        //Process the punches
        val punches = processCardPunches(
            cardData,
            race.id,
            result, drawnTime,
            race.startDateTime.toLocalTime()
        )

        // A drawn start comes from the calendar and lacks the station's week counter.
        // Align only that fallback, leaving the card's own start unchanged.
        if (drawnTime && category?.courseFormat == CourseFormat.SCORE_O.name) {
            val reference = punches.firstOrNull()?.siTime?.getSeconds() ?: result.finishTime?.getSeconds()
            result.startTime?.let { start ->
                result.startTime = SITime(SportIdentReadoutTiming.scheduledStart(start.getTime().toSecondOfDay().toLong(), reference))
            }
        }

        calculateResult(
            result,
            category,
            punches,
            null,
            race,
            dataProcessor
        )

        val shouldPrintFinishTicket = isToPrintFinishTicket(competitor, category, context)
        DebugLog.info(
            "Printer",
            "Automatic finish-ticket print decision result=${result.id} " +
                "si=${result.siNumber} competitorMatched=${competitor != null} " +
                "categoryMatched=${category != null} shouldPrint=$shouldPrintFinishTicket"
        )
        if (shouldPrintFinishTicket) {
            CoroutineScope(Dispatchers.IO).launch {
                val printResult = dataProcessor.printFinishTicket(
                    dataProcessor.getResultData(result.id)
                )
                DebugLog.info(
                    "Printer",
                    "Automatic finish-ticket print result result=${result.id} outcome=$printResult"
                )
            }
        }

        // Prevent double sounds
        var sound = false

        // Warn about error / unknown with a sound
        if (result.resultStatus == ResultStatus.ERROR ||
            (result.competitorId == null && result.cardName.isNullOrBlank())
        ) {
            dataProcessor.getContext()?.let { isToMakeSound(it, SoundType.ERROR_UNKNOWN) }
            sound = true
        }

        // Inform about rented card
        if (competitor?.siRent == true && !sound) {
            isToMakeSound(context, SoundType.RENT)
        }

        return true
    }

    private fun showDuplicateReadoutFeedback(
        context: Context,
        siNumber: Int,
        namedUnmatchedReadout: Boolean = false
    ) {
        CoroutineScope(Dispatchers.Main).launch {
            val message = if (namedUnmatchedReadout) R.string.readout_named_unmatched_si_exists else R.string.readout_si_exists
            Toast.makeText(context, context.getString(message, siNumber), Toast.LENGTH_LONG).show()
        }
        if (!namedUnmatchedReadout) isToMakeSound(context, SoundType.DUPLICATE)
    }

    private suspend fun repairPracticeReadout(
        raceData: EventRaceData,
        identical: EventReadoutData,
        race: Race,
        dataProcessor: DataProcessor
    ): Boolean {
        if (identical.result.competitorId != null) return false
        val registered = raceData.competitorData.map { it.competitorCategory.competitor }
            .distinctBy { it.id }.singleOrNull { it.siNumber == identical.result.siNumber } ?: return false
        val competitorId = UUID.fromString(registered.id)
        val result = dataProcessor.getResult(UUID.fromString(identical.result.id))
        dataProcessor.createOrUpdateResult(result.copy(competitorId = competitorId, sent = false))
        dataProcessor.createOrUpdateCompetitor(registered.toRoomCompetitor())
        DebugLog.info("SI", "Repaired Practice readout registration result=${result.id} si=${result.siNumber} competitor=$competitorId race=${race.id}")
        return true
    }

    private fun CardData.toSharedReadout(): SportIdentCardReadout = SportIdentCardReadout(
        siNumber = siNumber,
        series = 0,
        checkTime = checkTime?.let { SportIdentTime(it.getSeconds()) },
        startTime = startTime?.let { SportIdentTime(it.getSeconds()) },
        finishTime = finishTime?.let { SportIdentTime(it.getSeconds()) },
        punches = punchData.map { SportIdentCardPunch(it.siCode, SportIdentTime(it.siTime.getSeconds())) }
    )

    private fun String?.normalizeDuplicatePreference(context: Context): String =
        when (this) {
            context.getString(R.string.preferences_readout_duplicate_new_value) ->
                context.getString(R.string.preferences_readout_duplicate_new_value)
            context.getString(R.string.preferences_readout_duplicate_replace_value) ->
                context.getString(R.string.preferences_readout_duplicate_replace_value)
            else -> context.getString(R.string.preferences_readout_duplicate_ignore_value)
        }

    // Returns if the ticket should be printed based on the current settings
    private fun isToPrintFinishTicket(
        competitor: Competitor?,
        category: Category?,
        context: Context,
    ): Boolean {
        val sharedPref = PreferenceManager.getDefaultSharedPreferences(context)
        val preference = sharedPref.getString(
            context.getString(R.string.key_prints_automatic_printout),
            PRINT_AUTOMATIC_MANUALLY_VALUE
        )
        return shouldPrintFinishTicketForPreference(
            preference = preference,
            competitorMatched = competitor != null,
            categoryMatched = category != null
        )
    }

    internal fun shouldPrintFinishTicketForPreference(
        preference: String?,
        competitorMatched: Boolean,
        categoryMatched: Boolean
    ): Boolean =
        when (preference) {
            PRINT_AUTOMATIC_ALWAYS_VALUE,
            PRINT_AUTOMATIC_ALWAYS_LEGACY_VALUE -> true
            PRINT_AUTOMATIC_COMPETITOR_MATCHED_VALUE -> competitorMatched
            PRINT_AUTOMATIC_CATEGORY_MATCHED_VALUE -> competitorMatched && categoryMatched
            else -> false
        }

    private fun isToMakeSound(
        context: Context,
        soundType: SoundType
    ) {
        val sharedPref = PreferenceManager.getDefaultSharedPreferences(context)
        val enabled =
            sharedPref.getBoolean(
                context.getString(R.string.key_readout_error_sounds),
                true
            )

        if (enabled) {
            SoundProcessor.makeSound(context, soundType)
        }
    }

    /** Manual entries use the selected registration when no recorded SI number exists. */
    internal fun manualReadoutSiNumber(
        result: Result,
        competitor: Competitor?,
        punches: List<Punch>
    ): Int? {
        result.siNumber?.let { return it }
        if (result.cardType != 0.toByte() || competitor?.id != result.competitorId ||
            competitor?.raceId != result.raceId
        ) return null
        val registeredSi = competitor.siNumber?.takeIf { it > 0 } ?: return null
        if (punches.any { it.cardNumber != null && it.cardNumber!! > 0 && it.cardNumber != registeredSi }) {
            return null
        }
        return registeredSi
    }

    suspend fun processManualPunchData(
        result: Result,
        punches: ArrayList<Punch>,
        manualStatus: ResultStatus?,
        race: Race,
        dataProcessor: DataProcessor,
        modified: Boolean
    ) {
        var competitor: Competitor? = null

        if (result.competitorId != null) {
            competitor = dataProcessor.getCompetitor(result.competitorId!!)
        } else if (result.siNumber != null && result.siNumber != 0) {
            competitor = dataProcessor.getCompetitorBySINumber(result.siNumber!!, result.raceId)

            if (competitor != null) {
                result.competitorId = competitor.id
            }
        }

        result.siNumber = manualReadoutSiNumber(result, competitor, punches)
        if (result.cardType == 0.toByte() && result.siNumber != null) {
            punches.filter { it.cardNumber == null }.forEach { it.cardNumber = result.siNumber }
        }

        val category = if (competitor?.categoryId != null) {
            dataProcessor.getCategory(competitor.categoryId!!)
        } else {
            null
        }

        //  Mark the result punches were modified and need to be sent again
        if (modified) {
            result.modified = true
        }
        result.sent = false

        punches.forEachIndexed { order, punch ->
            punch.resultId = result.id
            punch.order = order
        }

        // A status-only edit submits the scheduled time. Restore the card clock
        // before scoring, while still honoring an explicit start correction.
        val start = punches.firstOrNull { it.punchType == SIRecordType.START }
        if (result.scoreDetails != null && start != null && start.siTime.getSeconds() == result.startTime?.getSeconds()) {
            start.siTime = start.origSiTime
        }
        removeStartAndFinishPunch(result, punches)
        DebugLog.info(
            "Results",
            "Manual readout edit requested result=${result.id} si=${result.siNumber} " +
                "manualStatus=${manualStatus?.name ?: "automatic"} modified=$modified " +
                "start=${result.startTime?.getSeconds()} finish=${result.finishTime?.getSeconds()} " +
                "controls=${punches.count { it.punchType == SIRecordType.CONTROL }}"
        )

        calculateResult(
            result,
            category,
            punches,
            manualStatus,
            race,
            dataProcessor,
            repairEditedDayWeek = modified
        )
        DebugLog.info(
            "Results",
            "Manual readout edit saved result=${result.id} status=${result.resultStatus.name} " +
                "automatic=${result.automaticStatus} runTime=${result.runTime.seconds} " +
                "points=${result.points} start=${result.startTime?.getSeconds()} finish=${result.finishTime?.getSeconds()}"
        )
    }

    /* Main method for calculation
     Manual status marks adjustments done by hand (e.g. disqualification)
    */
    suspend fun calculateResult(
        result: Result,
        category: Category?,
        punches: ArrayList<Punch>,
        manualStatus: ResultStatus?,
        race: Race,
        dataProcessor: DataProcessor,
        repairEditedDayWeek: Boolean = false
    ) {
        // An already adjudicated IOF row has no local penalty to recalculate.
        if (result.sourcePosition != null) return
        val recordedStart = result.startTime
        val course = category?.toEventCategory()
        if (course?.scoreRules?.massStart == true && course.format == CourseFormat.SCORE_O) {
            val firstObservation = punches.firstOrNull()?.siTime?.getSeconds() ?: result.finishTime?.getSeconds()
            result.startTime = course.scoringStart(race.toEventRace(), recordedStart?.getSeconds(), firstObservation)?.let(::SITime)
        } else if (result.startTime == null) {
            getStartTimeFromStartList(result, race, dataProcessor)
        }
        // Only editor saves should infer stale SI day/week fields. Fresh SI readouts must keep raw timing
        // so Android and desktop report rollover-looking finish times the same way.
        if (repairEditedDayWeek) {
            repairStaleDayWeekFields(result, punches)
        }
        val runTiming = calculateReadoutRunTiming(
            result.startTime,
            result.finishTime,
            punches.map { it.siTime }
        )

        result.scoreDetails = null
        if (category != null && course != null) {
            evaluatePunches(punches, category, result, race, dataProcessor, course, runTiming.runTimeSeconds)
        } else {
            clearEvaluation(punches, result)
        }
        // Add back start and finish
        if (result.startTime != null) {

            punches.add(
                0,
                Punch(
                    UUID.randomUUID(),
                    result.raceId,
                    result.id,
                    result.siNumber,
                    0,
                    result.startTime!!,
                    recordedStart ?: result.startTime!!,
                    SIRecordType.START,
                    0,
                    PunchStatus.VALID,
                    Duration.ZERO
                )
            )
        }

        //Add finish punch
        if (result.finishTime != null) {
            punches.add(
                Punch(
                    UUID.randomUUID(),
                    result.raceId,
                    result.id,
                    result.siNumber,
                    0,
                    result.finishTime!!,
                    result.finishTime!!,
                    SIRecordType.FINISH,
                    punches.size,
                    PunchStatus.VALID,
                    Duration.ZERO
                )
            )
        }

        calculateSplits(punches)

        // Result time calculation
        if (!runTiming.blocksResult) {
            result.runTime = Duration.ofSeconds(runTiming.runTimeSeconds)

            // Check time limit
            val timeLimit = race.timeLimit

            if (course?.format != CourseFormat.SCORE_O && result.runTime > timeLimit) {
                result.resultStatus = ResultStatus.OVER_TIME_LIMIT
            }

        } else {
            result.runTime = Duration.ZERO
            result.resultStatus = ResultStatus.ERROR
            DebugLog.warn(
                "SI",
                "Invalid readout timing result=${result.id} si=${result.siNumber} " +
                    "status=${runTiming.status} start=${result.startTime} finish=${result.finishTime}"
            )
        }

        // Set the result status based on user preference
        if (manualStatus != null && !runTiming.blocksResult && result.resultStatus != ResultStatus.ERROR) {
            result.automaticStatus = false
            result.resultStatus = manualStatus
        } else {
            result.automaticStatus = true
        }

        dataProcessor.saveResultPunches(result, punches)
    }

    private fun repairStaleDayWeekFields(result: Result, punches: ArrayList<Punch>) {
        val originalControlSeconds = punches.map { it.siTime.getSeconds() }
        val originalFinishSeconds = result.finishTime?.getSeconds()
        val repaired = SportIdentReadoutTimingRepair.normalizeEditedTimes(
            startSeconds = result.startTime?.getSeconds(),
            controlSeconds = originalControlSeconds,
            finishSeconds = originalFinishSeconds
        )
        if (!repaired.changedFrom(originalControlSeconds, originalFinishSeconds)) {
            return
        }

        repaired.controlSeconds.forEachIndexed { index, seconds ->
            punches[index].siTime = SITime(seconds)
        }
        result.finishTime = repaired.finishSeconds?.let(::SITime)
        DebugLog.info(
            "Results",
            "Repaired stale readout day/week result=${result.id} si=${result.siNumber} " +
                "start=${result.startTime?.getSeconds()} finish=$originalFinishSeconds->${result.finishTime?.getSeconds()} " +
                "controls=${originalControlSeconds.zip(repaired.controlSeconds).count { it.first != it.second }}"
        )
    }

    private suspend fun evaluatePunches(
        punches: ArrayList<Punch>,
        category: Category, result: Result,
        race: Race,
        dataProcessor: DataProcessor,
        course: EventCategory,
        elapsed: Long
    ) {
        var controlPoints: List<ControlPoint> = ArrayList()
        try {
            controlPoints = dataProcessor.getControlPointsByCategory(category.id)
        } catch (e: Exception) {
            Log.d("ResultsProcess", e.message.toString())
        }
        var controlPointAliases: List<ControlPointAlias> = emptyList()
        try {
            controlPointAliases = dataProcessor.getControlPointAliasesByCategory(category.id)
        } catch (e: Exception) {
            Log.d("ResultsProcess", e.message.toString())
        }
        result.points = 0

        when (course.effectiveRaceType(race.toEventRace())) {
            RaceType.CLASSIC, RaceType.SHORT, RaceType.FOXORING -> evaluateClassics(
                punches,
                controlPoints,
                result,
                controlPointAliases
            )

            RaceType.SPRINT -> evaluateSprint(
                punches,
                controlPoints,
                result,
                controlPointAliases
            )

            RaceType.ORIENTEERING -> applyCourseEvaluation(
                RaceType.ORIENTEERING, punches, controlPoints.sortedBy { it.order }, result,
                controlPointAliases, course, elapsed
            )
        }
    }

    /**
     * Updates the already read out data in case of a change in category / competitor
     */
    suspend fun updateResultsForCategory(
        categoryId: UUID,
        race: Race,
        dataProcessor: DataProcessor
    ) {
        val competitors = dataProcessor.getCompetitorsByCategory(categoryId)

        competitors.forEach { competitor ->
            updateResultsForCompetitor(competitor.id, race, dataProcessor)
        }
    }

    suspend fun updateResultsForCompetitor(
        competitorId: UUID,
        race: Race,
        dataProcessor: DataProcessor,
        claimUnmatched: Boolean = true
    ) {
        val results = dataProcessor.getResultsForCompetitor(race.id, competitorId).toMutableList()
        val competitor = dataProcessor.getCompetitor(competitorId)

        // Only claim an unmatched SI result; another Practice attempt keeps its own result.
        if (claimUnmatched && results.isEmpty() && competitor?.siNumber != null) {
            val siResult = dataProcessor.getResultBySINumber(
                competitor.siNumber!!, competitor.raceId
            )
            if (siResult != null && siResult.competitorId == null) {
                siResult.competitorId = competitorId
                results.add(siResult)
            }
        }

        if (results.isEmpty()) return
        val category = competitor?.categoryId?.let { dataProcessor.getCategory(it) }
        results.forEach { result ->
            if (result.sourcePosition != null) return@forEach
            val punches = ArrayList(dataProcessor.getPunchesByResult(result.id))
            // Reapply current mass-start rules to the card time, including when the rule was removed.
            if (result.scoreDetails != null) punches.firstOrNull { it.punchType == SIRecordType.START }?.let {
                it.siTime = it.origSiTime
            }
            removeStartAndFinishPunch(
                result,
                punches
            )  // Remove start and finish punches before calculation

            // In case the manual status was previously set, keep it
            val manualStatus = if (!result.automaticStatus) {
                result.resultStatus
            } else null

            calculateResult(result, category, punches, manualStatus, race, dataProcessor)
        }
    }

    suspend fun getResultPlace(
        resultId: UUID,
        raceId: UUID,
        dataProcessor: DataProcessor
    ): Int? {
        val results = dataProcessor.getCompetitorDataFlowByRace(raceId)
        val sorted = results.first().groupByCategoryAndSortByPlace()

        // Each Practice attempt has a separate place, even when the competitor ID is shared.
        return sorted.values.flatten()
            .find { it.readoutData?.result?.id == resultId }?.readoutData?.result?.place

    }

    fun List<CompetitorData>.sortByPlace(): List<CompetitorData> {
        val originalByResultId = associateBy { it.readoutData?.result?.id?.toString() ?: it.competitorCategory.competitor.id.toString() }
        return EventResultPlacement.sortByPlace(map { it.toEventCompetitorData() })
            .mapNotNull { sharedCompetitorData ->
                val original = originalByResultId[sharedCompetitorData.readoutData?.result?.id ?: sharedCompetitorData.competitorCategory.competitor.id]
                sharedCompetitorData.readoutData?.let { sharedReadoutData ->
                    original?.readoutData?.result?.place = sharedReadoutData.result.place
                }
                original
            }
    }


    fun List<CompetitorData>.toResultWrappers(): List<ResultWrapper> {
        // Transform each ReadoutData item into a ResultWrapper
        val res = this.filter { it.readoutData != null }.groupByCategoryAndSortByPlace()

        return res.map { result ->
            ResultWrapper(
                category = result.key,
                competitorData = result.value.toMutableList(),
                finished = result.value.size
            )
        }.sortedWith { left, right ->
            when {
                left.category == null && right.category == null -> 0
                left.category == null -> 1
                right.category == null -> -1
                else -> EventCategorySort.compareNames(left.category.name, right.category.name)
            }
        }
    }

    fun List<CompetitorData>.toReadoutStatistics(): StatisticsWrapper {
        val readoutCount = count { it.readoutData != null }
        return StatisticsWrapper(
            competitors = readoutCount,
            startedCompetitors = readoutCount,
            inLimitCompetitors = 0,
            finishedCompetitors = readoutCount
        )
    }

    fun List<CompetitorData>.groupByCategoryAndSortByPlace(): Map<Category?, List<CompetitorData>> {
        val grouped = this.groupBy { it.competitorCategory.category }.toMutableMap()
        grouped.forEach { cg ->
            grouped[cg.key] = cg.value.sortByPlace()
        }
        return grouped
    }

    /** Result files use the same practice attempt names and placements as the live display. */
    fun List<CompetitorData>.toDisplayResultWrappers(level: RaceLevel?): List<ResultWrapper> =
        (if (level == RaceLevel.PRACTICE) withPracticeDisplayNames() else this).toResultWrappers()

    fun getResultWrapperFlowByRace(
        raceId: UUID,
        dataProcessor: DataProcessor
    ): Flow<List<ResultWrapper>> {
        return dataProcessor.getCompetitorDataFlowByRace(raceId).map { resultDataList ->
            resultDataList.toDisplayResultWrappers(dataProcessor.getRace(raceId)?.raceLevel)
        }
    }

    suspend fun getCompetitorDataByRace(
        raceId: UUID,
        dataProcessor: DataProcessor
    ): List<CompetitorData> {
        return dataProcessor.getCompetitorDataFlowByRace(raceId).first()
            .toResultWrappers()
            .flatMap { it.competitorData }
    }

    /** Builds a complete backup snapshot while restoring transient result places. */
    suspend fun getRaceSnapshotCompetitorDataByRace(
        raceId: UUID,
        dataProcessor: DataProcessor
    ): List<CompetitorData> {
        val rows = dataProcessor.getCompetitorDataFlowByRace(raceId).first()
        val rankedResults = rows.toResultWrappers().flatMap { it.competitorData }
        return rankedResults + rows.filter { it.readoutData == null }
    }

    /**
     * Resets all the punches to unknown, e. g. when the category has been deleted
     */
    fun clearEvaluation(punches: ArrayList<Punch>, result: Result) {
        result.points = 0
        punches.forEach { punch ->
            punch.punchStatus = PunchStatus.UNKNOWN
        }
        result.resultStatus = ResultStatus.NO_RANKING
    }

    /**
     * Process the classics race
     */
    fun evaluateClassics(
        punches: ArrayList<Punch>,
        controlPoints: List<ControlPoint>,
        result: Result,
        controlPointAliases: List<ControlPointAlias> = emptyList()
    ) {
        applyCourseEvaluation(RaceType.CLASSIC, punches, controlPoints, result, controlPointAliases)
    }

    /**
     * Process the sprint race
     */
    fun evaluateSprint(
        punches: ArrayList<Punch>,
        controlPoints: List<ControlPoint>,
        result: Result,
        controlPointAliases: List<ControlPointAlias> = emptyList()
    ) {
        applyCourseEvaluation(RaceType.SPRINT, punches, controlPoints, result, controlPointAliases)
    }

    /**
     * Process the orienteering race
     */
    fun evaluateOrienteering(
        punches: ArrayList<Punch>,
        controlPoints: List<ControlPoint>,
        result: Result,
        controlPointAliases: List<ControlPointAlias> = emptyList()
    ) {
        applyCourseEvaluation(RaceType.ORIENTEERING, punches, controlPoints.sortedBy { it.order }, result, controlPointAliases)
    }

    private fun applyCourseEvaluation(
        raceType: RaceType,
        punches: ArrayList<Punch>,
        controlPoints: List<ControlPoint>,
        result: Result,
        controlPointAliases: List<ControlPointAlias> = emptyList(),
        course: EventCategory? = null, elapsed: Long = 0
    ) {
        val aliasesByControlPointId = controlPointAliases.associateBy { it.controlPoint.id }
        val evaluation = CourseEvaluator.evaluate(
            raceType,
            punches.map { EvaluationPunch(it.siCode, it.punchType) },
            controlPoints.map { controlPoint ->
                EvaluationControlPoint(
                    siCode = controlPoint.siCode,
                    type = controlPoint.type,
                    label = aliasesByControlPointId[controlPoint.id]?.alias?.name,
                    randomOrder = controlPoint.randomOrder
                )
            },
            category = course, runTimeSeconds = elapsed
        )
        result.scoreDetails = evaluation.score?.let { Json.encodeToString(it) }
        result.points = evaluation.points
        result.resultStatus = evaluation.resultStatus
        evaluation.punchStatuses.forEachIndexed { index, status ->
            punches[index].punchStatus = status
        }
    }
}
