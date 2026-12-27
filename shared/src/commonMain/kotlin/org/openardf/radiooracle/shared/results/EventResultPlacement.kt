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

package org.openardf.radiooracle.shared.results

import org.openardf.radiooracle.shared.event.EventCompetitorData
import org.openardf.radiooracle.shared.event.EventReadoutData
import org.openardf.radiooracle.shared.event.EventResult

/** Shared result ordering and place-assignment service. */
object EventResultPlacement {
    /** Sorts competitors by result ranking and assigns places to readouts. */
    fun sortByPlace(competitors: List<EventCompetitorData>, forAwards: Boolean = false): List<EventCompetitorData> {
        // A partial ResultList can start at seventh place. Preserve gaps and ties.
        if (competitors.any { it.readoutData?.result?.sourcePosition != null }) {
            val ordered = competitors.map { row -> row.readoutData?.result?.sourcePosition?.let { row.withResultPlace(it) } ?: row }
                .sortedBy { row -> row.readoutData?.result?.place?.takeIf { it > 0 } ?: Int.MAX_VALUE }
            if (!forAwards) return ordered
            // Re-number only the eligible subset, skipping places after a tie.
            var medal = 0
            return ordered.mapIndexed { index, row ->
                val rank = row.readoutData?.result?.place
                if (rank != ordered.getOrNull(index - 1)?.readoutData?.result?.place) medal = index + 1
                row.withResultPlace(medal)
            }
        }
        val sorted = competitors.sortedWith(::compareCompetitorData)
        var place = 0

        return sorted.mapIndexed { index, competitorData ->
            val current = competitorData.readoutData
            if (current == null) {
                competitorData
            } else {
                val previous = sorted.getOrNull(index - 1)?.readoutData
                place = if (previous != null &&
                    current.result.compareRanking(previous.result) == 0
                ) {
                    place
                } else {
                    index + 1
                }
                competitorData.withResultPlace(place)
            }
        }
    }

    /** Groups competitors by category id, then sorts and places each category independently. */
    fun groupByCategoryAndSortByPlace(
        competitors: List<EventCompetitorData>
    ): Map<String?, List<EventCompetitorData>> {
        return competitors
            .groupBy { it.competitionCategoryId() }
            .mapValues { (_, categoryCompetitors) -> sortByPlace(categoryCompetitors) }
    }

    /** Assigns places within each category while preserving the caller's competitor order. */
    fun assignPlacesByCategory(competitors: List<EventCompetitorData>): List<EventCompetitorData> {
        val placedByResultId = groupByCategoryAndSortByPlace(competitors)
            .values
            .flatten()
            .associateBy { it.readoutData?.result?.id }
        return competitors.map { competitorData ->
            competitorData.readoutData?.result?.id?.let { placedByResultId[it] } ?: competitorData
        }
    }

    private fun compareCompetitorData(first: EventCompetitorData, second: EventCompetitorData): Int {
        val firstReadout = first.readoutData
        val secondReadout = second.readoutData

        return when {
            firstReadout == null && secondReadout == null -> 0
            firstReadout == null -> 1
            secondReadout == null -> -1
            else -> firstReadout.result.compareRanking(secondReadout.result)
        }
    }

    private fun EventCompetitorData.competitionCategoryId(): String? =
        readoutData?.result?.categoryId ?: competitorCategory.category?.id ?: competitorCategory.competitor.categoryId

    private fun EventResult.compareRanking(other: EventResult): Int {
        return when {
            resultStatus != other.resultStatus -> resultStatus.compareTo(other.resultStatus)
            points != other.points -> other.points.compareTo(points)
            // Score-only ties share the place even if finish times differ.
            score?.breakTiesByTime == false && other.score?.breakTiesByTime == false -> 0
            else -> runTimeSeconds.compareTo(other.runTimeSeconds)
        }
    }

    private fun EventCompetitorData.withResultPlace(place: Int): EventCompetitorData {
        val readoutData = readoutData ?: return this
        return copy(readoutData = readoutData.withPlace(place))
    }

    private fun EventReadoutData.withPlace(place: Int): EventReadoutData =
        copy(result = result.copy(place = place))
}
