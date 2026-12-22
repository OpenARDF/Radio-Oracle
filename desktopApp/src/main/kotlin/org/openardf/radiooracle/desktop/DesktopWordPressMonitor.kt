// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.openardf.radiooracle.shared.event.RegistrationRefresh
import org.openardf.radiooracle.shared.event.RegistrationRoster

/** One open race owns this session. Only the in-memory reader holds the bearer grant.
 * Keep the job outside the modal so race-day work can continue while polling. */
internal class DesktopWordPressMonitor {
    private var session by mutableStateOf<RegistrationRefresh?>(null)
    private var reader: (suspend () -> RegistrationRoster)? = null
    private var generation = 0
    val statusPrefix: String
        get() {
            if (current == null || (minutes == 0 && failure.isEmpty())) return ""
            val state = when {
                failure.isNotEmpty() -> "refresh failed"
                pending != null -> "changes to review"
                else -> "polling every $minutes min"
            }
            return "WordPress $state · last success $lastSuccess · "
        }
    val current get() = session?.current
    val pending get() = session?.pending
    val lastSuccess get() = session?.lastSuccess.orEmpty()
    var minutes by mutableStateOf(0)
    var busy by mutableStateOf(false)
        private set
    var failure by mutableStateOf("")
        private set

    fun connect(initial: RegistrationRoster, read: suspend () -> RegistrationRoster) {
        stop()
        session = RegistrationRefresh(initial)
        reader = read
    }

    fun stop() {
        generation++
        minutes = 0
        reader = null
        session = null
        failure = ""
        busy = false
    }

    fun openLatest() {
        if (!busy && failure.isEmpty()) session = session?.openLatest()
    }

    fun canApply(roster: RegistrationRoster) =
        current === roster && pending == null && !busy && failure.isEmpty()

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
            failure = ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (ticket == generation) {
                // Revocation needs operator attention. Do not keep retrying an invalid token.
                val problem = error as? WordPressFailure
                if (problem?.denied == true) minutes = 0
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
