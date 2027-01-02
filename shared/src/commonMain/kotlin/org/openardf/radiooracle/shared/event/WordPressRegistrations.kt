// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import org.openardf.radiooracle.shared.domain.RaceType

@Serializable
data class RegistrationEvent(val id: String, val name: String)

@Serializable
data class RegistrationSummary(
    val orders: Int, val entries: Int, val participants: Int, val races: Map<String, Int>,
    @SerialName("radio_competitors") val radio: Int,
    @SerialName("foot_competitors") val foot: Int,
    @SerialName("missing_si") val missingSi: Int,
    val review: Int
)

@Serializable
data class RegistrationSelection(
    val race: String, val format: String, val course: String, val category: String,
    val warning: String, val minutes: Int? = null
) {
    // Names like Sprint are ambiguous. A warning holds only this selection for review.
    val raceType: RaceType?
        get() = if (warning.isNotBlank()) null else when (format) {
            "foot" -> RaceType.ORIENTEERING
            "radio_classic" -> RaceType.CLASSIC
            "radio_short" -> RaceType.SHORT
            "radio_sprint" -> RaceType.SPRINT
            "radio_foxoring" -> RaceType.FOXORING
            else -> null
        }
}

@Serializable
data class RegistrationEntry(
    @SerialName("registration_id") val id: String,
    val revision: String,
    @SerialName("order_ref") val order: String,
    val quantity: Int,
    @SerialName("payment_state") val payment: String,
    val name: String,
    @SerialName("first_name") val first: String,
    @SerialName("last_name") val last: String,
    val club: String,
    @SerialName("si_number") val si: String,
    @SerialName("si_rent") val siRent: Boolean,
    @SerialName("receiver_rent") val receiverRent: Boolean,
    val selections: List<RegistrationSelection>,
    val issues: List<String>
)

@Serializable
data class RegistrationRoster(
    @SerialName("api_version") val version: Int,
    val event: RegistrationEvent,
    val complete: Boolean,
    @SerialName("snapshot_id") val snapshotId: String,
    @SerialName("retrieved_at") val retrievedAt: String,
    @SerialName("record_count") val count: Int,
    @SerialName("payment_counts") val payments: Map<String, Int>,
    @SerialName("unobserved_fields") val unobserved: List<String>,
    val summary: RegistrationSummary,
    val entries: List<RegistrationEntry>,
    // Indefinite member grants omit the deadline.
    @SerialName("access_expires_at") val accessExpiresAt: Long? = null
)

object WordPressRegistrations {
    private val json = Json { ignoreUnknownKeys = true }

    // Both levels allow registration import. The catalog reports the current
    // permission on every request, independently of when the device was paired.
    @Serializable
    enum class AccessLevel {
        @SerialName("registration") REGISTRATION,
        @SerialName("organizer") ORGANIZER
    }

    @Serializable
    data class Listing(
        @SerialName("api_version") val version: Int,
        val events: List<RegistrationEvent>,
        @SerialName("access_level") val accessLevel: AccessLevel
    ) {
        // A linked race narrows the catalog. Neither a later response nor a link
        // can broaden an existing selection or invent an event for this account.
        fun choices(pinned: String?, linked: Set<String> = emptySet()): List<RegistrationEvent> =
            events.filter { (pinned == null || it.id == pinned) && (linked.isEmpty() || it.id in linked) }
    }

    private val footFormats = setOf("foot", "foot_sprint", "score", "memory")
    private val knownFormats = footFormats + setOf("radio_classic", "radio_short", "radio_sprint", "radio_foxoring", "radio", "other")
    private val eventId = Regex("[a-z0-9-]+")
    private fun RegistrationEvent.valid() = id.matches(eventId) && name.isNotBlank()

    // Validate the entire catalog before offering any selection. Duplicate IDs
    // would make it impossible to pin one event safely across refreshes.
    fun catalog(text: String): Listing {
        val listing = json.decodeFromString<Listing>(text)
        require(listing.version == 1 && listing.events.isNotEmpty() && listing.events.all { it.valid() })
        require(listing.events.distinctBy { it.id }.size == listing.events.size)
        return listing
    }

    fun event(text: String): RegistrationEvent = catalog(text).events.single()

    // Even an empty roster is not an organizer response. Keep parser errors containing
    // fragments of personal information out of exception reports and diagnostics.
    fun organizer(text: String, expectedId: String): OrganizerSnapshot = try {
        val body = json.parseToJsonElement(text).jsonObject
        require(body.keys.none { it in setOf("summary", "payment_counts", "unobserved_fields") })
        val snapshot = json.decodeFromJsonElement<OrganizerSnapshot>(body)
        with(snapshot) {
            require(version == 1 && complete && event.valid() && event.id == expectedId)
            require(accessExpiresAt == null || accessExpiresAt in 1..Long.MAX_VALUE / 1000)
            require(snapshotId.isNotBlank() && count == entries.size && entries.distinctBy { it.id }.size == count)
            require(entries.all { it.id.isNotBlank() && it.revision.isNotBlank() && it.order.isNotBlank() })
            Instant.parse(retrievedAt)
        }
        snapshot
    } catch (_: Exception) {
        throw IllegalArgumentException("A complete Organizer Check-in response for this event is required.")
    }

    // The registrations response is authoritative. A second summary request could see newer orders.
    fun roster(text: String, expectedId: String): RegistrationRoster {
        val body = json.parseToJsonElement(text).jsonObject
        require(body["entries"]?.jsonArray?.none { "organizer" in it.jsonObject } == true)
        return validate(json.decodeFromJsonElement<RegistrationRoster>(body), expectedId)
    }

    fun validate(roster: RegistrationRoster, expectedId: String): RegistrationRoster {
        with(roster) {
            require(version == 1 && event.valid() && event.id == expectedId && complete)
            require(accessExpiresAt == null || accessExpiresAt in 1..Long.MAX_VALUE / 1000)
            require(snapshotId.isNotBlank() && retrievedAt.isNotBlank() && count == entries.size)
            require(entries.distinctBy { it.id }.size == count)
            val orders = mutableMapOf<String, String>()
            val formats = mutableMapOf<String, String>()
            val totals = summary.races.mapValues { 0 }.toMutableMap()
            for (entry in entries) {
                require(entry.id.isNotBlank() && entry.revision.isNotBlank() && entry.order.isNotBlank())
                require(entry.quantity > 0 && entry.payment.isNotBlank())
                require(orders.getOrPut(entry.order) { entry.payment } == entry.payment)
                require(entry.selections.distinctBy { it.race }.size == entry.selections.size)
                for (choice in entry.selections) {
                    require(choice.race.isNotBlank() && choice.format.isNotBlank() && choice.race in totals)
                    require(formats.getOrPut(choice.race) { choice.format } == choice.format)
                    if (entry.quantity == 1 && entry.name.isNotBlank()) {
                        totals[choice.race] = totals.getValue(choice.race) + 1
                    }
                }
            }
            require(totals == summary.races && orders.size == summary.orders)
            require(payments == orders.values.groupingBy { it }.eachCount())
            require(entries.sumOf { it.quantity.toLong() } == summary.entries.toLong())
            val people = entries.filter { it.quantity == 1 && it.name.isNotBlank() }
            require(people.size == summary.participants)
            require(summary.review == entries.count { it.issues.isNotEmpty() })
            require(summary.missingSi == entries.count { !it.siRent && it.si.isBlank() })
            // v1 counts each discipline once per participant, even for several radio races.
            // A future format has unknown discipline semantics. Keep it visible for review.
            require(summary.foot in 0..people.size && summary.radio in 0..people.size)
            if (formats.values.all { it in knownFormats }) {
                require(summary.radio == people.count { entry -> entry.selections.any { it.format.startsWith("radio") } })
                require(summary.foot == people.count { entry -> entry.selections.any { it.format in footFormats } })
            }
        }
        return roster
    }
}
