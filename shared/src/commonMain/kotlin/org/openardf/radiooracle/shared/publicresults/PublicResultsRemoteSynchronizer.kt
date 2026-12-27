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

package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.json.*
import java.io.File
import java.net.URI
import java.nio.charset.StandardCharsets

/** Reads only public files, through the platform transport without Cloudflare credentials.
 * The caller owns an isolated staging directory and discards it on any failure. */
class PublicResultsRemoteSynchronizer(private val transport: CloudflarePagesHttpTransport) {
    fun catalog(baseUrl: String): List<PublishedPublicResultsEntry>? {
        val bytes = getIfPresent("${baseUrl.trim().trimEnd('/')}/data/races.json") ?: return null
        return parseCatalog(bytes)
    }

    private fun parseCatalog(bytes: ByteArray) =
        requireNotNull(PublicResultsSiteCatalog.parseStrict(bytes.toString(StandardCharsets.UTF_8))) {
            "The existing public results site has an invalid data/races.json catalog."
        }

    internal fun synchronize(baseUrl: String, staging: File) {
        val rootUrl = baseUrl.trim().trimEnd('/')
        // A first deployment is handled before reaching this method. A 404 on a known
        // deployment must never authorize replacing the archive with an empty one.
        val catalogBytes = requireNotNull(getIfPresent("$rootUrl/data/races.json")) {
            "The existing public results site is missing data/races.json."
        }
        val entries = parseCatalog(catalogBytes)
        val siteIndex = requireNotNull(getIfPresent("$rootUrl/index.html")) {
            "The existing public results site is missing index.html."
        }
        write(staging, "data/races.json", catalogBytes)
        write(staging, "index.html", siteIndex)
        val synchronizedPaths = mutableSetOf<String>()
        entries.forEach { entry ->
            synchronizePublishedDirectory(rootUrl, entry.path, staging, synchronizedPaths, siteIndex)
        }
    }

    private fun synchronizePublishedDirectory(
        rootUrl: String,
        publishedPath: String,
        staging: File,
        synchronizedPaths: MutableSet<String>,
        siteIndex: ByteArray?
    ) {
        require(PublicResultsArtifactVerification.safePath(publishedPath) && '/' !in publishedPath) {
            "Unsafe public-results directory: $publishedPath"
        }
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
            getIfPresent(fileUrl(rootUrl, "$publishedPath/$suffix"), siteIndex)?.let { bytes ->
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
                    .filter { it.startsWith("$publishedPath/") && PublicResultsArtifactVerification.safePath(it) }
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
                    // Optional legacy formats may be absent. An explicit link is a promise
                    // that the current deployment contains that exact file.
                    val content = requireNotNull(getIfPresent(fileUrl(rootUrl, relativePath), siteIndex)) {
                        "The existing public results site is missing $relativePath."
                    }
                    write(staging, relativePath, content)
                }
            }
    }

    // Remote catalog text must never change the scheme, authority or query of a request.
    private fun fileUrl(root: String, path: String): String =
        "$root/" + URI(null, null, "/$path", null).rawPath.removePrefix("/")

    private fun referencedPublicPaths(
        rootUrl: String,
        publishedPath: String,
        bytes: ByteArray
    ): List<String> {
        val document = requireNotNull(runCatching {
            Json.parseToJsonElement(bytes.toString(StandardCharsets.UTF_8))
        }.getOrNull()) { "Invalid results JSON in $publishedPath. Check the deployed site before retrying." }
        val base = URI.create(fileUrl(rootUrl, "$publishedPath/"))
        val root = URI.create("$rootUrl/")
        return document.artifactLinks()
            .mapNotNull { value ->
                if (value.substringAfterLast('.', "") !in referencedFileExtensions) {
                    return@mapNotNull null
                }
                val resolved = runCatching { base.resolve(value).normalize() }.getOrNull() ?: return@mapNotNull null
                if (
                    resolved.scheme != root.scheme ||
                    resolved.authority != root.authority ||
                    !resolved.path.startsWith(root.path)
                ) {
                    return@mapNotNull null
                }
                resolved.path.removePrefix(root.path).trimStart('/')
                    .takeIf { PublicResultsArtifactVerification.safePath(it) }
            }
    }

    // A club, runner or event name ending in ".pdf" is text, not an artifact reference.
    private fun JsonElement.artifactLinks(field: String? = null): List<String> =
        when (this) {
            is JsonPrimitive -> if (isString && field in linkFields) listOf(content) else emptyList()
            is JsonArray -> flatMap { it.artifactLinks(field) }
            is JsonObject -> entries.flatMap { (name, value) -> value.artifactLinks(name) }
        }

    private fun getIfPresent(url: String, siteIndex: ByteArray? = null): ByteArray? {
        val response = transport.send(CloudflarePagesHttpRequest(
            "GET", url, mapOf("Accept" to "*/*", "Cache-Control" to "no-cache, no-store")
        ))
        if (response.statusCode == 404) return null
        check(response.statusCode in 200..299) {
            "Could not synchronize the existing public results site: HTTP ${response.statusCode} for $url"
        }
        val bytes = response.bodyBytes
        require(bytes.size <= CloudflarePagesProtocol.MAX_ASSET_SIZE_BYTES) {
            "Existing public results file is larger than 25 MiB: $url"
        }
        // Pages can serve the homepage with HTTP 200 for missing files, including HTML
        // downloads. Compare bytes so genuine printable pages remain available.
        return bytes.takeUnless { it.contentEquals(siteIndex) }
    }

    private fun write(root: File, relativePath: String, bytes: ByteArray) {
        require(PublicResultsArtifactVerification.safePath(relativePath)) {
            "Unsafe public-results path: $relativePath"
        }
        val target = root.resolve(relativePath).canonicalFile
        require(target.path.startsWith(root.canonicalPath + File.separator)) {
            "Unsafe public-results path: $relativePath"
        }
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
    }

    private companion object {
        val linkFields = setOf("courseGraphics", "dataUrl", "diagram", "printDiagram", "elevationProfile", "route")
        val referencedFileExtensions = setOf("json", "html", "xml", "svg", "png", "webp", "pdf", "csv")
    }
}
