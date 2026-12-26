package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.Serializable
import java.net.URI
import java.security.MessageDigest

@Serializable
data class PublicResultsArtifact(val path: String, val size: Int, val sha256: String)

@Serializable
data class PublicResultsArtifactManifest(val version: Int = 1, val artifacts: List<PublicResultsArtifact>)

/** Public bytes only. This inventory never includes passwords, course provenance, or private race files. */
object PublicResultsArtifactVerification {
    private val siteRoot = URI("https://public.invalid/")
    private val htmlLink = Regex("""(?:src|href)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun manifest(site: CloudflarePagesSite): PublicResultsArtifactManifest {
        val paths = site.assets.map { it.relativePath }.toSet()
        require(paths.containsAll(listOf("index.html", "data/races.json"))) { "The public site is missing its index or catalog." }
        site.assets.forEach { asset ->
            require(safePath(asset.relativePath)) { "Unsafe public artifact path." }
            require(asset.hash == CloudflarePagesProtocol.assetHash(asset.relativePath, asset.content)) { "A public artifact changed after it was selected for upload." }
            if (asset.relativePath.endsWith(".html")) {
                linkedArtifactPaths(asset.relativePath, asset.content).forEach { path ->
                    require(path in paths) { "Public page ${asset.relativePath} references a missing artifact: $path" }
                }
            }
        }
        return PublicResultsArtifactManifest(artifacts = site.assets.sortedBy { it.relativePath }.map {
            PublicResultsArtifact(it.relativePath, it.content.size, digest(it.content))
        })
    }

    /**
     * Both retention and pre-upload validation resolve links from the containing HTML page.
     * Directory links refer to index.html, and query strings and fragments do not name files.
     */
    fun linkedArtifactPaths(pagePath: String, html: ByteArray): List<String> {
        val base = siteRoot.resolve(pagePath)
        return htmlLink.findAll(html.toString(Charsets.UTF_8)).mapNotNull { match ->
            val reference = match.groupValues[1].replace("&amp;", "&")
            if (reference.startsWith('#')) return@mapNotNull null
            val target = runCatching { base.resolve(reference) }.getOrNull() ?: return@mapNotNull null
            if (target.host != base.host) return@mapNotNull null
            val path = target.path.removePrefix("/")
            if (path.isEmpty() || path.endsWith('/')) "${path}index.html" else path
        }.toList()
    }

    /** Independent downloader seam: exact binary content, including PNG/PDF, must match the frozen inventory. */
    fun verify(manifest: PublicResultsArtifactManifest, fetch: (String) -> ByteArray): List<String> {
        require(manifest.version == 1 && manifest.artifacts.isNotEmpty() &&
            manifest.artifacts.map { it.path }.distinct().size == manifest.artifacts.size &&
            manifest.artifacts.all { safePath(it.path) && it.size >= 0 && it.sha256.matches(Regex("[0-9a-f]{64}")) }) { "Invalid public artifact inventory." }
        return manifest.artifacts.mapNotNull { expected ->
            val actual = runCatching { fetch(expected.path) }.getOrNull()
            expected.path.takeIf { actual == null || !matches(expected, actual) }
        }
    }

    internal fun matches(expected: PublicResultsArtifact, actual: ByteArray): Boolean =
        actual.size == expected.size && digest(actual) == expected.sha256

    // The remote archive reader must reject the same paths as the final upload validator.
    internal fun safePath(path: String): Boolean = path.isNotBlank() && !path.startsWith('/') && '\\' !in path &&
        path.split('/', '\\').none { it.isBlank() || it == "." || it == ".." } &&
        path.none { it == '?' || it == '#' || it == ':' || it == '%' }

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
