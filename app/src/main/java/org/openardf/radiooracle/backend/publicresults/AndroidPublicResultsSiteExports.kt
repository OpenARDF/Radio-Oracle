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

import org.openardf.radiooracle.shared.publicresults.PublicResultsRaceRenderRequest
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteRenderer
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteWriter
import java.io.File

data class AndroidPublicResultsExport(
    val directory: File,
    val eventPath: String
)

/** Android owns the staged mirror and its deletion checks. Both apps use the same public files. */
object AndroidPublicResultsSiteExports {
    fun exportRace(
        directory: File,
        race: PublicResultsRaceRenderRequest,
        generatedAtIso: String,
        appVersion: String
    ): AndroidPublicResultsExport {
        directory.mkdirs()
        val rendered = PublicResultsSiteRenderer.renderRace(
            request = race,
            generatedAtIso = generatedAtIso,
            appVersion = appVersion
        )
        writer(directory).writeRace(rendered, generatedAtIso)
        return AndroidPublicResultsExport(directory, rendered.path)
    }

    fun exportSeries(
        directory: File,
        seriesId: String,
        seriesName: String,
        races: List<PublicResultsRaceRenderRequest>,
        generatedAtIso: String,
        appVersion: String
    ): AndroidPublicResultsExport {
        require(races.isNotEmpty()) {
            "The Race Series does not contain any races to publish."
        }
        directory.mkdirs()
        val renderedRaces = races.map { race ->
            PublicResultsSiteRenderer.renderRace(
                request = race,
                generatedAtIso = generatedAtIso,
                appVersion = appVersion
            )
        }
        val renderedSeries = PublicResultsSiteRenderer.renderSeries(
            seriesId = seriesId,
            seriesName = seriesName,
            races = renderedRaces,
            generatedAtIso = generatedAtIso
        )
        writer(directory).writeSeries(renderedSeries, generatedAtIso)
        return AndroidPublicResultsExport(directory, renderedSeries.path)
    }

    private fun writer(root: File) = PublicResultsSiteWriter(root) { path ->
        AndroidPublicResultsSiteMirror.deleteGeneratedSiteDirectory(root, path)
    }
}
