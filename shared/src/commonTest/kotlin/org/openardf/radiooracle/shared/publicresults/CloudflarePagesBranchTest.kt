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
        var previousFiles = """{"/index.html":"home","/data/races.json":"catalog"}"""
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
                uri.path.contains("/deployments/") ->
                    """{"id":"${uri.path.substringAfterLast('/')}","files":$previousFiles}"""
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

    @Test fun removedArtifactsMustDisappearEvenWhenAllCurrentBytesMatch() {
        // Unlinked files are still reachable by bookmarked URLs. Pages sometimes serves the
        // current homepage with 200 for a missing file, but any other 200 needs investigation.
        for (response in listOf("stale", "home", "404", "410", "503", "offline", "delayed")) {
            val pages = Pages(site).apply { previousFiles = """{"/index.html":"a","/old/profile.svg":"b"}""" }
            var probes = 0
            val publisher = CloudflarePagesPublisher(CloudflarePagesHttpTransport { http ->
                val uri = URI(http.url)
                if (uri.path != "/old/profile.svg") return@CloudflarePagesHttpTransport pages.send(http)
                assertEquals("fixture.pages.dev", uri.host)
                assertNull(http.headers["Authorization"])
                assertTrue(uri.query.startsWith("roverify="))
                probes++
                when (response) {
                    "offline" -> error("Network unavailable")
                    "home" -> CloudflarePagesHttpResponse(200, "results")
                    "delayed" -> CloudflarePagesHttpResponse(if (probes == 1) 200 else 404, "old")
                    else -> CloudflarePagesHttpResponse(response.toIntOrNull() ?: 200, "old")
                }
            }, 2, {})
            fun publish() = publisher.publish(request.copy(branch = "release"), site)
            if (response in listOf("stale", "503", "offline")) {
                val failure = assertFailsWith<IllegalArgumentException> { publish() }
                val message = failure.message.orEmpty()
                assertTrue("created" in message && "previous" in message && "removed" in message)
                assertFalse(request.apiToken in message)
            } else publish()
            assertEquals(if (response in listOf("home", "404", "410")) 1 else 2, probes)
            assertEquals(1, pages.creates)
        }
    }

    @Test fun invalidPriorInventoryStopsBeforeDeployment() {
        for (files in listOf("null", "{}", """{"/../other.svg":"a"}""", """{"//other.invalid/a":"b"}""")) {
            val pages = Pages(site).apply { previousFiles = files }
            assertFailsWith<IllegalArgumentException> {
                CloudflarePagesPublisher(pages, 1).publish(request.copy(branch = "release"), site)
            }
            assertEquals(0, pages.creates)
        }
    }

    @Test fun interruptedUploadLeavesThePriorMirrorAndDeploymentAlone() {
        val pages = Pages(site)
        val publisher = CloudflarePagesPublisher(CloudflarePagesHttpTransport { http ->
            when {
                http.url.endsWith("/check-missing") ->
                    CloudflarePagesHttpResponse(200, """{"success":true,"result":["${site.assets.first().hash}"]}""")
                http.url.endsWith("/assets/upload") -> throw java.io.IOException("Disconnected")
                else -> pages.send(http)
            }
        })
        val mirror = java.nio.file.Files.createTempDirectory("interrupted-upload").toFile()
        try {
            val home = mirror.resolve("index.html").also { it.writeText("previous") }
            val production = request.copy(branch = "release")
            val stage = publisher.stageForPublish(production, mirror.toPath(), false)
            try {
                stage.candidate.stagingDirectory.resolve("index.html").toFile().writeText("replacement")
                assertFailsWith<java.io.IOException> { publisher.publish(production, site, stage.target) }
            } finally {
                stage.candidate.discard()
            }
            assertEquals(0, pages.creates)
            assertEquals("previous", home.readText())
        } finally {
            mirror.deleteRecursively()
        }
    }

    @Test fun aCredentialInAnyUploadPartStopsBeforeSendingAssets() {
        val auth = request.copy(accountId = "0123456789abcdef0123456789abcdef", apiToken = "private-token-should-never-appear")
        for (leak in listOf(auth.apiToken, auth.accountId, "ROCF1|example-transfer")) {
            val bytes = byteArrayOf(-1, 0) + leak.encodeToByteArray()
            for (candidate in listOf(site.copy(headersFile = bytes), site.copy(redirectsFile = bytes),
                site.copy(assets = site.assets + CloudflarePagesAsset("race/file.pdf", bytes, "application/pdf")),
                site.copy(assets = site.assets + CloudflarePagesAsset("race/$leak.svg", byteArrayOf(1), "image/svg+xml")))) {
                var sent = 0
                val publisher = CloudflarePagesPublisher({ sent++; Pages(site).send(it) }, 1)
                val failure = assertFailsWith<IllegalArgumentException> { publisher.publish(auth, candidate) }
                assertFalse(leak in failure.message.orEmpty())
                assertEquals(0, sent)
            }
        }
    }

    @Test fun retainingOlderDownloadsCannotRepublishPrivateFields() {
        // A new race can be safe while an unrelated race in the synchronized archive is not.
        for ((path, text) in listOf(
            "data/final-results.json" to """{"competitors":[{"si_number":"123456","result":{}}]}""",
            "downloads/live-results.json" to """[{"competitor_index":"privatePerson","result":{}}]""",
            "downloads/final-results.json" to """{"competitors":[{"first_name":"PendingName"}]}""",
            "data/public-results.json" to """{"competitor":"Practice SI 123456"}""",
            "data/public-results.json" to """{"categories":[{"results":[{"competitor":"Practice SI\u0020123456"}]}]}""",
            "data/public-results.json" to """{"categories":[{"results":[{"siNumber":123456}]}]}""",
            "data/public-results.json" to """{"awards":{"winners":[{"competitor_index":"privatePerson"}]}}""",
            "downloads/iof-result-list.xml" to "<Person><Id>privatePerson</Id></Person>",
            "downloads/iof-result-list.xml" to "<Person><Name/><BirthDate>1983-01-01</BirthDate></Person>",
            "downloads/iof-result-list.xml" to "<Person><Name/><Contact type=\"Email\"/></Person>",
            "downloads/iof-result-list.xml" to "<Result><ControlCard>123456</ControlCard></Result>",
            "downloads/printable-results.html" to "<table><tr><th>Person ID</th></tr></table>",
            "downloads/split-results.csv" to "Place;Competitor;SI;SI Code\n1;Runner;123456;31",
            "downloads/split-results.pdf" to "%PDF-1.4\n(SI) Tj\n(123456) Tj"
        )) {
            val report = if (path.endsWith(".xml")) """<ResultList iofVersion="3.0">$text</ResultList>""" else text
            val candidate = site.copy(assets = site.assets + CloudflarePagesAsset("older/$path",
                report.encodeToByteArray(), CloudflarePagesProtocol.contentType(path)))
            var sent = 0
            val publisher = CloudflarePagesPublisher({ sent++; Pages(candidate).send(it) }, 1)
            val failure = assertFailsWith<IllegalArgumentException>(path) { publisher.publish(request, candidate) }
            assertTrue("privacy" in failure.message.orEmpty())
            assertFalse("123456" in failure.message.orEmpty())
            assertEquals(0, sent)
        }
    }

    @Test fun publicStationCodesAndClassIdsAreNotPersonalIdentifiers() {
        val reports = mapOf(
            "data/public-results.json" to """{"name":"SI 31","categories":[]}""",
            "downloads/iof-result-list.xml" to
                """<ResultList iofVersion="3.0"><Class><Id>31</Id></Class><Person><Name/></Person></ResultList>""",
            "downloads/split-results.csv" to "Name,SI Code,Leg Time\nRunner,31,0:45"
        )
        val candidate = site.copy(assets = site.assets + reports.map { (path, value) ->
            CloudflarePagesAsset(path, value.encodeToByteArray(), CloudflarePagesProtocol.contentType(path))
        })
        CloudflarePagesPublisher(Pages(candidate), 1).publish(request, candidate)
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
