// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.openardf.radiooracle.shared.event.RegistrationRefresh
import org.openardf.radiooracle.shared.event.RegistrationRoster

/** One open series or standalone Race File owns this session. Only the in-memory reader holds the bearer grant.
 * Keep the job outside the modal so race-day work can continue while polling. */
internal class DesktopWordPressMonitor {
    private var session by mutableStateOf<RegistrationRefresh?>(null)
    private var reader: (suspend () -> RegistrationRoster)? = null
    private var generation = 0
    private var lastRead by mutableStateOf("")
    var deadline by mutableStateOf<Long?>(null)
        private set
    var matches by mutableStateOf<WordPressRaceMatches?>(null)
        private set
    var reviewCount by mutableStateOf<Int?>(null)
        private set
    var connected by mutableStateOf(false)
        private set
    // A repeat read can succeed with an identical snapshot and timestamp.
    var refreshed by mutableStateOf(false)
        private set
    val statusPrefix: String
        get() {
            if (minutes == 0 && failure.isEmpty()) return ""
            val state = when {
                failure.isNotEmpty() -> "refresh failed"
                pending != null -> "changes to review"
                else -> "polling every $minutes min"
            }
            return "WordPress $state · last success $lastSuccess · "
        }
    val current get() = session?.current
    val pending get() = session?.pending
    val lastSuccess get() = session?.lastSuccess ?: lastRead
    var minutes by mutableStateOf(0)
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf("")
        private set

    fun connect(initial: RegistrationRoster, read: suspend () -> RegistrationRoster) {
        stop()
        session = RegistrationRefresh(initial)
        reader = read
        connected = true
        deadline = initial.accessExpiresAt
    }

    // Closing a non-polling dialog keeps only the downloaded roster and Race File
    // matches. The reader holds the secret, so release it even when review is possible.
    fun closeDialog() {
        if (minutes == 0) detach()
    }

    fun detach() {
        generation++
        refreshed = false
        minutes = 0
        reader = null
        busy = false
        connected = false
    }

    fun stop() {
        detach()
        session = null
        matches = null
        reviewCount = null
        lastRead = ""
        deadline = null
        failure = ""
    }

    fun denied(reason: String) {
        val previous = lastSuccess
        stop()
        lastRead = previous
        failure = reason
    }

    fun expire(now: Long = System.currentTimeMillis() / 1000) {
        if (now >= (deadline ?: return)) denied("${RegistrationLabels.REGISTRATION} expired. Get a new ${RegistrationLabels.REGISTRATION} in WordPress.")
    }

    fun record(roster: RegistrationRoster, selection: WordPressRaceMatches, count: Int) {
        if (current !== roster || selection.eventId != roster.event.id || selection.snapshotId != roster.snapshotId) return
        matches = selection
        reviewCount = count
    }

    fun countLatest(roster: RegistrationRoster, count: Int) {
        if (pending === roster) reviewCount = count
    }

    fun openLatest() {
        if (!busy && failure.isEmpty()) session = session?.openLatest()
    }

    fun canApply(roster: RegistrationRoster) =
        current === roster && pending == null && !busy && failure.isEmpty() &&
            System.currentTimeMillis() / 1000 < (deadline ?: Long.MAX_VALUE)

    suspend fun refresh() {
        val fetch = reader ?: return
        if (busy) return
        val ticket = generation
        busy = true
        try {
            val received = fetch()
            // An HTTP request may finish after disconnection, cancellation or a site change.
            if (ticket != generation) return
            session = session?.receive(received)
            refreshed = true
            deadline = received.accessExpiresAt
            failure = ""
            expire()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (ticket == generation) {
                // Revocation needs operator attention. Do not keep retrying an invalid token.
                val problem = error as? WordPressFailure
                if (problem?.denied == true) denied(problem.message ?: "Access denied.")
                failure = problem?.message ?: "Refresh failed. Check the event and connection."
            }
        } finally {
            if (ticket == generation) busy = false
        }
    }

    suspend fun poll(wait: suspend (Long) -> Unit = { delay(it) }) {
        val ticket = generation
        val interval = minutes
        if (interval <= 0) return
        while (minutes == interval && reader != null && generation == ticket) {
            wait(interval * 60_000L)
            if (minutes == interval && generation == ticket) refresh()
        }
    }
}
