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

import org.openardf.radiooracle.shared.domain.RaceBand
import org.openardf.radiooracle.shared.domain.RaceType

/** Desktop Race File format choices that determine both rule family and radio band. */
enum class DesktopRaceFormat(
    val label: String,
    val raceType: RaceType,
    val raceBand: RaceBand,
    val selectable: Boolean = true
) {
    Classic80m("Classic 80m", RaceType.CLASSIC, RaceBand.M80),
    Classic2m("Classic 2m", RaceType.CLASSIC, RaceBand.M2),
    LegacyShort("Legacy Short", RaceType.SHORT, RaceBand.M80, selectable = false),
    Sprint("Sprint", RaceType.SPRINT, RaceBand.NONE),
    Foxoring("Foxoring", RaceType.FOXORING, RaceBand.COMBINED),
    // Classic, Sprint and Score-O courses can share a band-free foot event.
    Orienteering("Orienteering", RaceType.ORIENTEERING, RaceBand.NONE);

    companion object {
        val selectableEntries: List<DesktopRaceFormat> = entries.filter { it.selectable }

        fun from(raceType: RaceType, raceBand: RaceBand): DesktopRaceFormat =
            when (raceType) {
                RaceType.CLASSIC -> if (raceBand == RaceBand.M2) Classic2m else Classic80m
                RaceType.SHORT -> LegacyShort
                RaceType.SPRINT -> Sprint
                RaceType.FOXORING -> Foxoring
                RaceType.ORIENTEERING -> Orienteering
            }
    }
}
