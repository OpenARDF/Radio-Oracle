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

package org.openardf.radiooracle.publicresults

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflarePagesSiteReader
import org.openardf.radiooracle.backend.publicresults.AndroidPublicResultsRemoteSynchronizer
import org.openardf.radiooracle.shared.publicresults.PublicResultsArtifactVerification
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflarePagesPublisher
import org.openardf.radiooracle.backend.publicresults.AndroidCloudflarePagesPublishSettings
import org.openardf.radiooracle.backend.publicresults.OkHttpCloudflarePagesTransport
import org.openardf.radiooracle.shared.publicresults.CloudflarePagesHttpResponse
import java.io.File
import java.net.URI
import java.nio.file.Files

class AndroidPublicResultsRemoteSynchronizerTest {
    // Run the app's real staging path. Only redirect public snapshot requests to the local HTTP fixture.
    private fun synchronize(server: MockWebServer, target: File) {
        val http = OkHttpCloudflarePagesTransport()
        val publisher = AndroidCloudflarePagesPublisher { request ->
            val uri = URI(request.url)
            if (uri.host == "api.cloudflare.com") {
                CloudflarePagesHttpResponse(200,
                    """{"success":true,"result":{"production_branch":"main","subdomain":"fixture.pages.dev","canonical_deployment":{"id":"old","url":"https://old.fixture.pages.dev"}}}""")
            } else {
                assertEquals("old.fixture.pages.dev", uri.host)
                assertNull(request.headers["Authorization"])
                http.send(request.copy(url = server.url(uri.rawPath).toString()))
            }
        }
        val settings = AndroidCloudflarePagesPublishSettings(projectName = "fixture", accountId = "test", apiToken = "token")
        val stage = publisher.stageForPublish(target, settings)
        try {
            stage.candidate.promote()
        } finally {
            stage.candidate.discard()
        }
    }

    @Test
    fun findsPublishedSeriesByStablePublicationId() {
        val server = MockWebServer()
        server.enqueue(
            ok(
                """{"races":[{"path":"championship-series","name":"Championship","start":"2026-08-13","generatedAt":"2026-08-11T22:47:21Z","resultCount":0,"unofficialResults":false,"publicationId":"series:series-1"}]}"""
            )
        )
        server.start()
        try {
            val publication = AndroidPublicResultsRemoteSynchronizer().findPublication(
                baseUrl = server.url("/").toString(),
                publicationId = "series:series-1"
            )

            assertEquals(server.url("/championship-series/").toString(), publication?.url)
            assertEquals("2026-08-11T22:47:21Z", publication?.publishedAtIso)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun returnsNullWhenPublicationIsNotInPublicCatalog() {
        val server = MockWebServer()
        server.enqueue(ok("""{"races":[]}"""))
        server.start()
        try {
            val publication = AndroidPublicResultsRemoteSynchronizer().findPublication(
                baseUrl = server.url("/").toString(),
                publicationId = "series:missing"
            )

            assertNull(publication)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun retainsSeriesMembersAndRealDownloadsWhenMissingFilesReturnTheHomepage() {
        assertRetainedDownloads(missingFilesReturnHomepage = true)
    }

    @Test
    fun retainsDownloadsWhenMissingFilesReturn404() {
        assertRetainedDownloads(missingFilesReturnHomepage = false)
    }

    private fun assertRetainedDownloads(missingFilesReturnHomepage: Boolean) {
        // An existing Pages site served its root index with HTTP 200 for absent series downloads.
        val homepage = """<a href="series/">Series</a>"""
        val pdf = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0, -1)
        val png = byteArrayOf(-119, 80, 78, 71, 0)
        val csv = "Bib,Time\n1,30:00\n"
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.requestUrl?.encodedPath) {
                    "/data/races.json" -> ok(
                        """{"races":[{"path":"series","name":"Series","start":"2026-07-27","generatedAt":"now","resultCount":1,"unofficialResults":false,"publicationId":"series:1"}]}"""
                    )
                    "/index.html" -> ok(homepage)
                    "/series/index.html" -> ok("<html>series</html>")
                    "/series/data/series-results.json" -> ok(
                        """
                        {
                          "races":[{
                            "dataUrl":"../race/data/public-results.json",
                            "courseGraphics":["../race/course-graphics/course-category.svg"]
                          }]
                        }
                        """.trimIndent()
                    )
                    "/race/index.html" -> ok(
                        """
                        <a href="downloads/split-results.pdf">PDF</a><a href="downloads/split-results.csv">CSV</a>
                        <img src="course-graphics/desktop-diagram.png?rev=1">
                        """.trimIndent()
                    )
                    "/race/course-graphics/desktop-diagram.png" -> MockResponse().setBody(Buffer().write(png))
                    "/race/downloads/split-results.pdf" -> MockResponse().setBody(Buffer().write(pdf))
                    "/race/downloads/split-results.csv" -> ok(csv)
                    "/race/data/event-summary.json" -> ok(
                        """{"courseGraphics":["course-graphics/course-category.svg"]}"""
                    )
                    "/race/data/public-results.json" -> ok("""{"categories":[]}""")
                    "/race/downloads/printable-results.html" -> ok("<html>print</html>")
                    "/race/course-graphics/course-category.svg" -> ok("<svg/>")
                    else -> if (missingFilesReturnHomepage) ok(homepage) else MockResponse().setResponseCode(404)
                }
        }
        server.start()
        val cache = Files.createTempDirectory("android-results-cache").toFile()
        try {
            val target = cache.resolve("mirror")

            synchronize(server, target)

            assertEquals(homepage, target.resolve("index.html").readText())
            assertFalse(target.resolve("series/downloads/printable-results.html").exists())
            assertFalse(target.resolve("series/data/public-results.json").exists())
            assertFalse(target.resolve("series/assets/site.js").exists())
            assertEquals(csv, target.resolve("race/downloads/split-results.csv").readText())
            assertArrayEquals(png, target.resolve("race/course-graphics/desktop-diagram.png").readBytes())
            assertArrayEquals(pdf, target.resolve("race/downloads/split-results.pdf").readBytes())
            assertTrue(target.resolve("series/data/series-results.json").isFile)
            assertTrue(target.resolve("race/data/public-results.json").isFile)
            assertTrue(target.resolve("race/downloads/printable-results.html").isFile)
            assertTrue(target.resolve("race/course-graphics/course-category.svg").isFile)
            PublicResultsArtifactVerification.manifest(AndroidCloudflarePagesSiteReader.read(target))
        } finally {
            cache.deleteRecursively()
            server.shutdown()
        }
    }

    @Test
    fun fallbackCannotStandInForARequiredEventPageOrDataFile() {
        val homepage = "<html>Home</html>"
        val missingFiles = mapOf(
            "/series/index.html" to "missing series/index.html",
            "/series/data/series-results.json" to "incomplete event directory: series",
            "/race/data/public-results.json" to "missing race/data/public-results.json"
        )
        for ((missingFile, expectedError) in missingFiles) {
            val server = MockWebServer()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.requestUrl?.encodedPath) {
                        missingFile -> ok(homepage)
                        "/data/races.json" -> ok(
                            """{"races":[{"path":"series","name":"Series","start":"2026-12-05","generatedAt":"now","resultCount":1,"unofficialResults":true}]}"""
                        )
                        "/series/index.html" -> ok("<html>Series</html>")
                        "/series/data/series-results.json" -> ok(
                            """{"races":[{"dataUrl":"../race/data/public-results.json"}]}"""
                        )
                        "/race/index.html" -> ok("<html>Race</html>")
                        "/race/data/event-summary.json" -> ok("{}")
                        "/race/data/public-results.json" -> ok("{}")
                        else -> ok(homepage)
                    }
            }
            server.start()
            val cache = Files.createTempDirectory("android-fallback-cache").toFile()
            try {
                val target = cache.resolve("mirror").also { it.mkdir() }
                val marker = target.resolve("keep.txt").also { it.writeText("keep") }

                val failure = runCatching {
                    synchronize(server, target)
                }.exceptionOrNull()

                assertTrue(failure is IllegalArgumentException)
                assertTrue(failure?.message.orEmpty().contains(expectedError))
                assertEquals("keep", marker.readText())
            } finally {
                cache.deleteRecursively()
                server.shutdown()
            }
        }
    }

    @Test
    fun missingCatalogOnAnExistingDeploymentCannotEraseHistory() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404))
        server.start()
        val cache = Files.createTempDirectory("existing-deployment").toFile()
        try {
            val target = cache.resolve("mirror").also { it.mkdir() }
            val marker = target.resolve("keep.txt").also { it.writeText("keep") }
            val failure = runCatching {
                synchronize(server, target)
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertEquals("keep", marker.readText())
        } finally {
            cache.deleteRecursively()
            server.shutdown()
        }
    }

    @Test
    fun rejectsMalformedRemoteCatalogWithoutReplacingLocalMirror() {
        val server = MockWebServer()
        server.enqueue(ok("""{"races":not-valid-json}"""))
        server.start()
        try {
            val target = Files.createTempDirectory("android-results-target").toFile()
            val marker = target.resolve("keep.txt").also { it.writeText("keep") }

            val failure = runCatching {
                synchronize(server, target)
            }.exceptionOrNull()

            assertTrue(failure is IllegalArgumentException)
            assertEquals("keep", marker.readText())
        } finally {
            server.shutdown()
        }
    }

    private fun ok(body: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)
}
