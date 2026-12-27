/*
 * MIT License
 *
 * Copyright (c) 2025 Pavel Kolský
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.openardf.radiooracle.backend.publicresults

import android.content.Context
import org.openardf.radiooracle.shared.publicresults.CloudflarePagesPublisher
import org.openardf.radiooracle.shared.publicresults.PublicResultsRemoteSynchronizer
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteCatalog
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Managed Android mirror of the deployed results site.
 *
 * Retain mode first reads the public Cloudflare site into a staging directory. This
 * keeps history published by desktop or another Android device instead of assuming
 * this device's local mirror is authoritative.
 */
object AndroidPublicResultsSiteMirror {
    private const val ROOT_FOLDER = "public-results-sites"

    fun directory(
        context: Context,
        settings: AndroidCloudflarePagesPublishSettings
    ): File {
        val value = settings.normalized()
        val readablePrefix = "${value.projectName}-${value.branch}"
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(64)
            .ifBlank { "cloudflare-pages" }
        val identity = listOf(value.accountId, value.projectName, value.branch).joinToString("\n")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(StandardCharsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(File(context.filesDir, ROOT_FOLDER), "$readablePrefix-$digest")
    }

    fun publishedEntryCount(
        context: Context,
        settings: AndroidCloudflarePagesPublishSettings
    ): Int {
        val catalog = directory(context, settings).resolve("data/races.json")
        return if (catalog.isFile) {
            PublicResultsSiteCatalog.parse(catalog.readText()).size
        } else {
            0
        }
    }

    fun deleteGeneratedSiteDirectory(root: File, relativePath: String) {
        val normalizedRoot = root.canonicalFile
        val target = normalizedRoot.resolve(relativePath).canonicalFile
        require(target.parentFile == normalizedRoot && target != normalizedRoot) {
            "Unsafe generated public-results path: $relativePath"
        }
        if (!target.exists()) return
        require(isGeneratedSiteDirectory(target)) {
            "Refusing to remove a directory not created by the public-results exporter: $target"
        }
        require(target.deleteRecursively()) {
            "Could not remove the previous public-results directory: $target"
        }
    }

    private fun isGeneratedSiteDirectory(directory: File): Boolean =
        directory.resolve("index.html").isFile &&
            listOf(
                "event-summary.json",
                "public-results.json",
                "series-results.json"
            ).any { directory.resolve("data/$it").isFile }
}

data class AndroidPublicResultsRemotePublication(
    val url: String,
    val publishedAtIso: String
)

fun interface AndroidPublicResultsPublicationLookup {
    fun findPublication(
        baseUrl: String,
        publicationId: String
    ): AndroidPublicResultsRemotePublication?
}

/** Publication discovery also uses the strict shared catalog reader. */
class AndroidPublicResultsRemoteSynchronizer(
    private val reader: PublicResultsRemoteSynchronizer = PublicResultsRemoteSynchronizer(OkHttpCloudflarePagesTransport())
) : AndroidPublicResultsPublicationLookup {
    override fun findPublication(
        baseUrl: String,
        publicationId: String
    ): AndroidPublicResultsRemotePublication? =
        reader.catalog(baseUrl)?.firstOrNull { it.publicationId == publicationId }?.let { entry ->
            AndroidPublicResultsRemotePublication(
                url = CloudflarePagesPublisher.publicResultsUrl(baseUrl, entry.path),
                publishedAtIso = entry.generatedAt
            )
        }
}
