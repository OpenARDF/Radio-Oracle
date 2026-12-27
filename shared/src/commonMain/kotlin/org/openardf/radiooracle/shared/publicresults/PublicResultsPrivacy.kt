/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.files.IofXmlImports
import org.openardf.radiooracle.shared.files.SplitResultPdfExports

/** Only the public site uses this projection. Never mutate the organizer's file or live feed. */
internal object PublicResultsPrivacy {
    // Both clients use "SI <number>" for a missing practice given name. A card
    // reassignment can leave the old number in that name even after the SI fields change.
    private val practiceCardName = Regex("SI [0-9]+")

    // Check the actual upload, including preserved files and Pages configuration. A binary
    // file may contain ASCII credentials even when its surrounding bytes aren't valid UTF-8.
    fun requireSafeUpload(site: CloudflarePagesSite, request: CloudflarePagesPublishRequest) {
        val privateValues = listOf(request.apiToken, request.accountId, CloudflareSettingsTransfer.QR_PREFIX)
            .filter(String::isNotEmpty)
        fun checkText(text: String) {
            require(privateValues.none { it in text }) {
                "Cloudflare settings were found in the public site. Remove them before publishing."
            }
        }
        site.assets.forEach { asset ->
            checkText(asset.relativePath)
            val name = asset.relativePath.substringAfterLast('/')
            val structured = name.endsWith(".json") || name.endsWith(".xml")
            val text = asset.content.toString(if (structured) Charsets.UTF_8 else Charsets.ISO_8859_1)
            checkText(text)
            require(safeReport(name, text)) {
                "A results file failed the privacy check. Regenerate or sanitize the archive before publishing."
            }
        }
        listOfNotNull(site.headersFile, site.redirectsFile).forEach { checkText(it.toString(Charsets.ISO_8859_1)) }
    }

    // Previous versions wrote organizer exports to public directories. Reject those known
    // layouts rather than silently editing the operator's archived standings during upload.
    private val cardColumn = Regex("""(^|[,;])"?(SI|Person ID)"?([,;]|$)""")
    private val embeddedCardName = Regex("""\bSI [0-9]+\b""")
    private val personNames = setOf("competitor", "firstname", "competitorname")
    private val privateKeys = setOf(
        "sinumber", "sirent", "cardnumber", "controlcard", "cardname", "competitorindex", "competitorid",
        "personid", "birthyear", "birthdate", "email", "cellphone", "callsign", "registrationlink",
        "apikey", "apitoken", "accountid"
    )

    // A station can legitimately be named "SI 31". Check decoded names in results and
    // nested award winners without treating the same text in a course label as a card.
    private fun containsPrivateData(value: JsonElement): Boolean = when (value) {
        is JsonArray -> value.any(::containsPrivateData)
        is JsonObject -> value.any { (key, child) ->
            val field = key.replace("_", "").lowercase()
            field in privateKeys || (field in personNames && child is JsonPrimitive &&
                embeddedCardName.containsMatchIn(child.content)) || containsPrivateData(child)
        }
        else -> false
    }

    private fun safeReport(name: String, text: String): Boolean {
        return when (name) {
            "final-results.json", "live-results.json", "public-results.json", "series-results.json" -> runCatching {
                val root = json.parseToJsonElement(text)
                if (containsPrivateData(root)) return@runCatching false
                if (name == "public-results.json" || name == "series-results.json") return@runCatching true
                val rows = (if (root is JsonObject) root["competitors"] else root) as? JsonArray
                rows != null && rows.all { it is JsonObject && it["result"] is JsonObject } &&
                    root == selectPublicFields(root)
            }.getOrDefault(false)
            "iof-result-list.xml" -> runCatching { !IofXmlImports.resultListHasPrivateFields(text) }.getOrDefault(false)
            "printable-results.html" -> "<th>Person ID</th>" !in text && "<th>SI</th>" !in text
            "split-results.csv" -> !cardColumn.containsMatchIn(text.lineSequence().first())
            "split-results.pdf" -> !SplitResultPdfExports.hasPersonalColumn(text)
            else -> true
        }
    }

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
