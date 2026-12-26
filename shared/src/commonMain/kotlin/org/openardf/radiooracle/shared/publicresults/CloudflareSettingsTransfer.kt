/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** App preferences only. Never add this payload to a Race File or a series manifest. */
@Serializable
data class TransferSettings(
    val project: String, val branch: String, val accountId: String, val apiToken: String,
    val replacePrevious: Boolean
) {
    override fun toString() = "TransferSettings(redacted)"

    fun validated(): TransferSettings {
        val result = TransferSettings(project.trim(), branch.trim(), accountId.trim(), apiToken.trim(), replacePrevious)
        require(result.project.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")))
        require(result.accountId.matches(Regex("[0-9a-fA-F]{32}")))
        require(result.branch.length in 1..255 && result.apiToken.length in 1..2048)
        require((result.branch + result.apiToken).all { it.code in 33..126 })
        return result
    }
}

/**
 * The out-of-band QR carries a random one-time AES key. Only an opaque session id and
 * a fresh receiver challenge cross the LAN. Binding both into GCM authenticates the
 * response without exposing the key to URLs, HTTP logs, or the Race File endpoint.
 */
object CloudflareSettingsTransfer {
    const val PATH = "/radio-oracle/cloudflare-settings"
    const val REQUEST_SIZE = 65
    const val LIFETIME_MS = 120_000L
    private const val VERSION = "ROCF1"
    internal const val QR_PREFIX = "$VERSION|"
    private val random = SecureRandom()
    private fun bytes(size: Int) = ByteArray(size).also(random::nextBytes)
    private fun encode(data: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(data)
    private fun decode(text: String) = Base64.getUrlDecoder().decode(text).also { require(encode(it) == text) }

    // Only numeric local IPv4 addresses are accepted. No DNS, redirected URLs or user info.
    fun localHost(host: String): Boolean {
        val octets = host.split('.')
        if (octets.size != 4 || !octets.all { it.toIntOrNull() in 0..255 && it.toInt().toString() == it }) return false
        val (first, second) = octets.map(String::toInt)
        return first == 10 || first == 127 || first == 192 && second == 168 ||
            first == 172 && second in 16..31 || first == 169 && second == 254
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, header: String, request: String): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD("$header|$request".encodeToByteArray())
        }

    class Offer(settings: TransferSettings, host: String, port: Int, private val now: () -> Long = System::currentTimeMillis) {
        private var value: TransferSettings? = settings.validated()
        private val id = encode(bytes(24))
        private val key = bytes(32)
        val expiresAt = now() + LIFETIME_MS
        private val header = "$QR_PREFIX$host|$port|$expiresAt|$id"
        init { require(localHost(host) && port in 1024..65535) }

        val qr: String get() = synchronized(this) {
            check(value != null && now() < expiresAt)
            "$header|${encode(key)}"
        }

        @Synchronized fun cancel() {
            value = null
            key.fill(0)
        }

        @Synchronized fun respond(request: String): String {
            require(request.length == REQUEST_SIZE && request.startsWith("$id.") && decode(request.substring(33)).size == 24)
            val settings = checkNotNull(value)
            try {
                check(now() < expiresAt)
                val nonce = bytes(12)
                val data = Json.encodeToString(settings).encodeToByteArray()
                return try {
                    encode(nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, header, request).doFinal(data))
                } finally { data.fill(0) }
            } finally { cancel() }
        }
    }

    class Receiver(code: String, private val now: () -> Long = System::currentTimeMillis) {
        val endpoint: String
        val request: String
        private val header: String
        private val key: ByteArray
        private val expiry: Long
        private val used = AtomicBoolean()
        init {
            require(code.length <= 256)
            val fields = code.split('|')
            require(fields.size == 6 && fields[0] == VERSION && localHost(fields[1]))
            val port = fields[2].toInt()
            require(port in 1024..65535 && decode(fields[4]).size == 24)
            expiry = fields[3].toLong()
            require(expiry in (now() + 1)..(now() + LIFETIME_MS))
            header = code.substringBeforeLast('|')
            key = decode(fields[5])
            require(key.size == 32)
            endpoint = "http://${fields[1]}:$port$PATH"
            request = "${fields[4]}.${encode(bytes(24))}"
        }

        fun open(response: String): Pending {
            check(used.compareAndSet(false, true))
            try {
                require(response.length in 40..8192 && now() < expiry)
                val data = decode(response)
                val plain = cipher(Cipher.DECRYPT_MODE, key, data.copyOf(12), header, request)
                    .doFinal(data, 12, data.size - 12)
                return try {
                    Pending(Json.decodeFromString<TransferSettings>(plain.decodeToString()).validated(), expiry, now)
                } finally { plain.fill(0) }
            } catch (_: Exception) {
                // Deserialization exceptions can include the input document. Never propagate them.
                throw IllegalArgumentException("Invalid or expired Cloudflare settings transfer.")
            } finally { key.fill(0) }
        }
    }

    /** Show only the destination and retention mode until the operator confirms on Android. */
    class Pending internal constructor(settings: TransferSettings, private val expiry: Long, private val now: () -> Long) {
        val project = settings.project
        val branch = settings.branch
        val replacePrevious = settings.replacePrevious
        private var value: TransferSettings? = settings
        @Synchronized fun consume(confirm: Boolean): TransferSettings? {
            val current = value
            value = null
            return current?.takeIf { confirm && now() < expiry }
        }
    }
}
