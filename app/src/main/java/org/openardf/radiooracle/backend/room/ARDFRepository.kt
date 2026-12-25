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

package org.openardf.radiooracle.backend.room

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import org.openardf.radiooracle.shared.event.StandardCategoryRules
import org.openardf.radiooracle.backend.files.AndroidEventSeriesImport
import org.openardf.radiooracle.backend.room.database.EventDatabase
import org.openardf.radiooracle.backend.room.database.MIGRATION_10_11
import org.openardf.radiooracle.backend.room.database.MIGRATION_11_12
import org.openardf.radiooracle.backend.room.database.MIGRATION_12_13
import org.openardf.radiooracle.backend.room.database.MIGRATION_13_14
import org.openardf.radiooracle.backend.room.database.MIGRATION_14_15
import org.openardf.radiooracle.backend.room.database.MIGRATION_15_16
import org.openardf.radiooracle.backend.room.database.MIGRATION_16_17
import org.openardf.radiooracle.backend.room.database.MIGRATION_17_18
import org.openardf.radiooracle.backend.room.database.MIGRATION_18_19
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.resolveControlIds
import org.openardf.radiooracle.shared.files.IofCourseDataPreview
import org.openardf.radiooracle.backend.shared.encodePortableCourseData
import org.openardf.radiooracle.backend.shared.toEventRaceData
import org.openardf.radiooracle.backend.shared.toRoomCategoryDataPreservingControlOrder
import org.openardf.radiooracle.backend.shared.toEventCategory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.openardf.radiooracle.backend.room.database.MIGRATION_1_2
import org.openardf.radiooracle.backend.room.database.MIGRATION_2_3
import org.openardf.radiooracle.backend.room.database.MIGRATION_3_4
import org.openardf.radiooracle.backend.room.database.MIGRATION_4_5
import org.openardf.radiooracle.backend.room.database.MIGRATION_5_6
import org.openardf.radiooracle.backend.room.database.MIGRATION_6_7
import org.openardf.radiooracle.backend.room.database.MIGRATION_7_8
import org.openardf.radiooracle.backend.room.database.MIGRATION_8_9
import org.openardf.radiooracle.backend.room.database.MIGRATION_9_10
import org.openardf.radiooracle.backend.logging.DebugLog
import org.openardf.radiooracle.backend.room.entity.Alias
import org.openardf.radiooracle.backend.room.entity.Category
import org.openardf.radiooracle.backend.room.entity.Competitor
import org.openardf.radiooracle.backend.room.entity.ControlPoint
import org.openardf.radiooracle.backend.room.entity.EventSeries
import org.openardf.radiooracle.backend.room.entity.EventSeriesMember
import org.openardf.radiooracle.backend.room.entity.Punch
import org.openardf.radiooracle.backend.room.entity.Race
import org.openardf.radiooracle.backend.room.entity.Result
import org.openardf.radiooracle.backend.room.entity.ResultService
import org.openardf.radiooracle.backend.room.entity.embeddeds.CompetitorData
import org.openardf.radiooracle.backend.room.entity.embeddeds.EventSeriesData
import org.openardf.radiooracle.backend.room.entity.embeddeds.RaceData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import org.openardf.radiooracle.backend.room.entity.embeddeds.ReadoutData
import java.util.UUID

class ARDFRepository private constructor(context: Context) {

    private val eventDatabase: EventDatabase = Room
        .databaseBuilder(
            context.applicationContext,
            EventDatabase::class.java,
            "event-database"
        )
        .addMigrations(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
            MIGRATION_18_19 // Preserve existing races when enabling course scoring.
        )
        .build()

    val raceSetup by lazy { AndroidRaceSetup(eventDatabase) }
    val courseProtection by lazy { AndroidCourseProtection(eventDatabase) }

    //-------------------Races-------------------
    fun getRaces(): Flow<List<Race>> = eventDatabase.raceDao().getRaces()
    suspend fun getRace(id: UUID) = eventDatabase.raceDao().getRace(id)
    suspend fun createRace(race: Race) = eventDatabase.raceDao().createRace(race)
    suspend fun setOmitMispunchesFromResults(id: UUID, omit: Boolean) {
        check(eventDatabase.raceDao().setOmitMispunchesFromResults(id, omit) == 1) { "The selected race no longer exists." }
    }
    suspend fun updateRace(race: Race) = eventDatabase.withTransaction {
        // Settings and publication screens can predate a course edit or export choice.
        val stored = requireNotNull(getRace(race.id)) { "The selected race no longer exists." }
        val updated = race.copy(
            portableCourseData = stored.portableCourseData,
            omitMispunchesFromResults = stored.omitMispunchesFromResults
        )
        eventDatabase.raceDao().updateRace(updated)
        updated
    }
    suspend fun deleteRace(id: UUID) = eventDatabase.raceDao().deleteRace(id)

    //-------------------Categories-------------------
    fun getCategoryDataFlowForRace(raceId: UUID) =
        eventDatabase.categoryDao().getCategoryFlowForRace(raceId)

    suspend fun getCategoriesForRace(raceId: UUID): List<Category> =
        eventDatabase.categoryDao().getCategoriesForRace(raceId)

    suspend fun getCategory(id: UUID) =
        eventDatabase.categoryDao().getCategory(id)

    suspend fun getCategoryData(id: UUID) =
        eventDatabase.categoryDao().getCategoryData(id)

    suspend fun getCategoryDataForRace(raceId: UUID) =
        eventDatabase.categoryDao().getCategoryDataForRace(raceId)

    suspend fun getHighestCategoryOrder(raceId: UUID) =
        eventDatabase.categoryDao().getHighestCategoryOrder(raceId)

    suspend fun getCategoryByName(name: String, raceId: UUID) =
        eventDatabase.categoryDao().getCategoryByName(name, raceId)

    suspend fun createCategory(category: Category) =
        eventDatabase.categoryDao().createOrUpdateCategory(category)

    suspend fun createOrUpdateCategory(
        category: Category, controlPoints: List<ControlPoint>?, isIofCourseData: Boolean = false, manualEdit: Boolean = false
    ): Category = eventDatabase.withTransaction {
        val target = if (manualEdit && getRace(category.raceId)?.raceType?.courseEditRestriction != null) {
            require(controlPoints == null) { "Import an Orienteering course to change its visits." }
            // Re-read the course inside the transaction; a metadata dialog may predate a new import.
            getCategory(category.id)?.let { current ->
                // A course reimport can invalidate station values while the editor is open.
                val edited = category.toEventCategory()
                if (edited.scoreRules != null) {
                    require(edited.scoreValues.keys == getControlPointsByCategory(current.id).map { it.siCode }.toSet()) {
                        "The course has changed. Reopen the category to review the station points."
                    }
                }
                current.copy(name = category.name, isMan = category.isMan, isOpen = category.isOpen,
                    maxAge = category.maxAge, length = category.length, climb = category.climb,
                    courseFormat = category.courseFormat, scoreRules = category.scoreRules, scoreValues = category.scoreValues)
            } ?: category.copy(controlPointsString = "")
        } else if (isIofCourseData) courseImportTarget(category) else category
        eventDatabase.categoryDao().createOrUpdateCategory(target)
        if (controlPoints != null) {
            deleteControlPointsByCategory(target.id)
            createControlPoints(if (target.id == category.id) controlPoints else
                controlPoints.map { it.copy(categoryId = target.id) })
        }
        target
    }

    /** Resolve against the live catalog and persist it in the same transaction as all Room visits. */
    suspend fun importIofCourses(raceId: UUID, preview: IofCourseDataPreview) = eventDatabase.withTransaction {
        val race = requireNotNull(getRace(raceId))
        val native = getCategoryDataForRace(raceId)
        val current = RaceData(race, native, getAliasesByRace(raceId), emptyList(), emptyList()).toEventRaceData()
        // Room replaces active categories by name; other courses keep their station placements.
        val names = preview.categories.map { it.category.name }.toSet()
        val replacedIds = current.categories.filter { it.category.name in names }.map { it.category.id }.toSet()
        val resolved = preview.resolveControlIds(current, replacedIds)
        val catalog = EventControlCatalog.mergeControls(resolved.controls, current.controls)
        if (race.portableCourseData == null) {
            // Older Room rows can carry parser IDs from before the first portable catalog was saved.
            val byVisit = current.categories.flatMap { it.controlPoints }.associateBy { it.id }
            for (point in native.flatMap { it.controlPoints }) {
                val id = byVisit.getValue(point.id.toString()).controlId
                if (point.portableControlId != id) eventDatabase.controlPointDao().updateStation(point.id, point.categoryId, id, point.siCode)
            }
        }
        val updatedRace = race.copy(portableCourseData = encodePortableCourseData(current.copy(controls = catalog)))
        eventDatabase.raceDao().updateRace(updatedRace)
        val saved = resolved.categories.map { course ->
            val row = course.toRoomCategoryDataPreservingControlOrder()
            // XML visit IDs repeat across races. Namespace by race and source category, then let the
            // normal category upsert bind these rows to the local category and preserve its eligibility.
            val visits = row.controlPoints.map { visit ->
                val localId = UUID.nameUUIDFromBytes("$raceId/${row.category.id}/${visit.id}".toByteArray(Charsets.UTF_8))
                visit.copy(id = localId)
            }
            createOrUpdateCategory(row.category, visits, isIofCourseData = true)
        }
        updatedRace to saved
    }

    /** Re-read eligibility inside the write transaction in case it changed after preview. */
    private suspend fun courseImportTarget(incoming: Category): Category {
        val existing = getCategoryByName(incoming.name, incoming.raceId)
        if (existing != null) return incoming.copy(
            id = existing.id, portableCategoryId = existing.portableCategoryId, order = existing.order,
            isMan = existing.isMan, isOpen = existing.isOpen
        )
        val race = requireNotNull(getRace(incoming.raceId))
        return incoming.copy(id = UUID.randomUUID(), order = getHighestCategoryOrder(race.id) + 1,
            isOpen = StandardCategoryRules.allowsOpen(incoming.name, race.raceLevel))
    }

    private suspend fun createControlPoints(controlPoints: List<ControlPoint>) {
        controlPoints.forEach { cp ->
            createControlPoint(cp)
        }
    }

    suspend fun deleteCategory(id: UUID) = eventDatabase.categoryDao().deleteCategory(id)

    suspend fun createControlPoint(cp: ControlPoint) =
        eventDatabase.controlPointDao().createControlPoint(cp)

    //-------------------Control point-------------------
    suspend fun getControlPointsByCategory(categoryId: UUID) =
        eventDatabase.controlPointDao().getControlPointsByCategory(categoryId)

    suspend fun getControlPointAliasesByCategory(categoryId: UUID) =
        RaceScopedAliasResolver.resolveControlPoints(
            eventDatabase.controlPointDao().getControlPointAliasesByCategory(categoryId),
            eventDatabase.categoryDao().getCategory(categoryId)?.let { category ->
                getAliasesByRace(category.raceId)
            } ?: emptyList()
        )

    suspend fun deleteControlPointsByCategory(categoryId: UUID) =
        eventDatabase.controlPointDao().deleteControlPointsByCategory(categoryId)

    //-------------------Aliases-------------------
    suspend fun getAliasesByRace(raceId: UUID) =
        eventDatabase.aliasDao().getAliasesByRace(raceId)

    suspend fun createOrUpdateAlias(alias: Alias) =
        eventDatabase.aliasDao().createOrUpdateAlias(alias)

    suspend fun deleteAliasesByRace(raceId: UUID) =
        eventDatabase.aliasDao().deleteAliasesByRace(raceId)

    //-------------------Competitors-------------------
    suspend fun getCompetitor(id: UUID) =
        eventDatabase.competitorDao().getCompetitor(id)

    suspend fun getCompetitorBySINumber(siNumber: Int, raceId: UUID): Competitor? =
        eventDatabase.competitorDao().getCompetitorBySINumber(siNumber, raceId)

    suspend fun getHighestStartNumberByRace(raceId: UUID) =
        eventDatabase.competitorDao().getHighestStartNumberByRace(raceId)

    fun getCompetitorDataFlowByRace(raceId: UUID): Flow<List<CompetitorData>> =
        combine(eventDatabase.competitorDao().getCompetitorDataFlow(raceId), getResultDataFlowByRace(raceId)) { registrations, results ->
            val byCompetitor = results.groupBy { it.result.competitorId }
            registrations.flatMap { registration ->
                byCompetitor[registration.competitorCategory.competitor.id]?.map {
                    registration.copy(readoutData = ReadoutData(it.result, it.punches))
                } ?: listOf(registration.copy(readoutData = null))
            }
        }

    suspend fun getCompetitorsByCategory(categoryId: UUID) =
        eventDatabase.competitorDao().getCompetitorsByCategory(categoryId)

    suspend fun getCompetitorsByRace(raceId: UUID) =
        eventDatabase.competitorDao().getCompetitorsByRace(raceId)

    suspend fun getUnmatchedCompetitorsByRace(raceId: UUID) =
        eventDatabase.competitorDao().getUnmatchedCompetitorsByRace(raceId)

    suspend fun createCompetitor(competitor: Competitor) =
        eventDatabase.competitorDao().createCompetitor(
            if (competitor.categoryId != null && competitor.pendingCategory != null)
                competitor.copy(pendingCategory = null) else competitor
        )

    suspend fun deleteCompetitor(id: UUID) = eventDatabase.competitorDao().deleteCompetitor(id)

    suspend fun deleteCompetitorsByCategory(categoryId: UUID) =
        eventDatabase.competitorDao().deleteCompetitorsByCategory(categoryId)

    suspend fun clearCompetitorCategory(categoryId: UUID) =
        eventDatabase.competitorDao().clearCompetitorCategory(categoryId)

    suspend fun deleteAllCompetitorsByRace(raceId: UUID) =
        eventDatabase.competitorDao().deleteAllCompetitorsByRace(raceId)

    suspend fun checkIfSINumberExists(siNumber: Int, raceId: UUID): Int =
        eventDatabase.competitorDao().checkIfSINumberExists(siNumber, raceId)

    //-------------------Results-------------------
    suspend fun getResult(id: UUID) = eventDatabase.resultDao().getResult(id)

    suspend fun getResultData(id: UUID) =
        eventDatabase.resultDao().getResultData(id).let { resultData ->
            RaceScopedAliasResolver.resolveResultData(
                resultData,
                getAliasesByRace(resultData.result.raceId)
            )
        }

    fun getResultDataFlowByRace(raceId: UUID) =
        eventDatabase.resultDao().getResultDataFlowByRace(raceId).map { resultData ->
            RaceScopedAliasResolver.resolveResultData(
                resultData,
                getAliasesByRace(raceId)
            )
        }

    suspend fun getResultBySINumber(siNumber: Int, raceId: UUID) =
        eventDatabase.resultDao().getResultForSINumber(siNumber, raceId)

    suspend fun getResultByCompetitor(competitorId: UUID) =
        eventDatabase.resultDao().getResultByCompetitor(competitorId)

    suspend fun getResultsForCompetitor(raceId: UUID, competitorId: UUID) =
        eventDatabase.resultDao().getResultsForCompetitor(raceId, competitorId)

    suspend fun createOrUpdateResult(result: Result) =
        eventDatabase.resultDao().createOrUpdateResult(result)

    suspend fun setAllResultsUnsent(raceId: UUID) =
        eventDatabase.resultDao().setAllResultsUnsent(raceId)

    suspend fun saveResultPunches(
        result: Result,
        punches: List<Punch>
    ) {
        eventDatabase.withTransaction {
            eventDatabase.punchDao().deletePunchesByResult(result.id)
            eventDatabase.resultDao().createOrUpdateResult(result)
            punches.forEach { punch -> eventDatabase.punchDao().createOrUpdatePunch(punch) }
        }
    }

    suspend fun deleteResult(id: UUID) = eventDatabase.resultDao().deleteResult(id)
    suspend fun deleteResultForCompetitor(competitorId: UUID) =
        eventDatabase.resultDao().deleteResultByCompetitor(competitorId)

    suspend fun deleteAllResultsByRace(raceId: UUID) =
        eventDatabase.resultDao().deleteAllResultsByRace(raceId)

    //-------------------Event series-------------------
    fun getEventSeries(): Flow<List<EventSeriesData>> =
        eventDatabase.eventSeriesDao().getSeries()

    suspend fun getEventSeries(seriesId: String): EventSeriesData? =
        eventDatabase.eventSeriesDao().getSeries(seriesId)

    suspend fun getEventSeriesForRace(raceId: UUID): EventSeriesData? =
        eventDatabase.eventSeriesDao().getSeriesForRace(raceId)

    suspend fun saveEventSeries(series: EventSeries, members: List<EventSeriesMember>) {
        eventDatabase.withTransaction {
            eventDatabase.eventSeriesDao().upsertSeries(series)
            eventDatabase.eventSeriesDao().deleteMembersForSeries(series.seriesId)
            members.forEach { member -> eventDatabase.eventSeriesDao().upsertMember(member) }
        }
    }

    suspend fun saveEventSeriesImport(eventSeriesImport: AndroidEventSeriesImport) {
        eventDatabase.withTransaction {
            eventSeriesImport.races.forEach { raceData -> saveRaceDataRows(raceData) }
            eventDatabase.eventSeriesDao().upsertSeries(eventSeriesImport.series)
            eventDatabase.eventSeriesDao().deleteMembersForSeries(eventSeriesImport.series.seriesId)
            eventSeriesImport.members.forEach { member ->
                eventDatabase.eventSeriesDao().upsertMember(member)
            }
        }
    }

    suspend fun deleteEventSeries(seriesId: String) =
        eventDatabase.eventSeriesDao().deleteSeries(seriesId)

    //-------------------Punches-------------------
    suspend fun createPunch(punch: Punch) = eventDatabase.punchDao().createOrUpdatePunch(punch)

    suspend fun getPunchesByResult(resultId: UUID) =
        eventDatabase.punchDao().getPunchesByResult(resultId)


    //-------------------Result service-------------------
    fun getResultServiceByRaceId(raceId: UUID) =
        eventDatabase.resultServiceDao().getResultServiceByRaceId(raceId)

    fun getResultServiceLiveDataWithCountByRaceId(raceId: UUID) =
        eventDatabase.resultServiceDao().getResultServiceLiveDataWithCountByRaceId(raceId)

    suspend fun createOrUpdateResultService(resultService: ResultService) =
        eventDatabase.resultServiceDao().createOrUpdateResultService(resultService)

    //-------------------Race data-------------------
    suspend fun saveRaceData(raceData: RaceData) {
        eventDatabase.withTransaction {
            saveRaceDataRows(raceData)
        }
    }

    private suspend fun saveRaceDataRows(raceData: RaceData) {
        raceData.race.importSourceId?.let { importSourceId ->
            val deletedCount =
                eventDatabase.raceDao().deletePriorImportedCopies(importSourceId, raceData.race.id)
            if (deletedCount > 0) {
                DebugLog.info(
                    "Races",
                    "Replaced prior imported race copies count=$deletedCount source=$importSourceId"
                )
            }
        }
        createRace(raceData.race)
        raceData.categories.forEach { cd ->
            createOrUpdateCategory(
                cd.category,
                cd.controlPoints
            )
        }
        raceData.aliases.forEach { alias -> createOrUpdateAlias(alias) }
        val listedIds = raceData.categories.mapTo(mutableSetOf()) { it.category.id }
        raceData.competitorData.forEach { cd ->
            val registration = cd.competitorCategory
            val reference = registration.category
            // Keep the embedded category available to review even when its ID has no Room row.
            val competitor = when {
                reference == null -> registration.competitor
                reference.id in listedIds -> registration.competitor.copy(categoryId = reference.id)
                else -> {
                    // Only roster metadata belongs here: course payloads must stay inside the race protection boundary.
                    val pending = reference.toEventCategory().copy(idealOrder = null, encryptedIdealOrder = null,
                        courseInfo = null, encryptedCourseInfo = null, controlPointsString = "", lengthMeters = 0, climbMeters = 0)
                    registration.competitor.copy(categoryId = null, pendingCategory = Json.encodeToString(pending))
                }
            }
            createCompetitor(competitor)
            cd.readoutData?.let {
                saveResultPunches(
                    it.result,
                    cd.readoutData!!.punches.map { ap -> ap.punch })
            }
        }
        raceData.unmatchedReadoutData.forEach { rd ->
            saveResultPunches(rd.result, rd.punches.map { it -> it.punch })
        }
    }

    //-------------------Singleton instantiation-------------------
    companion object {
        private var INSTANCE: ARDFRepository? = null
        fun initialize(context: Context) {
            if (INSTANCE == null) {
                INSTANCE =
                    ARDFRepository(context)
            }
        }

        fun get(): ARDFRepository {
            return INSTANCE ?: throw IllegalStateException("ARDFRepository must be initialized")
        }

        fun resetForTests() {
            INSTANCE?.eventDatabase?.close()
            INSTANCE = null
        }
    }
}
