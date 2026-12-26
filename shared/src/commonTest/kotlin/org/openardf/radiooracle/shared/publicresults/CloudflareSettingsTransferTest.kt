package org.openardf.radiooracle.shared.publicresults

import kotlin.test.*

class CloudflareSettingsTransferTest {
    private val settings = TransferSettings("  openardf-results-staging ", " rehearsal/final ", "a".repeat(32), " private-canary-42 ", true)
    private var now = 1_900_000_000_000L
    private fun offer(value: TransferSettings = settings) =
        CloudflareSettingsTransfer.Offer(value, "192.168.1.5", 8192) { now }
    private fun receiver(code: String) = CloudflareSettingsTransfer.Receiver(code) { now }

    @Test fun onlyExplicitConsentReleasesSettingsOnce() {
        val send = offer()
        val qr = send.qr
        val client = receiver(qr)
        val envelope = send.respond(client.request)
        val pending = client.open(envelope)
        assertEquals("http://192.168.1.5:8192/radio-oracle/cloudflare-settings", client.endpoint)
        assertEquals("openardf-results-staging", pending.project)
        assertEquals("rehearsal/final", pending.branch)
        assertTrue(pending.replacePrevious)
        for (item in listOf(qr, send, settings, client, client.request, envelope, pending)) {
            assertFalse(item.toString().contains("private-canary"))
            assertFalse(item.toString().contains(settings.accountId))
        }
        val released = assertNotNull(pending.consume(true))
        assertEquals("private-canary-42", released.apiToken)
        assertEquals(settings.accountId, released.accountId)
        assertNull(pending.consume(true))
        assertFails { send.respond(client.request) }
        assertFails { client.open(envelope) }
        // A new scan has a new challenge, even when the original QR was copied.
        assertFails { receiver(qr).open(envelope) }
    }

    @Test fun tamperingAndVersionMismatchNeverExposeSecrets() {
        val send = offer()
        val qr = send.qr
        val client = receiver(qr)
        val payload = send.respond(client.request)
        val altered = payload.replaceRange(28, 29, if (payload[28] == 'a') "b" else "a")
        val failure = assertFails { client.open(altered) }
        assertFalse(failure.toString().contains("private-canary"))
        assertFails { receiver("v2" + qr) }
        assertFails { receiver(qr.replace("192.168.1.5", "8.8.8.8")) }
        assertFails { receiver(qr.replace("192.168.1.5", "192.168.1.5.invalid")) }
    }

    @Test fun cancellationAndExpiryApplyBeforeAndAfterDownload() {
        val closed = offer()
        val request = receiver(closed.qr).request
        closed.cancel()
        assertFails { closed.respond(request) }
        val waiting = offer(settings.copy(replacePrevious = false))
        val client = receiver(waiting.qr)
        val pending = client.open(waiting.respond(client.request))
        assertFalse(pending.replacePrevious)
        assertNull(pending.consume(false))
        assertNull(pending.consume(true))
        val expired = offer()
        val oldQr = expired.qr
        val old = receiver(oldQr)
        val slow = offer()
        val phone = receiver(slow.qr)
        val stale = phone.open(slow.respond(phone.request))
        now += 121_000
        assertNull(stale.consume(true))
        assertFails { expired.respond(old.request) }
        assertFails { receiver(oldQr) }
    }

    @Test fun incompleteSettingsNeverStartASession() {
        for (bad in listOf(settings.copy(project = ""), settings.copy(branch = " "),
            settings.copy(accountId = ""), settings.copy(apiToken = " "), settings.copy(apiToken = "a\nb"))) {
            assertFails { offer(bad) }
        }
    }
}
