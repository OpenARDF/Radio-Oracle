package org.openardf.radiooracle.shared.publicresults

import kotlinx.serialization.json.*
import java.net.URI

/**
 * The stable URL is for visitors and fresh verification. Retention reads one immutable
 * deployment so a concurrent publication cannot mix two generations of the archive.
 * A null deployment means Pages positively identified a branch with no prior publication.
 */
@ConsistentCopyVisibility
data class CloudflarePagesTarget internal constructor(
    val publicUrl: String,
    val deploymentId: String?,
    val snapshotUrl: String?
)

internal object CloudflarePagesTargets {
    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")

    fun resolve(branch: String, get: (String) -> JsonObject): CloudflarePagesTarget {
        val project = get("").getValue("result").jsonObject
        val production = requireNotNull(project.string("production_branch")) {
            "Cloudflare did not identify the production branch."
        }
        val domain = project.string("subdomain")?.lowercase().orEmpty()
        require(domain.endsWith(".pages.dev") && label.matches(domain.removeSuffix(".pages.dev"))) {
            "Cloudflare did not return a valid Pages project domain."
        }
        if (branch == production) {
            // The canonical pointer can still show the last successful release while a
            // different device's upload is awaiting activation.
            (project["latest_deployment"] as? JsonObject)
                ?.takeIf { it.string("environment") == "production" }
                ?.let(::checkSettled)
            val current = requireNotNull(project["canonical_deployment"]) {
                "Cloudflare did not identify the current production deployment."
            }
            return target(domain, domain, current.takeUnless { it is JsonNull }?.jsonObject)
        }

        // Cloudflare lowercases the branch and replaces each non-alphanumeric with '-'.
        val alias = branch.lowercase().replace(Regex("[^a-z0-9]"), "-")
        require(label.matches(alias)) { "The selected branch cannot form a valid Pages preview alias." }
        val host = "$alias.$domain"
        return target(host, domain, preview(branch, host, get))
    }

    private fun preview(branch: String, host: String, get: (String) -> JsonObject): JsonObject? {
        var page = 1
        var foundBranch = false
        while (true) {
            val response = get("/deployments?env=preview&page=$page")
            val deployments = response.getValue("result").jsonArray
            for (item in deployments) {
                val deployment = item.jsonObject
                val owner = (deployment["deployment_trigger"] as? JsonObject)
                    ?.let { it["metadata"] as? JsonObject }?.string("branch")
                if (owner == branch) {
                    checkSettled(deployment)
                    foundBranch = true
                }
                val aliases = deployment["aliases"] as? JsonArray
                if (aliases.orEmpty().any { it.jsonPrimitive.content.removePrefix("https://").trimEnd('/') == host }) {
                    require(owner == branch) { "The Pages preview alias belongs to a different branch. Choose a unique branch name." }
                    return deployment
                }
            }
            // Do not interpret a truncated list as proof that a preview is new.
            val info = response["result_info"] as? JsonObject
            val pages = info?.get("total_pages")?.jsonPrimitive?.intOrNull
            if (deployments.isEmpty() || (pages != null && page >= pages)) break
            require(pages != null && page < 1000) { "Could not confirm the full list of Pages previews." }
            page++
        }
        require(!foundBranch) { "The existing Pages preview has no active alias. Check its deployment before retrying." }
        return null
    }

    private fun checkSettled(deployment: JsonObject) {
        val status = (deployment["latest_stage"] as? JsonObject)?.string("status")
        check(status !in setOf("idle", "active", "queued", "pending")) {
            "Cloudflare is still deploying this branch. Wait for it to finish and retry."
        }
    }

    private fun target(host: String, domain: String, deployment: JsonObject?): CloudflarePagesTarget {
        if (deployment == null) return CloudflarePagesTarget("https://$host", null, null)
        val id = requireNotNull(deployment.string("id")) { "Missing Pages deployment identity." }
        val url = URI.create(deployment.string("url").orEmpty())
        val snapshotHost = url.host.orEmpty()
        require(snapshotHost.endsWith(".$domain") && label.matches(snapshotHost.removeSuffix(".$domain")) &&
            url.toString().trimEnd('/') == "https://$snapshotHost") { "Invalid Pages deployment address." }
        return CloudflarePagesTarget("https://$host", id, "https://$snapshotHost")
    }

    private fun JsonObject.string(key: String): String? =
        (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}
