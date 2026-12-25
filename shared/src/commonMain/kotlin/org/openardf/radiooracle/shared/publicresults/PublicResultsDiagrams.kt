/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.event.CourseControlResolver
import org.openardf.radiooracle.shared.event.EventControlCatalog
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.PrescribedCourseGeometry
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectPoint
import org.openardf.radiooracle.shared.event.ProtectedCourseObjectType

/** Only explicitly unlocked courses enter here. Links are relative to the event, including in series. */
internal class PublicResultsDiagrams(private val data: EventRaceData) {
    val files = mutableMapOf<String, ByteArray>()
    val courseFiles = mutableListOf<String>()

    fun attach(
        document: PublicResultsDocument, courses: List<PublicResultsCourse>,
        png: ((PublicResultsCourse, String) -> ByteArray)?
    ): PublicResultsDocument {
        if (courses.isEmpty()) return document
        // Map labels can be numeric or reflect a draft renumbering. Keep the original geometry
        // for route resolution and use the same field names as the split table for display.
        val foxNames = data.controls.filter { it.type == ControlPointType.CONTROL }
            .associate { it.id to EventControlCatalog.displayLabel(it) }
        val groups = courses.groupBy { it.courseInfo to it.prescribed }
        val categories = document.categories.toMutableList()
        for (group in groups.values) {
            val course = group.first()
            val title = group.map { it.categoryName }.distinct().joinToString(", ") + " course"
            val base = "course-graphics/course-" + PublicResultsSiteCatalog.safePathSegment(course.categoryId, "course")
            require("$base.svg" !in files) { "Course diagram names collide. Review category identifiers." }
            val info = course.courseInfo
            val svg = "$base.svg"
            val radio = categories.any { it.id == course.categoryId && it.format.radio }
            files[svg] = CourseDiagramSvg.render(title, info, course.prescribed,
                controlLabels = if (radio && course.prescribed == null) foxNames else emptyMap()).encodeToByteArray()
            // Keep the existing desktop analyzer download while both platforms display the same SVG.
            val print = png?.let { "$base.png".also { path -> files[path] = it(course, title) } }
            courseFiles += print ?: svg
            for (member in group) {
                val index = categories.indexOfFirst { it.id == member.categoryId }
                if (index < 0) continue
                val category = categories[index]
                categories[index] = category.copy(diagram = svg, printDiagram = print,
                    results = routes(member, index, category))
            }
        }
        return document.copy(categories = categories)
    }

    private fun routes(course: PublicResultsCourse, index: Int, category: PublicResultsDocument.Category): List<PublicResultsDocument.Row> {
        val info = course.courseInfo
        val start = info.courseObjects.firstOrNull { it.type == ProtectedCourseObjectType.START }
        val finish = info.courseObjects.lastOrNull { it.type == ProtectedCourseObjectType.FINISH }
        val codes = category.results.flatMap { row -> row.splits.mapNotNull { it.station } }.toSet()
        val locations = data.controls.filter { it.siCode in codes }.associate { control ->
            val point = CourseControlResolver.resolve(control, listOf(info)).location
            control.siCode to point?.let { ProtectedCourseObjectPoint(control.id, "", ProtectedCourseObjectType.CONTROL,
                it.latitude, it.longitude) }
        }
        return category.results.mapIndexed { number, row ->
            if (row.splits.none { locations[it.station] != null }) return@mapIndexed row
            val stops = buildList {
                add(start?.copy(label = "S"))
                row.splits.forEachIndexed { i, leg ->
                    // Never join across an unlocated, extra or ambiguous station or invent a finish.
                    add(if (leg.station == null) finish?.copy(label = "F") else locations[leg.station]?.copy(
                        label = if (category.format.ordered) (i + 1).toString() else leg.control))
                }
            }
            val route = "course-graphics/route-${index + 1}-${number + 1}.svg"
            val geometry = PrescribedCourseGeometry(stops)
            val title = if (category.format.radio) "Route order" else "Punch order"
            // Index the drawn legs only. Missing locations can remove legs on either side of the spectator.
            val fast = row.splits.filterIndexed { i, _ -> stops[i] != null && stops[i + 1] != null }
                .mapIndexedNotNull { i, leg -> i.takeIf { leg.loop == "Fast" || leg.loop == "Beacon" } }.toSet()
            files[route] = CourseDiagramSvg.render(title, info.copy(lengthMeters = null, climbMeters = null),
                geometry, fast).encodeToByteArray()
            row.copy(route = route)
        }
    }
}
