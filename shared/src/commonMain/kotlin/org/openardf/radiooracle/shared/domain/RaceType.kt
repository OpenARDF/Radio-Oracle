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

package org.openardf.radiooracle.shared.domain

/** Supported event/course rule families. */
enum class RaceType(val value: Int) {
    CLASSIC(0),
    SHORT(1),
    SPRINT(2),
    FOXORING(3),
    ORIENTEERING(4);

    /** Only course import may supply or replace a point-to-point course definition. */
    val courseEditRestriction: String?
        get() = if (this == ORIENTEERING) "Orienteering courses are read-only. Import a course file to replace the prescribed visits." else null

    fun requireManualCourseEditing() {
        courseEditRestriction?.let { throw IllegalArgumentException(it) }
    }

    companion object {
        fun getByValue(value: Int) = entries.firstOrNull { it.value == value } ?: CLASSIC
    }
}
