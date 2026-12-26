package org.openardf.radiooracle.desktop

import org.junit.Assert.*
import org.junit.Test
import org.openardf.radiooracle.shared.publicresults.CloudflareSettingsTransfer
import java.net.URI
import java.net.http.*

class DesktopCloudflareTransferTest {
    @Test fun onlyOneLocalPostCanRetrieveTheEncryptedSettings() {
        val settings = DesktopCloudflarePagesPublishSettings("openardf-results-staging", "trial", "a".repeat(32), "test-canary")
        val client = HttpClient.newHttpClient()
        DesktopCloudflareTransfer(settings, "127.0.0.1").use { server ->
            val phone = CloudflareSettingsTransfer.Receiver(server.qr)
            assertTrue(server.qr.isNotEmpty() && server.isRunning)
            val req = HttpRequest.newBuilder(URI(phone.endpoint))
            fun fetch() = client.send(req.build(), HttpResponse.BodyHandlers.ofString())
            assertTrue(fetch().statusCode() >= 400)
            req.POST(HttpRequest.BodyPublishers.ofString(phone.request))
            val response = fetch()
            assertEquals(200, response.statusCode())
            assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""))
            assertFalse(response.body().contains(settings.apiToken))
            val value = phone.open(response.body()).consume(true)
            assertEquals(settings.apiToken, value?.apiToken)
            // A replay can reach the closed socket or receive an HTTP rejection while it closes.
            assertTrue(runCatching { fetch().statusCode() }.getOrDefault(410) >= 400)
        }
    }
}
