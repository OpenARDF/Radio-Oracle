/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.files.svg
import org.openardf.radiooracle.shared.event.CourseElevationProfile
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
        val categories = document.categories.toMutableList()
        val formats = categories.associate { it.id to it.format }
        // A foot visit and a Sprint fox can both be labeled "1" while the route and
        // legend have different meanings. Share overviews only within the same format.
        val groups = courses.groupBy { Triple(it.courseInfo, it.prescribed, formats[it.categoryId]) }
        for (group in groups.values) {
            val course = group.first()
            val title = group.map { it.categoryName }.distinct().joinToString(", ") + " course"
            val base = "course-graphics/course-" + PublicResultsSiteCatalog.safePathSegment(course.categoryId, "course")
            require("$base.svg" !in files) { "Course diagram names collide. Review category identifiers." }
            val info = course.courseInfo
            val svg = "$base.svg"
            val format = formats[course.categoryId]
            val labels = if (course.prescribed == null && format?.radio == true)
                data.controls.filter { it.type == ControlPointType.CONTROL }
                    .associate { it.id to EventControlCatalog.resultLabel(it, format.family) }
            else emptyMap()
            val legend = when {
                course.prescribed?.estimated == true -> "Estimated ideal route"
                format?.radio == true -> "Ideal route"
                else -> "Route"
            }
            val fast = course.prescribed?.fastLegs.orEmpty()
            files[svg] = CourseDiagramSvg.render(title, info, course.prescribed, fast, labels, legend).encodeToByteArray()
            // Keep the existing desktop analyzer download while both platforms display the same SVG.
            val printTitle = if (course.prescribed?.estimated == true) "$title · $legend" else title
            val print = png?.let { "$base.png".also { path -> files[path] = it(course, printTitle) } }
            courseFiles += print ?: svg
            val elevation = CourseElevationProfile.from(info)?.let { profile ->
                require("$base-elevation.svg" !in files) { "Course diagram names collide. Review category identifiers." }
                "$base-elevation.svg".also { path -> files[path] = profile.svg().encodeToByteArray() }
            }
            for (member in group) {
                val index = categories.indexOfFirst { it.id == member.categoryId }
                if (index < 0) continue
                val category = categories[index]
                categories[index] = category.copy(diagram = svg, printDiagram = print, elevationProfile = elevation,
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
            val geometry = PrescribedCourseGeometry(stops).withCourseBends(info)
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
