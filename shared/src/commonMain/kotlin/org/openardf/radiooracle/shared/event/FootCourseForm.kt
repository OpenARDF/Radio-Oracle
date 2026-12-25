/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.time.DurationFormatter

/** Both native editors validate the same text against the existing CourseData assignments. */
data class FootCourseForm(
    val format: CourseFormat, val duration: String, val deduction: String, val interval: String,
    val values: String, val massStart: Boolean, val breakTiesByTime: Boolean
) {
    fun applyTo(category: EventCategory, assigned: Set<Int>): EventCategory {
        require(!format.radio) { "Select a foot course format." }
        if (format != CourseFormat.SCORE_O) return category.copy(format = format, scoreRules = null, scoreValues = emptyMap())
        require(assigned.isNotEmpty()) { "Import CourseData with numeric station codes first." }
        val points = mutableMapOf<Int, Int>()
        values.trim().split(Regex("""[\s,]+""")).forEach { entry ->
            val code = entry.substringBefore('=').toIntOrNull()
            val value = entry.substringAfter('=', "").toIntOrNull()
            require(code != null && code in assigned && value != null && value >= 0 && code !in points) {
                "Enter each assigned station once as code=points. Check '$entry'."
            }
            points[code] = value
        }
        require(points.keys == assigned) { "Missing values for ${(assigned - points.keys).sorted().joinToString()}." }
        require(points.values.sumOf { it.toLong() } <= Int.MAX_VALUE) { "The sum of the station values is too large." }
        val seconds = duration.trim().let { text ->
            require(text.matches(Regex("""[0-9]{1,4}(:[0-5][0-9])?"""))) { "Use minutes or minutes:seconds for the time limit." }
            DurationFormatter.minuteStringToSeconds(if (':' in text) text else "$text:00")
        }
        val rules = ScoreRules(seconds, deduction.trim().toIntOrNull() ?: -1, interval.trim().toLongOrNull() ?: 0,
            massStart, breakTiesByTime)
        return category.copy(format = format, scoreValues = points, scoreRules = rules)
    }

    companion object {
        val formats = CourseFormat.entries.filterNot { it.radio }

        fun from(category: EventCategory, assigned: Set<Int>, eventLimit: Long): FootCourseForm {
            val rules = category.scoreRules
            val values = assigned.sorted().joinToString(" ") { "$it=${category.scoreValues[it] ?: ""}" }
            return FootCourseForm(category.format ?: CourseFormat.FOOT_CLASSIC,
                DurationFormatter.secondsToFormattedString(rules?.limitSeconds ?: eventLimit, true),
                rules?.penalty?.toString().orEmpty(), (rules?.intervalSeconds ?: 60).toString(),
                values, rules?.massStart ?: false, rules?.breakTiesByTime ?: true)
        }
    }
}
