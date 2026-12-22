// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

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
    val receiverRent: Boolean
)
