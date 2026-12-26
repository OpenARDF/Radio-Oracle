package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.json.jsonObject
import java.net.URI
import kotlin.test.*

class CloudflarePagesBranchTest {
    @Test fun courseDownloadsHaveExplicitMediaTypes() {
        // The public site sends nosniff on every file, including the PDF with the profile.
        assertEquals("application/pdf", CloudflarePagesProtocol.contentType("downloads/split-results.pdf"))
        assertEquals("image/svg+xml", CloudflarePagesProtocol.contentType("course-graphics/course-a-elevation.svg"))
    }

    private val request = CloudflarePagesPublishRequest("fixture", "Fix/Print", "account", "test-token")
    private val site = CloudflarePagesSite(listOf(
        CloudflarePagesAsset("index.html", "results".toByteArray(), "text/html"),
        CloudflarePagesAsset("data/races.json", """{"races":[]}""".toByteArray(), "application/json")
    ))

    // Both hosts serve identical files. Verification must still select the configured branch.
    private class Pages(val site: CloudflarePagesSite) : CloudflarePagesHttpTransport {
        val publicHosts = mutableSetOf<String>()
        var projectReads = 0
        var creates = 0
        var concurrentPublish = false
        override fun send(request: CloudflarePagesHttpRequest): CloudflarePagesHttpResponse {
            val uri = URI(request.url)
            if (uri.host != "api.cloudflare.com") {
                assertNull(request.headers["Authorization"])
                publicHosts += uri.host
                val bytes = site.assets.single { "/${it.relativePath}" == uri.path }.content
                return CloudflarePagesHttpResponse(200, "", bytes)
            }
            val result = when {
                uri.path.endsWith("/projects/fixture") -> {
                    projectReads++
                    val id = if (concurrentPublish && projectReads > 1) "newer" else "previous"
                    """{"production_branch":"release","subdomain":"fixture.pages.dev","canonical_deployment":{"id":"$id","url":"https://$id.fixture.pages.dev"}}"""
                }
                uri.path.endsWith("/deployments") && request.method == "GET" -> "[]"
                uri.path.endsWith("/upload-token") -> """{"jwt":"test"}"""
                uri.path.endsWith("/check-missing") -> "[]"
                uri.path.endsWith("/upsert-hashes") -> "null"
                uri.path.endsWith("/deployments") -> {
                    creates++
                    """{"id":"created","url":"https://created.fixture.pages.dev"}"""
                }
                else -> error("Unexpected request $uri")
            }
            return CloudflarePagesHttpResponse(200, """{"success":true,"result":$result,"result_info":{"total_pages":1}}""")
        }
    }

    @Test fun previewVerificationAndPublishedLinkNeverUseProduction() {
        val pages = Pages(site)
        val result = CloudflarePagesPublisher(pages, 1).publish(request, site)
        assertEquals(setOf("fix-print.fixture.pages.dev"), pages.publicHosts)
        assertEquals("https://fix-print.fixture.pages.dev", result.url)
    }

    @Test fun productionBranchComesFromProjectSettings() {
        val pages = Pages(site)
        val result = CloudflarePagesPublisher(pages, 1).publish(request.copy(branch = "release"), site)
        assertEquals("https://fixture.pages.dev", result.url)
        assertTrue(pages.projectReads >= 2)
    }

    @Test fun anotherDevicePublishingBeforeDeploymentStopsTheOverwrite() {
        val pages = Pages(site).apply { concurrentPublish = true }
        assertFailsWith<IllegalStateException> {
            CloudflarePagesPublisher(pages, 1).publish(request.copy(branch = "release"), site)
        }
        assertEquals(0, pages.creates)
    }

    @Test fun retryRestagesFromTheWinnerAfterAnotherDevicePublishes() {
        val pages = Pages(site).apply { concurrentPublish = true }
        val publisher = CloudflarePagesPublisher(pages, 1)
        val production = request.copy(branch = "release")
        val mirror = java.nio.file.Files.createTempDirectory("deployment-retry")
        try {
            val first = publisher.stageForPublish(production, mirror, true)
            try {
                assertFailsWith<IllegalStateException> { publisher.publish(production, site, first.target) }
                assertEquals(0, pages.creates)
            } finally {
                first.candidate.discard()
            }
            val retry = publisher.stageForPublish(production, mirror, true)
            try {
                assertEquals("newer", retry.target.deploymentId)
                publisher.publish(production, site, retry.target)
                assertEquals(1, pages.creates)
                assertEquals(setOf("previous.fixture.pages.dev", "newer.fixture.pages.dev", "fixture.pages.dev"), pages.publicHosts)
            } finally {
                retry.candidate.discard()
            }
        } finally {
            mirror.toFile().deleteRecursively()
        }
    }

    @Test fun aPendingDeploymentPreventsStagingOverTheStillVisiblePreviousVersion() {
        // A submitted deployment can still be building when a second device checks the project.
        val project = """{"result":{"production_branch":"release","subdomain":"fixture.pages.dev",
            "canonical_deployment":{"id":"old","url":"https://old.fixture.pages.dev"},
            "latest_deployment":{"environment":"production","latest_stage":{"status":"active"}}}}"""
        assertFailsWith<IllegalStateException> {
            CloudflarePagesTargets.resolve("release") { kotlinx.serialization.json.Json.parseToJsonElement(project).jsonObject }
        }
    }

    @Test fun paginatedPreviewLookupRequiresAnExactBranchOwner() {
        for (branch in listOf("Fix/Print", "fix-print")) {
            val pages = Pages(site)
            val publisher = CloudflarePagesPublisher(CloudflarePagesHttpTransport { request ->
                val uri = URI(request.url)
                if (!uri.path.endsWith("/deployments")) return@CloudflarePagesHttpTransport pages.send(request)
                assertTrue(uri.query.contains("env=preview"))
                val preview = if (uri.query.endsWith("page=1")) """{"aliases":["other.fixture.pages.dev"]}"""
                else """{"id":"old","url":"https://old.fixture.pages.dev","aliases":["https://fix-print.fixture.pages.dev"],
                    "deployment_trigger":{"metadata":{"branch":"Fix/Print"}}}"""
                CloudflarePagesHttpResponse(200, """{"success":true,"result":[$preview],"result_info":{"total_pages":2}}""")
            })
            if (branch == request.branch) {
                val target = publisher.resolveTarget(request)
                assertEquals("https://old.fixture.pages.dev", target.snapshotUrl)
                assertEquals("https://fix-print.fixture.pages.dev", target.publicUrl)
            } else {
                assertFailsWith<IllegalArgumentException> { publisher.resolveTarget(request.copy(branch = branch)) }
            }
        }
    }

    @Test fun missingDiagramOrMalformedSeriesCannotSilentlyStripAnArchive() {
        for (data in listOf("""{"courseGraphics":["course-graphics/missing.svg"]}""", "{broken")) {
            val mirror = java.nio.file.Files.createTempDirectory("remote-failure").toFile()
            val pages = Pages(site)
            val publisher = CloudflarePagesPublisher(CloudflarePagesHttpTransport { http ->
                val uri = URI(http.url)
                if (uri.host == "api.cloudflare.com") return@CloudflarePagesHttpTransport pages.send(http)
                val body = when (uri.path) {
                    "/index.html" -> "home"
                    "/data/races.json" -> """{"races":[{"name":"Series","path":"series","start":"now","generatedAt":"now","resultCount":1,"unofficialResults":true}]}"""
                    "/series/index.html" -> "series"
                    "/series/data/series-results.json" -> data
                    else -> null
                }
                CloudflarePagesHttpResponse(if (body == null) 404 else 200, body.orEmpty())
            })
            try {
                val marker = mirror.resolve("previous").also { it.writeText("saved") }
                assertFailsWith<IllegalArgumentException> {
                    val stage = publisher.stageForPublish(request.copy(branch = "release"), mirror.toPath(), true)
                    stage.candidate.discard()
                }
                assertEquals("saved", marker.readText())
            } finally {
                mirror.deleteRecursively()
            }
        }
    }
}
