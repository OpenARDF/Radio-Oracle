// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Path
import java.util.UUID
import org.openardf.radiooracle.shared.event.*

// Retain matches for races with no additions yet, but only while reviewing this download.
internal data class WordPressRaceMatches(val eventId: String, val snapshotId: String, val files: Map<String, String>)

/** The modal preview owns a fixed set of targets. A refresh or target change discards approvals. */
internal class DesktopWordPressImport(
    val targets: List<DesktopSpreadsheetCompetitorImportTarget>,
    val manifest: Path?,
    private val store: EventSeriesStore = DesktopEventSeriesFiles,
    val reviewOnly: Boolean = false,
    val priorMatches: WordPressRaceMatches? = null
) {
    // Pair the reviewed in-memory model with the actual file contents. Reject an older unsaved
    // view of a series member before recording its fingerprint for the transactional writer.
    private val fingerprints = targets.mapNotNull { target ->
        val path = target.path ?: return@mapNotNull null
        val fingerprint = store.eventFingerprint(path)
        // A standalone file may have local unsaved work. Only series writes go straight to disk.
        require(manifest == null || store.readEvent(path) == target.projectFile) {
            "Save or reload the series before importing."
        }
        path to fingerprint
    }.toMap()

    // The last selection of a race may have disappeared entirely from the new summary.
    fun linkedTargets(event: RegistrationEvent) = targets.flatMap { target ->
        target.projectFile.raceData.competitorData.registrations()
            .mapNotNull { it.competitorCategory.competitor.registrationLink }
            .filter { it.eventId == event.id }.map { it.race }.distinct().map { it to target }
    }.groupBy({ it.first }, { it.second })

    // Background refresh and the interactive review must resolve the same targets.
    // A stored link takes precedence over choices from a previous dialog.
    fun initialFiles(roster: RegistrationRoster, linked: Map<String, List<DesktopSpreadsheetCompetitorImportTarget>>) =
        buildMap<String, String> {
            val prior = priorMatches?.takeIf { it.eventId == roster.event.id && it.snapshotId == roster.snapshotId }
            prior?.files?.forEach { (race, id) ->
                val target = targets.singleOrNull { it.targetId == id }
                if (race !in linked && target != null && roster.entries.any { row ->
                    row.selections.any { it.race == race && it.raceType == target.projectFile.raceData.race.raceType }
                }) put(race, id)
            }
            linked.forEach { (race, files) -> files.singleOrNull()?.let { put(race, it.targetId) } }
        }

    fun countPending(roster: RegistrationRoster): Int {
        val plans = initialFiles(roster, linkedTargets(roster.event)).mapValues { (race, id) ->
            review(roster, race, targets.single { it.targetId == id })
        }
        return RegistrationQueue(roster, plans).tasks.size
    }

    fun review(roster: RegistrationRoster, race: String, target: DesktopSpreadsheetCompetitorImportTarget) =
        RegistrationReview(roster.event, roster.entries, race, target.projectFile)

    fun apply(
        roster: RegistrationRoster,
        approvals: Map<String, RaceApproval>,
        backup: (DesktopSpreadsheetCompetitorImportTarget) -> Unit
    ): Map<DesktopSpreadsheetCompetitorImportTarget, EventProjectFile> {
        WordPressRegistrations.validate(roster, roster.event.id)
        require(approvals.isNotEmpty())
        val updates = approvals.map { (race, approval) ->
            val target = targets.single { it.targetId == approval.targetId }
            val plan = review(roster, race, target)
            // Mapping a Practice destination is sufficient only when there are clean additions.
            require(approval.rows.isNotEmpty() || approval.edits.isNotEmpty() || plan.automatic.isNotEmpty())
            target to plan.apply(approval.rows, approval.edits) { UUID.randomUUID().toString() }
        }.toMap()
        require(updates.size == approvals.size) { "Choose a separate Race File for each race." }
        val expected = updates.keys.mapNotNull { it.path }.associateWith { fingerprints.getValue(it) }
        require(expected.all { (path, hash) -> store.eventFingerprint(path) == hash }) {
            "A Race File changed. Reopen it and review again."
        }
        if (manifest == null) require(targets.size == 1) else require(expected.size == updates.size)
        updates.keys.forEach(backup)
        if (manifest != null) store.writeEvents(manifest, updates.mapKeys { requireNotNull(it.key.path) }, expected)
        return updates
    }
}
