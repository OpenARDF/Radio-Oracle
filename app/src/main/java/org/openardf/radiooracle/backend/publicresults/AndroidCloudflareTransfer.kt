/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.backend.publicresults

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.openardf.radiooracle.shared.publicresults.CloudflareSettingsTransfer
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal object AndroidCloudflareTransfer {
    // A QR authorizes just one local endpoint. Never follow it to another host, retry or use a proxy.
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(10, TimeUnit.SECONDS).build()

    fun download(code: String): CloudflareSettingsTransfer.Pending {
        val receiver = CloudflareSettingsTransfer.Receiver(code)
        val request = Request.Builder().url(receiver.endpoint).post(receiver.request.toRequestBody()).build()
        client.newCall(request).execute().use { response ->
            check(response.code == 200)
            val body = checkNotNull(response.body)
            require(body.contentLength() in 40L..8192L)
            return receiver.open(body.string())
        }
    }

    /** Only the explicit positive action can consume and persist the complete set of fields. */
    fun finish(context: Context, transfer: CloudflareSettingsTransfer.Pending, confirm: Boolean): Boolean {
        val value = transfer.consume(confirm) ?: return false
        val mode = if (value.replacePrevious) AndroidPublicResultsRetentionMode.REPLACE_PREVIOUS
            else AndroidPublicResultsRetentionMode.RETAIN_PREVIOUS
        AndroidCloudflarePagesSettingsStore.write(context, AndroidCloudflarePagesPublishSettings(
            value.project, value.branch, value.accountId, value.apiToken, mode))
        AndroidCloudflarePagesSettingsStore.clearRejection(context)
        return true
    }
}
