package org.openardf.radiooracle.shared.files

/** Selected course details and the exact XML assembled from them. Station codes are shared by both views. */
data class LiveloxCoursePreview(
    val xml: String,
    val format: LiveloxCourseDataFormat,
    val stations: List<LiveloxStation>,
    val classes: List<LiveloxClass>
) {
    /** Direct-upload limits observed in the Livelox replay trial. Local IOF export can still preserve the full design. */
    fun directUploadIssues(): List<String> = buildList {
        when (format) {
            LiveloxCourseDataFormat.FULL_COURSES -> {
                // Only a contiguous group with multiple visits offers an alternate legal order.
                val anyOrderClasses = classes.filter { course ->
                    course.visits.zipWithNext().any { (first, second) -> first.anyOrder && second.anyOrder }
                }
                if (anyOrderClasses.isNotEmpty()) {
                    add("Livelox can show fixed splits for any-order courses in ${anyOrderClasses.joinToString { it.name }}. " +
                        "Choose Controls only for GPS replay.")
                }
                val repeatClasses = classes.filter { course ->
                    course.visits.distinctBy { it.code }.size != course.visits.size
                }
                if (repeatClasses.isNotEmpty()) {
                    add("Livelox can miss required repeat visits in ${repeatClasses.joinToString { it.name }}. " +
                        "Choose Controls only for GPS replay.")
                }
            }
            LiveloxCourseDataFormat.CONTROLS_ONLY -> {
                // Without class/course assignments Livelox sees the union of the selected stations.
                val stationSets = classes.map { course -> course.visits.map { it.code }.toSet() }
                if (stationSets.distinct().size > 1) {
                    add("Controls only would show the same stations for classes with different assignments. " +
                        "Select one class or classes with the same stations.")
                }
            }
        }
    }
}

data class LiveloxStation(val code: String, val label: String, val latitude: Double, val longitude: Double)
data class LiveloxClass(val name: String, val visits: List<LiveloxVisit>)
data class LiveloxVisit(val code: String, val label: String, val anyOrder: Boolean)
