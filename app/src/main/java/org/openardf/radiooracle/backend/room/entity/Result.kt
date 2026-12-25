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

package org.openardf.radiooracle.backend.room.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey
import org.openardf.radiooracle.backend.room.enums.ResultStatus
import org.openardf.radiooracle.backend.sportident.SIConstants
import org.openardf.radiooracle.backend.sportident.SITime
import org.openardf.radiooracle.shared.results.ResultRankingKey
import java.io.Serializable
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

/** Room entity for one SI card readout result, optionally matched to a competitor. */
@Entity(
    tableName = "result",
    indices = [Index("race_id"), Index("competitor_id")],
    foreignKeys = [ForeignKey(
        entity = Race::class,
        parentColumns = arrayOf("id"),
        childColumns = arrayOf("race_id"),
        onDelete = ForeignKey.CASCADE
    ),
        ForeignKey(
            entity = Competitor::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("competitor_id"),
            onDelete = ForeignKey.SET_NULL
        )
    ]
)
data class Result(
    @PrimaryKey var id: UUID,
    @ColumnInfo(name = "race_id") var raceId: UUID,
    @ColumnInfo(name = "competitor_id") var competitorId: UUID? = null,
    @ColumnInfo(name = "si_number") var siNumber: Int?,
    @ColumnInfo(name = "card_type") var cardType: Byte,
    @ColumnInfo(name = "check_time") var checkTime: SITime?,
    @ColumnInfo(name = "start_time") var startTime: SITime?,
    @ColumnInfo(name = "finish_time") var finishTime: SITime?,
    @ColumnInfo(name = "readout_time") var readoutTime: LocalDateTime = LocalDateTime.now(),
    @ColumnInfo(name = "automatic_status") var automaticStatus: Boolean = true,
    @ColumnInfo(name = "result_status") var resultStatus: ResultStatus,
    @ColumnInfo(name = "points") var points: Int = 0,
    @ColumnInfo(name = "run_time") var runTime: Duration,
    @ColumnInfo(name = "modified") var modified: Boolean,
    @ColumnInfo(name = "sent") var sent: Boolean,
    @ColumnInfo(name = "card_name") var cardName: String? = null,
    // Persist the published position independently of the transient local place.
    @ColumnInfo(name = "source_position") var sourcePosition: Int? = null,
    @ColumnInfo(name = "score_details") var scoreDetails: String? = null,

) : Serializable, Comparable<Result> {
    @Ignore
    var place: Int = 0

    /** Sorts results using the same ranking policy as shared result placement. */
    override operator fun compareTo(other: Result): Int {
        return ResultRankingKey(resultStatus, points, runTime.toNanos()).compareTo(
            ResultRankingKey(other.resultStatus, other.points, other.runTime.toNanos())
        )
    }

    /** Default constructor used by tests, previews, and persistence tooling. */
    constructor() : this(
        id = UUID.randomUUID(),
        raceId = UUID.randomUUID(),
        competitorId = null,
        siNumber = 0,
        cardType = SIConstants.SI_CARD5,
        checkTime = SITime(),
        startTime = SITime(),
        finishTime = SITime(),
        readoutTime = LocalDateTime.now(),
        automaticStatus = true,
        resultStatus = ResultStatus.OK,
        points = 0,
        runTime = Duration.ZERO,
        modified = false,
        sent = false,
        cardName = null
    )
}
