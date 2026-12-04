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

package org.openardf.radiooracle.shared.course

import org.openardf.radiooracle.shared.domain.ControlPointType
import org.openardf.radiooracle.shared.domain.RaceType
import org.openardf.radiooracle.shared.sportident.SportIdentCodes

/** Shared parser, formatter, and rule validator for category control-point sequences. */
object ControlPointRules {
    /** Course numbers belong to visits. The SI code continues to identify the same physical station. */
    fun prescribedVisitLabels(visits: List<ControlPointDefinition>): List<String> =
        visits.sortedBy { it.order }.mapIndexed { index, visit ->
            "${index + 1} (SI ${visit.siCode})" + if (visit.randomOrder) " (any order)" else ""
        }

    const val SPECTATOR_CONTROL_MARKER = '!'
    const val BEACON_CONTROL_MARKER = 'B'

    /** Parses a user-entered control string and validates it for the selected race type. */
    fun parseControlPoints(
        input: String,
        raceType: RaceType,
        tokenResolver: (String, Int) -> ControlPointDefinition? = { _, _ -> null }
    ): List<ControlPointDefinition> {
        if (input.isEmpty()) {
            return emptyList()
        }

        val controlPoints = parseVisits(input, raceType, tokenResolver)

        validateControlSequence(controlPoints, raceType)
        return controlPoints
    }

    /**
     * Parses prescribed Orienteering visits and neutral radio-orienteering assignments.
     *
     * Radio-orienteering assigned controls are normalized before validation so the
     * stored/displayed list does not imply a preferred visiting order: foxes sort
     * numerically, beacons sort last, and sprint spectators sort between slow and
     * fast fox groups.
     */
    fun parseAssignedControlPoints(
        input: String,
        raceType: RaceType,
        tokenResolver: (String, Int) -> ControlPointDefinition? = { _, _ -> null }
    ): List<ControlPointDefinition> {
        if (input.isEmpty()) {
            return emptyList()
        }

        val controlPoints = parseVisits(input, raceType, tokenResolver)
        if (raceType != RaceType.ORIENTEERING) validateAssignedControlSet(controlPoints)
        val normalizedControlPoints = normalizeAssignedControlPoints(controlPoints, raceType)

        validateControlSequence(normalizedControlPoints, raceType)
        return normalizedControlPoints
    }

    // A trailing * marks each member of an IOF any-order section in editable text and CSV.
    private fun parseVisits(input: String, raceType: RaceType,
                           resolver: (String, Int) -> ControlPointDefinition?): List<ControlPointDefinition> =
        tokenizeControlPoints(input).mapIndexed { index, raw ->
            val order = index + 1
            val anyOrder = raceType == RaceType.ORIENTEERING && raw.endsWith('*')
            val token = if (anyOrder) raw.dropLast(1) else raw
            (resolver(token, order) ?: parseControlPoint(order, token)).copy(randomOrder = anyOrder)
        }

    /** Returns Assigned Controls in neutral display order without changing the original definitions. */
    fun normalizeAssignedControlPoints(
        controlPoints: List<ControlPointDefinition>,
        raceType: RaceType
    ): List<ControlPointDefinition> =
        if (raceType == RaceType.ORIENTEERING) {
            controlPoints.sortedBy { it.order }
        } else {
            controlPoints.sortedWith(
                compareBy<ControlPointDefinition> { assignedControlSortGroup(it.siCode, it.type, raceType) }
                    .thenBy { it.siCode }
                    .thenBy { it.order }
            )
        }

    /** Sort group used by Assigned Controls displays and Race File public-control ordering. */
    fun assignedControlSortGroup(siCode: Int, type: ControlPointType, raceType: RaceType): Int =
        when (raceType) {
            RaceType.SPRINT -> when (type) {
                ControlPointType.CONTROL -> if (isSprintFastFox(siCode)) 2 else 0
                ControlPointType.SEPARATOR -> 1
                ControlPointType.BEACON -> 3
            }
            RaceType.CLASSIC,
            RaceType.SHORT,
            RaceType.FOXORING -> when (type) {
                ControlPointType.CONTROL -> 0
                ControlPointType.SEPARATOR -> 1
                ControlPointType.BEACON -> 2
            }
            RaceType.ORIENTEERING -> 0
        }

    /** Splits category course input on separators, preserving quoted labels that contain spaces. */
    fun tokenizeControlPoints(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        val hasExplicitDelimiter = input.any { it == ',' || it == ';' }

        fun flushToken() {
            current.toString().trim().takeIf { it.isNotEmpty() }?.let(tokens::add)
            current.clear()
        }

        input.forEach { char ->
            when {
                quote != null -> {
                    if (char == quote) {
                        quote = null
                    } else {
                        current.append(char)
                    }
                }
                char == '"' || char == '\'' -> quote = char
                char == ',' || char == ';' -> flushToken()
                char.isWhitespace() && !hasExplicitDelimiter -> flushToken()
                else -> current.append(char)
            }
        }
        flushToken()
        return tokens
    }

    /** Formats parsed control definitions back into the compact user-facing course string. */
    fun formatControlPoints(controlPoints: List<ControlPointDefinition>): String {
        return controlPoints.joinToString(" ") { controlPoint ->
            val marker = when (controlPoint.type) {
                ControlPointType.BEACON -> BEACON_CONTROL_MARKER.toString()
                ControlPointType.SEPARATOR -> SPECTATOR_CONTROL_MARKER.toString()
                ControlPointType.CONTROL -> ""
            }
            "${controlPoint.siCode}$marker" + if (controlPoint.randomOrder) "*" else ""
        }
    }

    /** Formats control display tokens, preserving positions for skipped tokens. */
    fun formatDisplayTokens(tokens: List<ControlPointDisplayToken>, useAlias: Boolean): String {
        val builder = StringBuilder()

        for ((index, token) in tokens.withIndex()) {
            if (token.include) {
                builder.append(
                    if (useAlias && token.aliasName != null) {
                        token.aliasName
                    } else {
                        token.siCode.toString()
                    }
                )
            }

            if (index < tokens.size - 1) {
                builder.append(" ")
            }
        }

        return builder.toString()
    }

    /** Formats display tokens for text fields that must be parseable when edited again. */
    fun formatEditableDisplayTokens(tokens: List<ControlPointDisplayToken>, useAlias: Boolean): String {
        val builder = StringBuilder()

        for ((index, token) in tokens.withIndex()) {
            if (token.include) {
                builder.append(
                    if (useAlias && token.aliasName != null) {
                        quoteTokenIfNeeded(token.aliasName)
                    } else {
                        token.siCode.toString()
                    }
                )
            }

            if (index < tokens.size - 1) {
                builder.append(" ")
            }
        }

        return builder.toString()
    }

    /** Formats only included display tokens with a trailing space after each included token. */
    fun formatIncludedDisplayTokensWithTrailingSpaces(
        tokens: List<ControlPointDisplayToken>,
        useAlias: Boolean
    ): String {
        val builder = StringBuilder()

        for (token in tokens) {
            if (token.include) {
                builder.append(
                    if (useAlias && token.aliasName != null) {
                        token.aliasName
                    } else {
                        token.siCode.toString()
                    }
                )
                builder.append(" ")
            }
        }

        return builder.toString()
    }

    private fun quoteTokenIfNeeded(token: String): String {
        val trimmedToken = token.trim()
        val needsQuoting = trimmedToken.any { it.isWhitespace() || it == ',' || it == ';' }
        if (!needsQuoting) {
            return trimmedToken
        }
        return when {
            '\'' !in trimmedToken -> "'$trimmedToken'"
            '"' !in trimmedToken -> "\"$trimmedToken\""
            else -> trimmedToken
        }
    }

    private fun isSprintFastFox(siCode: Int): Boolean =
        siCode >= 40

    private fun parseControlPoint(order: Int, token: String): ControlPointDefinition {
        val controlPointType =
            when (val lastCharacter = token.last()) {
                SPECTATOR_CONTROL_MARKER -> ControlPointType.SEPARATOR
                BEACON_CONTROL_MARKER -> ControlPointType.BEACON
                else -> if (lastCharacter.isDigit()) ControlPointType.CONTROL
                else throw ControlPointValidationException(
                    ControlPointValidationError.UNKNOWN_SPECIFIER,
                    token = lastCharacter.toString()
                )
            }

        val siCode =
            if (controlPointType == ControlPointType.CONTROL) {
                token.toIntOrNull()
            } else {
                token.dropLast(1).toIntOrNull()
            } ?: throw ControlPointValidationException(
                ControlPointValidationError.UNKNOWN_SPECIFIER,
                token = token
            )

        if (!SportIdentCodes.isSICodeValid(siCode)) {
            throw ControlPointValidationException(
                ControlPointValidationError.INVALID_RANGE,
                token = token
            )
        }

        return ControlPointDefinition(siCode, controlPointType, order)
    }

    private fun validateControlSequence(controlPoints: List<ControlPointDefinition>, raceType: RaceType) {
        when (raceType) {
            RaceType.ORIENTEERING -> validateOrienteeringControlSequence(controlPoints)
            RaceType.CLASSIC, RaceType.SHORT, RaceType.FOXORING -> validateClassicsControlSequence(controlPoints)
            RaceType.SPRINT -> validateSprintControlSequence(controlPoints)
        }
    }

    private fun validateAssignedControlSet(controlPoints: List<ControlPointDefinition>) {
        val previousControls = HashSet<Pair<Int, ControlPointType>>()
        for (controlPoint in controlPoints) {
            val key = controlPoint.siCode to controlPoint.type
            if (!previousControls.add(key)) {
                throw ControlPointValidationException(
                    ControlPointValidationError.ASSIGNED_DUPLICATE,
                    siCode = controlPoint.siCode
                )
            }
        }
    }

    private fun validateOrienteeringControlSequence(controlPoints: List<ControlPointDefinition>) {
        // Even two visits to the same station are distinct requirements in a prescribed course.
        if (controlPoints.any { it.type != ControlPointType.CONTROL }) {
            throw ControlPointValidationException(ControlPointValidationError.ORIENTEERING_SPECIAL)
        }
    }

    private fun validateClassicsControlSequence(controlPoints: List<ControlPointDefinition>) {
        if (controlPoints.isEmpty()) {
            return
        }

        val previousCodes = HashSet<Int>()
        for (i in controlPoints.indices) {
            val controlPoint = controlPoints[i]

            if (controlPoint.type == ControlPointType.SEPARATOR) {
                throw ControlPointValidationException(ControlPointValidationError.CLASSIC_SPECTATOR_NOT_ALLOWED)
            }

            if (previousCodes.contains(controlPoint.siCode)) {
                throw ControlPointValidationException(ControlPointValidationError.CLASSIC_DUPLICATE)
            }

            if (controlPoint.type == ControlPointType.BEACON && i != controlPoints.size - 1) {
                throw ControlPointValidationException(ControlPointValidationError.NON_LAST_BEACON)
            }
            previousCodes.add(controlPoint.siCode)
        }
    }

    private fun validateSprintControlSequence(controlPoints: List<ControlPointDefinition>) {
        if (controlPoints.isEmpty()) {
            return
        }

        val previousCodesInLap = HashSet<Int>()
        val previousCodesGlobal = HashSet<Int>()
        previousCodesInLap.add(controlPoints.first().siCode)
        previousCodesGlobal.add(controlPoints.first().siCode)

        for (i in 1..<controlPoints.size) {
            val controlPoint = controlPoints[i]
            val previousControlPoint = controlPoints[i - 1]
            val siCode = controlPoint.siCode

            if (siCode == previousControlPoint.siCode) {
                throw ControlPointValidationException(ControlPointValidationError.TWO_IN_ROW)
            }

            if (previousCodesInLap.contains(siCode)) {
                throw ControlPointValidationException(ControlPointValidationError.SPRINT_DUPLICATE)
            }

            when (controlPoint.type) {
                ControlPointType.CONTROL -> {
                    if (previousCodesGlobal.contains(siCode)) {
                        throw ControlPointValidationException(ControlPointValidationError.SPRINT_DUPLICATE)
                    }
                    previousCodesInLap.add(siCode)
                    previousCodesGlobal.add(siCode)
                }

                ControlPointType.SEPARATOR -> {
                    if (previousCodesGlobal.contains(siCode)) {
                        throw ControlPointValidationException(
                            ControlPointValidationError.SPRINT_SPECIAL_REUSES_CONTROL,
                            siCode = siCode
                        )
                    }
                    previousCodesInLap.clear()
                }

                ControlPointType.BEACON -> {
                    if (previousCodesGlobal.contains(siCode) || i != controlPoints.size - 1) {
                        throw ControlPointValidationException(ControlPointValidationError.NON_LAST_BEACON)
                    }
                }
            }
        }
    }
}

/** Display-ready control token that can use either a raw SI code or an alias name. */
data class ControlPointDisplayToken(
    val siCode: Int,
    val aliasName: String? = null,
    val include: Boolean = true
)

/** Structured control-point validation failure for callers that provide localized text. */
class ControlPointValidationException(
    val error: ControlPointValidationError,
    val token: String? = null,
    val siCode: Int? = null
) : IllegalArgumentException()

/** Machine-readable reasons why a control-point sequence can be invalid. */
enum class ControlPointValidationError {
    UNKNOWN_SPECIFIER,
    INVALID_RANGE,
    TWO_IN_ROW,
    ORIENTEERING_SPECIAL,
    CLASSIC_DUPLICATE,
    NON_LAST_BEACON,
    CLASSIC_SPECTATOR_NOT_ALLOWED,
    SPRINT_DUPLICATE,
    ASSIGNED_DUPLICATE,
    SPRINT_SPECIAL_REUSES_CONTROL
}
