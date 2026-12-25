/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.openardf.radiooracle.shared.event.EventRaceData

/** Only the public site uses this projection. Never mutate the organizer's file or live feed. */
internal object PublicResultsPrivacy {
    // Both clients use "SI <number>" for a missing practice given name. A card
    // reassignment can leave the old number in that name even after the SI fields change.
    private val practiceCardName = Regex("SI [0-9]+")

    fun publishedRows(source: EventRaceData): EventRaceData {
        val rows = source.competitorData.mapNotNull { row ->
            val readout = row.readoutData ?: return@mapNotNull null
            val entry = row.competitorCategory
            // Both the registration and the readout can supply a card number. Keep internal
            // keys and eligibility only for the placement, route and award computations.
            val competitor = entry.competitor.copy(
                firstName = entry.competitor.firstName.let { if (practiceCardName.matches(it)) "Anonymous" else it },
                index = "", birthYear = null, siNumber = null, siRent = false,
                callSign = "", email = "", cellPhone = "", registrationLink = null,
                preferredStartGroup = null, corridor = "", drawnStartTimeSeconds = null
            )
            row.copy(
                competitorCategory = entry.copy(competitor = competitor),
                readoutData = readout.copy(
                    result = readout.result.copy(siNumber = null, cardName = null),
                    punches = readout.punches.map { it.copy(punch = it.punch.copy(cardNumber = null)) }
                )
            )
        }
        val byCategory = rows.map { it.competitorCategory.competitor }.distinctBy { it.id }.groupBy { it.categoryId }
        return source.copy(
            race = source.race.copy(apiKey = ""),
            competitorData = rows, unmatchedReadoutData = emptyList(),
            categories = source.categories.map { it.copy(competitors = byCategory[it.category.id].orEmpty()) },
            courseMappings = source.courseMappings.map { it.copy(competitors = emptyList()) },
            startDrawSettings = null, courseDraft = null
        )
    }

    // The legacy download formats require fields such as si_number and personal award IDs
    // even for an empty value. Restrict all levels, including nested winners, to public keys.
    private val downloadFields = setOf(
        "publication_notice", "categories", "category_name", "category_length", "category_climb",
        "category_control_points", "si_code", "control_type", "random_order", "aliases", "alias_si_code", "alias_name",
        "competitors", "first_name", "last_name", "competitor_club", "competitor_category", "bib_number", "result",
        "run_time", "place", "punch_count", "result_status", "punches", "code", "punch_status", "split_time",
        "awards", "usa_awards", "region2_awards", "winners", "award_label", "medal", "award_place",
        "overall_place", "competitor_name", "club", "status", "points"
    )
    private val json = Json { prettyPrint = true }

    fun downloadJson(export: String): String = json.encodeToString(selectPublicFields(json.parseToJsonElement(export)))

    private fun selectPublicFields(value: JsonElement): JsonElement = when (value) {
        is JsonArray -> JsonArray(value.map(::selectPublicFields))
        is JsonObject -> JsonObject(value.filterKeys(downloadFields::contains).mapValues { selectPublicFields(it.value) })
        else -> value
    }
}
