// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The private view has no reference from EventProjectFile or any result/export model.
@Serializable
data class OrganizerDetails(
    val email: String = "", @SerialName("cell_phone") val phone: String = "",
    val vehicle: String = "", val plate: String = "", val make: String = "", val model: String = "",
    @SerialName("extra_maps") val extraMaps: String = "", val comments: String = ""
) {
    override fun toString() = "OrganizerDetails(private)"

    // Ecwid options can include a caption after '~'. Never extract a number from free text.
    val mapCount get() = extraMaps.substringBefore('~').trim()
        .takeIf { value -> value.all { it in '0'..'9' } }?.toIntOrNull()
}

@Serializable
data class OrganizerEntry(
    @SerialName("registration_id") val id: String, val revision: String,
    @SerialName("order_ref") val order: String, val name: String, val organizer: OrganizerDetails
) {
    override fun toString() = "OrganizerEntry(private)"

    internal fun matches(query: String): Boolean = with(organizer) {
        val compact = query.filter(Char::isLetterOrDigit)
        listOf(name, email, phone, vehicle, plate, make, model, extraMaps, comments).any {
            it.contains(query, ignoreCase = true) ||
                compact.isNotEmpty() && it.filter(Char::isLetterOrDigit).contains(compact, ignoreCase = true)
        }
    }
}

/** A local race can contain walk-ins and repeated Practice readouts. Only unambiguous
 * event and registration pairs enrich the private view. Nothing flows back into the race. */
class OrganizerRaceLinks(race: EventRaceData) {
    private val people = race.competitorData.registrations().mapNotNull { row ->
        val person = row.competitorCategory.competitor
        person.registrationLink?.let { (it.eventId to it.registrationId) to person }
    }.groupBy({ it.first }, { it.second })
    val events = people.keys.map { it.first }.toSet()
    fun find(event: String, id: String) = people[event to id]?.singleOrNull()
}

class OrganizerChanges(val added: Set<String>, val updated: Set<String>, val missing: Set<String>)
class OrganizerOrder(val people: List<OrganizerEntry>) {
    // A shared order can repeat the same answer on multiple lines. Count it once,
    // mark positive shared answers for confirmation and never total conflicting values.
    val maps = people.map { it.organizer.mapCount }.distinct().singleOrNull()
    val needsReview = maps == null || (people.size > 1 && maps > 0)
}

@Serializable
data class OrganizerSnapshot(
    @SerialName("api_version") val version: Int,
    val event: RegistrationEvent,
    val complete: Boolean,
    @SerialName("snapshot_id") val snapshotId: String,
    @SerialName("retrieved_at") val retrievedAt: String,
    @SerialName("record_count") val count: Int,
    val entries: List<OrganizerEntry>,
    // Exclusive UTC epoch seconds. Older v1 servers omit this optional upper bound.
    @SerialName("access_expires_at") val accessExpiresAt: Long? = null
) {
    val accessDeadlineMillis get() = accessExpiresAt?.times(1000) ?: Long.MAX_VALUE
    override fun toString() = "OrganizerSnapshot($count entries)"
    val orders by lazy { entries.groupBy { it.order }.values.map(::OrganizerOrder) }
    // Keep the absence of countable answers distinct from a confirmed total of zero.
    val knownMaps: Long? get() = orders.mapNotNull { it.maps?.toLong() }.takeIf { it.isNotEmpty() }?.sum()
    val unresolvedOrders get() = orders.count { it.needsReview }
    fun search(query: String, links: OrganizerRaceLinks? = null): List<OrganizerEntry> {
        val term = query.trim()
        if (term.isEmpty()) return entries
        return entries.filter { entry ->
            val local = links?.find(event.id, entry.id)
            entry.matches(term) || local?.fullName()?.contains(term, ignoreCase = true) == true ||
                local?.siNumber?.toString()?.contains(term) == true
        }
    }

    // Corrections in this view have their own revision, independent of the roster.
    fun changesFrom(previous: OrganizerSnapshot): OrganizerChanges {
        require(previous.event.id == event.id)
        val old = previous.entries.associate { it.id to it.revision }
        val current = entries.associate { it.id to it.revision }
        return OrganizerChanges(current.keys - old.keys,
            current.keys.intersect(old.keys).filterTo(mutableSetOf()) { current[it] != old[it] },
            old.keys - current.keys)
    }
}
