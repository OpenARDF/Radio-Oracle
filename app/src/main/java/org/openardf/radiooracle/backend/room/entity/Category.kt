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
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import org.openardf.radiooracle.backend.room.database.DateTimeTypeConverter
import org.openardf.radiooracle.backend.room.enums.RaceBand
import org.openardf.radiooracle.backend.room.enums.RaceType
import org.openardf.radiooracle.backend.shared.toEventCategory
import org.openardf.radiooracle.shared.event.CategoryGender
import org.openardf.radiooracle.shared.files.EventCsvRows
import java.io.Serializable
import java.time.Duration
import java.util.UUID

/**
 * Room entity for a competition category and its assigned controls.
 *
 * The race-setting columns are legacy storage retained for database compatibility. Current
 * behavior uses the owning Race for race type, band, and time limit, and category saves clear
 * these fields instead of treating them as overrides.
 */
@Entity(
    tableName = "category", indices = [
        Index(
            value = ["name", "race_id"],
            unique = true
        ),
        Index("race_id")
    ],
    foreignKeys = [ForeignKey(
        entity = Race::class,
        parentColumns = arrayOf("id"),
        childColumns = arrayOf("race_id"),
        onDelete = ForeignKey.CASCADE
    )]
)
@TypeConverters(DateTimeTypeConverter::class)
data class Category(
    @PrimaryKey var id: UUID,
    @ColumnInfo(name = "race_id") var raceId: UUID,
    @ColumnInfo(name = "name") var name: String,
    @ColumnInfo(name = "is_man") var isMan: Boolean,
    @ColumnInfo(name = "max_age") var maxAge: Int?,
    @ColumnInfo(name = "length") var length: Int,   // Course length in meters.
    @ColumnInfo(name = "climb") var climb: Int,     // Course climb in meters.
    @ColumnInfo(name = "order") var order: Int,
    @ColumnInfo(name = "different_properties") var differentProperties: Boolean = false,
    @ColumnInfo(name = "race_type") var raceType: RaceType? = null,
    @ColumnInfo(name = "category_band") var categoryBand: RaceBand? = null,
    @ColumnInfo(name = "limit") var timeLimit: Duration? = null,
    @ColumnInfo(name = "control_points_string") var controlPointsString: String,
    @ColumnInfo(name = "encrypted_ideal_order") var encryptedIdealOrder: String? = null,
    @ColumnInfo(name = "encrypted_course_info") var encryptedCourseInfo: String? = null,
    @ColumnInfo(name = "ideal_order") var idealOrder: String? = null,
    @ColumnInfo(name = "course_info") var courseInfo: String? = null,
    @ColumnInfo(name = "portable_category_id") var portableCategoryId: String? = null,
    @ColumnInfo(name = "is_open", defaultValue = "0") var isOpen: Boolean = false,
    // Explicit course formats are independent of the legacy race type field.
    @ColumnInfo(name = "course_format") var courseFormat: String? = null,
    @ColumnInfo(name = "score_values") var scoreValues: String? = null,
    @ColumnInfo(name = "score_rules") var scoreRules: String? = null
) : Serializable {

    /** Formats this category in the legacy CSV export row shape. */
    fun toCSVString(): String {
        return EventCsvRows.categoryRow(toEventCategory())
    }

    /** Convenience constructor for tests and lightweight UI placeholders. */
    constructor(name: String) : this(
        UUID.randomUUID(),
        UUID.randomUUID(),
        name,
        true,
        null,
        0,
        0,
        0,
        false,
        null,
        null,
        null,
        ""
    )
}

/** Room persists the original flag for legacy categories and an additive flag for Open. */
var Category.gender: CategoryGender
    get() = CategoryGender.fromFlags(isMan, isOpen)
    set(value) {
        isOpen = value == CategoryGender.OPEN
        isMan = value.isMan ?: isMan
    }
