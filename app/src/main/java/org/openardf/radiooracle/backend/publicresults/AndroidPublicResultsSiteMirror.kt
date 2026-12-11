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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openardf.radiooracle.shared.publicresults.CloudflarePagesPublisher
import org.openardf.radiooracle.shared.publicresults.PublicResultsArtifactVerification
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteCatalog
import java.io.File
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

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

    fun stageForPublish(
        context: Context,
        settings: AndroidCloudflarePagesPublishSettings,
        synchronizer: AndroidPublicResultsRemoteSynchronizer = AndroidPublicResultsRemoteSynchronizer()
    ): org.openardf.radiooracle.shared.publicresults.PublicResultsSiteStaging.Candidate {
        val stage = org.openardf.radiooracle.shared.publicresults.PublicResultsSiteStaging.stageDirectory(
            directory(context, settings).toPath(), retainExisting = false)
        try {
            if (settings.retentionMode != AndroidPublicResultsRetentionMode.REPLACE_PREVIOUS) {
                synchronizer.synchronize(settings.publicSiteBaseUrl(), stage.stagingDirectory.toFile(), context.cacheDir)
            }
            return stage
        } catch (error: Throwable) {
            stage.discard()
            throw error
        }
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

class AndroidPublicResultsRemoteSynchronizer(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .build()
) : AndroidPublicResultsPublicationLookup {
    override fun findPublication(
        baseUrl: String,
        publicationId: String
    ): AndroidPublicResultsRemotePublication? {
        val rootUrl = baseUrl.trim().trimEnd('/')
        val catalogBytes = getIfPresent("$rootUrl/data/races.json") ?: return null
        val entries = PublicResultsSiteCatalog.parseStrict(
            catalogBytes.toString(StandardCharsets.UTF_8)
        )
        requireNotNull(entries) {
            "The public results site has an invalid data/races.json catalog."
        }
        return entries
            .firstOrNull { it.publicationId == publicationId }
            ?.let { entry ->
                AndroidPublicResultsRemotePublication(
                    url = CloudflarePagesPublisher.publicResultsUrl(rootUrl, entry.path),
                    publishedAtIso = entry.generatedAt
                )
            }
    }

    fun synchronize(baseUrl: String, targetDirectory: File, cacheDirectory: File) {
        val rootUrl = baseUrl.trim().trimEnd('/')
        val catalogBytes = getIfPresent("$rootUrl/data/races.json")
        if (catalogBytes == null) {
            replaceTargetWithEmptyCatalog(targetDirectory, cacheDirectory)
            return
        }
        val catalogText = catalogBytes.toString(StandardCharsets.UTF_8)
        val entries = PublicResultsSiteCatalog.parseStrict(catalogText)
        requireNotNull(entries) {
            "The existing public results site has an invalid data/races.json catalog."
        }

        val staging = File(cacheDirectory, "public-results-sync-${UUID.randomUUID()}")
        require(staging.mkdirs()) {
            "Could not create a public-results synchronization directory."
        }
        try {
            val siteIndex = getIfPresent("$rootUrl/index.html")
            write(staging, "data/races.json", catalogBytes)
            write(
                staging,
                "index.html",
                siteIndex ?: PublicResultsSiteCatalog.rootIndexHtml(entries).toByteArray(StandardCharsets.UTF_8)
            )
            val synchronizedPaths = mutableSetOf<String>()
            entries.forEach { entry ->
                synchronizePublishedDirectory(
                    rootUrl,
                    entry.path,
                    staging,
                    synchronizedPaths,
                    siteIndex
                )
            }
            replaceTarget(staging, targetDirectory)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun replaceTargetWithEmptyCatalog(targetDirectory: File, cacheDirectory: File) {
        val staging = File(cacheDirectory, "public-results-empty-${UUID.randomUUID()}")
        require(staging.mkdirs()) {
            "Could not create an empty public-results synchronization directory."
        }
        try {
            write(
                staging,
                "data/races.json",
                PublicResultsSiteCatalog.encode(emptyList()).toByteArray(StandardCharsets.UTF_8)
            )
            write(
                staging,
                "index.html",
                PublicResultsSiteCatalog.rootIndexHtml(emptyList()).toByteArray(StandardCharsets.UTF_8)
            )
            replaceTarget(staging, targetDirectory)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun synchronizePublishedDirectory(
        rootUrl: String,
        publishedPath: String,
        staging: File,
        synchronizedPaths: MutableSet<String>,
        siteIndex: ByteArray?
    ) {
        if (!synchronizedPaths.add(publishedPath)) return
        val fixedFiles = listOf(
            "index.html",
            "assets/site.css",
            "assets/site.js",
            "assets/series-site.js",
            "data/event-summary.json",
            "data/public-results.json",
            "data/final-results.json",
            "data/live-results.json",
            "data/series-results.json",
            "downloads/final-results.json",
            "downloads/live-results.json",
            "downloads/iof-result-list.xml",
            "downloads/printable-results.html",
            "downloads/split-results.pdf",
            "downloads/split-results.csv"
        )
        val downloaded = mutableMapOf<String, ByteArray>()
        fixedFiles.forEach { suffix ->
            getIfPresent("$rootUrl/$publishedPath/$suffix", siteIndex)?.let { bytes ->
                val relativePath = "$publishedPath/$suffix"
                downloaded[relativePath] = bytes
                write(staging, relativePath, bytes)
            }
        }
        require("$publishedPath/index.html" in downloaded) {
            "The existing public results site is missing $publishedPath/index.html."
        }
        require(
            listOf(
                "$publishedPath/data/event-summary.json",
                "$publishedPath/data/public-results.json",
                "$publishedPath/data/series-results.json"
            ).any(downloaded::containsKey)
        ) {
            "The existing public results site has an incomplete event directory: $publishedPath."
        }

        val referencedPaths = downloaded.flatMap { (path, bytes) ->
            when {
                path.endsWith(".json") -> referencedPublicPaths(rootUrl, publishedPath, bytes)
                // Standalone desktop races may name course diagrams only in their HTML.
                // The catalog and series data handle links to other event directories.
                path.endsWith(".html") -> PublicResultsArtifactVerification.linkedArtifactPaths(path, bytes)
                    .filter { it.startsWith("$publishedPath/") && safeRelativePath(it) }
                else -> emptyList()
            }
        }
        referencedPaths.distinct()
            .filterNot(downloaded::containsKey)
            .forEach { relativePath ->
                if (relativePath.endsWith("/data/public-results.json")) {
                    // Series pages load member results through JavaScript; the HTML link check cannot see these.
                    val memberPath = relativePath.removeSuffix("/data/public-results.json")
                    synchronizePublishedDirectory(rootUrl, memberPath, staging, synchronizedPaths, siteIndex)
                    require(staging.resolve(relativePath).isFile) {
                        "The existing public results site is missing $relativePath."
                    }
                } else {
                    getIfPresent("$rootUrl/$relativePath", siteIndex)?.let { write(staging, relativePath, it) }
                }
            }
    }

    private fun referencedPublicPaths(
        rootUrl: String,
        publishedPath: String,
        bytes: ByteArray
    ): List<String> {
        val document = runCatching {
            Json.parseToJsonElement(bytes.toString(StandardCharsets.UTF_8))
        }.getOrNull() ?: return emptyList()
        val base = URI.create("$rootUrl/$publishedPath/")
        val root = URI.create("$rootUrl/")
        return document.stringValues()
            .mapNotNull { value ->
                if (value.substringAfterLast('.', "") !in referencedFileExtensions) {
                    return@mapNotNull null
                }
                val resolved = base.resolve(value).normalize()
                if (
                    resolved.scheme != root.scheme ||
                    resolved.authority != root.authority ||
                    !resolved.path.startsWith(root.path)
                ) {
                    return@mapNotNull null
                }
                resolved.path.removePrefix(root.path).trimStart('/')
                    .takeIf { safeRelativePath(it) }
            }
    }

    private fun JsonElement.stringValues(): List<String> =
        when (this) {
            is JsonPrimitive -> if (isString) listOf(content) else emptyList()
            is JsonArray -> flatMap { it.stringValues() }
            is JsonObject -> values.flatMap { it.stringValues() }
        }

    private fun getIfPresent(url: String, siteIndex: ByteArray? = null): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "*/*")
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.code == 404) {
                return@use null
            }
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "Could not synchronize the existing public results site: HTTP ${response.code} for $url"
                )
            }
            val bytes = response.body.bytes()
            require(bytes.size <= 25 * 1024 * 1024) {
                "Existing public results file is larger than 25 MiB: $url"
            }
            // Pages may serve the site's homepage with HTTP 200 for missing files, even HTML
            // downloads. Compare the actual bytes so genuine printable pages remain available.
            bytes.takeUnless { it.contentEquals(siteIndex) }
        }
    }

    private fun write(root: File, relativePath: String, bytes: ByteArray) {
        require(safeRelativePath(relativePath)) {
            "Unsafe public-results path: $relativePath"
        }
        val target = root.resolve(relativePath).canonicalFile
        require(target.path.startsWith(root.canonicalPath + File.separator)) {
            "Unsafe public-results path: $relativePath"
        }
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
    }

    private fun replaceTarget(staging: File, target: File) {
        if (target.exists()) {
            require(target.deleteRecursively()) {
                "Could not replace the local public-results mirror."
            }
        }
        target.mkdirs()
        staging.walkTopDown().filter(File::isFile).forEach { source ->
            val destination = target.resolve(source.relativeTo(staging).path)
            destination.parentFile?.mkdirs()
            source.copyTo(destination, overwrite = true)
        }
    }

    private fun safeRelativePath(path: String): Boolean =
        path.isNotBlank() &&
            !path.startsWith('/') &&
            path.split('/', '\\').none { it.isBlank() || it == "." || it == ".." }

    private companion object {
        val referencedFileExtensions = setOf("json", "html", "xml", "svg", "png", "webp", "pdf", "csv")
    }
}
