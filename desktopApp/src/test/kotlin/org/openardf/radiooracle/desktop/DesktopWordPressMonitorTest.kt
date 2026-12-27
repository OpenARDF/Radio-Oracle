// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.openardf.radiooracle.shared.event.*

class DesktopWordPressMonitorTest {
    private val initial = RegistrationRoster(1, RegistrationEvent("lab", "Lab"), true, "start", "10:00", 0,
        emptyMap(), emptyList(), RegistrationSummary(0, 0, 0, emptyMap(), 0, 0, 0, 0), emptyList())
    private val next = initial.copy(snapshotId = "updated", retrievedAt = "10:05")
    private val session = DesktopWordPressMonitor()

    @Test
    fun stagesChangesWithoutReplacingTheReviewOrApprovingAnything() = runBlocking {
        var received = initial.copy(retrievedAt = "10:01")
        session.connect(initial) { received }
        assertTrue(session.canApply(initial))
        session.refresh()
        assertNull(session.pending)
        assertEquals("10:01", session.lastSuccess)
        assertTrue(session.canApply(initial))
        received = next
        session.refresh()
        assertEquals(initial, session.current)
        assertEquals(next, session.pending)
        assertFalse(session.canApply(initial))
        assertFalse(session.canApply(next))
        session.openLatest()
        assertTrue(session.canApply(next))
        assertFalse(session.canApply(initial))
    }

    @Test
    fun badResponseOrDenialKeepsLastGoodDataAndBlocksApplication() = runBlocking {
        var received = next
        var denied = false
        session.connect(initial) {
            if (denied) throw WordPressFailure("Access denied.", denied = true)
            received
        }
        session.refresh()
        for (bad in listOf(next.copy(complete = false), next.copy(event = initial.event.copy(id = "wrong")),
            next.copy(count = 1), next.copy(version = 2))) {
            received = bad.copy(retrievedAt = "11:00")
            session.refresh()
            assertEquals(initial, session.current)
            assertEquals(next, session.pending)
            assertEquals("10:05", session.lastSuccess)
            assertTrue(session.failure.isNotEmpty())
        }
        denied = true
        session.minutes = 5
        session.refresh()
        assertEquals(0, session.minutes)
        assertTrue(session.statusPrefix.contains("failed"))
        assertTrue(session.failure.contains("denied"))
        assertFalse(session.canApply(initial))
        assertEquals("10:05", session.lastSuccess)
        session.stop()
        assertNull(session.current)
        assertNull(session.pending)
    }

    @Test
    fun pollingIsOptInWaitsBetweenRequestsAndStopsWithTheSession() = runBlocking {
        var calls = 0
        session.connect(initial) { calls++; next }
        session.poll { error("Disabled polling must not run") }
        assertEquals(0, calls)
        session.minutes = 5
        // Supply virtual ticks instead of sleeping or contacting WordPress on a timer.
        var ticks = 0
        session.poll { millis ->
            assertEquals(300_000L, millis)
            check(++ticks <= 2)
            if (ticks == 2) session.minutes = 0
        }
        assertEquals(1, calls)
        session.minutes = 5
        assertTrue(session.statusPrefix.contains("10:05") && session.statusPrefix.contains("review"))
        assertEquals(next, session.pending)
        session.stop()
        assertEquals("", session.statusPrefix)
        session.refresh()
        assertEquals(1, calls)
    }

    @Test
    fun preventsOverlapAndIgnoresLateResponsesFromAClosedConnection() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        session.connect(initial) { calls++; gate.await(); next }
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { session.refresh() }
        assertTrue(session.busy)
        assertFalse(session.canApply(initial))
        session.refresh()
        assertEquals(1, calls)
        session.stop()
        session.connect(initial) { initial }
        gate.complete(Unit)
        pending.join()
        assertNull(session.pending)
        assertEquals("10:00", session.lastSuccess)
        assertFalse(session.busy)
    }
}
