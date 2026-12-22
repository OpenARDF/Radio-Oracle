// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.shared.event

/** A successful refresh advances the timestamp. Only an explicit review switch replaces
 * the displayed roster. Polling never receives a Race File or an approval. */
data class RegistrationRefresh(
    val current: RegistrationRoster,
    val pending: RegistrationRoster? = null,
    val lastSuccess: String = current.retrievedAt
) {
    fun receive(roster: RegistrationRoster): RegistrationRefresh {
        WordPressRegistrations.validate(roster, current.event.id)
        return copy(
            pending = roster.takeUnless { it.snapshotId == current.snapshotId },
            lastSuccess = roster.retrievedAt
        )
    }

    fun openLatest(): RegistrationRefresh = pending?.let { RegistrationRefresh(it) } ?: this
}
