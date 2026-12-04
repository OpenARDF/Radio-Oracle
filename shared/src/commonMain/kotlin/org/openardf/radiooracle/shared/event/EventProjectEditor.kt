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

import org.openardf.radiooracle.shared.domain.ControlPointType

import org.openardf.radiooracle.shared.alias.AliasRules
import org.openardf.radiooracle.shared.alias.AliasValidationResult
import org.openardf.radiooracle.shared.course.ControlPointDefinition
import org.openardf.radiooracle.shared.course.ControlPointRules
import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceLevel
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.domain.PunchStatus
import org.openardf.radiooracle.shared.domain.ResultStatus
import org.openardf.radiooracle.shared.domain.SIRecordType
import org.openardf.radiooracle.shared.files.CategoryCsvImportRow
import org.openardf.radiooracle.shared.files.CompetitorCsvImportRow
import org.openardf.radiooracle.shared.files.CompetitorStartCsvImportRow
import org.openardf.radiooracle.shared.files.ControlCsvImportRow
import org.openardf.radiooracle.shared.files.IofCourseDataPreview
import org.openardf.radiooracle.shared.files.IofResultListEntryPreview
import org.openardf.radiooracle.shared.files.IofResultListPreview
import org.openardf.radiooracle.shared.files.IofResultSplitPreview
import org.openardf.radiooracle.shared.files.IofStartListPreview
import org.openardf.radiooracle.shared.importing.ImportValidationRules
import org.openardf.radiooracle.shared.files.IofXmlCompetitorMatchIssue
import org.openardf.radiooracle.shared.files.IofXmlImportMatcher
import org.openardf.radiooracle.shared.results.CourseEvaluator
import org.openardf.radiooracle.shared.results.EvaluationPunch
import org.openardf.radiooracle.shared.results.EventResultPlacement
import org.openardf.radiooracle.shared.results.IofResultStatus
import org.openardf.radiooracle.shared.results.evaluationControlPoints
import org.openardf.radiooracle.shared.sportident.SportIdentCardReadout
import org.openardf.radiooracle.shared.sportident.SportIdentCodes
import org.openardf.radiooracle.shared.sportident.SportIdentReadoutTiming
import org.openardf.radiooracle.shared.sportident.SportIdentRunTiming
import org.openardf.radiooracle.shared.sportident.SportIdentRunTimingStatus
import org.openardf.radiooracle.shared.time.DurationFormatter

enum class CompetitorCsvImportDuplicatePolicy {
    REJECT_DUPLICATES,
    UPDATE_EXISTING_BY_PERSON_ID,
    @Deprecated("Use UPDATE_EXISTING_BY_PERSON_ID.")
    UPDATE_EXISTING_BY_INDEX,
    SKIP_EXISTING_BY_IMPORT_KEY,
    UPDATE_EXISTING_BY_IMPORT_KEY
}

data class CompetitorCsvImportOutcome(
    val projectFile: EventProjectFile,
    val importedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int = 0,
    val deletedCount: Int = 0,
    val warnings: List<String>
)

data class CategoryCsvImportOutcome(
    val projectFile: EventProjectFile,
    val importedCount: Int,
    val updatedCount: Int,
    val warnings: List<String> = emptyList()
)

data class IofCourseDataImportOutcome(
    val projectFile: EventProjectFile,
    val importedCount: Int,
    val updatedCount: Int
)

data class ResultRecalculationOutcome(
    val projectFile: EventProjectFile,
    val recalculatedCount: Int,
    val changedCount: Int,
    val skippedStatusOnlyCount: Int
)

data class IofStartListImportOutcome(
    val projectFile: EventProjectFile,
    val updatedCount: Int,
    val skippedCount: Int,
    val warnings: List<String>
)

data class IofResultListImportOutcome(
    val projectFile: EventProjectFile,
    val importedCount: Int,
    val skippedCount: Int,
    val warnings: List<String>,
    val importedReadouts: List<EventReadoutData> = emptyList()
)

data class CompetitorStartBibChange(
    val competitorId: String,
    val competitorName: String,
    val currentBibNumber: String,
    val importedBibNumber: String
)

data class EventCategoryAddOutcome(
    val projectFile: EventProjectFile,
    val categoryId: String,
    val activatedCourseMappingId: String? = null,
    val activatedCourseMappingName: String? = null,
    val assignedControlCount: Int = 0,
    val unavailableControlCount: Int = 0
)

/** Shared Race File editing helpers used by desktop and future non-Android flows. */
object EventProjectEditor {
    /** Returns a copy of the Race File linked to a Race Series manifest entry. */
    fun updateSeriesLink(projectFile: EventProjectFile, seriesId: String, seriesEventId: String): EventProjectFile =
        projectFile.copy(seriesLink = EventSeriesLink(seriesId = seriesId.trim(), seriesEventId = seriesEventId.trim()))

    /** Returns a copy of the Race File without Race Series backlink metadata. */
    fun removeSeriesLink(projectFile: EventProjectFile): EventProjectFile =
        projectFile.copy(seriesLink = null)

    /** Returns a copy of the Race File with a validated race name. */
    fun renameRace(projectFile: EventProjectFile, name: String): EventProjectFile {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) {
            "Race name cannot be blank."
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                race = projectFile.raceData.race.copy(name = trimmedName)
            )
        )
    }

    /** Returns a copy of the Race File with race-level settings changed. */
    fun updateRaceSettings(
        projectFile: EventProjectFile,
        raceType: RaceType,
        raceLevel: RaceLevel,
        raceBand: RaceBand,
        timeLimitMinutes: String,
        combinedNationalRegionalAwards: Boolean = projectFile.raceData.race.combinedNationalRegionalAwards
    ): EventProjectFile {
        val trimmedTimeLimit = timeLimitMinutes.trim()
        require(trimmedTimeLimit.isNotEmpty()) {
            "Race time limit is required."
        }
        val timeLimitMinutesValue = trimmedTimeLimit.toLongOrNull()
            ?: throw IllegalArgumentException("Race time limit is invalid.")
        require(timeLimitMinutesValue >= 0) {
            "Race time limit cannot be negative."
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                race = projectFile.raceData.race.copy(
                    raceType = raceType,
                    raceLevel = raceLevel,
                    raceBand = raceBand,
                    timeLimitSeconds = timeLimitMinutesValue * 60,
                    combinedNationalRegionalAwards = combinedNationalRegionalAwards
                )
            )
        )
    }

    /** Returns a copy of the Race File with a validated race start date/time string. */
    fun updateRaceStartDateTime(projectFile: EventProjectFile, startDateTimeIso: String): EventProjectFile {
        val trimmedStart = startDateTimeIso.trim()
        require(trimmedStart.isNotEmpty()) {
            "Race start date/time cannot be blank."
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                race = projectFile.raceData.race.copy(startDateTimeIso = trimmedStart)
            )
        )
    }

    /** Returns a copy of the Race File with the race-wide Course Analyzer speed factor changed. */
    fun updateCourseAnalyzerSpeedCompensationFactor(
        projectFile: EventProjectFile,
        factor: Double
    ): EventProjectFile {
        require(factor.isFinite()) {
            "Course Analyzer speed factor must be a number."
        }
        require(factor in 0.25..2.0) {
            "Course Analyzer speed factor must be between 0.25 and 2.00."
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                race = projectFile.raceData.race.copy(courseAnalyzerSpeedCompensationFactor = factor)
            )
        )
    }

    /** Returns a copy of the Race File with one validated category name changed. */
    fun renameCategory(
        projectFile: EventProjectFile,
        categoryId: String,
        name: String
    ): EventProjectFile {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) {
            "Category name cannot be blank."
        }
        require(
            projectFile.raceData.categories.none {
                it.category.id != categoryId && it.category.name == trimmedName
            }
        ) {
            "Category name must be unique."
        }

        var foundCategory = false
        val categories = projectFile.raceData.categories.map { categoryData ->
            if (categoryData.category.id == categoryId) {
                foundCategory = true
                categoryData.copy(
                    category = categoryData.category.copy(
                        name = trimmedName,
                        isMan = StandardCategoryRules.reconcileIsManWithName(trimmedName, categoryData.category.isMan),
                        isOpen = categoryData.category.isOpen && StandardCategoryRules.inferIsManFromName(trimmedName) == null
                    )
                )
            } else {
                categoryData
            }
        }
        require(foundCategory) {
            "Category was not found: $categoryId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(categories = categories)
        )
    }

    fun updateCategoryGender(projectFile: EventProjectFile, categoryId: String, isMan: Boolean): EventProjectFile =
        updateCategoryGender(projectFile, categoryId, CategoryGender.fromFlags(isMan, false))

    /** An explicit Open choice is available only for a custom Practice category. */
    fun updateCategoryGender(
        projectFile: EventProjectFile,
        categoryId: String,
        gender: CategoryGender
    ): EventProjectFile {
        var foundCategory = false
        val categories = projectFile.raceData.categories.map { categoryData ->
            if (categoryData.category.id == categoryId) {
                foundCategory = true
                val selected = StandardCategoryRules.genderForName(categoryData.category.name, gender)
                require(selected != CategoryGender.OPEN || projectFile.raceData.race.raceLevel == RaceLevel.PRACTICE) {
                    "Open is available only for Practice categories."
                }
                categoryData.copy(category = categoryData.category.copy(
                    isMan = selected.isMan ?: categoryData.category.isMan,
                    isOpen = selected == CategoryGender.OPEN
                ))
            } else {
                categoryData
            }
        }
        require(foundCategory) {
            "Category was not found: $categoryId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(categories = categories)
        )
    }

    /** Returns a copy of the Race File with a new category using conservative defaults. */
    fun addCategory(
        projectFile: EventProjectFile,
        categoryId: String,
        name: String
    ): EventProjectFile {
        val trimmedName = name.trim()
        require(categoryId.isNotBlank()) {
            "Category ID cannot be blank."
        }
        require(trimmedName.isNotEmpty()) {
            "Category name cannot be blank."
        }
        require(projectFile.raceData.categories.none { it.category.id == categoryId }) {
            "Category ID already exists: $categoryId"
        }
        require(projectFile.raceData.categories.none { it.category.name == trimmedName }) {
            "Category name must be unique."
        }

        val nextOrder = (projectFile.raceData.categories.maxOfOrNull { it.category.order } ?: 0) + 1
        val category = EventCategory(
            id = categoryId,
            raceId = projectFile.raceData.race.id,
            name = trimmedName,
            isMan = StandardCategoryRules.inferIsManFromName(trimmedName) ?: true,
            isOpen = StandardCategoryRules.allowsOpen(trimmedName, projectFile.raceData.race.raceLevel),
            maxAge = null,
            lengthMeters = 0,
            climbMeters = 0,
            order = nextOrder,
            differentProperties = false,
            raceType = null,
            raceBand = null,
            timeLimitSeconds = null,
            controlPointsString = ""
        )

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                categories = projectFile.raceData.categories + EventCategoryData(
                    category = category,
                    controlPoints = emptyList(),
                    competitors = emptyList()
                )
            )
        )
    }

    private data class IofCourseSetReplacementState(
        val categories: MutableList<EventCategoryData>,
        val activeIds: MutableSet<String>
    )

    private fun prepareIofCourseSetReplacement(
        projectFile: EventProjectFile,
        preview: IofCourseDataPreview,
        replacedIofCourseIds: Set<String>
    ): IofCourseSetReplacementState {
        val existingCourses = projectFile.raceData.categories + projectFile.raceData.courseMappings
        require(replacedIofCourseIds.all { replacementId -> existingCourses.any { it.category.id == replacementId } }) {
            "An IOF course selected for replacement no longer exists. Import the file again."
        }
        val importedNames = preview.categories.mapTo(mutableSetOf()) {
            StandardCategoryRules.normalizedCategoryName(it.category.name)
        }
        val obsoleteIofCourseIds = existingCourses.filter { existing ->
            existing.category.id in replacedIofCourseIds &&
                StandardCategoryRules.normalizedCategoryName(existing.category.name) !in importedNames
        }.mapTo(mutableSetOf()) { it.category.id }
        val activeIds = projectFile.raceData.categories.mapTo(mutableSetOf()) { it.category.id }
        val categories = existingCourses.mapNotNull { existing ->
            when {
                existing.category.id !in obsoleteIofCourseIds -> existing
                existing.category.id !in activeIds -> null
                else -> existing.copy(
                    category = existing.category.copy(
                        lengthMeters = 0,
                        climbMeters = 0,
                        controlPointsString = "",
                        encryptedIdealOrder = null,
                        encryptedCourseInfo = null,
                        idealOrder = null,
                        courseInfo = null
                    ),
                    controlPoints = emptyList(),
                    publicControlIds = emptyList()
                )
            }
        }.toMutableList()
        return IofCourseSetReplacementState(categories, activeIds)
    }

    /**
     * Adds an active category and consumes a same-named inactive course mapping when one exists.
     *
     * Imported course mappings deliberately keep protected control assignments out of the public
     * category model. Callers that have unlocked the Race Password can supply the decrypted course
     * state so activation also restores the exact assigned-control list.
     */
    @Suppress("DEPRECATION")
    fun addCategoryActivatingCourseMapping(
        projectFile: EventProjectFile,
        categoryId: String,
        name: String,
        protectedCourseInfoByCategoryId: Map<String, ProtectedCourseInfo> = emptyMap(),
        controlPointIdFactory: (Int) -> String
    ): EventCategoryAddOutcome {
        val addedProject = addCategory(projectFile, categoryId, name)
        val trimmedName = name.trim()
        val matchingCourseMappings = projectFile.raceData.courseMappings.filter { mapping ->
            StandardCategoryRules.categoryNamesEquivalent(mapping.category.name, trimmedName)
        }
        require(matchingCourseMappings.size <= 1) {
            "More than one stored course mapping matches $trimmedName."
        }
        val courseMapping = matchingCourseMappings.singleOrNull() ?: return EventCategoryAddOutcome(
            projectFile = addedProject,
            categoryId = categoryId
        )
        val courseInfo = protectedCourseInfoByCategoryId[courseMapping.category.id]
            ?: courseMapping.category.courseInfo
        require(courseMapping.category.encryptedCourseInfo.isNullOrBlank() || courseInfo != null) {
            "Unlock protected course data before activating ${courseMapping.category.name}."
        }
        val controlsById = projectFile.raceData.controls.associateBy { it.id }
        val prescribed = courseMapping.category.effectiveRaceType(projectFile.raceData.race) == RaceType.ORIENTEERING
        val visits = courseMapping.controlPoints.sortedBy { it.order }
        val mappedControlIds = when {
            prescribed && visits.isNotEmpty() -> visits.map { it.controlId }
            prescribed && courseMapping.publicControlIds.isNotEmpty() -> courseMapping.publicControlIds
            prescribed && courseInfo?.appliedBindings != null -> courseInfo.appliedBindings.orderedControlIds
            courseInfo != null && courseInfo.controlPoints.isNotEmpty() -> courseInfo.controlPoints.map { it.controlId }
            courseMapping.publicControlIds.isNotEmpty() -> courseMapping.publicControlIds
            else -> courseMapping.controlPoints
                .sortedBy { it.order }
                .mapNotNull { controlPoint ->
                    controlPoint.controlId.takeIf { it in controlsById }
                        ?: projectFile.raceData.controls.firstOrNull { control ->
                            control.siCode == controlPoint.siCode && control.type == controlPoint.type
                        }?.id
                }
        }.filter(String::isNotBlank).let { if (prescribed) it else it.distinct() }
        val resolvedControls = mappedControlIds.mapNotNull(controlsById::get)
        val controlPoints = resolvedControls.mapIndexed { index, control ->
            EventControlPoint(
                id = controlPointIdFactory(index),
                categoryId = categoryId,
                siCode = control.siCode,
                type = control.type,
                order = index + 1,
                controlId = control.id,
                randomOrder = prescribed && visits.getOrNull(index)?.randomOrder == true
            )
        }
        val controlPointsString = ControlPointRules.formatControlPoints(
            controlPoints.map { controlPoint ->
                ControlPointDefinition(
                    siCode = controlPoint.siCode,
                    type = controlPoint.type,
                    order = controlPoint.order,
                    randomOrder = controlPoint.randomOrder
                )
            }
        )
        val addedCategoryOrder = addedProject.raceData.categories
            .first { it.category.id == categoryId }
            .category
            .order
        val activatedCategory = courseMapping.category.copy(
            id = categoryId,
            raceId = projectFile.raceData.race.id,
            name = trimmedName,
            isMan = StandardCategoryRules.reconcileIsManWithName(trimmedName, courseMapping.category.isMan),
            isOpen = StandardCategoryRules.allowsOpen(trimmedName, projectFile.raceData.race.raceLevel),
            lengthMeters = courseInfo?.lengthMeters ?: courseMapping.category.lengthMeters,
            climbMeters = courseInfo?.climbMeters ?: courseMapping.category.climbMeters,
            order = addedCategoryOrder,
            controlPointsString = controlPointsString
        )
        val activatedData = EventCategoryData(
            category = activatedCategory,
            controlPoints = controlPoints,
            competitors = emptyList(),
            publicControlIds = resolvedControls.map { it.id }
        )
        val updatedProject = addedProject.copy(
            raceData = addedProject.raceData.copy(
                categories = addedProject.raceData.categories.map { categoryData ->
                    if (categoryData.category.id == categoryId) activatedData else categoryData
                },
                courseMappings = addedProject.raceData.courseMappings.filterNot { mapping ->
                    mapping.category.id == courseMapping.category.id
                }
            )
        )
        return EventCategoryAddOutcome(
            projectFile = updatedProject,
            categoryId = categoryId,
            activatedCourseMappingId = courseMapping.category.id,
            activatedCourseMappingName = courseMapping.category.name,
            assignedControlCount = resolvedControls.size,
            unavailableControlCount = mappedControlIds.size - resolvedControls.size
        )
    }

    /**
     * Returns a copy of the Race File with one category and its course removed.
     *
     * Desktop Race Files do not have Room foreign keys, so this helper makes
     * the deletion policy explicit: category-owned control points disappear with
     * the category, remaining categories are renumbered, and kept competitors are
     * made uncategorized instead of retaining an invisible dangling category ID.
     */
    fun removeCategory(
        projectFile: EventProjectFile,
        categoryId: String,
        deleteCompetitors: Boolean
    ): EventProjectFile {
        require(projectFile.raceData.categories.any { it.category.id == categoryId }) {
            "Category was not found: $categoryId"
        }

        val categories = projectFile.raceData.categories
            .filterNot { it.category.id == categoryId }
            .mapIndexed { index, categoryData ->
                categoryData.copy(category = categoryData.category.copy(order = index))
            }

        val competitorData = if (deleteCompetitors) {
            projectFile.raceData.competitorData.filterNot { data ->
                data.competitorCategory.competitor.categoryId == categoryId ||
                    data.competitorCategory.category?.id == categoryId
            }
        } else {
            projectFile.raceData.competitorData.map { data ->
                val competitorCategory = data.competitorCategory
                val competitor = competitorCategory.competitor
                if (competitor.categoryId == categoryId || competitorCategory.category?.id == categoryId) {
                    data.copy(
                        competitorCategory = competitorCategory.copy(
                            competitor = competitor.copy(categoryId = null),
                            category = null
                        )
                    )
                } else {
                    data
                }
            }
        }.map { data ->
            data.withoutResultCategory(categoryId)
        }
        val unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.map { readoutData ->
            readoutData.withoutResultCategory(categoryId)
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                categories = categories,
                competitorData = competitorData,
                unmatchedReadoutData = unmatchedReadoutData
            )
        )
    }

    private fun EventCompetitorData.withoutResultCategory(categoryId: String): EventCompetitorData =
        copy(readoutData = readoutData?.withoutResultCategory(categoryId))

    private fun EventReadoutData.withoutResultCategory(categoryId: String): EventReadoutData =
        if (result.categoryId == categoryId) {
            copy(result = result.copy(categoryId = null))
        } else {
            this
        }

    /** Clears all category course fields while keeping category names and competitor assignments. */
    fun removeAllAssignedCategoryControls(projectFile: EventProjectFile): EventProjectFile {
        projectFile.raceData.race.raceType.requireManualCourseEditing()
        val categories = projectFile.raceData.categories.map { data ->
            data.copy(
                category = data.category.copy(
                    lengthMeters = 0,
                    climbMeters = 0,
                    controlPointsString = "",
                    encryptedIdealOrder = null,
                    encryptedCourseInfo = null,
                    idealOrder = null,
                    courseInfo = null
                ),
                controlPoints = emptyList(),
                publicControlIds = emptyList()
            )
        }
        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                categories = categories,
                courseMappings = emptyList()
            )
        )
    }

    /** Removes all global controls and clears category course fields that depend on them. */
    fun removeAllControls(projectFile: EventProjectFile): EventProjectFile {
        val clearedProject = removeAllAssignedCategoryControls(projectFile)
        return clearedProject.copy(
            raceData = clearedProject.raceData.copy(controls = emptyList())
        )
    }

    /** Removes all category names and course data while keeping competitors uncategorized. */
    fun removeAllCategories(projectFile: EventProjectFile): EventProjectFile {
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            data.copy(
                competitorCategory = competitorCategory.copy(
                    competitor = competitorCategory.competitor.copy(categoryId = null),
                    category = null
                )
            )
        }
        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                categories = emptyList(),
                competitorData = competitorData
            )
        )
    }

    /**
     * Removes all competitors while preserving downloaded readouts as unmatched data.
     */
    fun removeAllCompetitors(projectFile: EventProjectFile): EventProjectFile {
        val matchedReadouts = projectFile.raceData.competitorData.mapNotNull { data ->
            data.readoutData?.let { readoutData ->
                readoutData.copy(result = readoutData.result.copy(competitorId = null))
            }
        }
        val categories = projectFile.raceData.categories.map { categoryData ->
            categoryData.copy(competitors = emptyList())
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                categories = categories,
                competitorData = emptyList(),
                unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData + matchedReadouts
            )
        )
    }

    /** Returns a copy of the Race File with a category course parsed from a control-point string. */
    fun updateCategoryControlPoints(
        projectFile: EventProjectFile,
        categoryId: String,
        controlPointsText: String,
        controlPointIdFactory: (Int) -> String
    ): EventProjectFile {
        projectFile.raceData.race.raceType.requireManualCourseEditing()
        val categoryData = projectFile.raceData.categoryOrCourseMapping(categoryId)
            ?: throw IllegalArgumentException("Category was not found: $categoryId")

        val matchedControlsByOrder = mutableMapOf<Int, EventControl>()
        val controlsByEntryToken = projectFile.raceData.controls.entryTokenMap()
        val definitions = ControlPointRules.parseAssignedControlPoints(
            input = controlPointsText.trim(),
            raceType = categoryData.category.effectiveRaceType(projectFile.raceData.race)
        ) { token, order ->
            controlsByEntryToken[token]?.let { control ->
                matchedControlsByOrder[order] = control
                ControlPointDefinition(control.siCode, control.type, order)
            }
        }
        val controlPoints = definitions.mapIndexed { index, definition ->
            val control = matchedControlsByOrder[definition.order]
                ?: EventControlCatalog.controlForDefinition(projectFile.raceData.race.id, definition)
            EventControlPoint(
                id = controlPointIdFactory(index),
                categoryId = categoryId,
                controlId = control.id,
                siCode = definition.siCode,
                type = definition.type,
                order = definition.order,
                randomOrder = definition.randomOrder
            )
        }
        val controls = EventControlCatalog.mergeControls(
            projectFile.raceData.controls,
            definitions.map {
                matchedControlsByOrder[it.order]
                    ?: EventControlCatalog.controlForDefinition(projectFile.raceData.race.id, it)
            }
        )
        val formattedControlPoints = ControlPointRules.formatControlPoints(definitions)
        val membershipChanged = categoryData.controlPoints.map { it.controlId }.toSet() != controlPoints.map { it.controlId }.toSet()
        require(!membershipChanged || categoryData.category.encryptedCourseInfo == null) {
            "Remove course protection before changing assigned controls, or edit and apply the protected course design."
        }

        val categories = projectFile.raceData.categories.map { data ->
            if (data.category.id == categoryId) {
                data.copy(
                    category = data.category.copy(controlPointsString = formattedControlPoints),
                    controlPoints = controlPoints,
                    publicControlIds = controlPoints
                        .map { it.controlId }
                )
            } else {
                data
            }
        }

        val updatedRace = projectFile.raceData.copy(categories = categories, controls = controls)
        return projectFile.copy(raceData = updatedRace.copy(categories = updatedRace.categories.map { data ->
            if (data.category.id == categoryId) AppliedCourseEdits.reassign(updatedRace, data) else data
        }))
    }

    /** Returns a copy of the Race File with a category course replaced by exact stored control IDs. */
    fun replaceCategoryAssignedControls(
        projectFile: EventProjectFile,
        categoryId: String,
        controlIds: List<String>,
        anyOrderPositions: Set<Int> = emptySet(),
        controlPointIdFactory: (Int) -> String
    ): EventProjectFile {
        projectFile.raceData.race.raceType.requireManualCourseEditing()
        return replaceImportedCategoryVisits(projectFile, categoryId, controlIds, anyOrderPositions, controlPointIdFactory)
    }

    /** Commits the exact station sequence and section flags accepted from a course file. */
    fun replaceImportedCategoryVisits(
        projectFile: EventProjectFile,
        categoryId: String,
        controlIds: List<String>,
        anyOrderPositions: Set<Int> = emptySet(),
        controlPointIdFactory: (Int) -> String
    ): EventProjectFile {
        requireNotNull(projectFile.raceData.categoryOrCourseMapping(categoryId)) { "Category was not found: $categoryId" }
        val controlsById = projectFile.raceData.controls.associateBy { it.id }
        val controls = controlIds.map { controlId ->
            controlsById[controlId] ?: throw IllegalArgumentException("Control was not found: $controlId")
        }
        val controlPoints = controls.mapIndexed { index, control ->
            EventControlPoint(
                id = controlPointIdFactory(index),
                categoryId = categoryId,
                controlId = control.id,
                siCode = control.siCode,
                type = control.type,
                order = index + 1,
                randomOrder = index in anyOrderPositions
            )
        }
        val formattedControlPoints = ControlPointRules.formatControlPoints(
            controls.mapIndexed { index, control ->
                ControlPointDefinition(control.siCode, control.type, index + 1, index in anyOrderPositions)
            }
        )

        return projectFile.updateCategoryOrCourseMapping(categoryId) { data ->
            data.copy(
                category = data.category.copy(controlPointsString = formattedControlPoints),
                controlPoints = controlPoints,
                publicControlIds = controlPoints.map { it.controlId }
            )
        }
    }

    private fun EventRaceData.categoryOrCourseMapping(categoryId: String): EventCategoryData? =
        categories.firstOrNull { it.category.id == categoryId }
            ?: courseMappings.firstOrNull { it.category.id == categoryId }

    private fun EventProjectFile.updateCategoryOrCourseMapping(
        categoryId: String,
        transform: (EventCategoryData) -> EventCategoryData
    ): EventProjectFile {
        var foundCategory = false
        val categories = raceData.categories.map { categoryData ->
            if (categoryData.category.id == categoryId) {
                foundCategory = true
                transform(categoryData)
            } else {
                categoryData
            }
        }
        val courseMappings = raceData.courseMappings.map { categoryData ->
            if (categoryData.category.id == categoryId) {
                foundCategory = true
                transform(categoryData)
            } else {
                categoryData
            }
        }
        require(foundCategory) {
            "Category was not found: $categoryId"
        }
        return copy(
            raceData = raceData.copy(
                categories = categories,
                courseMappings = courseMappings
            )
        )
    }

    private fun List<EventControl>.entryTokenMap(): Map<String, EventControl> =
        flatMap { control ->
            listOfNotNull(
                control.siCode.toString() to control,
                control.label.takeIf { it.isNotBlank() }?.let { it to control },
                control.publicLabel?.trim()?.takeIf { it.isNotBlank() }?.let { it to control }
            )
        }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, controls) -> controls.distinctBy { it.id } }
            .filterValues { controls -> controls.size == 1 }
            .mapValues { (_, controls) -> controls.single() }

    /** Returns a copy of the Race File with validated category length and climb. */
    fun updateCategoryPhysicalStats(
        projectFile: EventProjectFile,
        categoryId: String,
        lengthMeters: String,
        climbMeters: String
    ): EventProjectFile {
        val length = parseNonNegativeInt(lengthMeters, "Category length")
        val climb = parseNonNegativeInt(climbMeters, "Category climb")

        return projectFile.updateCategoryOrCourseMapping(categoryId) { categoryData ->
            categoryData.copy(
                category = categoryData.category.copy(
                    lengthMeters = length,
                    climbMeters = climb
                )
            )
        }
    }

    /** Returns a copy of the Race File with one category's encrypted protected course order changed. */
    fun updateCategoryEncryptedIdealOrder(
        projectFile: EventProjectFile,
        categoryId: String,
        encryptedIdealOrder: String?
    ): EventProjectFile {
        return projectFile.updateCategoryOrCourseMapping(categoryId) { categoryData ->
            categoryData.copy(
                category = categoryData.category.copy(
                    encryptedIdealOrder = encryptedIdealOrder?.trim()?.takeIf { it.isNotEmpty() },
                    idealOrder = null
                )
            )
        }
    }

    /** Returns a copy of the Race File with one category's unencrypted course order changed. */
    fun updateCategoryIdealOrder(
        projectFile: EventProjectFile,
        categoryId: String,
        idealOrder: String?
    ): EventProjectFile {
        return projectFile.updateCategoryOrCourseMapping(categoryId) { categoryData ->
            categoryData.copy(
                category = categoryData.category.copy(
                    idealOrder = idealOrder?.trim(),
                    encryptedIdealOrder = null
                )
            )
        }
    }

    /** Returns a copy of the Race File with one category's encrypted protected course data changed. */
    fun updateCategoryEncryptedCourseInfo(
        projectFile: EventProjectFile,
        categoryId: String,
        encryptedCourseInfo: String?
    ): EventProjectFile {
        return projectFile.updateCategoryOrCourseMapping(categoryId) { categoryData ->
            categoryData.copy(
                category = categoryData.category.copy(
                    encryptedCourseInfo = encryptedCourseInfo?.trim()?.takeIf { it.isNotEmpty() },
                    courseInfo = null
                )
            )
        }
    }

    /** Returns a copy of the Race File with one category's unencrypted course data changed. */
    fun updateCategoryCourseInfo(
        projectFile: EventProjectFile,
        categoryId: String,
        courseInfo: ProtectedCourseInfo?
    ): EventProjectFile {
        return projectFile.updateCategoryOrCourseMapping(categoryId) { categoryData ->
            categoryData.copy(
                category = categoryData.category.copy(
                    courseInfo = courseInfo,
                    encryptedCourseInfo = null
                )
            )
        }
    }

    /** Returns a copy of the Race File with one global logical control changed. */
    fun updateControl(
        projectFile: EventProjectFile,
        controlId: String,
        label: String,
        siCode: String,
        type: org.openardf.radiooracle.shared.domain.ControlPointType,
        scored: Boolean,
        publicLabel: String,
        notes: String
    ): EventProjectFile {
        val controlPosition = projectFile.raceData.controls.indexOfFirst { it.id == controlId }
        require(controlPosition >= 0) {
            "Control was not found: $controlId"
        }
        val updatedControl = validatedControl(
            projectFile = projectFile,
            existingControlPosition = controlPosition,
            controlId = controlId,
            label = label,
            siCode = siCode,
            type = type,
            scored = scored,
            publicLabel = publicLabel,
            notes = notes
        )
        val controls = projectFile.raceData.controls.mapIndexed { index, control ->
            if (index == controlPosition) updatedControl else control
        }
        val oldControl = projectFile.raceData.controls[controlPosition]
        val identityChanged = oldControl.label != updatedControl.label || oldControl.publicLabel != updatedControl.publicLabel ||
            oldControl.siCode != updatedControl.siCode || oldControl.type != updatedControl.type
        fun updateCourse(data: EventCategoryData): EventCategoryData {
            val assigned = data.controlPoints.any { it.controlId == controlId } || controlId in data.publicControlIds
            require(!identityChanged || !assigned || data.category.encryptedCourseInfo == null) {
                "Remove course protection before changing this control, or edit and apply the protected course design."
            }
            val updated = data.withUpdatedControlDefinition(updatedControl, controls)
            val info = updated.category.courseInfo ?: return updated
            if (info.appliedBindings?.controls?.none { it.controlId == controlId } != false) return updated
            val roleChanged = info.appliedBindings.controls.any { bound -> controls.any { it.id == bound.controlId && it.type != bound.type } }
            val refreshed = AppliedCourseEdits.refreshCatalog(info, controls, allowRoleChanges = true)
            return updated.copy(category = updated.category.copy(courseInfo = refreshed,
                idealOrder = if (roleChanged) null else if (refreshed != info) refreshed.idealOrder.takeIf { it.isNotBlank() } else updated.category.idealOrder,
                lengthMeters = if (roleChanged) 0 else updated.category.lengthMeters,
                climbMeters = if (roleChanged) 0 else updated.category.climbMeters))
        }
        val categories = projectFile.raceData.categories.map { categoryData ->
            updateCourse(categoryData)
        }
        val courseMappings = projectFile.raceData.courseMappings.map { categoryData ->
            updateCourse(categoryData)
        }
        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                controls = controls,
                categories = categories,
                courseMappings = courseMappings
            )
        ).let(EventControlCatalog::removeCatalogAliases)
    }

    /** Validate a label permutation as a whole, using the same control rules and derived-field updates as an individual edit. */
    fun replaceControlCatalog(projectFile: EventProjectFile, controls: List<EventControl>): EventProjectFile {
        require(controls.map { it.id }.toSet() == projectFile.raceData.controls.map { it.id }.toSet() &&
            controls.map { it.id }.distinct().size == controls.size) { "Catalog replacement must retain each control identity exactly once." }
        val candidate = projectFile.copy(raceData = projectFile.raceData.copy(controls = controls))
        return controls.fold(candidate) { project, control -> updateControl(project, control.id, control.label,
            control.siCode.toString(), control.type, control.scored, control.publicLabel.orEmpty(), control.notes.orEmpty()) }
    }

    /** Returns a copy of the Race File with a global logical control appended. */
    fun addControl(
        projectFile: EventProjectFile,
        controlId: String,
        label: String,
        siCode: String,
        type: org.openardf.radiooracle.shared.domain.ControlPointType,
        scored: Boolean = type.defaultScored(),
        publicLabel: String = "",
        notes: String = ""
    ): EventProjectFile {
        require(controlId.isNotBlank()) {
            "Control ID cannot be blank."
        }
        require(projectFile.raceData.controls.none { it.id == controlId }) {
            "Control ID already exists: $controlId"
        }
        val control = validatedControl(
            projectFile = projectFile,
            existingControlPosition = null,
            controlId = controlId,
            label = label,
            siCode = siCode,
            type = type,
            scored = scored,
            publicLabel = publicLabel,
            notes = notes
        )
        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                controls = EventControlCatalog.mergeControls(projectFile.raceData.controls, listOf(control))
            )
        )
    }

    private fun EventCategoryData.withUpdatedControlDefinition(
        control: EventControl,
        controls: List<EventControl>
    ): EventCategoryData {
        var changed = false
        val updatedControlPoints = controlPoints.map { controlPoint ->
            if (controlPoint.controlId == control.id) {
                changed = true
                controlPoint.copy(siCode = control.siCode, type = control.type)
            } else {
                controlPoint
            }
        }
        if (!changed) {
            return this
        }

        // Category assignments are stored by control ID; siCode/type and the legacy
        // text field are derived copies that must follow the definitive Controls table.
        val updatedControlPointsText = ControlPointRules.formatControlPoints(
            EventControlCatalog.assignedControlDefinitions(copy(controlPoints = updatedControlPoints), controls)
        )
        return copy(
            category = category.copy(controlPointsString = updatedControlPointsText),
            controlPoints = updatedControlPoints
        )
    }

    /** Returns a copy of the Race File with imported global controls added or merged by SI code and role. */
    fun importControlRows(
        projectFile: EventProjectFile,
        rows: List<ControlCsvImportRow>,
        controlIdFactory: () -> String
    ): EventProjectFile =
        rows.fold(projectFile) { currentProject, row ->
            val existingControl = currentProject.raceData.controls.firstOrNull {
                it.siCode == row.siCode && it.type == row.type
            }
            if (existingControl == null) {
                addControl(
                    projectFile = currentProject,
                    controlId = controlIdFactory(),
                    label = "",
                    siCode = row.siCode.toString(),
                    type = row.type,
                    scored = row.scored,
                    publicLabel = row.publicLabel,
                    notes = row.notes
                )
            } else {
                updateControl(
                    projectFile = currentProject,
                    controlId = existingControl.id,
                    label = existingControl.label,
                    siCode = row.siCode.toString(),
                    type = row.type,
                    scored = row.scored,
                    publicLabel = row.publicLabel,
                    notes = row.notes
                )
            }
        }

    /** Returns a copy of the Race File with a global logical control and dependent category assignments removed. */
    fun removeControl(
        projectFile: EventProjectFile,
        controlId: String,
        clearProtectedCourseData: Boolean = true
    ): EventProjectFile {
        require(projectFile.raceData.controls.any { it.id == controlId }) {
            "Control was not found: $controlId"
        }
        val remainingControls = projectFile.raceData.controls.filterNot { it.id == controlId }
        fun clearControlFromCategoryData(categoryData: EventCategoryData): EventCategoryData {
            val remainingControlPoints = categoryData.controlPoints
                .filterNot { it.controlId == controlId }
                .mapIndexed { index, controlPoint -> controlPoint.copy(order = index + 1) }
            val remainingPublicControlIds = categoryData.publicControlIds.filterNot { it == controlId }
            val changed = remainingControlPoints.size != categoryData.controlPoints.size ||
                remainingPublicControlIds.size != categoryData.publicControlIds.size
            if (!changed) {
                return categoryData
            } else {
                val remainingControlPointsString = ControlPointRules.formatControlPoints(
                    EventControlCatalog.assignedControlDefinitions(
                        categoryData.copy(controlPoints = remainingControlPoints),
                        remainingControls
                    )
                )
                return categoryData.copy(
                    category = categoryData.category.copy(
                        lengthMeters = 0,
                        climbMeters = 0,
                        controlPointsString = remainingControlPointsString,
                        encryptedIdealOrder = null,
                        idealOrder = null,
                        encryptedCourseInfo = if (clearProtectedCourseData) {
                            null
                        } else {
                            categoryData.category.encryptedCourseInfo
                        },
                        courseInfo = if (clearProtectedCourseData) null else categoryData.category.courseInfo
                    ),
                    controlPoints = remainingControlPoints,
                    publicControlIds = remainingPublicControlIds
                )
            }
        }
        val categories = projectFile.raceData.categories.map(::clearControlFromCategoryData)
        val courseMappings = projectFile.raceData.courseMappings.map(::clearControlFromCategoryData)
        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                controls = remainingControls,
                categories = categories,
                courseMappings = courseMappings
            )
        )
    }

    /** Returns a copy of the Race File with one competitor's validated name changed. */
    fun renameCompetitor(
        projectFile: EventProjectFile,
        competitorId: String,
        firstName: String,
        lastName: String
    ): EventProjectFile {
        val trimmedFirstName = firstName.trim()
        val trimmedLastName = lastName.trim()
        require(trimmedFirstName.isNotEmpty()) {
            "Competitor first name cannot be blank."
        }
        require(trimmedLastName.isNotEmpty()) {
            "Competitor last name cannot be blank."
        }

        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(
                            firstName = trimmedFirstName,
                            lastName = trimmedLastName
                        )
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return EventStartNumbers.assignFromDrawnStartTimes(projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        ))
    }

    /** Returns a copy of the Race File with one competitor assigned to a category, or to no category. */
    fun assignCompetitorCategory(
        projectFile: EventProjectFile,
        competitorId: String,
        categoryId: String?
    ): EventProjectFile {
        val trimmedCategoryId = categoryId?.trim()?.takeIf { it.isNotEmpty() }
        val category = trimmedCategoryId?.let { requestedCategoryId ->
            projectFile.raceData.categories
                .firstOrNull { it.category.id == requestedCategoryId }
                ?.category
                ?: throw IllegalArgumentException("Category was not found: $requestedCategoryId")
        }

        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.withCategory(category)
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with one competitor's club and IOF Person/Id changed. */
    fun updateCompetitorClubPersonId(
        projectFile: EventProjectFile,
        competitorId: String,
        club: String,
        personId: String
    ): EventProjectFile {
        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(
                            club = club.trim(),
                            index = personId.trim()
                        )
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }
        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    @Deprecated("Use updateCompetitorClubPersonId.")
    fun updateCompetitorClubIndex(
        projectFile: EventProjectFile,
        competitorId: String,
        club: String,
        index: String
    ): EventProjectFile =
        updateCompetitorClubPersonId(projectFile, competitorId, club, index)

    /** Returns a copy of the Race File with one competitor's team and visible identity fields changed. */
    fun updateCompetitorClubBibCallSign(
        projectFile: EventProjectFile,
        competitorId: String,
        club: String,
        bibNumber: String,
        callSign: String,
        personId: String? = null,
        usaChampEligible: Boolean? = null,
        region2ChampEligible: Boolean? = null,
        siRent: Boolean? = null
    ): EventProjectFile {
        val trimmedBibNumber = bibNumber.trim()
        val trimmedCallSign = normalizedCompetitorCallSign(callSign)
        require(
            trimmedBibNumber.isBlank() || projectFile.raceData.competitorData.none { data ->
                val competitor = data.competitorCategory.competitor
                competitor.id != competitorId && competitor.bibNumber == trimmedBibNumber
            }
        ) {
            "Bib number must be unique."
        }
        require(
            !trimmedCallSign.isUniqueCompetitorCallSign() || projectFile.raceData.competitorData.none { data ->
                val competitor = data.competitorCategory.competitor
                competitor.id != competitorId && competitor.callSign.equals(trimmedCallSign, ignoreCase = true)
            }
        ) {
            "Call sign must be unique."
        }
        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(
                            club = club.trim(),
                            index = personId?.trim() ?: competitor.index,
                            bibNumber = trimmedBibNumber,
                            callSign = trimmedCallSign,
                            usaChampEligible = usaChampEligible ?: competitor.usaChampEligible,
                            region2ChampEligible = region2ChampEligible ?: competitor.region2ChampEligible,
                            siRent = siRent ?: competitor.siRent
                        )
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with one competitor's optional birth year changed. */
    fun updateCompetitorBirthYear(
        projectFile: EventProjectFile,
        competitorId: String,
        birthYear: String
    ): EventProjectFile {
        val trimmedBirthYear = birthYear.trim()
        val birthYearValue = if (trimmedBirthYear.isEmpty()) {
            null
        } else {
            trimmedBirthYear.toIntOrNull()
                ?: throw IllegalArgumentException("Birth year is invalid.")
        }
        require(birthYearValue == null || birthYearValue > 0) {
            "Birth year must be positive."
        }

        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(birthYear = birthYearValue)
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with one competitor's championship award eligibility changed. */
    fun updateCompetitorAwardEligibility(
        projectFile: EventProjectFile,
        competitorId: String,
        usaChampEligible: Boolean,
        region2ChampEligible: Boolean
    ): EventProjectFile {
        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(
                            usaChampEligible = usaChampEligible,
                            region2ChampEligible = region2ChampEligible
                        )
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with one competitor's optional drawn start time changed. */
    fun updateCompetitorStartTime(
        projectFile: EventProjectFile,
        competitorId: String,
        startTime: String
    ): EventProjectFile {
        val trimmedStartTime = startTime.trim()
        val startTimeSeconds = if (trimmedStartTime.isEmpty()) {
            null
        } else {
            DurationFormatter.minuteStringToSeconds(trimmedStartTime)
        }

        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(drawnStartTimeSeconds = startTimeSeconds)
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with persisted start-list generator settings changed. */
    fun updateStartDrawSettings(
        projectFile: EventProjectFile,
        intervalText: String,
        options: StartDrawOptions
    ): EventProjectFile {
        val intervalSeconds = DurationFormatter.minuteStringToSeconds(intervalText.trim())
        require(intervalSeconds > 0) {
            "Start interval must be greater than zero."
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                startDrawSettings = StartDrawSettings(
                    intervalSeconds = intervalSeconds,
                    options = options.withDefaultSeed().copy(idealFirstFoxByCategoryId = emptyMap()),
                    lockedForSeriesOptimization = projectFile.raceData
                        .startDrawSettings
                        ?.lockedForSeriesOptimization
                        ?: false
                )
            )
        )
    }

    fun updateStartDrawSeriesOptimizationLock(
        projectFile: EventProjectFile,
        lockedForSeriesOptimization: Boolean
    ): EventProjectFile {
        val settings = projectFile.raceData.effectiveStartDrawSettings()
        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                startDrawSettings = settings.copy(
                    lockedForSeriesOptimization = lockedForSeriesOptimization
                )
            )
        )
    }

    /**
     * Draws start times from per-category queues.
     *
     * The implementation keeps "must not exceed N starters at a time" as a hard
     * capacity rule and treats spacing rules as best-effort constraints. Category,
     * club, and first-fox conflicts are avoided whenever an alternate queue or
     * alternate competitor is available. If the remaining field makes a best
     * practice impossible, the draw still completes and EventStartListQuality
     * reports the compromise as orange or red.
     */
    fun drawStartList(
        projectFile: EventProjectFile,
        intervalText: String,
        options: StartDrawOptions = StartDrawOptions()
    ): EventProjectFile {
        val intervalSeconds = DurationFormatter.minuteStringToSeconds(intervalText.trim())
        require(intervalSeconds > 0) {
            "Start interval must be greater than zero."
        }

        val drawOptions = options.withDefaultSeed()
        val competitorStartTimes = mutableMapOf<String, Long>()
        drawQueuedStartList(projectFile, drawOptions, competitorStartTimes, intervalSeconds)

        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitor = data.competitorCategory.competitor
            val startTimeSeconds = competitorStartTimes[competitor.id]
            if (startTimeSeconds == null) {
                data
            } else {
                data.copy(
                    competitorCategory = data.competitorCategory.copy(
                        competitor = competitor.copy(drawnStartTimeSeconds = startTimeSeconds)
                    )
                )
            }
        }

        return EventStartNumbers.assignFromDrawnStartTimes(projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = competitorData,
                startDrawSettings = updateStartDrawSettings(projectFile, intervalText, drawOptions)
                    .raceData
                    .startDrawSettings
            )
        ))
    }

    /**
     * Draws the current race after deriving current-day start thirds from
     * previously exported start-list CSVs.
     *
     * The historical inputs are intentionally the simple starts CSV rows rather
     * than full Race Files: organizers can select the exported starts from
     * previous championship days and Radio-Oracle can infer which third each
     * competitor occupied on each day. Matching uses persistent competitor
     * identity fields: SI number, then bib number, then call sign. Rows without
     * one of those identifiers are ignored for multi-day identity history.
     */
    fun drawStartListWithBalancedStartGroups(
        projectFile: EventProjectFile,
        intervalText: String,
        options: StartDrawOptions,
        previousStartLists: List<List<CompetitorStartCsvImportRow>>
    ): EventProjectFile {
        val drawOptions = options.withDefaultSeed().copy(startGroupMode = StartDrawStartGroupMode.BALANCED_MULTI_DAY_THIRDS)
        val historyByCompetitorKey = previousStartLists
            .flatMap(::startGroupHistoryFromStartRows)
            .groupBy({ it.competitorKey }, { it.startGroup })
            .mapValues { (_, startGroups) -> startGroups.groupingBy { it }.eachCount() }
        val currentCompetitors = projectFile.raceData.competitorData.registrations().map { it.competitorCategory.competitor }
        val assignedStartGroups = balancedStartGroupAssignments(
            competitors = currentCompetitors,
            historyByCompetitorKey = historyByCompetitorKey,
            options = drawOptions
        )

        val projectWithAssignedGroups = projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = projectFile.raceData.competitorData.map { data ->
                    val competitor = data.competitorCategory.competitor
                    data.copy(
                        competitorCategory = data.competitorCategory.copy(
                            competitor = competitor.copy(preferredStartGroup = assignedStartGroups[competitor.id])
                        )
                    )
                }
            )
        )

        return drawStartList(projectWithAssignedGroups, intervalText, drawOptions)
    }

    private fun drawQueuedStartList(
        projectFile: EventProjectFile,
        options: StartDrawOptions,
        competitorStartTimes: MutableMap<String, Long>,
        intervalSeconds: Long
    ) {
        // Each category is represented as a queue. Queue order is stable for the
        // default seed and repeatably shuffled for non-default seeds, but the
        // selection phase below is still responsible for enforcing cross-category
        // rules such as "do not start the same category consecutively".
        val categoryQueues = projectFile.raceData.categories
            .sortedWith(compareBy({ it.category.order }, { it.category.name }))
            .mapNotNull { categoryData ->
                val categoryCompetitors = projectFile.raceData.competitorData.registrations()
                    .filter { data ->
                        data.competitorCategory.category?.id == categoryData.category.id ||
                            data.competitorCategory.competitor.categoryId == categoryData.category.id
                    }
                    .map { it.competitorCategory.competitor }
                val drawnCompetitors = drawCategoryCompetitors(categoryCompetitors, null, options)
                if (drawnCompetitors.isEmpty()) {
                    null
                } else {
                    CategoryStartQueue(
                        category = categoryData.category,
                        firstFox = options.idealFirstFoxByCategoryId[categoryData.category.id],
                        speedGroup = categoryData.category.startDrawSpeedGroup(),
                        competitors = drawnCompetitors.toMutableList()
                    )
                }
            }
            .toMutableList()

        val totalStartSlots = ceilDiv(
            categoryQueues.sumOf { it.competitors.size },
            options.startersPerStartTime
        )
        var nextStartSeconds = 0L
        var startSlotIndex = 0
        var previousClub: String? = null
        var previousCategoryId: String? = null
        while (categoryQueues.isNotEmpty()) {
            // A start slot can contain more than one competitor. We build the
            // slot incrementally so every additional starter can be checked
            // against the starters already placed at this same start time.
            val preferredStartGroup = options.preferredStartGroupForSlot(startSlotIndex, totalStartSlots)
            val selectedQueues = mutableListOf<CategoryStartQueue>()
            val selectedCompetitors = mutableListOf<EventCompetitor>()
            repeat(options.startersPerStartTime) {
                val selectedQueue = selectStartSlotQueue(
                    categoryQueues,
                    selectedQueues,
                    selectedCompetitors,
                    previousClub,
                    previousCategoryId,
                    preferredStartGroup,
                    options
                )
                    ?: return@repeat
                // A selected category queue may still have a club conflict at
                // its head. When possible, take a later competitor from the same
                // queue rather than rejecting the category entirely.
                val competitorIndex = selectedQueue.competitorIndexForStartSlot(
                    selectedCompetitors,
                    previousClub,
                    preferredStartGroup,
                    options
                )
                val competitor = selectedQueue.competitors.removeAt(competitorIndex)
                selectedQueues += selectedQueue
                selectedCompetitors += competitor
                competitorStartTimes[competitor.id] = nextStartSeconds
                if (selectedQueue.competitors.isEmpty()) {
                    categoryQueues.remove(selectedQueue)
                }
            }
            if (options.clubHandling == StartDrawClubHandling.AVOID_BACK_TO_BACK) {
                selectedCompetitors.lastOrNull()?.clubKey()?.let { previousClub = it }
            }
            // The last selected category is the one adjacent to the next slot.
            // With multiple starters per slot, earlier categories in the same
            // slot are not consecutive with the next start time.
            selectedQueues.lastOrNull()?.category?.id?.let { previousCategoryId = it }
            nextStartSeconds += intervalSeconds
            startSlotIndex++
        }
    }

    /** Returns a copy of the Race File with one competitor's SI number changed. */
    fun updateCompetitorNumbers(
        projectFile: EventProjectFile,
        competitorId: String,
        startNumber: String,
        siNumber: String
    ): EventProjectFile {
        val competitorPosition = projectFile.raceData.competitorData.indexOfFirst {
            it.competitorCategory.competitor.id == competitorId
        }
        require(competitorPosition >= 0) {
            "Competitor was not found: $competitorId"
        }

        val trimmedSiNumber = siNumber.trim()
        val siNumberValue = if (trimmedSiNumber.isEmpty()) {
            null
        } else {
            trimmedSiNumber.toIntOrNull()
                ?: throw IllegalArgumentException("SI number is invalid.")
        }
        require(siNumberValue == null || SportIdentCodes.isSINumberValid(siNumberValue)) {
            "SI number is outside the supported SPORTident card range."
        }
        require(
            siNumberValue == null || projectFile.raceData.competitorData.noneIndexed { index, data ->
                data.competitorCategory.competitor.id != competitorId && data.competitorCategory.competitor.siNumber == siNumberValue
            }
        ) {
            "SI number must be unique."
        }

        val competitorData = projectFile.raceData.competitorData.mapIndexed { index, data ->
            if (data.competitorCategory.competitor.id == competitorId) {
                val competitorCategory = data.competitorCategory
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitorCategory.competitor.copy(
                            siNumber = siNumberValue
                        )
                    )
                )
            } else {
                data
            }
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with one competitor's SI-card rental status changed. */
    fun updateCompetitorSiRental(
        projectFile: EventProjectFile,
        competitorId: String,
        isRentedSiCard: Boolean
    ): EventProjectFile {
        var foundCompetitor = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val competitorCategory = data.competitorCategory
            val competitor = competitorCategory.competitor
            if (competitor.id == competitorId) {
                foundCompetitor = true
                data.copy(
                    competitorCategory = competitorCategory.copy(
                        competitor = competitor.copy(siRent = isRentedSiCard)
                    )
                )
            } else {
                data
            }
        }
        require(foundCompetitor) {
            "Competitor was not found: $competitorId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        )
    }

    /** Returns a copy of the Race File with a new uncategorized competitor appended. */
    fun addCompetitor(
        projectFile: EventProjectFile,
        competitorId: String,
        firstName: String,
        lastName: String,
        startNumber: String,
        siNumber: String,
        usaChampEligible: Boolean? = null,
        region2ChampEligible: Boolean? = null
    ): EventProjectFile {
        require(competitorId.isNotBlank()) {
            "Competitor ID cannot be blank."
        }
        require(projectFile.raceData.competitorData.none { it.competitorCategory.competitor.id == competitorId }) {
            "Competitor ID already exists: $competitorId"
        }

        val competitor = validatedCompetitorBasics(
            raceId = projectFile.raceData.race.id,
            competitorId = competitorId,
            firstName = firstName,
            lastName = lastName,
            startNumber = startNumber,
            siNumber = siNumber,
            existingCompetitors = projectFile.raceData.competitorData,
            existingCompetitorPosition = null
        ).copy(
            usaChampEligible = usaChampEligible,
            region2ChampEligible = region2ChampEligible
        )

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = projectFile.raceData.competitorData + EventCompetitorData(
                    competitorCategory = EventCompetitorCategory(
                        competitor = competitor,
                        category = null
                    ),
                    readoutData = null
                )
            )
        )
    }

    /** Upserts parsed Android-format category CSV rows, including course control points. */
    fun importCategoryRows(
        projectFile: EventProjectFile,
        rows: List<CategoryCsvImportRow>,
        categoryIdFactory: () -> String,
        controlPointIdFactory: (String, Int) -> String
    ): EventProjectFile =
        importCategoryRowsWithOutcome(
            projectFile = projectFile,
            rows = rows,
            categoryIdFactory = categoryIdFactory,
            controlPointIdFactory = controlPointIdFactory
        ).projectFile

    fun importCategoryRowsWithOutcome(
        projectFile: EventProjectFile,
        rows: List<CategoryCsvImportRow>,
        categoryIdFactory: () -> String,
        controlPointIdFactory: (String, Int) -> String
    ): CategoryCsvImportOutcome {
        val duplicateImportNames = rows
            .groupBy { StandardCategoryRules.normalizedCategoryName(it.name) }
            .filterValues { it.size > 1 }
            .keys
        require(duplicateImportNames.isEmpty()) {
            "Duplicate category names in import: ${duplicateImportNames.joinToString()}."
        }

        var nextCategoryOrder = (projectFile.raceData.categories.maxOfOrNull { it.category.order } ?: -1) + 1
        val categories = projectFile.raceData.categories.toMutableList()
        val importedControls = mutableListOf<EventControl>()
        var importedCount = 0
        var updatedCount = 0

        rows.forEach { row ->
            val categoryName = StandardCategoryRules.normalizedCategoryName(row.name)
            val existingIndex = categories.indexOfCategoryImportName(row.name)
            val existingCategoryData = existingIndex.takeIf { it >= 0 }?.let(categories::get)
            val categoryId = existingCategoryData?.category?.id ?: categoryIdFactory()
            val categoryOrder = existingCategoryData?.category?.order ?: nextCategoryOrder++

            val gender = row.genderForImport(projectFile.raceData.race.raceLevel, existingCategoryData?.category?.gender)
            val category = EventCategory(
                id = categoryId,
                raceId = projectFile.raceData.race.id,
                name = existingCategoryData?.category?.name ?: categoryName,
                isMan = gender.isMan ?: existingCategoryData?.category?.isMan ?: row.isMan,
                isOpen = gender == CategoryGender.OPEN,
                maxAge = row.maxAge,
                lengthMeters = row.lengthMeters,
                climbMeters = row.climbMeters,
                order = categoryOrder,
                differentProperties = false,
                raceType = null,
                raceBand = null,
                timeLimitSeconds = null,
                controlPointsString = "",
                encryptedIdealOrder = row.encryptedIdealOrder ?: existingCategoryData?.category?.encryptedIdealOrder,
                encryptedCourseInfo = existingCategoryData?.category?.encryptedCourseInfo,
                idealOrder = existingCategoryData?.category?.idealOrder,
                courseInfo = existingCategoryData?.category?.courseInfo
            )
            val definitions = ControlPointRules.parseAssignedControlPoints(
                input = row.controlPointsText,
                raceType = category.effectiveRaceType(projectFile.raceData.race)
            )
            val rowControls = definitions.map { definition ->
                EventControlCatalog.controlForDefinition(projectFile.raceData.race.id, definition)
            }
            val controlPoints = definitions.zip(rowControls).mapIndexed { index, (definition, control) ->
                EventControlPoint(
                    id = controlPointIdFactory(categoryId, index),
                    categoryId = categoryId,
                    controlId = control.id,
                    siCode = definition.siCode,
                    type = definition.type,
                    order = definition.order,
                    randomOrder = definition.randomOrder
                )
            }
            val updatedCategoryData = EventCategoryData(
                category = category.copy(controlPointsString = ControlPointRules.formatControlPoints(definitions)),
                controlPoints = controlPoints,
                competitors = existingCategoryData?.competitors ?: emptyList(),
                publicControlIds = controlPoints.map { it.controlId }
            )

            importedControls += rowControls

            if (existingIndex >= 0) {
                categories[existingIndex] = updatedCategoryData
                updatedCount++
            } else {
                categories += updatedCategoryData
                importedCount++
            }
        }

        return CategoryCsvImportOutcome(
            projectFile = projectFile.copy(
                raceData = projectFile.raceData.copy(
                    categories = categories,
                    controls = EventControlCatalog.mergeControls(projectFile.raceData.controls, importedControls)
                )
            ),
            importedCount = importedCount,
            updatedCount = updatedCount
        )
    }

    /**
     * Imports one complete IOF CourseData set.
     *
     * Desktop supplies [replacedIofCourseIds] from the previously accepted IOF import. Courses
     * missing from the replacement file are no longer valid: inactive mappings are removed, while
     * active categories keep their competitors and identity but lose the obsolete course details.
     */
    fun importIofCourseData(
        projectFile: EventProjectFile,
        preview: IofCourseDataPreview,
        replacedIofCourseIds: Set<String> = emptySet()
    ): IofCourseDataImportOutcome {
        val duplicateImportNames = preview.categories
            .groupBy { StandardCategoryRules.normalizedCategoryName(it.category.name) }
            .filterValues { it.size > 1 }
            .keys
        require(duplicateImportNames.isEmpty()) {
            "Duplicate category names in IOF CourseData import: ${duplicateImportNames.joinToString()}."
        }
        val previewControlsById = preview.controls.associateBy { it.id }
        require(previewControlsById.size == preview.controls.size) {
            "IOF CourseData preview contains duplicate control IDs."
        }

        val replacementState = prepareIofCourseSetReplacement(projectFile, preview, replacedIofCourseIds)
        var nextCategoryOrder = (projectFile.raceData.categories.maxOfOrNull { it.category.order } ?: -1) + 1
        val activeIds = replacementState.activeIds
        val categories = replacementState.categories
        val importedControls = mutableListOf<EventControl>()
        var importedCount = 0
        var updatedCount = 0

        preview.categories.forEach { imported ->
            val importedCategoryName = StandardCategoryRules.normalizedCategoryName(imported.category.name)
            val existingIndex = categories.indexOfCategoryImportName(imported.category.name)
            val existingCategoryData = existingIndex.takeIf { it >= 0 }?.let(categories::get)
            val categoryId = existingCategoryData?.category?.id ?: imported.category.id
            if (imported.category.id in preview.assignedCategoryIds) activeIds += categoryId
            val categoryOrder = existingCategoryData?.category?.order ?: nextCategoryOrder++
            val controlPoints = imported.controlPoints.mapIndexed { index, controlPoint ->
                val previewControl = requireNotNull(previewControlsById[controlPoint.controlId]) {
                    "IOF CourseData preview references an unknown control ID."
                }
                val definition = ControlPointDefinition(previewControl.siCode, previewControl.type, controlPoint.order)
                val matches = projectFile.raceData.controls.filter { it.siCode == definition.siCode }
                require(matches.size <= 1) { "SI ${definition.siCode} matches more than one existing control. Review Controls before importing." }
                val existing = matches.singleOrNull()
                require(existing == null || existing.type == definition.type ||
                    (projectFile.raceData.race.raceType != RaceType.ORIENTEERING &&
                        definition.type == ControlPointType.CONTROL && definition.siCode in preview.unspecifiedRoleSiCodes)) {
                    "SI ${definition.siCode} has a different explicit role in the XML. Review its role in Controls or correct the XML before importing."
                }
                val baseControl = existing ?: EventControlCatalog.controlForDefinition(projectFile.raceData.race.id, definition)
                val control = preview.reviewedControlNames[definition.siCode]?.let { name ->
                    baseControl.copy(publicLabel = name)
                } ?: baseControl
                importedControls += control
                controlPoint.copy(
                    categoryId = categoryId,
                    controlId = control.id,
                    type = control.type,
                    order = index + 1
                )
            }
            val idMap = imported.controlPoints.zip(controlPoints).associate { (old, new) -> old.controlId to new.controlId }
            val resolvedControls = importedControls.associateBy { it.id }
            val info = imported.category.courseInfo?.let { info -> info.copy(
                controlPoints = info.controlPoints.map { point ->
                    val id = idMap[point.controlId] ?: point.controlId
                    val control = resolvedControls[id]
                    point.copy(controlId = id, type = control?.type ?: point.type, label = preview.reviewedControlNames[control?.siCode] ?: control?.label ?: point.label)
                },
                courseObjects = info.courseObjects.map { point ->
                    val id = idMap[point.id] ?: point.id
                    val control = resolvedControls[id]
                    point.copy(id = id, label = preview.reviewedControlNames[control?.siCode] ?: control?.label ?: point.label, type = when (control?.type) {
                        ControlPointType.CONTROL -> ProtectedCourseObjectType.CONTROL
                        ControlPointType.BEACON -> ProtectedCourseObjectType.BEACON
                        ControlPointType.SEPARATOR -> ProtectedCourseObjectType.SPECTATOR
                        null -> point.type
                    })
                },
                suppliedLegLengths = info.suppliedLegLengths.map { it.copy(fromId = idMap[it.fromId] ?: it.fromId, toId = idMap[it.toId] ?: it.toId) }
            ) }
            val definitions = controlPoints.map { controlPoint ->
                val control = requireNotNull(resolvedControls[controlPoint.controlId]) {
                    "Imported course references an unknown control ID."
                }
                ControlPointDefinition(control.siCode, control.type, controlPoint.order, controlPoint.randomOrder)
            }
            val updatedCategoryData = EventCategoryData(
                category = imported.category.copy(
                    id = categoryId,
                    raceId = projectFile.raceData.race.id,
                    name = existingCategoryData?.category?.name ?: importedCategoryName,
                    order = categoryOrder,
                    isMan = StandardCategoryRules.reconcileIsManWithName(
                        importedCategoryName,
                        existingCategoryData?.category?.isMan ?: imported.category.isMan
                    ),
                    // CourseData describes the course, not an existing category's eligibility.
                    isOpen = existingCategoryData?.category?.isOpen
                        ?: StandardCategoryRules.allowsOpen(importedCategoryName, projectFile.raceData.race.raceLevel),
                    encryptedIdealOrder = imported.category.encryptedIdealOrder,
                    encryptedCourseInfo = imported.category.encryptedCourseInfo,
                    idealOrder = imported.category.idealOrder,
                    courseInfo = info,
                    controlPointsString = ControlPointRules.formatControlPoints(definitions)
                ),
                controlPoints = controlPoints,
                competitors = existingCategoryData?.competitors ?: emptyList(),
                publicControlIds = controlPoints.map { it.controlId }
            )

            if (existingIndex >= 0) {
                categories[existingIndex] = updatedCategoryData
                updatedCount++
            } else {
                categories += updatedCategoryData
                importedCount++
            }
        }

        return IofCourseDataImportOutcome(
            projectFile = projectFile.copy(
                raceData = projectFile.raceData.copy(
                    categories = categories.filter { it.category.id in activeIds },
                    courseMappings = categories.filter { it.category.id !in activeIds },
                    controls = EventControlCatalog.mergeControls(projectFile.raceData.controls.map { existing ->
                        importedControls.firstOrNull { it.id == existing.id } ?: existing
                    }, importedControls)
                )
            ),
            importedCount = importedCount,
            updatedCount = updatedCount
        )
    }

    /** Appends parsed Android-format competitor CSV rows, creating category placeholders as needed. */
    fun importCompetitorRows(
        projectFile: EventProjectFile,
        rows: List<CompetitorCsvImportRow>,
        competitorIdFactory: () -> String,
        categoryIdFactory: () -> String
    ): EventProjectFile =
        importCompetitorRowsWithOutcome(
            projectFile = projectFile,
            rows = rows,
            competitorIdFactory = competitorIdFactory,
            categoryIdFactory = categoryIdFactory
        ).projectFile

    fun importCompetitorRowsWithOutcome(
        projectFile: EventProjectFile,
        rows: List<CompetitorCsvImportRow>,
        competitorIdFactory: () -> String,
        categoryIdFactory: () -> String,
        duplicatePolicy: CompetitorCsvImportDuplicatePolicy = CompetitorCsvImportDuplicatePolicy.REJECT_DUPLICATES,
        deleteMissingByImportKey: Boolean = false,
        deleteMissingImportKeys: Set<String>? = null,
        createMissingCategories: Boolean = true
    ): CompetitorCsvImportOutcome {
        var categories = projectFile.raceData.categories
        var courseMappings = projectFile.raceData.courseMappings
        val competitors = projectFile.raceData.competitorData.registrations().toMutableList()
        val warnings = mutableListOf<String>()
        var nextCategoryOrder = (categories.maxOfOrNull { it.category.order } ?: -1) + 1
        var importedCount = 0
        var updatedCount = 0
        var skippedCount = 0
        val importKeys = rows.map { it.importKey() }.toSet()
        val originalCategoryIds = categories.mapTo(mutableSetOf()) { it.category.id }
        val reportedCategoryAliases = mutableSetOf<String>()

        rows.forEachIndexed { rowIndex, row ->
            val existingPosition = row.existingCompetitorPosition(competitors, duplicatePolicy)
            if (
                existingPosition >= 0 &&
                duplicatePolicy == CompetitorCsvImportDuplicatePolicy.SKIP_EXISTING_BY_IMPORT_KEY
            ) {
                skippedCount++
                return@forEachIndexed
            }

            if (row.categoryName.isBlank()) {
                warnings += "Line ${rowIndex + 1}: competitor ${row.lastName} ${row.firstName} has no category."
            }
            val category = row.categoryName.takeIf { it.isNotEmpty() }?.let { categoryName ->
                val normalizedCategoryName = StandardCategoryRules.normalizedCategoryName(categoryName)
                val existingCategory = categories.findCategoryDataByImportName(categoryName)?.category
                if (existingCategory != null) {
                    val reconciledCategory = existingCategory.copy(
                        isMan = StandardCategoryRules.reconcileIsManWithName(
                            existingCategory.name,
                            existingCategory.isMan
                        )
                    )
                    if (reconciledCategory != existingCategory) {
                        categories = categories.replacingCategory(reconciledCategory)
                    }
                    val aliasKey = "$categoryName:${existingCategory.id}"
                    if (
                        existingCategory.id in originalCategoryIds &&
                        existingCategory.name != categoryName &&
                        StandardCategoryRules.categoryNamesEquivalent(existingCategory.name, categoryName) &&
                        reportedCategoryAliases.add(aliasKey)
                    ) {
                        warnings += "Line ${rowIndex + 1}: category '$categoryName' matched existing category '${existingCategory.name}'."
                    }
                    reconciledCategory
                } else if (createMissingCategories) {
                    val courseTemplate = courseMappings.findCategoryDataByImportName(categoryName)
                        ?.takeIf { it.hasCourseData() }
                        ?: row.courseName
                            .takeIf { it.isNotBlank() && !StandardCategoryRules.categoryNamesEquivalent(it, categoryName) }
                            ?.let { courseName ->
                                categories.findCategoryDataByImportName(courseName)
                                    ?: courseMappings.findCategoryDataByImportName(courseName)
                            }
                            ?.takeIf { it.hasCourseData() }
                    val newCategoryId = categoryIdFactory()
                    val newCategory = (courseTemplate?.category ?: EventCategory(
                        id = newCategoryId,
                        raceId = projectFile.raceData.race.id,
                        name = normalizedCategoryName,
                        isMan = StandardCategoryRules.inferIsManFromName(normalizedCategoryName) ?: row.isMan,
                        maxAge = null,
                        lengthMeters = 0,
                        climbMeters = 0,
                        order = nextCategoryOrder,
                        differentProperties = false,
                        raceType = null,
                        raceBand = null,
                        timeLimitSeconds = null,
                        controlPointsString = ""
                    )).copy(
                        id = newCategoryId,
                        raceId = projectFile.raceData.race.id,
                        name = normalizedCategoryName,
                        isMan = StandardCategoryRules.inferIsManFromName(normalizedCategoryName) ?: row.isMan,
                        isOpen = StandardCategoryRules.allowsOpen(normalizedCategoryName, projectFile.raceData.race.raceLevel),
                        maxAge = StandardCategoryRules.normalizedCategoryName(normalizedCategoryName)
                            .filter(Char::isDigit)
                            .takeIf { it.isNotBlank() }
                            ?.toIntOrNull()
                            ?: courseTemplate?.category?.maxAge,
                        order = nextCategoryOrder++,
                        differentProperties = false,
                        raceType = null,
                        raceBand = null,
                        timeLimitSeconds = null
                    )
                    newCategory.also { category ->
                        warnings += if (newCategory.name == categoryName) {
                            "Line ${rowIndex + 1}: created placeholder category '${newCategory.name}'."
                        } else {
                            "Line ${rowIndex + 1}: created placeholder category '${newCategory.name}' from source category '$categoryName'."
                        }
                        if (courseTemplate != null) {
                            warnings += "Line ${rowIndex + 1}: applied course mapping '${courseTemplate.category.name}' to category '${category.name}'."
                        }
                        categories += EventCategoryData(
                            category = category,
                            controlPoints = courseTemplate?.controlPoints.orEmpty().mapIndexed { index, controlPoint ->
                                controlPoint.copy(
                                    id = "$newCategoryId-control-$index",
                                    categoryId = newCategoryId,
                                    order = index + 1
                                )
                            },
                            competitors = emptyList(),
                            publicControlIds = courseTemplate?.publicControlIds.orEmpty()
                        )
                        courseMappings = courseMappings.filterNot { mapping ->
                            StandardCategoryRules.categoryNamesEquivalent(mapping.category.name, category.name)
                        }
                    }
                } else {
                    warnings += "Line ${rowIndex + 1}: category '$categoryName' does not exist; competitor ${row.lastName} ${row.firstName} was imported without a category."
                    null
                }
            }

            require(
                row.siNumber == null || competitors.noneIndexed { index, data ->
                    index != existingPosition && data.competitorCategory.competitor.siNumber == row.siNumber
                }
            ) {
                "SI number must be unique."
            }
            require(
                row.personId.isBlank() || competitors.noneIndexed { index, data ->
                    index != existingPosition && data.competitorCategory.competitor.index == row.personId
                }
            ) {
                "Person ID must be unique."
            }
            require(
                row.bibNumber.isBlank() || competitors.noneIndexed { index, data ->
                    index != existingPosition && data.competitorCategory.competitor.bibNumber == row.bibNumber
                }
            ) {
                "Bib number must be unique."
            }
            val normalizedRowCallSign = normalizedCompetitorCallSign(row.callSign)
            require(
                !normalizedRowCallSign.isUniqueCompetitorCallSign() || competitors.noneIndexed { index, data ->
                    index != existingPosition &&
                        data.competitorCategory.competitor.callSign.equals(normalizedRowCallSign, ignoreCase = true)
                }
            ) {
                "Call sign must be unique."
            }

            if (existingPosition >= 0) {
                val existingData = competitors[existingPosition]
                val existingCompetitor = existingData.competitorCategory.competitor
                val updatedCompetitor = existingCompetitor.copy(
                    categoryId = category?.id,
                    firstName = row.firstName,
                    lastName = row.lastName,
                    club = row.club,
                    index = row.personId,
                    bibNumber = row.bibNumber,
                    callSign = normalizedCompetitorCallSign(row.callSign),
                    isMan = row.isMan,
                    birthYear = row.birthYear,
                    siNumber = row.siNumber ?: existingCompetitor.siNumber,
                    siRent = row.siRent,
                    drawnStartTimeSeconds = row.startTimeText?.let(DurationFormatter::minuteStringToSeconds)
                        ?: existingCompetitor.drawnStartTimeSeconds,
                    preferredStartGroup = row.preferredStartGroup ?: existingCompetitor.preferredStartGroup,
                    email = row.email,
                    cellPhone = row.cellPhone,
                    usaChampEligible = row.usaChampEligible,
                    region2ChampEligible = row.region2ChampEligible
                )
                competitors[existingPosition] = existingData.copy(
                    competitorCategory = existingData.competitorCategory.copy(
                        competitor = updatedCompetitor,
                        category = category
                    )
                )
                updatedCount++
                return@forEachIndexed
            }

            val competitor = EventCompetitor(
                id = competitorIdFactory(),
                raceId = projectFile.raceData.race.id,
                categoryId = category?.id,
                firstName = row.firstName,
                lastName = row.lastName,
                club = row.club,
                index = row.personId,
                bibNumber = row.bibNumber,
                callSign = normalizedCompetitorCallSign(row.callSign),
                isMan = row.isMan,
                birthYear = row.birthYear,
                siNumber = row.siNumber,
                siRent = row.siRent,
                drawnStartTimeSeconds = row.startTimeText?.let(DurationFormatter::minuteStringToSeconds),
                preferredStartGroup = row.preferredStartGroup,
                email = row.email,
                cellPhone = row.cellPhone,
                usaChampEligible = row.usaChampEligible,
                region2ChampEligible = row.region2ChampEligible
            )
            competitors += EventCompetitorData(
                competitorCategory = EventCompetitorCategory(
                    competitor = competitor,
                    category = category
                ),
                readoutData = null
            )
            importedCount++
        }

        val removedCompetitors = when {
            deleteMissingImportKeys != null ->
                competitors.filter { it.competitorCategory.competitor.importKey() in deleteMissingImportKeys }
            deleteMissingByImportKey ->
                competitors.filter { it.competitorCategory.competitor.importKey() !in importKeys }
            else -> {
                emptyList()
            }
        }
        if (removedCompetitors.isNotEmpty()) {
            val removedIds = removedCompetitors
                .map { it.competitorCategory.competitor.id }
                .toSet()
            val unmatchedReadouts = projectFile.raceData.competitorData.filter { it.competitorCategory.competitor.id in removedIds }.mapNotNull { data ->
                data.readoutData?.let { readoutData ->
                    readoutData.copy(result = readoutData.result.copy(competitorId = null))
                }
            }
            competitors.removeAll { it.competitorCategory.competitor.id in removedIds }
            if (unmatchedReadouts.isNotEmpty()) {
                return importOutcome(
                    projectFile = projectFile,
                    categories = categories,
                    courseMappings = courseMappings,
                    competitors = competitors,
                    unmatchedReadouts = projectFile.raceData.unmatchedReadoutData + unmatchedReadouts,
                    importedCount = importedCount,
                    updatedCount = updatedCount,
                    skippedCount = skippedCount,
                    deletedCount = removedCompetitors.size,
                    warnings = warnings
                )
            }
        }

        return importOutcome(
            projectFile = projectFile,
            categories = categories,
            courseMappings = courseMappings,
            competitors = competitors,
            unmatchedReadouts = projectFile.raceData.unmatchedReadoutData,
            importedCount = importedCount,
            updatedCount = updatedCount,
            skippedCount = skippedCount,
            deletedCount = removedCompetitors.size,
            warnings = warnings
        )
    }

    private fun List<EventCategoryData>.findCategoryDataByImportName(importName: String): EventCategoryData? {
        val index = indexOfCategoryImportName(importName)
        return index.takeIf { it >= 0 }?.let(::get)
    }

    private fun List<EventCategoryData>.indexOfCategoryImportName(importName: String): Int {
        val normalizedName = StandardCategoryRules.normalizedCategoryName(importName)
        return indexOfFirst { it.category.name == normalizedName }
            .takeIf { it >= 0 }
            ?: indexOfFirst { it.category.name == importName }
                .takeIf { it >= 0 }
            ?: indexOfFirst { StandardCategoryRules.categoryNamesEquivalent(it.category.name, importName) }
    }

    private fun List<EventCategoryData>.replacingCategory(category: EventCategory): List<EventCategoryData> =
        map { data ->
            if (data.category.id == category.id) {
                data.copy(category = category)
            } else {
                data
            }
        }

    private fun importOutcome(
        projectFile: EventProjectFile,
        categories: List<EventCategoryData>,
        courseMappings: List<EventCategoryData>,
        competitors: List<EventCompetitorData>,
        unmatchedReadouts: List<EventReadoutData>,
        importedCount: Int,
        updatedCount: Int,
        skippedCount: Int,
        deletedCount: Int,
        warnings: List<String>
    ): CompetitorCsvImportOutcome {
        val raceData = projectFile.raceData.copy(
            categories = categories,
            courseMappings = courseMappings,
            competitorData = competitors.flatMap { registration ->
                val existingResults = projectFile.raceData.competitorData.filter {
                    it.competitorCategory.competitor.id == registration.competitorCategory.competitor.id && it.readoutData != null
                }
                existingResults.map { registration.copy(readoutData = it.readoutData) }.ifEmpty { listOf(registration) }
            },
            unmatchedReadoutData = unmatchedReadouts
        )
        val importedProjectFile = EventStartNumbers.assignFromDrawnStartTimes(
            projectFile.copy(
                raceData = raceData.copy(
                    categories = raceData.categories.map { categoryData ->
                        categoryData.copy(
                            competitors = competitors
                                .map { it.competitorCategory.competitor }
                                .filter { it.categoryId == categoryData.category.id }
                        )
                    }
                )
            )
        )
        return CompetitorCsvImportOutcome(
            projectFile = importedProjectFile,
            importedCount = importedCount,
            updatedCount = updatedCount,
            skippedCount = skippedCount,
            deletedCount = deletedCount,
            warnings = warnings
        )
    }

    /** Returns nonblank bib assignments that would replace existing nonblank bib numbers. */
    fun competitorStartBibChanges(
        projectFile: EventProjectFile,
        rows: List<CompetitorStartCsvImportRow>
    ): List<CompetitorStartBibChange> {
        val competitorData = projectFile.raceData.competitorData
        return rows.mapNotNull { row ->
            val importedBibNumber = row.bibNumber.trim()
            if (importedBibNumber.isBlank()) return@mapNotNull null
            val competitorPosition = competitorData.competitorStartMatchIndex(row) ?: return@mapNotNull null
            val competitor = competitorData[competitorPosition].competitorCategory.competitor
            val currentBibNumber = competitor.bibNumber.trim()
            if (currentBibNumber.isBlank() || currentBibNumber == importedBibNumber) return@mapNotNull null
            CompetitorStartBibChange(
                competitorId = competitor.id,
                competitorName = competitor.fullName(),
                currentBibNumber = currentBibNumber,
                importedBibNumber = importedBibNumber
            )
        }.distinctBy { it.competitorId }
    }

    /** Applies parsed start rows to existing competitors by stable identity fields only. */
    fun importCompetitorStartRows(
        projectFile: EventProjectFile,
        rows: List<CompetitorStartCsvImportRow>,
        updateBibNumbers: Boolean = true
    ): EventProjectFile {
        var competitorData = projectFile.raceData.competitorData

        rows.forEach { row ->
            val competitorPosition = competitorData.competitorStartMatchIndex(row)
            if (competitorPosition != null) {
                val siNumber = row.siNumber
                val bibNumber = row.bibNumber.trim()
                require(
                    siNumber == null || competitorData.noneIndexed { index, data ->
                        data.competitorCategory.competitor.id != competitorData[competitorPosition].competitorCategory.competitor.id && data.competitorCategory.competitor.siNumber == siNumber
                    }
                ) {
                    "SI number must be unique."
                }
                require(
                    !updateBibNumbers || bibNumber.isBlank() || competitorData.noneIndexed { index, data ->
                        data.competitorCategory.competitor.id != competitorData[competitorPosition].competitorCategory.competitor.id && data.competitorCategory.competitor.bibNumber == bibNumber
                    }
                ) {
                    "Bib number must be unique."
                }

                competitorData = competitorData.mapIndexed { index, data ->
                    if (data.competitorCategory.competitor.id == competitorData[competitorPosition].competitorCategory.competitor.id) {
                        val competitorCategory = data.competitorCategory
                        val competitor = competitorCategory.competitor
                        data.copy(
                            competitorCategory = competitorCategory.copy(
                                competitor = competitor.copy(
                                    siNumber = siNumber ?: competitor.siNumber,
                                    drawnStartTimeSeconds = DurationFormatter.minuteStringToSeconds(row.startTimeText),
                                    bibNumber = if (updateBibNumbers) {
                                        bibNumber.ifBlank { competitor.bibNumber }
                                    } else {
                                        competitor.bibNumber
                                    },
                                    corridor = row.corridor ?: competitor.corridor
                                )
                            )
                        )
                    } else {
                        data
                    }
                }
            }
        }

        return EventStartNumbers.assignFromDrawnStartTimes(projectFile.copy(
            raceData = projectFile.raceData.copy(competitorData = competitorData)
        ))
    }

    private fun List<EventCompetitorData>.competitorStartMatchIndex(row: CompetitorStartCsvImportRow): Int? =
        row.siNumber?.let { siNumber ->
            indexOfFirst { it.competitorCategory.competitor.siNumber == siNumber }
        }?.takeIf { it >= 0 }
            ?: row.personId.trim().takeIf { it.isNotEmpty() }?.let { personId ->
                uniqueCompetitorIndex { it.index.trim() == personId }
            }
            ?: row.bibNumber.trim().takeIf { it.isNotEmpty() }?.let { bibNumber ->
                uniqueCompetitorIndex { it.bibNumber.trim() == bibNumber }
            }
            ?: ImportValidationRules.normalizedUniqueCallSign(row.callSign)?.let { callSign ->
                uniqueCompetitorIndex { it.callSign.trim().uppercase() == callSign }
            }

    private inline fun List<EventCompetitorData>.uniqueCompetitorIndex(
        predicate: (EventCompetitor) -> Boolean
    ): Int? =
        withIndex()
            .filter { (_, data) -> predicate(data.competitorCategory.competitor) }
            .distinctBy { it.value.competitorCategory.competitor.id }
            .singleOrNull()
            ?.index

    /** Applies a parsed IOF StartList to existing competitors after shared match validation. */
    fun importIofStartList(
        projectFile: EventProjectFile,
        preview: IofStartListPreview
    ): IofStartListImportOutcome {
        val matched = IofXmlImportMatcher.matchStartList(preview, projectFile.raceData)
        val fatalMessages = matched.entries.flatMapIndexed { index, matchedEntry ->
            val fatalIssues = matchedEntry.match.issues.filterNot {
                it == IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD
            }
            fatalIssues.map { issue -> "StartList row ${index + 1}: ${issue.importMessage()}" }
        }
        require(fatalMessages.isEmpty()) {
            "IOF StartList cannot be imported:\n${fatalMessages.joinToString("\n")}"
        }

        var updatedCount = 0
        var skippedCount = 0
        val warnings = mutableListOf<String>()
        var competitorData = projectFile.raceData.competitorData

        matched.entries.forEachIndexed { index, matchedEntry ->
            if (matchedEntry.match.issues.contains(IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD)) {
                warnings += "StartList row ${index + 1}: ${IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD.importMessage()}"
            }
            val competitorId = matchedEntry.match.competitorId
            val relativeStartSeconds = matchedEntry.entry.relativeStartTimeSeconds
            when {
                competitorId == null -> {
                    skippedCount += 1
                    warnings += "StartList row ${index + 1}: ${IofXmlCompetitorMatchIssue.UNKNOWN_COMPETITOR.importMessage()}"
                }
                relativeStartSeconds == null -> {
                    skippedCount += 1
                    warnings += "StartList row ${index + 1}: Start time missing or invalid."
                }
                else -> {
                    val competitorPosition = competitorData.indexOfFirst {
                        it.competitorCategory.competitor.id == competitorId
                    }
                    require(competitorPosition >= 0) {
                        "StartList row ${index + 1}: ${IofXmlCompetitorMatchIssue.UNKNOWN_COMPETITOR.importMessage()}"
                    }
                    val controlCard = matchedEntry.entry.controlCard
                    require(
                        controlCard == null || competitorData.noneIndexed { otherIndex, data ->
                            data.competitorCategory.competitor.id != competitorId &&
                                data.competitorCategory.competitor.siNumber == controlCard
                        }
                    ) {
                        "StartList row ${index + 1}: SI number must be unique."
                    }
                    val bibNumber = matchedEntry.entry.bibNumber?.trim().orEmpty()
                    require(
                        bibNumber.isBlank() || competitorData.noneIndexed { otherIndex, data ->
                            data.competitorCategory.competitor.id != competitorId &&
                                data.competitorCategory.competitor.bibNumber == bibNumber
                        }
                    ) {
                        "StartList row ${index + 1}: Bib number must be unique."
                    }

                    competitorData = competitorData.mapIndexed { dataIndex, data ->
                        if (data.competitorCategory.competitor.id == competitorId) {
                            val competitorCategory = data.competitorCategory
                            val competitor = competitorCategory.competitor
                            data.copy(
                                competitorCategory = competitorCategory.copy(
                                    competitor = competitor.copy(
                                        siNumber = controlCard ?: competitor.siNumber,
                                        drawnStartTimeSeconds = relativeStartSeconds,
                                        bibNumber = bibNumber.ifBlank { competitor.bibNumber }
                                    )
                                )
                            )
                        } else {
                            data
                        }
                    }
                    updatedCount += 1
                }
            }
        }

        return IofStartListImportOutcome(
            projectFile = EventStartNumbers.assignFromDrawnStartTimes(
                projectFile.copy(raceData = projectFile.raceData.copy(competitorData = competitorData))
            ),
            updatedCount = updatedCount,
            skippedCount = skippedCount,
            warnings = warnings
        )
    }

    /** Applies completed IOF ResultList person results as manual readouts for matched competitors. */
    fun importIofResultList(
        projectFile: EventProjectFile,
        preview: IofResultListPreview,
        resultIdFactory: (Int) -> String,
        punchIdFactory: (resultId: String, punchIndex: Int, punchType: SIRecordType) -> String
    ): IofResultListImportOutcome {
        val matched = IofXmlImportMatcher.matchResultList(preview, projectFile.raceData)
        val fatalMessages = matched.entries.flatMapIndexed { index, matchedEntry ->
            val fatalIssues = matchedEntry.match.issues.filterNot {
                it == IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD
            }
            fatalIssues.map { issue -> "ResultList row ${index + 1}: ${issue.importMessage()}" }
        }
        require(fatalMessages.isEmpty()) {
            "IOF ResultList cannot be imported:\n${fatalMessages.joinToString("\n")}"
        }

        var workingProjectFile = projectFile
        var importedCount = 0
        var skippedCount = 0
        val importedReadouts = mutableListOf<EventReadoutData>()
        val warnings = mutableListOf<String>()

        matched.entries.forEachIndexed { index, matchedEntry ->
            val rowLabel = "ResultList row ${index + 1}"
            if (matchedEntry.match.issues.contains(IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD)) {
                warnings += "$rowLabel: ${IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD.importMessage()}"
            }
            val resultStatus = IofResultStatus.toResultStatus(matchedEntry.entry.status)
            val competitorId = matchedEntry.match.competitorId
            val competitorIndex = competitorId?.let { id ->
                workingProjectFile.raceData.competitorData.indexOfFirst {
                    it.competitorCategory.competitor.id == id
                }
            } ?: -1
            when {
                resultStatus == null -> {
                    skippedCount += 1
                    warnings += "$rowLabel: IOF status ${matchedEntry.entry.status} is not imported as a finished Radio-Oracle readout."
                }
                competitorIndex < 0 -> {
                    skippedCount += 1
                    warnings += "$rowLabel: ${IofXmlCompetitorMatchIssue.UNKNOWN_COMPETITOR.importMessage()}"
                }
                workingProjectFile.raceData.competitorData[competitorIndex].readoutData != null -> {
                    skippedCount += 1
                    warnings += "$rowLabel: Competitor already has a readout; IOF result was not imported."
                }
                else -> {
                    val resultId = resultIdFactory(index)
                    require(resultId.isNotBlank()) {
                        "$rowLabel: Readout ID cannot be blank."
                    }
                    require(!workingProjectFile.raceData.containsReadout(resultId)) {
                        "$rowLabel: Readout ID already exists: $resultId"
                    }
                    workingProjectFile = workingProjectFile.withIofResultReadout(
                        competitorIndex = competitorIndex,
                        entryIndex = index,
                        resultId = resultId,
                        resultStatus = resultStatus,
                        entry = matchedEntry.entry,
                        punchIdFactory = punchIdFactory
                    )
                    workingProjectFile.raceData.competitorData[competitorIndex].readoutData?.let { readoutData ->
                        importedReadouts += readoutData
                    }
                    importedCount += 1
                }
            }
        }

        return IofResultListImportOutcome(
            projectFile = workingProjectFile,
            importedCount = importedCount,
            skippedCount = skippedCount,
            warnings = warnings,
            importedReadouts = importedReadouts
        )
    }

    /**
     * Returns a copy of the Race File with one competitor removed.
     *
     * This mirrors Android's Room-backed deletion policy for retained results:
     * the competitor record is always removed, and its matched readout is either
     * deleted too or moved to the unmatched readout list with the competitor
     * reference cleared.
     */
    fun removeCompetitor(
        projectFile: EventProjectFile,
        competitorId: String,
        deleteReadout: Boolean
    ): EventProjectFile {
        val competitorData = projectFile.raceData.competitorData
        val removedCompetitorData = competitorData.firstOrNull {
            it.competitorCategory.competitor.id == competitorId
        } ?: throw IllegalArgumentException("Competitor was not found: $competitorId")

        val categories = projectFile.raceData.categories.map { categoryData ->
            categoryData.copy(
                competitors = categoryData.competitors.filterNot { it.id == competitorId }
            )
        }
        val unmatchedReadoutData = if (deleteReadout) {
            projectFile.raceData.unmatchedReadoutData
        } else {
            projectFile.raceData.unmatchedReadoutData + competitorData
                .filter { it.competitorCategory.competitor.id == competitorId }
                .mapNotNull { it.readoutData }
                .map { it.copy(result = it.result.copy(competitorId = null)) }
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                categories = categories,
                competitorData = competitorData.filterNot {
                    it.competitorCategory.competitor.id == competitorId
                },
                unmatchedReadoutData = unmatchedReadoutData
            )
        )
    }

    /**
     * Returns a copy of the Race File with one readout/result removed.
     *
     * Android deletes the result row and relies on Room to cascade punch rows.
     * Desktop Race Files keep result and punch data together, so removing
     * the readout data from its matched competitor or unmatched list expresses
     * the same policy without a database.
     */
    fun removeReadout(projectFile: EventProjectFile, resultId: String): EventProjectFile {
        var foundReadout = false
        val competitorData = projectFile.raceData.competitorData.map { data ->
            if (data.readoutData?.result?.id == resultId) {
                foundReadout = true
                data.copy(readoutData = null)
            } else {
                data
            }
        }
        val unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.filterNot { readoutData ->
            val matches = readoutData.result.id == resultId
            if (matches) {
                foundReadout = true
            }
            matches
        }
        require(foundReadout) {
            "Readout was not found: $resultId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = competitorData,
                unmatchedReadoutData = unmatchedReadoutData
            )
        ).withResultPlaces()
    }

    /** Assigns an unmatched readout to a competitor who does not already have a readout. */
    fun assignUnmatchedReadout(
        projectFile: EventProjectFile,
        resultId: String,
        competitorId: String
    ): EventProjectFile {
        val trimmedCompetitorId = competitorId.trim()
        require(trimmedCompetitorId.isNotEmpty()) {
            "Competitor was not selected."
        }
        val readoutData = projectFile.raceData.unmatchedReadoutData.firstOrNull { it.result.id == resultId }
            ?: throw IllegalArgumentException("Unmatched readout was not found: $resultId")
        val competitorIndex = projectFile.raceData.competitorData.indexOfFirst {
            it.competitorCategory.competitor.id == trimmedCompetitorId
        }
        require(competitorIndex >= 0) {
            "Competitor was not found: $trimmedCompetitorId"
        }
        require(projectFile.raceData.race.raceLevel == RaceLevel.PRACTICE || projectFile.raceData.competitorData[competitorIndex].readoutData == null) {
            "Competitor already has a readout."
        }
        val competitor = projectFile.raceData.competitorData[competitorIndex].competitorCategory.competitor

        val assignedReadoutData = readoutData.copy(
            result = readoutData.result.copy(
                competitorId = trimmedCompetitorId,
                modified = true,
                sent = false,
                categoryId = competitor.categoryId
            )
        )

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = if (projectFile.raceData.competitorData[competitorIndex].readoutData != null) {
                    projectFile.raceData.competitorData + projectFile.raceData.competitorData[competitorIndex].copy(readoutData = assignedReadoutData)
                } else projectFile.raceData.competitorData.mapIndexed { index, data ->
                    if (index == competitorIndex) data.copy(readoutData = assignedReadoutData) else data
                },
                unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.filterNot {
                    it.result.id == resultId
                }
            )
        ).withResultPlaces()
    }

    /**
     * Returns a copy of the Race File with one readout set to a manual status.
     *
     * Android can recalculate automatic status because it has Room-backed race,
     * category, and punch services available. The desktop project editor keeps
     * this operation intentionally explicit: choosing a status makes the readout
     * manual, marks it modified, and marks it unsent.
     */
    fun updateReadoutManualStatus(
        projectFile: EventProjectFile,
        resultId: String,
        resultStatus: ResultStatus
    ): EventProjectFile {
        var foundReadout = false
        fun EventReadoutData.withManualStatus(): EventReadoutData {
            foundReadout = true
            return copy(
                result = result.copy(
                    automaticStatus = false,
                    resultStatus = resultStatus,
                    modified = true,
                    sent = false
                )
            )
        }

        val competitorData = projectFile.raceData.competitorData.map { data ->
            if (data.readoutData?.result?.id == resultId) {
                data.copy(readoutData = data.readoutData.withManualStatus())
            } else {
                data
            }
        }
        val unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.map { readoutData ->
            if (readoutData.result.id == resultId) readoutData.withManualStatus() else readoutData
        }
        require(foundReadout) {
            "Readout was not found: $resultId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = competitorData,
                unmatchedReadoutData = unmatchedReadoutData
            )
        ).withResultPlaces()
    }

    /**
     * Replaces one readout's editable timing, control-punch, status, and category fields.
     *
     * Times are entered as elapsed race times in `mm:ss` or `hh:mm:ss` format.
     * Control punches are entered one per line as a public label, control label,
     * or SI code with an optional elapsed punch time, for example:
     * `Fox 1 @ 15:00`. If a punch time is omitted, the edited start time is used
     * as a conservative fallback.
     */
    fun updateReadoutEdit(
        projectFile: EventProjectFile,
        resultId: String,
        startSeconds: String,
        finishSeconds: String,
        controlPunchesText: String,
        resultStatus: ResultStatus,
        categoryId: String?,
        updateCompetitorCategory: Boolean,
        punchIdFactory: (Int, SIRecordType) -> String,
        startSiTime: String? = null,
        finishSiTime: String? = null,
        recalculateStatus: Boolean = false
    ): EventProjectFile {
        val originalReadout = projectFile.raceData.competitorData
            .mapNotNull { it.readoutData }
            .plus(projectFile.raceData.unmatchedReadoutData)
            .firstOrNull { it.result.id == resultId }
            ?: throw IllegalArgumentException("Readout was not found: $resultId")
        val raceStartSeconds = raceStartSecondsOfDay(projectFile.raceData.race.startDateTimeIso)
        val elapsedBaseSeconds = if (projectFile.raceData.race.raceLevel == RaceLevel.PRACTICE) {
            originalReadout.result.startTimeSeconds
        } else {
            raceStartSeconds
        }
        val startElapsedSeconds = parseOptionalElapsedSeconds(startSeconds, "Start time")
        val finishElapsedSeconds = parseOptionalElapsedSeconds(finishSeconds, "Finish time")
        require(startElapsedSeconds == null || finishElapsedSeconds == null || finishElapsedSeconds >= startElapsedSeconds) {
            "Finish time cannot be earlier than start time."
        }
        // Raw SI clock times are authoritative when the editor exposes them; elapsed fields remain the legacy fallback.
        val startSecondsValue = parseOptionalSiClockSeconds(startSiTime, "Start SI time")
            ?: startElapsedSeconds?.toDaySeconds(elapsedBaseSeconds, "Start time")
        val finishSecondsValue = parseOptionalSiClockSeconds(finishSiTime, "Finish SI time")
            ?: finishElapsedSeconds?.toDaySeconds(elapsedBaseSeconds, "Finish time")
        val requestedCategoryId = categoryId?.trim()?.takeIf { it.isNotEmpty() }
        val requestedCategory = requestedCategoryId?.let { id ->
            projectFile.raceData.categories.firstOrNull { it.category.id == id }?.category
                ?: throw IllegalArgumentException("Category was not found: $id")
        }
        val controlPunchEntries = parseControlPunchEntries(
            controlPunchesText = controlPunchesText,
            controls = projectFile.raceData.controls,
            aliases = projectFile.raceData.aliases,
            elapsedBaseSeconds = elapsedBaseSeconds
        )
        val evaluation = requestedCategoryId?.let { id ->
            projectFile.raceData.categories.firstOrNull { it.category.id == id }?.let { data ->
                CourseEvaluator.evaluate(
                    raceType = data.category.effectiveRaceType(projectFile.raceData.race),
                    punches = controlPunchEntries.map { EvaluationPunch(it.siCode, SIRecordType.CONTROL) },
                    controlPoints = projectFile.raceData.evaluationControlPoints(data)
                )
            }
        }
        val controlTimingSeconds = controlPunchEntries.map { it.siTimeSeconds ?: startSecondsValue ?: 0L }
        val runTiming = SportIdentReadoutTiming.calculate(
            startSeconds = startSecondsValue,
            finishSeconds = finishSecondsValue,
            controlSeconds = controlTimingSeconds
        )
        val runTimeSeconds = runTiming.runTimeSeconds
        val timeLimitSeconds = requestedCategory?.effectiveTimeLimitSeconds(projectFile.raceData.race)
            ?: projectFile.raceData.race.timeLimitSeconds
        val recalculatedStatus = when {
            runTiming.blocksResult -> ResultStatus.ERROR
            runTimeSeconds > timeLimitSeconds -> ResultStatus.OVER_TIME_LIMIT
            evaluation != null -> evaluation.resultStatus
            else -> ResultStatus.NO_RANKING
        }
        val shouldRefreshCorrectedError = resultStatus == ResultStatus.ERROR &&
            originalReadout.hasCorrectableReadoutError()
        val effectiveStatus = when {
            runTiming.blocksResult -> ResultStatus.ERROR
            recalculateStatus -> recalculatedStatus
            shouldRefreshCorrectedError -> recalculatedStatus
            else -> resultStatus
        }
        val controlStatuses = (evaluation?.punchStatuses ?: List(controlPunchEntries.size) { PunchStatus.UNKNOWN })
            .withTimingIssues(runTiming)

        var foundReadout = false
        var matchedCompetitorId: String? = null
        fun EventReadoutData.edited(): EventReadoutData {
            foundReadout = true
            val originalResult = result
            val punches = buildEditedPunches(
                raceId = projectFile.raceData.race.id,
                resultId = originalResult.id,
                siNumber = originalResult.siNumber,
                startSeconds = startSecondsValue,
                finishSeconds = finishSecondsValue,
                controlPunches = controlPunchEntries,
                controlStatuses = controlStatuses,
                aliases = projectFile.raceData.aliases,
                punchIdFactory = punchIdFactory
            )
            return copy(
                result = originalResult.copy(
                    startTimeSeconds = startSecondsValue,
                    finishTimeSeconds = finishSecondsValue,
                    automaticStatus = false,
                    resultStatus = effectiveStatus,
                    points = evaluation?.points ?: 0,
                    runTimeSeconds = runTimeSeconds,
                    modified = true,
                    sent = false,
                    categoryId = requestedCategoryId
                ),
                punches = punches
            )
        }

        val competitorData = projectFile.raceData.competitorData.map { data ->
            val readoutData = data.readoutData
            if (readoutData?.result?.id == resultId) {
                matchedCompetitorId = data.competitorCategory.competitor.id
                val competitorCategory = data.competitorCategory
                val competitor = competitorCategory.competitor
                val nextCompetitorCategory = if (updateCompetitorCategory) {
                    competitorCategory.copy(
                        competitor = competitor.copy(categoryId = requestedCategoryId),
                        category = requestedCategory
                    )
                } else {
                    competitorCategory
                }
                data.copy(
                    competitorCategory = nextCompetitorCategory,
                    readoutData = readoutData.edited()
                )
            } else {
                data
            }
        }
        val unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.map { readoutData ->
            if (readoutData.result.id == resultId) readoutData.edited() else readoutData
        }
        require(foundReadout) {
            "Readout was not found: $resultId"
        }
        require(!updateCompetitorCategory || matchedCompetitorId != null) {
            "Only matched competitor readouts can update a competitor category."
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = competitorData,
                unmatchedReadoutData = unmatchedReadoutData
            )
        ).withResultPlaces()
    }

    /** Returns a copy of the Race File with successfully exported matched readouts marked sent. */
    fun markReadoutsSent(
        projectFile: EventProjectFile,
        resultIds: Set<String>
    ): EventProjectFile {
        if (resultIds.isEmpty()) {
            return projectFile
        }

        val remainingResultIds = resultIds.toMutableSet()
        val competitorData = projectFile.raceData.competitorData.map { data ->
            val readoutData = data.readoutData
            if (readoutData != null && remainingResultIds.remove(readoutData.result.id)) {
                data.copy(
                    readoutData = readoutData.copy(
                        result = readoutData.result.copy(sent = true)
                    )
                )
            } else {
                data
            }
        }
        require(remainingResultIds.isEmpty()) {
            "Readout was not found: ${remainingResultIds.first()}"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = competitorData
            )
        )
    }

    /** Re-evaluates stored readouts after late course, category, control, or competitor changes. */
    fun recalculateResults(projectFile: EventProjectFile): ResultRecalculationOutcome =
        recalculateResults(projectFile) { _, _ -> true }

    /** Repairs the legacy automatic OK status assigned to zero-fox radio-o readouts. */
    fun repairLegacyZeroFoxResults(projectFile: EventProjectFile): ResultRecalculationOutcome =
        recalculateResults(projectFile) { readout, competitor ->
            val categoryId = readout.result.categoryId ?: competitor?.categoryId
            val raceType = categoryId
                ?.let { id -> projectFile.raceData.categories.firstOrNull { it.category.id == id } }
                ?.category
                ?.effectiveRaceType(projectFile.raceData.race)
            readout.result.automaticStatus &&
                readout.result.resultStatus == ResultStatus.OK &&
                readout.result.points == 0 &&
                readout.punches.any { it.punch.punchType == SIRecordType.CONTROL } &&
                raceType in setOf(RaceType.CLASSIC, RaceType.SHORT, RaceType.FOXORING)
        }

    private fun recalculateResults(
        projectFile: EventProjectFile,
        shouldRecalculate: (EventReadoutData, EventCompetitor?) -> Boolean
    ): ResultRecalculationOutcome {
        var recalculatedCount = 0
        var changedCount = 0
        var skippedStatusOnlyCount = 0

        fun EventReadoutData.recalculated(competitor: EventCompetitor?): EventReadoutData {
            if (!shouldRecalculate(this, competitor)) {
                return this
            }
            val hasTimingOrPunches = result.startTimeSeconds != null ||
                result.finishTimeSeconds != null ||
                punches.isNotEmpty()
            if (!hasTimingOrPunches) {
                skippedStatusOnlyCount++
                return this
            }

            val categoryId = result.categoryId ?: competitor?.categoryId
            val categoryData = categoryId?.let { id ->
                projectFile.raceData.categories.firstOrNull { it.category.id == id }
            }
            val effectiveRaceType = categoryData?.category?.effectiveRaceType(projectFile.raceData.race)
            val controlPunches = punches
                .filter { it.punch.punchType == SIRecordType.CONTROL }
                .map { EvaluationPunch(it.punch.siCode, SIRecordType.CONTROL) }
            val controlPunchSeconds = punches
                .filter { it.punch.punchType == SIRecordType.CONTROL }
                .map { it.punch.siTimeSeconds }
            val evaluation = categoryData?.let { data ->
                CourseEvaluator.evaluate(
                    raceType = effectiveRaceType ?: data.category.effectiveRaceType(projectFile.raceData.race),
                    punches = controlPunches,
                    controlPoints = projectFile.raceData.evaluationControlPoints(data)
                )
            }
            val startSeconds = result.startTimeSeconds
            val finishSeconds = result.finishTimeSeconds
            val runTiming = SportIdentReadoutTiming.calculate(
                startSeconds = startSeconds,
                finishSeconds = finishSeconds,
                controlSeconds = controlPunchSeconds
            )
            val runTimeSeconds = runTiming.runTimeSeconds
            val timeLimitSeconds = categoryData?.category?.effectiveTimeLimitSeconds(projectFile.raceData.race)
                ?: projectFile.raceData.race.timeLimitSeconds
            val resultStatus = when {
                runTiming.blocksResult -> ResultStatus.ERROR
                runTimeSeconds > timeLimitSeconds -> ResultStatus.OVER_TIME_LIMIT
                evaluation != null -> evaluation.resultStatus
                else -> ResultStatus.NO_RANKING
            }
            val timingInvalidControlIndices = invalidControlIndices(runTiming)
            var controlIndex = 0
            val updatedPunches = punches.map { aliasPunch ->
                when (aliasPunch.punch.punchType) {
                    SIRecordType.CONTROL -> {
                        val punchStatus = if (controlIndex in timingInvalidControlIndices) {
                            PunchStatus.INVALID
                        } else {
                            evaluation?.punchStatuses?.getOrNull(controlIndex) ?: PunchStatus.UNKNOWN
                        }
                        controlIndex++
                        aliasPunch.copy(punch = aliasPunch.punch.copy(punchStatus = punchStatus))
                    }
                    SIRecordType.START,
                    SIRecordType.FINISH -> aliasPunch.copy(
                        punch = aliasPunch.punch.copy(punchStatus = PunchStatus.VALID)
                    )
                    else -> aliasPunch
                }
            }
            val updatedResult = result.copy(
                resultStatus = resultStatus,
                points = evaluation?.points ?: 0,
                runTimeSeconds = runTimeSeconds,
                categoryId = categoryId,
                sent = if (
                    result.resultStatus != resultStatus ||
                    result.points != (evaluation?.points ?: 0) ||
                    result.runTimeSeconds != runTimeSeconds ||
                    result.categoryId != categoryId ||
                    punches != updatedPunches
                ) {
                    false
                } else {
                    result.sent
                }
            )
            val updatedReadout = copy(result = updatedResult, punches = updatedPunches)
            recalculatedCount++
            if (updatedReadout != this) {
                changedCount++
            }
            return updatedReadout
        }

        val competitorData = projectFile.raceData.competitorData.map { data ->
            val readoutData = data.readoutData ?: return@map data
            val competitor = data.competitorCategory.competitor
            data.copy(readoutData = readoutData.recalculated(competitor))
        }
        val unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.map { readoutData ->
            readoutData.recalculated(null)
        }

        val recalculatedProjectFile = projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = competitorData,
                unmatchedReadoutData = unmatchedReadoutData
            )
        ).withResultPlaces()

        return ResultRecalculationOutcome(
            projectFile = recalculatedProjectFile,
            recalculatedCount = recalculatedCount,
            changedCount = changedCount,
            skippedStatusOnlyCount = skippedStatusOnlyCount
        )
    }

    /** Adds a status-only DNS result for a competitor who has no SI-card readout. */
    fun markCompetitorDidNotStart(
        projectFile: EventProjectFile,
        competitorId: String,
        resultId: String,
        readoutDateTimeIso: String
    ): EventProjectFile {
        require(resultId.isNotBlank()) {
            "Readout ID cannot be blank."
        }
        require(!projectFile.raceData.containsReadout(resultId)) {
            "Readout ID already exists: $resultId"
        }
        require(readoutDateTimeIso.isNotBlank()) {
            "Readout date/time cannot be blank."
        }

        val competitorIndex = projectFile.raceData.competitorData.indexOfFirst {
            it.competitorCategory.competitor.id == competitorId
        }
        require(competitorIndex >= 0) {
            "Competitor was not found: $competitorId"
        }
        require(projectFile.raceData.competitorData[competitorIndex].readoutData == null) {
            "Competitor already has a readout."
        }

        val competitor = projectFile.raceData.competitorData[competitorIndex].competitorCategory.competitor
        val readoutData = EventReadoutData(
            result = EventResult(
                id = resultId,
                raceId = projectFile.raceData.race.id,
                competitorId = competitor.id,
                siNumber = competitor.siNumber,
                cardType = 0,
                checkTimeSeconds = null,
                startTimeSeconds = null,
                finishTimeSeconds = null,
                readoutDateTimeIso = readoutDateTimeIso,
                automaticStatus = false,
                resultStatus = ResultStatus.DID_NOT_START,
                points = 0,
                runTimeSeconds = 0,
                modified = true,
                sent = false,
                categoryId = competitor.categoryId
            ),
            punches = emptyList()
        )

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = projectFile.raceData.competitorData.mapIndexed { index, data ->
                    if (index == competitorIndex) data.copy(readoutData = readoutData) else data
                }
            )
        ).withResultPlaces()
    }

    /**
     * Adds a manually entered readout with competitor matching, timing, controls, and status in one operation.
     *
     * The shared implementation deliberately accepts plain text values so desktop and future UI
     * layers can stay thin while this helper owns validation, category-course evaluation, and the
     * matched-versus-unmatched project-file placement policy.
     */
    fun addManualReadout(
        projectFile: EventProjectFile,
        resultId: String,
        competitorId: String?,
        siNumber: String,
        startSeconds: String,
        finishSeconds: String,
        controlCodes: String,
        resultStatus: ResultStatus,
        readoutDateTimeIso: String,
        punchIdFactory: (Int, SIRecordType) -> String
    ): EventProjectFile {
        require(resultId.isNotBlank()) {
            "Readout ID cannot be blank."
        }
        require(!projectFile.raceData.containsReadout(resultId)) {
            "Readout ID already exists: $resultId"
        }
        val matchedCompetitorIndex = competitorId?.trim()?.takeIf { it.isNotEmpty() }?.let { requestedCompetitorId ->
            val index = projectFile.raceData.competitorData.indexOfFirst {
                it.competitorCategory.competitor.id == requestedCompetitorId
            }
            require(index >= 0) {
                "Competitor was not found: $requestedCompetitorId"
            }
            require(projectFile.raceData.race.raceLevel == RaceLevel.PRACTICE || projectFile.raceData.competitorData[index].readoutData == null) {
                "Competitor already has a readout."
            }
            index
        }

        val siNumberValue = parseOptionalSiNumber(siNumber, matchedCompetitorIndex?.let { index ->
            projectFile.raceData.competitorData[index].competitorCategory.competitor.siNumber
        })
        val startSecondsValue = parseOptionalDaySeconds(startSeconds, "Start time")
        val finishSecondsValue = parseOptionalDaySeconds(finishSeconds, "Finish time")
        require(startSecondsValue == null || finishSecondsValue == null || finishSecondsValue >= startSecondsValue) {
            "Finish time cannot be earlier than start time."
        }
        val controlCodeValues = parseControlCodes(controlCodes)
        require(readoutDateTimeIso.isNotBlank()) {
            "Readout date/time cannot be blank."
        }

        val matchedCompetitorData = matchedCompetitorIndex?.let { projectFile.raceData.competitorData[it] }
        val categoryData = matchedCompetitorData?.competitorCategory?.competitor?.categoryId?.let { categoryId ->
            projectFile.raceData.categories.firstOrNull { it.category.id == categoryId }
        }
        val evaluation = categoryData?.let { data ->
            CourseEvaluator.evaluate(
                raceType = data.category.effectiveRaceType(projectFile.raceData.race),
                punches = controlCodeValues.map { EvaluationPunch(it, SIRecordType.CONTROL) },
                controlPoints = projectFile.raceData.evaluationControlPoints(data)
            )
        }
        val effectiveStatus = if (resultStatus == ResultStatus.OK && evaluation != null) {
            evaluation.resultStatus
        } else {
            resultStatus
        }
        val runTimeSeconds = if (startSecondsValue != null && finishSecondsValue != null) {
            finishSecondsValue - startSecondsValue
        } else {
            0
        }
        val punches = buildManualPunches(
            raceId = projectFile.raceData.race.id,
            resultId = resultId,
            siNumber = siNumberValue,
            startSeconds = startSecondsValue,
            finishSeconds = finishSecondsValue,
            controlCodes = controlCodeValues,
            controlStatuses = evaluation?.punchStatuses,
            punchIdFactory = punchIdFactory
        )
        val readoutData = EventReadoutData(
            result = EventResult(
                id = resultId,
                raceId = projectFile.raceData.race.id,
                competitorId = matchedCompetitorData?.competitorCategory?.competitor?.id,
                siNumber = siNumberValue,
                cardType = 0,
                checkTimeSeconds = null,
                startTimeSeconds = startSecondsValue,
                finishTimeSeconds = finishSecondsValue,
                readoutDateTimeIso = readoutDateTimeIso,
                automaticStatus = false,
                resultStatus = effectiveStatus,
                points = evaluation?.points ?: 0,
                runTimeSeconds = runTimeSeconds,
                modified = true,
                sent = false
            ),
            punches = punches
        )

        return if (matchedCompetitorIndex != null) {
            projectFile.copy(
                raceData = projectFile.raceData.copy(
                    competitorData = if (matchedCompetitorData?.readoutData != null) {
                        projectFile.raceData.competitorData + matchedCompetitorData.copy(readoutData = readoutData)
                    } else projectFile.raceData.competitorData.mapIndexed { index, data ->
                        if (index == matchedCompetitorIndex) data.copy(readoutData = readoutData) else data
                    }
                )
            )
        } else {
            projectFile.copy(
                raceData = projectFile.raceData.copy(
                    unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData + readoutData
                )
            )
        }.withResultPlaces()
    }

    /** Adds one downloaded SPORTident readout, auto-matching a competitor by SI number when possible. */
    fun addDownloadedSportIdentReadout(
        projectFile: EventProjectFile,
        resultId: String,
        cardType: Byte,
        readout: SportIdentCardReadout,
        readoutDateTimeIso: String,
        duplicatePolicy: EventReadoutDuplicatePolicy = EventReadoutDuplicatePolicy.Reject,
        punchIdFactory: (Int, SIRecordType) -> String
    ): EventProjectFile {
        require(resultId.isNotBlank()) {
            "Readout ID cannot be blank."
        }
        require(!projectFile.raceData.containsReadout(resultId)) {
            "Readout ID already exists: $resultId"
        }
        require(readoutDateTimeIso.isNotBlank()) {
            "Readout date/time cannot be blank."
        }
        val effectiveDuplicatePolicy = PracticeReadoutPolicy.duplicatePolicy(projectFile.raceData, readout, duplicatePolicy)
        if (projectFile.raceData.race.raceLevel == RaceLevel.PRACTICE &&
            effectiveDuplicatePolicy == EventReadoutDuplicatePolicy.Reject
        ) {
            return projectFile
        }
        val hasDuplicateSiNumber = projectFile.raceData.containsReadoutForSiNumber(readout.siNumber)
        val workingProjectFile = when {
            !hasDuplicateSiNumber -> projectFile
            effectiveDuplicatePolicy == EventReadoutDuplicatePolicy.Replace -> removeReadoutForSiNumber(projectFile, readout.siNumber)
            effectiveDuplicatePolicy == EventReadoutDuplicatePolicy.CreateNew -> projectFile
            else -> throw IllegalArgumentException("Readout already exists for SI number: ${readout.siNumber}")
        }

        val createNewReadout = hasDuplicateSiNumber && effectiveDuplicatePolicy == EventReadoutDuplicatePolicy.CreateNew
        val isPractice = workingProjectFile.raceData.race.raceLevel == RaceLevel.PRACTICE
        val existingMatchedCompetitorIndex = if (createNewReadout && !isPractice) null else {
            workingProjectFile.raceData.competitorData.indexOfFirst {
                it.competitorCategory.competitor.siNumber == readout.siNumber
            }.takeIf { it >= 0 }
        }
        val shouldCreatePracticeCompetitor = existingMatchedCompetitorIndex == null && isPractice
        val shouldAssignPracticeCategory = existingMatchedCompetitorIndex != null &&
            workingProjectFile.raceData.race.raceLevel == RaceLevel.PRACTICE &&
            workingProjectFile.raceData.competitorData[existingMatchedCompetitorIndex]
                .competitorCategory.competitor.categoryId == null
        val matchedProjectFile = when {
            shouldAssignPracticeCategory ->
                workingProjectFile.withPracticeCategoryForDownloadedReadout(
                    competitorIndex = existingMatchedCompetitorIndex,
                    readout = readout
                )
            shouldCreatePracticeCompetitor ->
                workingProjectFile.withPracticeCompetitorForDownloadedReadout(
                    competitorId = uniquePracticeCompetitorId(workingProjectFile, resultId),
                    readout = readout
                )
            else -> workingProjectFile
        }
        val matchedCompetitorIndex = existingMatchedCompetitorIndex ?: if (shouldCreatePracticeCompetitor) {
            matchedProjectFile.raceData.competitorData.lastIndex
        } else {
            null
        }
        matchedCompetitorIndex?.let { index ->
            require(isPractice || matchedProjectFile.raceData.competitorData[index].readoutData == null) {
                "Competitor already has a readout."
            }
        }
        val matchedCompetitorData = matchedCompetitorIndex?.let { matchedProjectFile.raceData.competitorData[it] }
        val matchedCompetitor = matchedCompetitorData?.competitorCategory?.competitor
        val categoryData = matchedCompetitor?.categoryId?.let { categoryId ->
            matchedProjectFile.raceData.categories.firstOrNull { it.category.id == categoryId }
        }
        val effectiveRaceType = categoryData?.category?.effectiveRaceType(matchedProjectFile.raceData.race)

        val controlPunches = readout.punches
        val evaluation = categoryData?.let { data ->
            CourseEvaluator.evaluate(
                raceType = effectiveRaceType ?: data.category.effectiveRaceType(projectFile.raceData.race),
                punches = controlPunches.map { EvaluationPunch(it.siCode, SIRecordType.CONTROL) },
                controlPoints = matchedProjectFile.raceData.evaluationControlPoints(data)
            )
        }
        val startSeconds = readout.startTime?.getSeconds()
            ?: matchedCompetitor?.drawnStartTimeSeconds?.let { drawnStart ->
                raceStartSecondsOfDay(matchedProjectFile.raceData.race.startDateTimeIso)?.let { raceStart ->
                    (raceStart + drawnStart) % SportIdentCodes.SECONDS_DAY
                }
        }
        val finishSeconds = readout.finishTime?.getSeconds()
        val runTiming = SportIdentReadoutTiming.calculate(
            startSeconds = startSeconds,
            finishSeconds = finishSeconds,
            controlSeconds = controlPunches.map { it.siTime.getSeconds() }
        )
        val runTimeSeconds = runTiming.runTimeSeconds
        val timeLimitSeconds = categoryData?.category?.effectiveTimeLimitSeconds(projectFile.raceData.race)
            ?: projectFile.raceData.race.timeLimitSeconds
        val resultStatus = when {
            runTiming.blocksResult -> ResultStatus.ERROR
            runTimeSeconds > timeLimitSeconds -> ResultStatus.OVER_TIME_LIMIT
            evaluation != null -> evaluation.resultStatus
            else -> ResultStatus.NO_RANKING
        }
        val controlStatuses = (evaluation?.punchStatuses ?: List(controlPunches.size) { PunchStatus.UNKNOWN })
            .withTimingIssues(runTiming)
        val punches = buildDownloadedPunches(
            raceId = projectFile.raceData.race.id,
            resultId = resultId,
            siNumber = readout.siNumber,
            startSeconds = startSeconds,
            finishSeconds = finishSeconds,
            controlPunches = controlPunches,
            controlStatuses = controlStatuses,
            aliases = projectFile.raceData.aliases,
            punchIdFactory = punchIdFactory
        )
        val readoutData = EventReadoutData(
            result = EventResult(
                id = resultId,
                raceId = matchedProjectFile.raceData.race.id,
                competitorId = matchedCompetitor?.id,
                siNumber = readout.siNumber,
                cardType = cardType,
                checkTimeSeconds = readout.checkTime?.getSeconds(),
                startTimeSeconds = startSeconds,
                finishTimeSeconds = finishSeconds,
                readoutDateTimeIso = readoutDateTimeIso,
                automaticStatus = true,
                resultStatus = resultStatus,
                points = evaluation?.points ?: 0,
                runTimeSeconds = runTimeSeconds,
                modified = false,
                sent = false,
                cardName = readout.cardHolder?.displayName,
                categoryId = matchedCompetitor?.categoryId
            ),
            punches = punches
        )

        return if (matchedCompetitorIndex != null) {
            matchedProjectFile.copy(
                raceData = matchedProjectFile.raceData.copy(
                    competitorData = if (matchedCompetitorData?.readoutData != null) {
                        matchedProjectFile.raceData.competitorData + matchedCompetitorData.copy(readoutData = readoutData)
                    } else matchedProjectFile.raceData.competitorData.mapIndexed { index, data ->
                        if (index == matchedCompetitorIndex) data.copy(readoutData = readoutData) else data
                    }
                )
            )
        } else {
            matchedProjectFile.copy(
                raceData = matchedProjectFile.raceData.copy(
                    unmatchedReadoutData = matchedProjectFile.raceData.unmatchedReadoutData + readoutData
                )
            )
        }.withResultPlaces()
    }

    private fun List<PunchStatus>.withTimingIssues(timing: SportIdentRunTiming): List<PunchStatus> {
        val timingInvalidControlIndices = invalidControlIndices(timing)
        if (timingInvalidControlIndices.isEmpty()) {
            return this
        }
        return mapIndexed { index, status ->
            if (index in timingInvalidControlIndices) PunchStatus.INVALID else status
        }
    }

    private fun invalidControlIndices(timing: SportIdentRunTiming): Set<Int> =
        timing.issues
            .filter { issue ->
                issue.status == SportIdentRunTimingStatus.CONTROL_NOT_AFTER_START ||
                    issue.status == SportIdentRunTimingStatus.CONTROL_NOT_AFTER_PREVIOUS_CONTROL
            }
            .mapNotNull { it.controlIndex }
            .toSet()

    /** Returns a copy of the Race File with one validated alias changed. */
    fun updateAlias(
        projectFile: EventProjectFile,
        aliasId: String,
        siCode: String,
        name: String
    ): EventProjectFile {
        val aliasPosition = projectFile.raceData.aliases.indexOfFirst { it.id == aliasId }
        require(aliasPosition >= 0) {
            "Alias was not found: $aliasId"
        }

        val trimmedCode = siCode.trim()
        val trimmedName = name.trim()
        val existingCodes = projectFile.raceData.aliases.map { it.siCode }
        val existingNames = projectFile.raceData.aliases.map { it.name }

        require(AliasRules.validateCode(trimmedCode, existingCodes, aliasPosition) == AliasValidationResult.Valid) {
            "Alias SI code is invalid or duplicated."
        }
        require(AliasRules.validateName(trimmedName, existingNames, aliasPosition) == AliasValidationResult.Valid) {
            "Alias name is invalid or duplicated."
        }

        val aliases = projectFile.raceData.aliases.mapIndexed { index, alias ->
            if (index == aliasPosition) {
                alias.copy(siCode = trimmedCode.toInt(), name = trimmedName)
            } else {
                alias
            }
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(aliases = aliases)
        )
    }

    /** Returns a copy of the Race File with a validated alias appended. */
    fun addAlias(
        projectFile: EventProjectFile,
        aliasId: String,
        siCode: String,
        name: String
    ): EventProjectFile {
        require(aliasId.isNotBlank()) {
            "Alias ID cannot be blank."
        }
        require(projectFile.raceData.aliases.none { it.id == aliasId }) {
            "Alias ID already exists: $aliasId"
        }

        val aliasPosition = projectFile.raceData.aliases.size
        val trimmedCode = siCode.trim()
        val trimmedName = name.trim()
        val existingCodes = projectFile.raceData.aliases.map { it.siCode }
        val existingNames = projectFile.raceData.aliases.map { it.name }

        require(AliasRules.validateCode(trimmedCode, existingCodes, aliasPosition) == AliasValidationResult.Valid) {
            "Alias SI code is invalid or duplicated."
        }
        require(AliasRules.validateName(trimmedName, existingNames, aliasPosition) == AliasValidationResult.Valid) {
            "Alias name is invalid or duplicated."
        }

        val alias = EventAlias(
            id = aliasId,
            raceId = projectFile.raceData.race.id,
            siCode = trimmedCode.toInt(),
            name = trimmedName
        )

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                aliases = projectFile.raceData.aliases + alias
            )
        )
    }

    /** Returns a copy of the Race File with one alias removed. */
    fun removeAlias(projectFile: EventProjectFile, aliasId: String): EventProjectFile {
        require(projectFile.raceData.aliases.any { it.id == aliasId }) {
            "Alias was not found: $aliasId"
        }

        return projectFile.copy(
            raceData = projectFile.raceData.copy(
                aliases = projectFile.raceData.aliases.filterNot { it.id == aliasId }
            )
        )
    }

    private inline fun <T> Iterable<T>.noneIndexed(predicate: (index: Int, T) -> Boolean): Boolean =
        withIndex().none { (index, value) -> predicate(index, value) }

    private fun IofXmlCompetitorMatchIssue.importMessage(): String =
        when (this) {
            IofXmlCompetitorMatchIssue.UNKNOWN_CLASS -> "Class was not found in this Race File."
            IofXmlCompetitorMatchIssue.MISSING_CONTROL_CARD -> "ControlCard is missing; SI number was not updated."
            IofXmlCompetitorMatchIssue.UNKNOWN_COMPETITOR -> "Competitor was not found in this Race File."
            IofXmlCompetitorMatchIssue.DUPLICATE_MATCH -> "Competitor match is not unique."
        }

    // Accept the retired enum value as an input compatibility alias with its replacement's semantics.
    @Suppress("DEPRECATION")
    private fun CompetitorCsvImportRow.existingCompetitorPosition(
        competitors: List<EventCompetitorData>,
        duplicatePolicy: CompetitorCsvImportDuplicatePolicy
    ): Int =
        when (duplicatePolicy) {
            CompetitorCsvImportDuplicatePolicy.REJECT_DUPLICATES -> -1
            CompetitorCsvImportDuplicatePolicy.UPDATE_EXISTING_BY_PERSON_ID,
            CompetitorCsvImportDuplicatePolicy.UPDATE_EXISTING_BY_INDEX ->
                personId.takeIf { it.isNotBlank() }?.let { personId ->
                    competitors.indexOfFirst { data ->
                        data.competitorCategory.competitor.index == personId
                    }
                } ?: -1
            CompetitorCsvImportDuplicatePolicy.SKIP_EXISTING_BY_IMPORT_KEY,
            CompetitorCsvImportDuplicatePolicy.UPDATE_EXISTING_BY_IMPORT_KEY ->
                competitors.indexOfFirst { data ->
                    data.competitorCategory.competitor.importKey() == importKey()
                }.takeIf { it >= 0 } ?: existingCompetitorPositionByNameClub(competitors)
        }

    /*
     * EventReg registration tables do not always expose a stable Person ID.
     * When a Person ID is available it remains the strongest identity; for
     * EventReg website imports without a Person ID, name plus club is the best
     * repeatable key available for deciding whether a downloaded competitor is
     * already present in the current Race File.
     */
    fun competitorImportKey(row: CompetitorCsvImportRow): String =
        competitorImportKey(personId = row.personId, firstName = row.firstName, lastName = row.lastName, club = row.club)

    fun competitorImportKey(competitor: EventCompetitor): String =
        competitorImportKey(
            personId = competitor.index,
            firstName = competitor.firstName,
            lastName = competitor.lastName,
            club = competitor.club
        )

    private fun CompetitorCsvImportRow.importKey(): String =
        competitorImportKey(this)

    private fun EventCompetitor.importKey(): String =
        competitorImportKey(this)

    private fun CompetitorCsvImportRow.existingCompetitorPositionByNameClub(
        competitors: List<EventCompetitorData>
    ): Int {
        val rowKey = competitorImportKey(personId = "", firstName = firstName, lastName = lastName, club = club)
        val matches = competitors.withIndex()
            .filter { (_, data) ->
                val competitor = data.competitorCategory.competitor
                competitor.index.isBlank() &&
                    competitorImportKey(
                        personId = "",
                        firstName = competitor.firstName,
                        lastName = competitor.lastName,
                        club = competitor.club
                    ) == rowKey
            }
        /*
         * EventReg follow-up CSVs can supply Person IDs after an
         * Race File was created without them. Only use this fallback when the
         * existing race has one unambiguous same-name/same-club competitor.
         */
        return matches.singleOrNull()?.index ?: -1
    }

    private fun competitorImportKey(personId: String, firstName: String, lastName: String, club: String): String {
        val trimmedPersonId = personId.trim()
        if (trimmedPersonId.isNotEmpty()) {
            return "person-id:${trimmedPersonId.lowercase()}"
        }
        val normalizedName = "${lastName.trim().lowercase()}|${firstName.trim().lowercase()}"
        val normalizedClub = club.trim().lowercase()
        return if (normalizedClub.isEmpty()) {
            "name:$normalizedName"
        } else {
            "name-club:$normalizedName|$normalizedClub"
        }
    }

    private fun validatedControl(
        projectFile: EventProjectFile,
        existingControlPosition: Int?,
        controlId: String,
        label: String,
        siCode: String,
        type: org.openardf.radiooracle.shared.domain.ControlPointType,
        scored: Boolean,
        publicLabel: String,
        notes: String
    ): EventControl {
        val trimmedCode = siCode.trim()
        val trimmedPublicLabel = publicLabel.trim()
        val trimmedNotes = notes.trim()
        val code = trimmedCode.toIntOrNull()
            ?: throw IllegalArgumentException("Control SI code is invalid.")
        require(SportIdentCodes.isSICodeValid(code)) {
            "Control SI code is outside the supported SPORTident station range."
        }
        val trimmedLabel = label.trim().takeIf { it.isNotEmpty() }
            ?: EventControlCatalog.defaultLabel(code, type)
        require(projectFile.raceData.controls.noneIndexed { index, control ->
            index != existingControlPosition && control.label == trimmedLabel
        }) {
            "Control label must be unique."
        }
        return EventControl(
            id = controlId,
            raceId = projectFile.raceData.race.id,
            label = trimmedLabel,
            siCode = code,
            type = type,
            scored = scored,
            mandatory = false,
            publicLabel = trimmedPublicLabel.takeIf { it.isNotEmpty() },
            notes = trimmedNotes.takeIf { it.isNotEmpty() }
        )
    }

    private fun EventRaceData.containsReadout(resultId: String): Boolean =
        competitorData.any { it.readoutData?.result?.id == resultId } ||
            unmatchedReadoutData.any { it.result.id == resultId }

    private fun EventRaceData.containsReadoutForSiNumber(siNumber: Int): Boolean =
        competitorData.any { it.readoutData?.result?.siNumber == siNumber } ||
            unmatchedReadoutData.any { it.result.siNumber == siNumber }

    private fun uniquePracticeCompetitorId(projectFile: EventProjectFile, resultId: String): String {
        val existingIds = projectFile.raceData.competitorData
            .mapTo(mutableSetOf()) { it.competitorCategory.competitor.id }
        val baseId = "practice-competitor-$resultId"
        if (baseId !in existingIds) {
            return baseId
        }
        var suffix = 2
        while ("$baseId-$suffix" in existingIds) {
            suffix++
        }
        return "$baseId-$suffix"
    }

    private fun EventProjectFile.withPracticeCompetitorForDownloadedReadout(
        competitorId: String,
        readout: SportIdentCardReadout
    ): EventProjectFile {
        val holder = readout.cardHolder
        val firstName = holder?.firstName?.trim().orEmpty()
        val lastName = holder?.lastName?.trim().orEmpty()
        val categoryData = PracticeCompetitorCategoryAssignment.mostLikelyCategory(
            raceData = raceData,
            controlPunchCodes = readout.punches.map { it.siCode }
        )
        val competitor = EventCompetitor(
            id = competitorId,
            raceId = raceData.race.id,
            categoryId = categoryData?.category?.id,
            firstName = firstName.ifEmpty { "SI ${readout.siNumber}" },
            lastName = lastName.ifEmpty { "Practice" },
            club = holder?.club?.trim().orEmpty(),
            index = "",
            isMan = true,
            birthYear = null,
            siNumber = readout.siNumber,
            siRent = false,
            drawnStartTimeSeconds = null
        )
        return copy(
            raceData = raceData.copy(
                competitorData = raceData.competitorData + EventCompetitorData(
                    competitorCategory = EventCompetitorCategory(
                        competitor = competitor,
                        category = categoryData?.category
                    ),
                    readoutData = null
                )
            )
        )
    }

    private fun EventProjectFile.withPracticeCategoryForDownloadedReadout(
        competitorIndex: Int,
        readout: SportIdentCardReadout
    ): EventProjectFile {
        val categoryData = PracticeCompetitorCategoryAssignment.mostLikelyCategory(
            raceData,
            readout.punches.map { it.siCode }
        ) ?: return this
        return copy(
            raceData = raceData.copy(
                competitorData = raceData.competitorData.mapIndexed { index, data ->
                    if (data.competitorCategory.competitor.id != raceData.competitorData[competitorIndex].competitorCategory.competitor.id) {
                        data
                    } else {
                        data.copy(
                            competitorCategory = data.competitorCategory.withCategory(categoryData.category)
                        )
                    }
                }
            )
        )
    }

    private fun EventProjectFile.withResultPlaces(): EventProjectFile =
        copy(
            raceData = raceData.copy(
                competitorData = EventResultPlacement.assignPlacesByCategory(raceData.competitorData.normalizedAssociations())
            )
        )

    private fun EventReadoutData.hasCorrectableReadoutError(): Boolean {
        val hasTimingOrPunches = result.startTimeSeconds != null ||
            result.finishTimeSeconds != null ||
            punches.isNotEmpty()
        val timingIssues = if (hasTimingOrPunches) {
            SportIdentReadoutTiming.calculate(
                startSeconds = result.startTimeSeconds,
                finishSeconds = result.finishTimeSeconds,
                controlSeconds = punches
                    .filter { it.punch.punchType == SIRecordType.CONTROL }
                    .map { it.punch.siTimeSeconds }
            ).issues
        } else {
            emptyList()
        }
        return timingIssues.isNotEmpty() ||
            punches.any { it.punch.punchType == SIRecordType.CONTROL && it.punch.punchStatus == PunchStatus.INVALID }
    }

    private fun removeReadoutForSiNumber(projectFile: EventProjectFile, siNumber: Int): EventProjectFile =
        projectFile.copy(
            raceData = projectFile.raceData.copy(
                competitorData = projectFile.raceData.competitorData.map { data ->
                    if (data.readoutData?.result?.siNumber == siNumber) {
                        data.copy(readoutData = null)
                    } else {
                        data
                    }
                },
                unmatchedReadoutData = projectFile.raceData.unmatchedReadoutData.filterNot {
                    it.result.siNumber == siNumber
                }
            )
        )

    private fun EventProjectFile.withIofResultReadout(
        competitorIndex: Int,
        entryIndex: Int,
        resultId: String,
        resultStatus: ResultStatus,
        entry: IofResultListEntryPreview,
        punchIdFactory: (resultId: String, punchIndex: Int, punchType: SIRecordType) -> String
    ): EventProjectFile {
        val competitorData = raceData.competitorData[competitorIndex]
        val competitor = competitorData.competitorCategory.competitor
        val categoryData = competitor.categoryId?.let { categoryId ->
            raceData.categories.firstOrNull { it.category.id == categoryId }
        }
        val controlCodes = entry.splitTimes.map { it.controlCode }
        val evaluation = categoryData?.let { data ->
            CourseEvaluator.evaluate(
                raceType = data.category.effectiveRaceType(raceData.race),
                punches = controlCodes.map { EvaluationPunch(it, SIRecordType.CONTROL) },
                controlPoints = raceData.evaluationControlPoints(data)
            )
        }
        val effectiveStatus = if (resultStatus == ResultStatus.OK && evaluation != null) {
            evaluation.resultStatus
        } else {
            resultStatus
        }
        val startSeconds = iofDateTimeSecondsOfDay(entry.startTimeIso)
        val finishSeconds = iofDateTimeSecondsOfDay(entry.finishTimeIso)
        val runTimeSeconds = entry.timeSeconds ?: if (startSeconds != null && finishSeconds != null) {
            finishSeconds - startSeconds
        } else {
            0
        }
        val siNumber = entry.controlCard ?: competitor.siNumber
        val punches = buildIofResultPunches(
            raceId = raceData.race.id,
            resultId = resultId,
            siNumber = siNumber,
            startSeconds = startSeconds,
            finishSeconds = finishSeconds,
            splitTimes = entry.splitTimes,
            controlStatuses = evaluation?.punchStatuses,
            punchIdFactory = { punchIndex, punchType -> punchIdFactory(resultId, punchIndex, punchType) }
        )
        val readoutData = EventReadoutData(
            result = EventResult(
                id = resultId,
                raceId = raceData.race.id,
                competitorId = competitor.id,
                siNumber = siNumber,
                cardType = 0,
                checkTimeSeconds = null,
                startTimeSeconds = startSeconds,
                finishTimeSeconds = finishSeconds,
                readoutDateTimeIso = entry.finishTimeIso ?: entry.startTimeIso ?: raceData.race.startDateTimeIso,
                automaticStatus = false,
                resultStatus = effectiveStatus,
                points = evaluation?.points ?: 0,
                runTimeSeconds = runTimeSeconds.coerceAtLeast(0),
                modified = true,
                sent = false,
                categoryId = competitor.categoryId
            ),
            punches = punches
        )
        return copy(
            raceData = raceData.copy(
                competitorData = raceData.competitorData.mapIndexed { index, data ->
                    if (index == competitorIndex) data.copy(readoutData = readoutData) else data
                }
            )
        ).withResultPlaces()
    }

    private fun parseOptionalSiNumber(siNumber: String, fallbackSiNumber: Int?): Int? {
        val trimmedSiNumber = siNumber.trim()
        val siNumberValue = if (trimmedSiNumber.isEmpty()) {
            fallbackSiNumber
        } else {
            trimmedSiNumber.toIntOrNull()
                ?: throw IllegalArgumentException("SI number is invalid.")
        }
        require(siNumberValue == null || SportIdentCodes.isSINumberValid(siNumberValue)) {
            "SI number is outside the supported SPORTident card range."
        }
        return siNumberValue
    }

    private fun parseOptionalDaySeconds(value: String, fieldName: String): Long? {
        val trimmedValue = value.trim()
        if (trimmedValue.isEmpty()) {
            return null
        }
        val seconds = trimmedValue.toLongOrNull()
            ?: throw IllegalArgumentException("$fieldName is invalid.")
        require(seconds in 0..<SportIdentCodes.SECONDS_DAY) {
            "$fieldName must be within one day."
        }
        return seconds
    }

    private fun iofDateTimeSecondsOfDay(value: String?): Long? {
        val timeText = value
            ?.substringAfter('T', missingDelimiterValue = "")
            ?.takeIf { it.isNotBlank() }
            ?.takeWhile { it.isDigit() || it == ':' }
            ?: return null
        val parts = timeText.split(":")
        if (parts.size < 2) {
            return null
        }
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts.getOrNull(2)?.toLongOrNull() ?: 0L
        return if (hours in 0..23 && minutes in 0..59 && seconds in 0..59) {
            hours * 3_600 + minutes * 60 + seconds
        } else {
            null
        }
    }

    private fun parseControlCodes(controlCodes: String): List<Int> =
        controlCodes
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.split(Regex("[,\\s]+"))
            ?.map { token ->
                val code = token.toIntOrNull()
                    ?: throw IllegalArgumentException("Control code is invalid: $token")
                require(SportIdentCodes.isSICodeValid(code)) {
                    "Control code is outside the supported SPORTident station range: $code"
                }
                code
            }
            ?: emptyList()

    private fun buildIofResultPunches(
        raceId: String,
        resultId: String,
        siNumber: Int?,
        startSeconds: Long?,
        finishSeconds: Long?,
        splitTimes: List<IofResultSplitPreview>,
        controlStatuses: List<PunchStatus>?,
        punchIdFactory: (Int, SIRecordType) -> String
    ): List<EventAliasPunch> {
        val punches = mutableListOf<EventAliasPunch>()
        startSeconds?.let {
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.START),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.START,
                order = punches.size,
                punchStatus = PunchStatus.VALID
            )
        }
        splitTimes.forEachIndexed { index, split ->
            val controlSeconds = split.timeSeconds?.let { splitSeconds ->
                if (startSeconds != null) (startSeconds + splitSeconds) % SportIdentCodes.SECONDS_DAY else splitSeconds
            } ?: startSeconds ?: 0L
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.CONTROL),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = split.controlCode,
                siTimeSeconds = controlSeconds,
                punchType = SIRecordType.CONTROL,
                order = punches.size,
                punchStatus = controlStatuses?.getOrNull(index) ?: PunchStatus.UNKNOWN
            )
        }
        finishSeconds?.let {
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.FINISH),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.FINISH,
                order = punches.size,
                punchStatus = PunchStatus.VALID
            )
        }
        return punches.withSplitSeconds()
    }

    private fun parseControlPunchEntries(
        controlPunchesText: String,
        controls: List<EventControl>,
        aliases: List<EventAlias>,
        elapsedBaseSeconds: Long?
    ): List<EditedControlPunch> =
        controlPunchesText
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let(::controlPunchEntryLines)
            ?.map { line ->
                val parts = line.split("@", limit = 2)
                val controlText = parts[0].trim()
                require(controlText.isNotEmpty()) {
                    "Control punch label is required."
                }
                val code = resolveControlPunchCode(controlText, controls, aliases)
                val seconds = parts.getOrNull(1)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { parseRequiredElapsedSeconds(it, "Control punch time").toDaySeconds(elapsedBaseSeconds, "Control punch time") }
                EditedControlPunch(code, seconds)
            }
            ?: emptyList()

    private fun controlPunchEntryLines(controlPunchesText: String): List<String> =
        controlPunchesText
            .lines()
            .flatMap { line -> line.split(";") }
            .flatMap { entry ->
                val trimmedEntry = entry.trim()
                val numericTokens = trimmedEntry.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (
                    "@" !in trimmedEntry &&
                    numericTokens.size > 1 &&
                    numericTokens.all { it.toIntOrNull()?.let(SportIdentCodes::isSICodeValid) == true }
                ) {
                    numericTokens
                } else {
                    listOf(trimmedEntry)
                }
            }
            .filter { it.isNotBlank() }

    private fun resolveControlPunchCode(
        controlText: String,
        controls: List<EventControl>,
        aliases: List<EventAlias>
    ): Int {
        val normalizedText = controlText.normalizedControlToken()
        // Numeric public labels such as Sprint "1" must resolve to the event control before raw SI-code fallback.
        val matches = (
            controls.flatMap { control ->
                listOfNotNull(
                    control.publicLabel?.takeIf { it.isNotBlank() },
                    control.label
                ).map { it.normalizedControlToken() to control.siCode }
            } +
                aliases.map { it.name.normalizedControlToken() to it.siCode }
            )
            .filter { (label, _) -> label == normalizedText }
            .map { (_, siCode) -> siCode }
            .distinct()
        if (matches.isNotEmpty()) {
            require(matches.size == 1) {
                "Control punch label is ambiguous: $controlText"
            }
            return matches.single()
        }

        val directCode = controlText.toIntOrNull()
        if (directCode != null) {
            require(SportIdentCodes.isSICodeValid(directCode)) {
                "Control code is outside the supported SPORTident station range: $directCode"
            }
            return directCode
        }

        throw IllegalArgumentException("Control punch label was not found: $controlText")
    }

    private fun String.normalizedControlToken(): String =
        trim().lowercase().replace(Regex("\\s+"), " ")

    private fun parseOptionalElapsedSeconds(value: String, fieldName: String): Long? {
        val trimmedValue = value.trim()
        if (trimmedValue.isEmpty()) {
            return null
        }
        return parseRequiredElapsedSeconds(trimmedValue, fieldName)
    }

    private fun parseRequiredElapsedSeconds(value: String, fieldName: String): Long {
        val parts = value.trim().split(":")
        require(parts.size == 2 || parts.size == 3) {
            "$fieldName is invalid. Use mm:ss or hh:mm:ss."
        }
        val hours = if (parts.size == 3) {
            parts[0].toLongOrNull()
                ?: throw IllegalArgumentException("$fieldName hours are invalid.")
        } else {
            0
        }
        val minuteIndex = if (parts.size == 3) 1 else 0
        val secondIndex = if (parts.size == 3) 2 else 1
        val minutes = parts[minuteIndex].toLongOrNull()
            ?: throw IllegalArgumentException("$fieldName minutes are invalid.")
        val seconds = parts[secondIndex].toLongOrNull()
            ?: throw IllegalArgumentException("$fieldName seconds are invalid.")
        require(hours >= 0 && minutes in 0..59 && seconds in 0..59) {
            "$fieldName is invalid. Use mm:ss or hh:mm:ss."
        }
        return hours * 3_600 + minutes * 60 + seconds
    }

    private fun parseOptionalSiClockSeconds(value: String?, fieldName: String): Long? {
        val trimmedValue = value?.trim().orEmpty()
        if (trimmedValue.isEmpty()) {
            return null
        }
        val seconds = parseRequiredElapsedSeconds(trimmedValue, fieldName)
        require(seconds in 0 until SportIdentCodes.SECONDS_DAY) {
            "$fieldName is invalid. Use hh:mm:ss from 00:00:00 through 23:59:59."
        }
        return seconds
    }

    private fun Long.toDaySeconds(raceStartSeconds: Long?, fieldName: String): Long {
        val seconds = (raceStartSeconds ?: 0L) + this
        require(seconds >= 0) {
            "$fieldName cannot be negative."
        }
        return seconds
    }

    private fun buildManualPunches(
        raceId: String,
        resultId: String,
        siNumber: Int?,
        startSeconds: Long?,
        finishSeconds: Long?,
        controlCodes: List<Int>,
        controlStatuses: List<PunchStatus>?,
        punchIdFactory: (Int, SIRecordType) -> String
    ): List<EventAliasPunch> {
        val punches = mutableListOf<EventAliasPunch>()
        startSeconds?.let {
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.START),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.START,
                order = punches.size,
                punchStatus = PunchStatus.VALID
            )
        }
        controlCodes.forEachIndexed { index, code ->
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.CONTROL),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = code,
                siTimeSeconds = startSeconds ?: 0,
                punchType = SIRecordType.CONTROL,
                order = punches.size,
                punchStatus = controlStatuses?.getOrNull(index) ?: PunchStatus.UNKNOWN
            )
        }
        finishSeconds?.let {
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.FINISH),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.FINISH,
                order = punches.size,
                punchStatus = PunchStatus.VALID
            )
        }
        return punches
    }

    private fun manualPunch(
        id: String,
        raceId: String,
        resultId: String,
        siNumber: Int?,
        siCode: Int,
        siTimeSeconds: Long,
        punchType: SIRecordType,
        order: Int,
        punchStatus: PunchStatus
    ): EventAliasPunch =
        EventAliasPunch(
            punch = EventPunch(
                id = id,
                raceId = raceId,
                resultId = resultId,
                cardNumber = siNumber,
                siCode = siCode,
                siTimeSeconds = siTimeSeconds,
                originalSiTimeSeconds = siTimeSeconds,
                punchType = punchType,
                order = order,
                punchStatus = punchStatus,
                splitSeconds = 0
            ),
            alias = null
        )

    private fun List<EventAliasPunch>.withSplitSeconds(): List<EventAliasPunch> =
        mapIndexed { index, aliasPunch ->
            if (index == 0) {
                aliasPunch
            } else {
                aliasPunch.copy(
                    punch = aliasPunch.punch.copy(
                        splitSeconds = aliasPunch.punch.siTimeSeconds - this[index - 1].punch.siTimeSeconds
                    )
                )
            }
        }

    private fun buildDownloadedPunches(
        raceId: String,
        resultId: String,
        siNumber: Int,
        startSeconds: Long?,
        finishSeconds: Long?,
        controlPunches: List<org.openardf.radiooracle.shared.sportident.SportIdentCardPunch>,
        controlStatuses: List<PunchStatus>?,
        aliases: List<EventAlias>,
        punchIdFactory: (Int, SIRecordType) -> String
    ): List<EventAliasPunch> {
        val punches = mutableListOf<EventAliasPunch>()
        startSeconds?.let {
            punches += downloadedPunch(
                id = punchIdFactory(punches.size, SIRecordType.START),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.START,
                order = punches.size,
                punchStatus = PunchStatus.VALID,
                alias = null
            )
        }
        controlPunches.forEachIndexed { index, punch ->
            val siCode = punch.siCode
            punches += downloadedPunch(
                id = punchIdFactory(punches.size, SIRecordType.CONTROL),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = siCode,
                siTimeSeconds = punch.siTime.getSeconds(),
                punchType = SIRecordType.CONTROL,
                order = punches.size,
                punchStatus = controlStatuses?.getOrNull(index) ?: PunchStatus.UNKNOWN,
                alias = aliases.firstOrNull { it.siCode == siCode }
            )
        }
        finishSeconds?.let {
            punches += downloadedPunch(
                id = punchIdFactory(punches.size, SIRecordType.FINISH),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.FINISH,
                order = punches.size,
                punchStatus = PunchStatus.VALID,
                alias = null
            )
        }
        return punches.mapIndexed { index, aliasPunch ->
            if (index == 0) {
                aliasPunch
            } else {
                aliasPunch.copy(
                    punch = aliasPunch.punch.copy(
                        splitSeconds = aliasPunch.punch.siTimeSeconds - punches[index - 1].punch.siTimeSeconds
                    )
                )
            }
        }
    }

    private fun downloadedPunch(
        id: String,
        raceId: String,
        resultId: String,
        siNumber: Int,
        siCode: Int,
        siTimeSeconds: Long,
        punchType: SIRecordType,
        order: Int,
        punchStatus: PunchStatus,
        alias: EventAlias?
    ): EventAliasPunch =
        EventAliasPunch(
            punch = EventPunch(
                id = id,
                raceId = raceId,
                resultId = resultId,
                cardNumber = siNumber,
                siCode = siCode,
                siTimeSeconds = siTimeSeconds,
                originalSiTimeSeconds = siTimeSeconds,
                punchType = punchType,
                order = order,
                punchStatus = punchStatus,
                splitSeconds = 0
            ),
            alias = alias
        )

    private fun buildEditedPunches(
        raceId: String,
        resultId: String,
        siNumber: Int?,
        startSeconds: Long?,
        finishSeconds: Long?,
        controlPunches: List<EditedControlPunch>,
        controlStatuses: List<PunchStatus>?,
        aliases: List<EventAlias>,
        punchIdFactory: (Int, SIRecordType) -> String
    ): List<EventAliasPunch> {
        val punches = mutableListOf<EventAliasPunch>()
        startSeconds?.let {
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.START),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.START,
                order = punches.size,
                punchStatus = PunchStatus.VALID
            )
        }
        controlPunches.forEachIndexed { index, entry ->
            val siTimeSeconds = entry.siTimeSeconds ?: startSeconds ?: 0L
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.CONTROL),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = entry.siCode,
                siTimeSeconds = siTimeSeconds,
                punchType = SIRecordType.CONTROL,
                order = punches.size,
                punchStatus = controlStatuses?.getOrNull(index) ?: PunchStatus.UNKNOWN
            ).copy(alias = aliases.firstOrNull { it.siCode == entry.siCode })
        }
        finishSeconds?.let {
            punches += manualPunch(
                id = punchIdFactory(punches.size, SIRecordType.FINISH),
                raceId = raceId,
                resultId = resultId,
                siNumber = siNumber,
                siCode = 0,
                siTimeSeconds = it,
                punchType = SIRecordType.FINISH,
                order = punches.size,
                punchStatus = PunchStatus.VALID
            )
        }
        return punches.mapIndexed { index, aliasPunch ->
            if (index == 0) {
                aliasPunch
            } else {
                aliasPunch.copy(
                    punch = aliasPunch.punch.copy(
                        splitSeconds = aliasPunch.punch.siTimeSeconds - punches[index - 1].punch.siTimeSeconds
                    )
                )
            }
        }
    }

    private data class EditedControlPunch(
        val siCode: Int,
        val siTimeSeconds: Long?
    )

    private fun parseNonNegativeInt(value: String, label: String): Int {
        val trimmed = value.trim()
        require(trimmed.isNotEmpty()) {
            "$label is required."
        }
        val parsed = trimmed.toIntOrNull()
            ?: throw IllegalArgumentException("$label is invalid.")
        require(parsed >= 0) {
            "$label cannot be negative."
        }
        return parsed
    }

    private fun validatedCompetitorBasics(
        raceId: String,
        competitorId: String,
        firstName: String,
        lastName: String,
        startNumber: String,
        siNumber: String,
        existingCompetitors: List<EventCompetitorData>,
        existingCompetitorPosition: Int?
    ): EventCompetitor {
        val trimmedFirstName = firstName.trim()
        val trimmedLastName = lastName.trim()
        require(trimmedFirstName.isNotEmpty()) {
            "Competitor first name cannot be blank."
        }
        require(trimmedLastName.isNotEmpty()) {
            "Competitor last name cannot be blank."
        }

        val trimmedSiNumber = siNumber.trim()
        val siNumberValue = if (trimmedSiNumber.isEmpty()) {
            null
        } else {
            trimmedSiNumber.toIntOrNull()
                ?: throw IllegalArgumentException("SI number is invalid.")
        }
        require(siNumberValue == null || SportIdentCodes.isSINumberValid(siNumberValue)) {
            "SI number is outside the supported SPORTident card range."
        }
        require(
            siNumberValue == null || existingCompetitors.noneIndexed { index, data ->
                index != existingCompetitorPosition && data.competitorCategory.competitor.siNumber == siNumberValue
            }
        ) {
            "SI number must be unique."
        }

        return EventCompetitor(
            id = competitorId,
            raceId = raceId,
            categoryId = null,
            firstName = trimmedFirstName,
            lastName = trimmedLastName,
            club = "",
            index = "",
            isMan = true,
            birthYear = null,
            siNumber = siNumberValue,
            siRent = false,
            drawnStartTimeSeconds = null
        )
    }

    private fun drawCategoryCompetitors(
        competitors: List<EventCompetitor>,
        previousClub: String?,
        options: StartDrawOptions
    ): List<EventCompetitor> =
        when (options.clubHandling) {
            StartDrawClubHandling.IGNORE -> competitors.sortedWith(competitorStartDrawComparator(options, "category"))
            StartDrawClubHandling.AVOID_BACK_TO_BACK -> drawClubRotatedCategory(competitors, previousClub, options)
        }

    private fun selectStartSlotQueue(
        categoryQueues: List<CategoryStartQueue>,
        selectedQueues: List<CategoryStartQueue>,
        selectedCompetitors: List<EventCompetitor>,
        previousClub: String?,
        previousCategoryId: String?,
        preferredStartGroup: Int?,
        options: StartDrawOptions
    ): CategoryStartQueue? {
        // First remove queues that are incompatible with the current start slot:
        // duplicate category at the same time, or same first fox among categories
        // expected to have similar speed. If all queues conflict, the slot is
        // left partially filled and the next start time is attempted.
        val compatibleQueues = if (selectedQueues.isEmpty()) {
            categoryQueues
        } else {
            val selectedCategoryIds = selectedQueues.map { it.category.id }.toSet()
            categoryQueues
                .filterNot { it.category.id in selectedCategoryIds }
                .filterNot { it.hasFirstFoxSpeedConflict(selectedQueues) }
        }

        if (compatibleQueues.isEmpty()) {
            return null
        }

        /*
         * Championship preferred thirds are stronger than Radio-Oracle's normal
         * spacing best practices. A queue is preferred for this start slot when
         * it still has at least one competitor assigned to the current third, or
         * a competitor with no assigned third who may fill any blank. If the
         * remaining field makes the current third impossible, fall back so the
         * draw completes; the quality evaluator will mark the saved order red.
         */
        val startGroupSafe = compatibleQueues
            .filter { it.hasPreferredStartGroupCandidate(preferredStartGroup) }
            .takeIf { it.isNotEmpty() }
            ?: compatibleQueues

        // Category adjacency is a best practice, not a hard stop. Prefer any
        // category other than the one that ended the previous start time, but
        // fall back when only that category remains.
        val categorySafe = startGroupSafe
            .filterNot { it.category.id == previousCategoryId }
            .takeIf { it.isNotEmpty() }
            ?: startGroupSafe

        val clubSafe = if (options.clubHandling == StartDrawClubHandling.AVOID_BACK_TO_BACK) {
            val selectedClubs = selectedCompetitors.mapNotNull { it.clubKey() }.toSet()
            // Same-club starters at the same time are worse than a partially
            // filled time slot, so return null if every compatible queue would
            // duplicate a club already chosen for this slot.
            val clubSafeAfterSelectedClubs = categorySafe
                .filterNot { candidate ->
                    val candidateClub = candidate.competitorForStartSlot(
                        selectedCompetitors,
                        previousClub,
                        preferredStartGroup,
                        options
                    )?.clubKey()
                    candidateClub != null && candidateClub in selectedClubs
                }
                .takeIf { it.isNotEmpty() }
                ?: return null

            // Same-club adjacency across start times is avoidable only when at
            // least one otherwise compatible queue has a different club at its
            // head. Fall back when the field leaves no alternative.
            clubSafeAfterSelectedClubs
                .filterNot { candidate ->
                    val candidateClub = candidate.competitorForStartSlot(
                        selectedCompetitors,
                        previousClub,
                        preferredStartGroup,
                        options
                    )?.clubKey()
                    candidateClub != null && candidateClub == previousClub
                }
                .takeIf { it.isNotEmpty() }
                ?: clubSafeAfterSelectedClubs
        } else {
            categorySafe
        }
        return clubSafe.sortedWith(categoryStartQueueComparator(options, preferredStartGroup)).firstOrNull()
    }

    private fun CategoryStartQueue.hasFirstFoxSpeedConflict(selectedQueues: List<CategoryStartQueue>): Boolean =
        firstFox != null && speedGroup != null && selectedQueues.any { selected ->
            selected.firstFox == firstFox && selected.speedGroup == speedGroup
        }

    /**
     * Chooses the competitor to remove from an already-selected category queue.
     *
     * Most of the draw works at category-queue granularity, but club rules are
     * competitor-specific. Looking past the head of the queue preserves the
     * selected category while avoiding same-club adjacency when that category has
     * a later runner from a different club.
     */
    private fun CategoryStartQueue.competitorIndexForStartSlot(
        selectedCompetitors: List<EventCompetitor>,
        previousClub: String?,
        preferredStartGroup: Int?,
        options: StartDrawOptions
    ): Int {
        val startGroupIndexes = competitors.indices
            .filter { competitors[it].isAllowedInPreferredStartGroup(preferredStartGroup) }
            .takeIf { it.isNotEmpty() }
            ?: competitors.indices.toList()

        if (options.clubHandling == StartDrawClubHandling.IGNORE) {
            return startGroupIndexes.firstOrNull() ?: 0
        }
        val selectedClubs = selectedCompetitors.mapNotNull { it.clubKey() }.toSet()
        return startGroupIndexes.firstOrNull { index ->
            val competitor = competitors[index]
            val club = competitor.clubKey()
            club == null || (club !in selectedClubs && club != previousClub)
        } ?: startGroupIndexes.firstOrNull() ?: 0
    }

    private fun CategoryStartQueue.competitorForStartSlot(
        selectedCompetitors: List<EventCompetitor>,
        previousClub: String?,
        preferredStartGroup: Int?,
        options: StartDrawOptions
    ): EventCompetitor? =
        competitors.getOrNull(
            competitorIndexForStartSlot(selectedCompetitors, previousClub, preferredStartGroup, options)
        )

    private fun CategoryStartQueue.hasPreferredStartGroupCandidate(preferredStartGroup: Int?): Boolean =
        preferredStartGroup == null || competitors.any { it.isAllowedInPreferredStartGroup(preferredStartGroup) }

    private fun CategoryStartQueue.preferredStartGroupCandidateCount(preferredStartGroup: Int?): Int =
        if (preferredStartGroup == null) {
            competitors.size
        } else {
            competitors.count { it.isAllowedInPreferredStartGroup(preferredStartGroup) }
        }

    private fun drawClubRotatedCategory(
        competitors: List<EventCompetitor>,
        previousClub: String?,
        options: StartDrawOptions
    ): List<EventCompetitor> {
        // Within one category, competitors are grouped by club and the largest
        // club queues are drained first. This "largest first" rule is the
        // standard greedy strategy for avoiding adjacency in uneven groups: it
        // spreads the most constrained club before smaller clubs are exhausted.
        val clubQueues = competitors
            .groupBy { it.clubKey() ?: "competitor:${it.id}" }
            .values
            .map { clubCompetitors ->
                ClubStartQueue(
                    club = clubCompetitors.firstOrNull()?.clubKey(),
                    competitors = clubCompetitors
                        .sortedWith(competitorStartDrawComparator(options, "club:${clubCompetitors.firstOrNull()?.clubKey() ?: ""}"))
                        .toMutableList()
                )
            }
            .sortedWith(clubStartQueueComparator(options))
            .toMutableList()

        val drawn = mutableListOf<EventCompetitor>()
        var lastClub = previousClub
        while (clubQueues.isNotEmpty()) {
            val selectedQueue = clubQueues
                .filterNot { it.club != null && it.club == lastClub }
                .sortedWith(clubStartQueueComparator(options))
                .firstOrNull()
                ?: clubQueues.sortedWith(clubStartQueueComparator(options)).first()
            val competitor = selectedQueue.competitors.removeAt(0)
            drawn += competitor
            lastClub = selectedQueue.club
            if (selectedQueue.competitors.isEmpty()) {
                clubQueues.remove(selectedQueue)
            }
        }
        return drawn
    }

    /*
     * Comparator policy:
     * - Default seed: preserve predictable category/start-number order for users
     *   who do not request randomization.
     * - Non-default seed: keep the same high-level constraints, but use a stable
     *   seed hash to break otherwise equal or flexible choices.
     */
    private fun clubStartQueueComparator(options: StartDrawOptions): Comparator<ClubStartQueue> =
        if (!options.usesSeededRandomization()) {
            compareByDescending<ClubStartQueue> { it.competitors.size }
                .thenBy { it.club ?: "" }
                .thenBy { it.competitors.firstOrNull()?.startNumber ?: Int.MAX_VALUE }
        } else {
            compareByDescending<ClubStartQueue> { it.competitors.size }
                .thenBy { seededRank(options.seed, "club:${it.club ?: it.competitors.firstOrNull()?.id ?: ""}") }
                .thenBy { it.club ?: "" }
                .thenBy { it.competitors.firstOrNull()?.startNumber ?: Int.MAX_VALUE }
        }

    private data class ClubStartQueue(
        val club: String?,
        val competitors: MutableList<EventCompetitor>
    )

    private data class CompetitorStartGroupHistory(
        val competitorKey: String,
        val startGroup: Int
    )

    private data class CategoryStartQueue(
        val category: EventCategory,
        val firstFox: Int?,
        val speedGroup: StartDrawSpeedGroup?,
        val competitors: MutableList<EventCompetitor>
    )

    private enum class StartDrawSpeedGroup {
        FAST,
        SLOW
    }

    private fun categoryStartQueueComparator(
        options: StartDrawOptions,
        preferredStartGroup: Int?
    ): Comparator<CategoryStartQueue> =
        if (!options.usesSeededRandomization()) {
            compareBy<CategoryStartQueue> { it.category.order }
                .thenBy { it.category.name }
                .thenBy { it.competitors.firstOrNull()?.startNumber ?: Int.MAX_VALUE }
        } else if (preferredStartGroup != null) {
            /*
             * In start-third mode, total category size is too blunt as the
             * first seeded tiebreaker: it can make every valid randomized draw
             * start with the largest category even when smaller categories have
             * equally valid competitors for the current third. Rank first by
             * current-third pressure, then let the seed explore safe equals,
             * keeping total size as a later fallback to avoid starving large
             * queues when the current-third pressure is not equal.
             */
            compareByDescending<CategoryStartQueue> { it.preferredStartGroupCandidateCount(preferredStartGroup) }
                .thenBy { seededRank(options.seed, "category:${it.category.id}:${it.competitorsSeedScope()}") }
                .thenByDescending { it.competitors.size }
                .thenBy { it.category.order }
                .thenBy { it.category.name }
        } else {
            compareByDescending<CategoryStartQueue> { it.competitors.size }
                .thenBy { seededRank(options.seed, "category:${it.category.id}:${it.competitors.firstOrNull()?.id ?: ""}") }
                .thenBy { it.category.order }
                .thenBy { it.category.name }
        }

    private fun CategoryStartQueue.competitorsSeedScope(): String =
        competitors.joinToString(",") { it.id }

    private fun competitorStartDrawComparator(options: StartDrawOptions, scope: String): Comparator<EventCompetitor> =
        if (!options.usesSeededRandomization()) {
            compareBy<EventCompetitor> { it.startNumber ?: Int.MAX_VALUE }
                .thenBy { it.fullName() }
        } else {
            compareBy<EventCompetitor> { seededRank(options.seed, "$scope:${it.id}:${it.startNumber}:${it.fullName()}") }
                .thenBy { it.startNumber ?: Int.MAX_VALUE }
                .thenBy { it.fullName() }
        }

    private fun StartDrawOptions.usesSeededRandomization(): Boolean =
        seed != StartDrawOptions.DEFAULT_SEED

    private fun StartDrawOptions.preferredStartGroupForSlot(startSlotIndex: Int, totalStartSlots: Int): Int? =
        if (startGroupMode == StartDrawStartGroupMode.DISABLED || totalStartSlots <= 0) {
            null
        } else {
            ((startSlotIndex * 3) / totalStartSlots + 1).coerceIn(1, 3)
        }

    private fun EventCompetitor.isAllowedInPreferredStartGroup(startGroup: Int?): Boolean =
        startGroup == null || preferredStartGroup == null || preferredStartGroup == startGroup

    private fun ceilDiv(value: Int, divisor: Int): Int =
        if (value == 0) 0 else (value + divisor - 1) / divisor

    private fun startGroupHistoryFromStartRows(rows: List<CompetitorStartCsvImportRow>): List<CompetitorStartGroupHistory> {
        val scheduledRows = rows
            .mapNotNull { row ->
                val startSeconds = DurationFormatter.minuteStringToSeconds(row.startTimeText.trim())
                row.historyKey()?.let { competitorKey ->
                    row to startSeconds to competitorKey
                }
            }
        val startSlotIndexBySeconds = scheduledRows
            .map { it.first.second }
            .distinct()
            .sorted()
            .withIndex()
            .associate { it.value to it.index }
        val totalStartSlots = startSlotIndexBySeconds.size
        if (totalStartSlots == 0) {
            return emptyList()
        }

        return scheduledRows.map { rowWithKey ->
            val startSeconds = rowWithKey.first.second
            CompetitorStartGroupHistory(
                competitorKey = rowWithKey.second,
                startGroup = startGroupForSlotIndex(startSlotIndexBySeconds.getValue(startSeconds), totalStartSlots)
            )
        }
    }

    private fun balancedStartGroupAssignments(
        competitors: List<EventCompetitor>,
        historyByCompetitorKey: Map<String, Map<Int, Int>>,
        options: StartDrawOptions
    ): Map<String, Int> {
        val totalStartSlots = ceilDiv(competitors.size, options.startersPerStartTime)
        val capacityByStartGroup = (0 until totalStartSlots)
            .map { startGroupForSlotIndex(it, totalStartSlots) }
            .groupingBy { it }
            .eachCount()
            .mapValues { (_, slots) -> slots * options.startersPerStartTime }
        val assignedCountByStartGroup = mutableMapOf(1 to 0, 2 to 0, 3 to 0)
        val assignments = mutableMapOf<String, Int>()

        /*
         * Draw the most constrained people first. A person who already has two
         * starts in one third has fewer fair choices than a person with no
         * history, so assigning constrained competitors first reduces the need
         * for late fallbacks.
         */
        competitors
            .sortedWith(
                compareByDescending<EventCompetitor> { competitor ->
                    competitor.historyKey()?.let { historyByCompetitorKey[it]?.values?.maxOrNull() } ?: 0
                }
                    .thenByDescending { competitor ->
                        competitor.historyKey()?.let { historyByCompetitorKey[it]?.values?.sum() } ?: 0
                    }
                    .then(competitorStartDrawComparator(options, "balanced-start-groups"))
            )
            .forEach { competitor ->
                val history = competitor.historyKey()?.let { historyByCompetitorKey[it] }.orEmpty()
                val selectedStartGroup = (1..3)
                    .minWithOrNull(
                        compareBy<Int> { candidateStartGroup ->
                            balancedStartGroupCost(
                                candidateStartGroup = candidateStartGroup,
                                history = history,
                                assignedCountByStartGroup = assignedCountByStartGroup,
                                capacityByStartGroup = capacityByStartGroup
                            )
                        }
                            .thenBy { candidateStartGroup ->
                                if (options.usesSeededRandomization()) {
                                    seededRank(options.seed, "balanced:${competitor.id}:$candidateStartGroup")
                                } else {
                                    candidateStartGroup
                                }
                            }
                    )
                    ?: 1
                assignments[competitor.id] = selectedStartGroup
                assignedCountByStartGroup[selectedStartGroup] = assignedCountByStartGroup.getValue(selectedStartGroup) + 1
            }

        return assignments
    }

    private fun balancedStartGroupCost(
        candidateStartGroup: Int,
        history: Map<Int, Int>,
        assignedCountByStartGroup: Map<Int, Int>,
        capacityByStartGroup: Map<Int, Int>
    ): Int {
        val previousCountForGroup = history[candidateStartGroup] ?: 0
        val historyAfterAssignment = history + (candidateStartGroup to (previousCountForGroup + 1))
        val previousStarts = history.values.sum()
        val currentAssignments = assignedCountByStartGroup[candidateStartGroup] ?: 0
        val currentCapacity = capacityByStartGroup[candidateStartGroup] ?: 0

        /*
         * Cost order:
         * 1. Do not exceed physical capacity in the current race's third.
         * 2. Avoid assigning the same person to one third more than twice over
         *    the multi-day series.
         * 3. If this is likely the fourth event and the person has never had an
         *    early start, strongly prefer the first third now.
         * 4. Keep the current race balanced across thirds.
         * 5. Normalize desirability over the series: middle is best, late is
         *    second, early is least desirable.
         */
        val capacityPenalty = if (currentAssignments >= currentCapacity) 20_000 else 0
        val repeatPenalty = if (previousCountForGroup >= 2) 10_000 + previousCountForGroup * 500 else previousCountForGroup * 300
        val noEarlyStartPenalty = if (previousStarts >= 3 && (historyAfterAssignment[1] ?: 0) == 0) 4_000 else 0
        val balancePenalty = currentAssignments * 80
        val desirabilityPenalty = startGroupDesirability(candidateStartGroup) * 20 +
            ((historyAfterAssignment[2] ?: 0) + (historyAfterAssignment[3] ?: 0) - (historyAfterAssignment[1] ?: 0)).coerceAtLeast(0) * 30

        return capacityPenalty + repeatPenalty + noEarlyStartPenalty + balancePenalty + desirabilityPenalty
    }

    private fun startGroupForSlotIndex(startSlotIndex: Int, totalStartSlots: Int): Int =
        ((startSlotIndex * 3) / totalStartSlots + 1).coerceIn(1, 3)

    private fun startGroupDesirability(startGroup: Int): Int =
        when (startGroup) {
            2 -> 3
            3 -> 2
            else -> 1
        }

    private fun CompetitorStartCsvImportRow.historyKey(): String? =
        siNumber?.takeIf { it > 0 }?.let { "si:$it" }
            ?: bibNumber.trim().takeIf { it.isNotEmpty() }?.let { "bib:$it" }
            ?: ImportValidationRules.normalizedUniqueCallSign(callSign)?.let { "call:$it" }

    private fun EventCompetitor.historyKey(): String? =
        siNumber?.takeIf { it > 0 }?.let { "si:$it" }
            ?: bibNumber.trim().takeIf { it.isNotEmpty() }?.let { "bib:$it" }
            ?: ImportValidationRules.normalizedUniqueCallSign(callSign)?.let { "call:$it" }

    private fun String.isUniqueCompetitorCallSign(): Boolean =
        ImportValidationRules.normalizedUniqueCallSign(this) != null

    private fun normalizedCompetitorCallSign(callSign: String): String =
        callSign.trim().ifBlank { "SWL" }

    private fun seededRank(seed: String, value: String): Long {
        // FNV-1a followed by MurmurHash3-style finalization. Kotlin/Native/JVM
        // Random APIs are intentionally avoided here because the draw must be
        // reproducible across platforms and future runtime versions.
        var hash = 0xcbf29ce484222325UL
        val text = "$seed|$value"
        text.encodeToByteArray().forEach { byte ->
            hash = hash xor byte.toUByte().toULong()
            hash *= 0x100000001b3UL
        }
        var mixed = hash.toLong()
        mixed = (mixed xor (mixed ushr 30)) * -4658895280553007687L
        mixed = (mixed xor (mixed ushr 27)) * -7723592293110705685L
        return mixed xor (mixed ushr 31)
    }

    private fun EventCategory.startDrawSpeedGroup(): StartDrawSpeedGroup? {
        val ageClass = Regex("""\d+""").find(name)?.value?.toIntOrNull() ?: return null
        return when {
            ageClass <= 50 -> StartDrawSpeedGroup.FAST
            ageClass >= 60 -> StartDrawSpeedGroup.SLOW
            else -> null
        }
    }

    private fun EventCompetitor.clubKey(): String? =
        club.trim().takeIf { it.isNotEmpty() }
}
