package org.openardf.radiooracle.shared.publicresults

import org.openardf.radiooracle.shared.event.*

data class PublicResultsCourse(val categoryId: String, val categoryName: String, val courseInfo: ProtectedCourseInfo,
                             val prescribed: PrescribedCourseGeometry? = null)

/** Required course coverage for an intentionally course-inclusive result export. */
object PublicResultsCourseSelection {
    fun resolve(race: EventRaceData, unlocked: Map<String, ProtectedCourseInfo>): List<PublicResultsCourse> {
        val categories = EventResultDetails.from(race)
            .mapNotNull { row -> row.categoryId?.let { it to row.categoryName } }.distinctBy { it.first }
        val selected = categories.associate { (id, name) ->
            id to requireNotNull(unlockedCourse(race, unlocked, id, name)) {
                "Course data for $name is missing or locked. Load the course or choose results-only publishing."
            }
        }
        // All public downloads and the web profile share the same route eligibility check.
        val resolved = race.resultCourses(ResolvedCourseProjection.courseInfos(race, selected))
        return categories.map { (id, name) ->
            val info = resolved.getValue(id)
            require(info.route.size >= 2 || info.controlPoints.size >= 2 || info.courseObjects.size >= 2) {
                "Course geometry for $name is incomplete. Repair the course or choose results-only publishing."
            }
            val category = (race.categories + race.courseMappings).firstOrNull { it.category.id == id }
            PublicResultsCourse(id, name, info, category?.let { PrescribedCourseGeometry.forCategory(race, it, info, publication = true) })
        }
    }

    /** Older Race Files can store geometry under a separate mapping with the same category name. */
    private fun unlockedCourse(
        race: EventRaceData, unlocked: Map<String, ProtectedCourseInfo>, id: String, name: String
    ): ProtectedCourseInfo? {
        unlocked[id]?.let { return it }
        val matches = (race.categories + race.courseMappings)
            .filter { StandardCategoryRules.categoryNamesEquivalent(it.category.name, name) }
            .mapNotNull { unlocked[it.category.id] }.distinct()
        require(matches.size <= 1) {
            "Multiple different stored courses match $name. Review its course mapping before exporting."
        }
        return matches.singleOrNull()
    }
}

/** Prefer the order bound to the geometry when both storage generations are present. */
fun ProtectedCourseInfo.withPublicationOrder(order: String?): ProtectedCourseInfo =
    if (idealOrder.isBlank() && !order.isNullOrBlank()) copy(idealOrder = order) else this
