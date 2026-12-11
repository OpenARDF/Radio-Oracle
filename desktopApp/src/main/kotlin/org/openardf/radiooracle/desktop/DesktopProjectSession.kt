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

package org.openardf.radiooracle.desktop

import org.openardf.radiooracle.shared.event.EventProjectFile
import org.openardf.radiooracle.shared.event.EventProjectFileJson
import java.nio.file.Path

/** Storage boundary used by desktop Race File session logic. */
interface ProjectFileStore {
    /** Reads a shared Race File from a desktop path. */
    fun read(path: Path): EventProjectFile

    /** Writes a shared Race File to a desktop path. */
    fun write(path: Path, projectFile: EventProjectFile)
}

/** Tracks the desktop app's currently open Race File and save location. */
class DesktopProjectSession(private val store: ProjectFileStore) {
    /** Race File currently loaded into the desktop app, or null before a file is opened. */
    var currentProject: EventProjectFile? = null
        private set

    /** Filesystem path associated with the current Race File, or null for unsaved Race Files. */
    var currentPath: Path? = null
        private set

    /** True after local edits are applied and before those edits are written to disk. */
    var hasUnsavedChanges: Boolean = false
        private set

    /** Opens a Race File from disk and makes its path the default save destination. */
    fun open(path: Path): EventProjectFile {
        val projectFile = store.read(path)
        currentProject = projectFile
        currentPath = path
        hasUnsavedChanges = false
        return projectFile
    }

    /** Starts a new unsaved Race File that must later be saved to a chosen path. */
    fun newProject(projectFile: EventProjectFile): EventProjectFile {
        currentProject = projectFile
        currentPath = null
        hasUnsavedChanges = true
        return projectFile
    }

    /** Applies a shared Race File edit to the current Race File and marks it dirty. */
    fun updateCurrentProject(transform: (EventProjectFile) -> EventProjectFile): EventProjectFile {
        val projectFile = requireNotNull(currentProject) {
            "Cannot edit before a Race File is open."
        }
        val updatedProject = transform(projectFile)
        currentProject = updatedProject
        hasUnsavedChanges = hasUnsavedChanges || updatedProject != projectFile
        return updatedProject
    }

    /** Commit only course fields from the same candidate that an import/calculation reviewed. */
    fun updateCourseDraft(expectedCandidate: EventProjectFile, transform: (EventProjectFile) -> EventProjectFile): EventProjectFile =
        updateCurrentProject { current ->
            require(current.raceData.race.id == expectedCandidate.raceData.race.id &&
                org.openardf.radiooracle.shared.event.EventCourseDrafts.snapshotHash(
                    org.openardf.radiooracle.shared.event.EventCourseDrafts.candidate(current)) ==
                org.openardf.radiooracle.shared.event.EventCourseDrafts.snapshotHash(expectedCandidate)) {
                "Course data changed while this operation was running. Review the current draft and retry."
            }
            org.openardf.radiooracle.shared.event.EventCourseDrafts.edit(current, transform)
        }

    /** Remember an export option without implicitly saving pending race or course edits. */
    fun setOmitMispunchesFromResults(omit: Boolean) {
        val current = requireNotNull(currentProject)
        if (current.raceData.race.omitMispunchesFromResults == omit) return
        fun EventProjectFile.withPreference() = copy(
            raceData = raceData.copy(race = raceData.race.copy(omitMispunchesFromResults = omit))
        )
        currentPath?.let { path ->
            val saved = store.read(path)
            require(saved.raceData.race.id == current.raceData.race.id) { "The saved Race File was replaced." }
            store.write(path, saved.withPreference())
        }
        currentProject = current.withPreference()
    }

    /** Saves the current Race File to its existing path. */
    fun save() {
        val path = requireNotNull(currentPath) {
            "Cannot save before a Race File path is selected."
        }
        saveAs(path)
    }

    /** Saves the current Race File to a specific path and makes that path current. */
    fun saveAs(path: Path) {
        val projectFile = requireNotNull(currentProject) {
            "Cannot save before a Race File is open."
        }
        val savedProject = EventProjectFileJson.normalizedForStorage(projectFile)
        store.write(path, savedProject)
        currentProject = savedProject
        currentPath = path
        hasUnsavedChanges = false
    }

    /** Writes the current Race File to another path without changing the active save location or dirty state. */
    fun exportCopy(path: Path) {
        val projectFile = requireNotNull(currentProject) {
            "Cannot export before a Race File is open."
        }
        store.write(path, EventProjectFileJson.normalizedForStorage(projectFile))
    }

    /** Clears the active Race File, optionally discarding pending edits after user confirmation. */
    fun closeProject(discardUnsavedChanges: Boolean = false) {
        check(discardUnsavedChanges || !hasUnsavedChanges) {
            "Cannot close while there are unsaved changes."
        }
        currentProject = null
        currentPath = null
        hasUnsavedChanges = false
    }
}
