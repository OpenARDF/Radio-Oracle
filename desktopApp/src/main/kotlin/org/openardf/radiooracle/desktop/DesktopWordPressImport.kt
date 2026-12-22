// MIT License - Copyright (c) 2026 OpenARDF contributors
package org.openardf.radiooracle.desktop

import java.nio.file.Path
import java.util.UUID
import org.openardf.radiooracle.shared.event.*

internal data class RaceApproval(val targetId: String, val rows: Map<String, RegistrationAssignment>)

/** The modal preview owns a fixed set of targets. A refresh or target change discards approvals. */
internal class DesktopWordPressImport(
    val targets: List<DesktopSpreadsheetCompetitorImportTarget>,
    val manifest: Path?,
    private val store: EventSeriesStore = DesktopEventSeriesFiles
) {
    // Pair the reviewed in-memory model with the actual file contents. Reject an older unsaved
    // view of a series member before recording its fingerprint for the transactional writer.
    private val fingerprints = if (manifest == null) emptyMap() else targets.associate { target ->
        val path = requireNotNull(target.path)
        val fingerprint = store.eventFingerprint(path)
        require(store.readEvent(path) == target.projectFile) { "Save or reload the series before importing." }
        path to fingerprint
    }

    fun review(roster: RegistrationRoster, race: String, target: DesktopSpreadsheetCompetitorImportTarget) =
        RegistrationReview(roster.event, roster.entries, race, target.projectFile)

    fun apply(
        roster: RegistrationRoster,
        approvals: Map<String, RaceApproval>,
        backup: (DesktopSpreadsheetCompetitorImportTarget) -> Unit
    ): Map<DesktopSpreadsheetCompetitorImportTarget, EventProjectFile> {
        require(approvals.isNotEmpty() && approvals.values.all { it.rows.isNotEmpty() })
        val updates = approvals.map { (race, approval) ->
            val target = targets.single { it.targetId == approval.targetId }
            val plan = review(roster, race, target)
            target to plan.apply(approval.rows) { UUID.randomUUID().toString() }
        }.toMap()
        require(updates.size == approvals.size) { "Choose a separate Race File for each race." }
        if (manifest == null) {
            require(targets.size == 1)
            backup(targets.single())
        } else {
            val writes = updates.mapKeys { requireNotNull(it.key.path) }
            require(writes.size == updates.size)
            val expected = writes.keys.associateWith { fingerprints.getValue(it) }
            require(expected.all { (path, hash) -> store.eventFingerprint(path) == hash }) {
                "A Race File changed. Reopen the series and review again."
            }
            updates.keys.forEach(backup)
            store.writeEvents(manifest, writes, expected)
        }
        return updates
    }
}
