/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.event

import kotlinx.serialization.Serializable
import org.openardf.radiooracle.shared.domain.RaceType

/** Explicit format for a course in a mixed event. Old categories inherit the race family. */
@Serializable
enum class CourseFormat(val title: String, val family: RaceType) {
    FOOT_CLASSIC("Orienteering Classic", RaceType.ORIENTEERING),
    FOOT_SPRINT("Orienteering Sprint", RaceType.ORIENTEERING),
    SCORE_O("Orienteering Score-O", RaceType.ORIENTEERING),
    RADIO_CLASSIC("Radio-O Classic", RaceType.CLASSIC),
    RADIO_SPRINT("Radio-O Sprint", RaceType.SPRINT),
    FOXORING("Radio-O Foxoring", RaceType.FOXORING),
    SHORT("Radio-O Short", RaceType.SHORT);

    val ordered get() = this == FOOT_CLASSIC || this == FOOT_SPRINT
    val radio get() = family != RaceType.ORIENTEERING

    companion object {
        // Only use the name within a known foot event. Radio Sprint always keeps its own rules.
        fun suggested(type: RaceType, name: String): CourseFormat? =
            if (type == RaceType.ORIENTEERING && Regex("""(?i)\bsprint\b""").containsMatchIn(name)) FOOT_SPRINT else null

        // SI-Droid also puts <Score> on radio controls. Require both free order and an
        // unambiguous radio name before interpreting those values as a fox count.
        fun mixedRadio(name: String): CourseFormat? {
            if (Regex("""(?i)\bscoreo?\b""").containsMatchIn(name) ||
                !Regex("""(?i)\b(radio|ardf|foxoring|80m|2m)\b""").containsMatchIn(name)) return null
            return when {
                Regex("""(?i)\bfoxoring\b""").containsMatchIn(name) -> FOXORING
                Regex("""(?i)\bsprint\b""").containsMatchIn(name) -> RADIO_SPRINT
                else -> RADIO_CLASSIC
            }
        }

        fun default(type: RaceType) = entries.first { it.family == type }
    }
}

/** A missing field is different from zero. A published net already includes any deduction. */
@Serializable
data class ScoreBreakdown(val gross: Int? = null, val penalty: Int? = null, val net: Int? = null, val breakTiesByTime: Boolean = true) {
    fun display(): String = listOfNotNull(net?.let { "Net $it" }, gross?.let { "Points $it" },
        penalty?.let { "Penalty $it" }).joinToString(" · ").ifEmpty { "–" }
}

/** Each started overtime interval incurs one deduction. A zero rate disables deductions. */
@Serializable
data class ScoreRules(
    val limitSeconds: Long, val penalty: Int, val intervalSeconds: Long = 60,
    val massStart: Boolean = false, val breakTiesByTime: Boolean = true
) {
    init {
        require(limitSeconds > 0 && intervalSeconds > 0 && penalty >= 0) {
            "Use a positive duration and penalty interval, and a nonnegative deduction."
        }
    }
}
