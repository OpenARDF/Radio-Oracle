/* MIT License - Copyright (c) 2026 OpenARDF contributors */
package org.openardf.radiooracle.shared.publicresults

import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus
import org.openardf.radiooracle.shared.publicresults.PublicResultsSiteCatalog.html

/** Render standings once at publication time. JavaScript adds filtering and disclosure only. */
internal object PublicResultsPage {
    private val downloads = listOf(
        "printable-results.html" to "Printable HTML", "split-results.pdf" to "Split Results PDF",
        "split-results.csv" to "Split Results CSV", "iof-result-list.xml" to "IOF XML",
        "final-results.json" to "Final JSON", "live-results.json" to "Live JSON"
    )

    fun event(data: PublicResultsDocument, status: PublicResultsPublicationStatus) =
        page(data.event.name, status, "site.js") {
            race(data, status, "", 0)
        }

    fun series(name: String, status: PublicResultsPublicationStatus, races: List<RenderedPublicResultsRace>) =
        page(name, status, "series-site.js") {
            append("""<header><h1>${html(name)}</h1><small>Race Series · ${races.size} races</small></header>""")
            append("""<div id="series-races">""")
            races.forEachIndexed { index, member ->
                race(member.publication, member.publicationStatus, "../${member.path}/", index + 1)
            }
            append("</div>")
        }

    private fun page(name: String, status: PublicResultsPublicationStatus, script: String, content: StringBuilder.() -> Unit) =
        buildString {
            append("""
                <!doctype html>
                <html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                <title>${html(name)} · ${status.displayLabel}</title>
                <link rel="stylesheet" href="assets/site.css"><script src="assets/$script" defer></script></head>
                <body><main><nav class="top"><a href="../">All published results</a><strong>${status.displayLabel}</strong></nav>
            """.trimIndent())
            content()
            append("</main></body></html>")
        }

    private fun StringBuilder.race(
        data: PublicResultsDocument, status: PublicResultsPublicationStatus,
        base: String, number: Int
    ) {
        val event = data.event
        val name = html(event.name)
        append("""<article aria-label="$name"><header><div>""")
        if (number == 0) append("<h1>$name</h1>")
        else append("""<small>Race $number · ${status.displayLabel}</small><h2><a href="$base">$name</a></h2>""")
        append("<time>${html(event.start.substringBefore('T').substringBefore(' '))}</time></div>")
        if (data.resultCount == 0) {
            append("""</header><section class="panel"><h2>${status.displayLabel} Coming Soon</h2>""")
            append("<p>Scheduled ${html(event.start.replace('T', ' '))}</p>")
            append("<p>Return after this race begins for ${status.displayLabel.lowercase()}.</p></section></article>")
            return
        }
        append("""<details><summary>Downloads</summary><nav aria-label="$name downloads">""")
        downloads.forEach { (file, label) -> append("""<a href="${base}downloads/$file">$label</a>""") }
        append("""</nav></details></header><dl><div><dt>Published results</dt><dd>${data.resultCount}</dd></div>""")
        append("<div><dt>Categories</dt><dd>${data.categories.size}</dd></div></dl>")
        if (data.publicationNotice.isNotEmpty()) append("""<p class="notice">${html(data.publicationNotice)}</p>""")
        append("""
            <section class="panel results"><div class="heading"><h3>Results</h3>
            <div class="filter" hidden><input aria-label="Filter results" type="search" placeholder="Filter results">
            <button type="button" disabled>Clear filter</button></div></div>
            <p role="status" hidden>No matching results.</p>
        """.trimIndent())
        data.categories.forEachIndexed { index, category ->
            category(category, "r$number-c$index", base)
        }
        append("</section>")
        awards("National awards", data.awards.usaAwards)
        awards("Region 2 awards", data.awards.region2Awards)
        append("<footer>Updated <time>${html(data.generatedAt)}</time> · Radio-Oracle</footer></article>")
    }

    private fun StringBuilder.category(group: PublicResultsDocument.Category, key: String, base: String) {
        val format = group.format
        val radio = format.radio
        val fields = when {
            radio -> listOf("Status", "Foxes scored", "Runtime", "Route order")
            format.ordered -> listOf("Status", "Runtime", "Behind")
            else -> listOf("Status", "Points", "Runtime", "Punch order")
        }
        val heading = group.heading?.let(::html) ?: "${html(group.name)} <span>(${group.results.size})</span>"
        append("""<section class="category"><h4>$heading</h4><small>${format.title}</small>""")
        group.course?.let { append("<small>${html(it)}</small>") }
        group.ideal?.let { append("""<p class="ideal">Ideal time · ${html(it)}</p>""") }
        if (format.ordered) append("""<button type="button" class="cumulative" hidden aria-pressed="false">Hide cumulative times</button>""")
        group.diagram?.let { path ->
            val url = base + html(path)
            append("""<figure class="course-diagram" aria-label="2D Course Diagrams"><a href="$url">""")
            append("""<img loading="lazy" src="$url" alt="${html(group.name)} course"></a>""")
            group.printDiagram?.let { append("""<a href="$base${html(it)}">Download PNG</a>""") }
            // Keep map and profile together as filters move a shared course between categories.
            group.elevationProfile?.let { profile ->
                val image = base + html(profile)
                append("""<figure><figcaption>Elevation profile · Saved course route</figcaption><a href="$image"><img class="elevation" loading="lazy" src="$image" alt="Elevation profile for ${html(group.name)}"></a></figure>""")
            } ?: append("<figcaption>Elevation profile unavailable · Incomplete route elevations</figcaption>")
            append("</figure>")
        }
        table("standings", group.name, listOf("Place", "Competitor") + fields)
        group.results.forEachIndexed { index, row ->
            val id = "$key-s$index"
            val name = html(row.competitor)
            val order = row.splits.mapNotNull { it.station }.joinToString(",")
            append("""<tr class="runner" data-order="$order">""")
            cell("Place", row.place)
            append("""<td class="competitor"><span>$name</span><button type="button" hidden aria-controls="$id">$name</button>""")
            if (row.club.isNotBlank()) append("<small>${html(row.club)}</small>")
            if (row.bib.isNotBlank()) append("<small>Bib ${html(row.bib)}</small>")
            row.routeLengthText?.let { append("""<small class="route-length">${html(it)}</small>""") }
            append("</td>")
            val values = when {
                radio -> listOf(row.status, row.points, row.runtime, row.punches)
                format.ordered -> listOf(row.status, displayTime(row.runtime), row.behind ?: "–")
                else -> listOf(row.status, row.score?.display() ?: "–", displayTime(row.runtime), row.punches)
            }
            fields.forEachIndexed { i, field -> cell(field, values[i]) }
            append("""</tr><tr class="detail" id="$id"><td colspan="${fields.size + 2}">""")
            append("""<div class="split-body">""")
            if (row.splits.isEmpty()) append("<small>No split details available.</small>") else splits(row, radio)
            row.route?.let { path ->
                val url = base + html(path)
                append("""<figure class="runner-route"><a href="$url"><img loading="lazy" src="$url" alt="Route for $name"></a>""")
                append("<figcaption>Recorded punch order · Straight lines between known positions</figcaption></figure>")
            }
            append("</div></td></tr>")
        }
        append("</tbody></table></section>")
    }

    private fun StringBuilder.splits(row: PublicResultsDocument.Row, radio: Boolean) {
        val labels = listOf("From", "Control", "Status", "Leg time", "Total", "Leg place")
        table("splits", "Splits for ${row.competitor}", labels)
        row.splits.forEach { leg ->
            append(leg.legKey?.let { """<tr data-leg="$it">""" } ?: "<tr>")
            val status = if (radio && leg.status == "OK") leg.loop ?: "–"
                else listOfNotNull(leg.loop, leg.status).joinToString(" · ")
            val values = listOf(leg.from, leg.control, status, displayTime(leg.legTime), displayTime(leg.cumulativeTime),
                leg.legPlace.ifBlank { "–" })
            labels.forEachIndexed { i, label -> cell(label, values[i]) }
            append("</tr>")
        }
        append("</tbody></table>")
    }

    // Compact only the visible clock. Published split timestamps retain their export format.
    private fun displayTime(value: String): String = value.removePrefix("00:").removePrefix("0")

    private fun StringBuilder.awards(title: String, groups: List<PublicResultsDocument.AwardGroup>) {
        if (groups.isEmpty()) return
        val labels = listOf("Award", "Award place", "Overall place", "Competitor", "Club", "Points", "Runtime")
        append("""<section class="panel awards-panel"><h3>$title</h3>""")
        groups.forEach { group ->
            append("<h4>${html(group.name)}</h4>")
            table("standings", "$title · ${group.name}", labels)
            group.winners.forEach { winner ->
                append("""<tr class="winner">""")
                val values = listOf(winner.awardLevel, winner.awardPlace, winner.overallPlace, winner.competitor,
                    winner.club, winner.points, winner.runtime)
                labels.forEachIndexed { i, label -> cell(label, values[i]) }
                append("</tr>")
            }
            append("</tbody></table>")
        }
        append("</section>")
    }

    private fun StringBuilder.table(kind: String, name: String, columns: List<String>) {
        append("""<table class="$kind" aria-label="${html(name)}">""")
        if (kind == "splits") append("<caption>${html(name)}</caption>")
        append("<thead><tr>")
        columns.forEach { append("""<th scope="col">$it</th>""") }
        append("</tr></thead><tbody>")
    }

    private fun StringBuilder.cell(label: String, value: String) {
        append("""<td data-label="$label">${html(value)}</td>""")
    }
}
