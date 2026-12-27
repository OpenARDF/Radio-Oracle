// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

import java.security.MessageDigest
import kotlinx.serialization.Serializable

/** The provider scopes registrationId to the store, event, order and line. A race can hold one
 * entry per registration. The same ID in a different Race File is a separate race assignment. */
@Serializable
data class RegistrationLink(
    val eventId: String,
    val registrationId: String,
    val revision: String,
    val race: String,
    val course: String,
    val receiverRent: Boolean,
    // Phase 1 Race Files have only a revision. They cannot establish who changed a field.
    val baseline: RegistrationBaseline? = null
)

/** Compare source fields across edits without retaining a second copy of the original roster
 * or a raw order reference. A shared order is a review hint, never a personal identity. */
@Serializable
data class RegistrationBaseline(
    val orderKey: String,
    val payment: String,
    val firstKey: String,
    val lastKey: String,
    val clubKey: String,
    val cardKey: String,
    val category: String
)

internal fun RegistrationEvent.comparisonKey(value: String): String =
    MessageDigest.getInstance("SHA-256").digest("$id\u0000$value".encodeToByteArray()).toHexString()

internal fun RegistrationEntry.linkFor(event: RegistrationEvent, choice: RegistrationSelection) = RegistrationLink(
    event.id, id, revision, choice.race, choice.course, receiverRent,
    RegistrationBaseline(
        event.comparisonKey(order), payment, event.comparisonKey(first), event.comparisonKey(last),
        event.comparisonKey(club), event.comparisonKey("${si.toIntOrNull()}:$siRent"), choice.category
    )
)
