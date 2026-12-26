/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.openardf.radiooracle.shared.publicresults.CloudflareSettingsTransfer
import org.openardf.radiooracle.shared.publicresults.TransferSettings
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal fun DesktopCloudflarePagesPublishSettings.transferSettings(): TransferSettings = normalized().let {
    TransferSettings(it.projectName, it.branch, it.accountId, it.apiToken,
        it.retentionMode == DesktopPublicResultsRetentionMode.REPLACE_PREVIOUS).validated()
}

/** Bind only the selected interface. This listener has no access to the Race File download route. */
internal class DesktopCloudflareTransfer(settings: DesktopCloudflarePagesPublishSettings, host: String) : AutoCloseable {
    private val offer: CloudflareSettingsTransfer.Offer
    private val server: HttpServer
    private val executor = Executors.newScheduledThreadPool(3) { task ->
        Thread(task, "Cloudflare settings transfer").apply { isDaemon = true }
    }
    private val closed = AtomicBoolean()
    val isRunning get() = !closed.get()
    val qr get() = offer.qr
    val expiresAt get() = offer.expiresAt

    init {
        require(CloudflareSettingsTransfer.localHost(host))
        val value = settings.transferSettings()
        server = HttpServer.create(InetSocketAddress(host, 0), 2)
        offer = CloudflareSettingsTransfer.Offer(value, host, server.address.port)
        server.executor = executor
        server.createContext(CloudflareSettingsTransfer.PATH, ::handle)
        server.start()
        executor.schedule(::close, CloudflareSettingsTransfer.LIFETIME_MS, TimeUnit.MILLISECONDS)
    }

    private fun handle(exchange: HttpExchange) = exchange.use {
        it.responseHeaders.set("Cache-Control", "no-store")
        if (it.requestMethod != "POST" || it.requestURI.toString() != CloudflareSettingsTransfer.PATH ||
            it.requestHeaders.getFirst("Content-Length") != CloudflareSettingsTransfer.REQUEST_SIZE.toString()
        ) return@use it.sendResponseHeaders(400, -1)
        val encrypted = runCatching {
            val request = it.requestBody.readNBytes(CloudflareSettingsTransfer.REQUEST_SIZE)
            offer.respond(request.decodeToString()).encodeToByteArray()
        }.getOrNull() ?: return@use it.sendResponseHeaders(410, -1)
        try {
            it.sendResponseHeaders(200, encrypted.size.toLong())
            it.responseBody.use { body -> body.write(encrypted) }
        } finally {
            close()
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            offer.cancel()
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
