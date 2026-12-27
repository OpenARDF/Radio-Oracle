/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.Serializable
import org.openardf.radiooracle.shared.event.EventAwardCategoryDetails
import org.openardf.radiooracle.shared.event.EventAwardDetails
import org.openardf.radiooracle.shared.event.EventAwardWinnerDetails
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.CourseFormat
import org.openardf.radiooracle.shared.event.ScoreBreakdown
import org.openardf.radiooracle.shared.files.SplitResultReport

/**
 * The event page and IOF XML Results both consume this publication. Keep the plugin's
 * string-valued places, points and split times, including blanks and tied places.
 * This explicit list also keeps internal result keys and card numbers out of the page.
 */
@Serializable
data class PublicResultsDocument(
    val event: Event,
    val generatedAt: String,
    val resultCount: Int,
    val publicationNotice: String,
    val awards: Awards,
    val categories: List<Category>
) {
    @Serializable
    data class Event(val name: String, val start: String, val format: String, val level: String)

    @Serializable
    data class Category(val id: String, val name: String, val results: List<Row>, val heading: String? = null,
        val format: CourseFormat, val ideal: String? = null, val course: String? = null,
        val diagram: String? = null, val printDiagram: String? = null,
        val elevationProfile: String? = null)

    @Serializable
    data class Row(
        val place: String, val bib: String, val competitor: String, val club: String,
        val status: String, val points: String, val runtime: String, val punches: String,
        val splits: List<Split>,
        val estimatedEffectiveRouteLengthMeters: Int? = null,
        val analysisIdealEffectiveLengthMeters: Int? = null,
        val routeLengthText: String? = null,
        val behind: String? = null, val score: ScoreBreakdown? = null, val route: String? = null
    )

    @Serializable
    data class Split(
        val from: String, val control: String, val status: String,
        val legTime: String, val cumulativeTime: String, val legPlace: String,
        val legKey: Int? = null, val station: Int? = null, val loop: String? = null
    )

    @Serializable
    data class Awards(val usaAwards: List<AwardGroup>, val region2Awards: List<AwardGroup>)

    @Serializable
    data class AwardGroup(val id: String, val name: String, val winners: List<Winner>)

    @Serializable
    data class Winner(
        val awardLevel: String, val awardPlace: String, val overallPlace: String, val competitor: String,
        val club: String, val points: String, val runtime: String, val medal: String? = null
    )

    companion object {
        internal fun from(data: EventRaceData, at: String, report: SplitResultReport, awards: EventAwardDetails): PublicResultsDocument {
            val race = data.race
            val standings = PublicResultsStandings(data)
            val categories = report.categories.map(standings::category)
            return PublicResultsDocument(
                Event(race.name, race.startDateTimeIso, race.raceType.name, race.raceLevel.name),
                at, categories.sumOf { it.results.size },
                report.publicationNotice.orEmpty().takeIf { categories.isNotEmpty() }.orEmpty(),
                Awards(awards.groups(EventAwardCategoryDetails::usaAwards), awards.groups(EventAwardCategoryDetails::region2Awards)),
                categories
            )
        }

        private fun EventAwardDetails.groups(
            select: (EventAwardCategoryDetails) -> List<EventAwardWinnerDetails>
        ) = categories.mapNotNull { group ->
            val winners = select(group).map {
                Winner(it.awardLevel, it.awardPlace.toString(), it.overallPlace?.toString().orEmpty(),
                    it.competitorName, it.club, it.pointsText, it.runTimeText, it.medal)
            }
            if (winners.isEmpty()) null else AwardGroup(group.categoryId.orEmpty(), group.categoryName, winners)
        }
    }
}
