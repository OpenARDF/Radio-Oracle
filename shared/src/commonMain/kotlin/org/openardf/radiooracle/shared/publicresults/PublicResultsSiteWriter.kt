/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import java.io.File

/**
 * Both publishers write into a staged directory. Each platform owns its staging lifecycle
 * and verifies that a directory belongs to the generated site before allowing removal.
 */
class PublicResultsSiteWriter(private val root: File, private val removeGenerated: (String) -> Unit) {
    fun writeRace(race: RenderedPublicResultsRace, at: String) =
        write(race.catalogEntry(at), mapOf(race.path to race.files), emptySet())

    fun writeSeries(series: RenderedPublicResultsSeries, at: String) {
        val directories = series.races.associate { it.path to it.files }
        require(directories.size == series.races.size && series.path !in directories) {
            "Two races or the series use the same public path. Give each race a distinct name or date."
        }
        write(series.catalogEntry(at), directories + (series.path to series.files),
            series.races.mapTo(mutableSetOf()) { it.publicationId })
    }

    private fun write(
        entry: PublishedPublicResultsEntry,
        directories: Map<String, Map<String, ByteArray>>,
        memberIds: Set<String>
    ) {
        val catalog = root.resolve("data/races.json").takeIf(File::isFile)?.readText()
        val existing = PublicResultsSiteCatalog.parse(catalog)
        // Members previously listed as individual events now appear under the series.
        val (members, retained) = existing.partition { it.publicationId in memberIds || it.path in directories }
        val merge = PublicResultsSiteCatalog.merge(retained, entry)
        val replaced = members.map { it.path } + merge.replacedPaths + directories.keys
        replaced.distinct().forEach(removeGenerated)
        directories.forEach { (name, files) ->
            files.forEach { (path, content) -> writeFile("$name/$path", content) }
        }
        writeFile("data/races.json", PublicResultsSiteCatalog.encode(merge.entries).encodeToByteArray())
        writeFile("index.html", PublicResultsSiteCatalog.rootIndexHtml(merge.entries).encodeToByteArray())
        writeFile("_headers", PublicResultsSiteRenderer.headersText().encodeToByteArray())
    }

    private fun writeFile(relativePath: String, bytes: ByteArray) {
        val target = root.resolve(relativePath).canonicalFile
        require(target.path.startsWith(root.canonicalPath + File.separator)) {
            "Unsafe public-results path: $relativePath"
        }
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
    }
}
