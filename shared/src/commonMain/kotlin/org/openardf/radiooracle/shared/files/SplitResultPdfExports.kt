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

package org.openardf.radiooracle.shared.files

import org.openardf.radiooracle.shared.event.EventAwardDisplayMode
import org.openardf.radiooracle.shared.event.EventRaceData
import org.openardf.radiooracle.shared.event.CourseElevationProfile
import org.openardf.radiooracle.shared.event.ProtectedCourseInfo
import org.openardf.radiooracle.shared.event.PublicResultsPublicationStatus
import kotlin.math.round

/** Landscape-letter split report that can be generated on both desktop and Android. */
object SplitResultPdfExports {
    private const val PageWidth = 792.0
    private const val PageHeight = 612.0
    private const val Left = 36.0
    private const val Right = 36.0
    private const val Top = 576.0
    private const val Bottom = 38.0
    private const val SummaryHeaderHeight = 16.0
    private const val TableHeaderFontSize = 8
    private const val SummaryRowHeight = 17.0
    private const val SplitHeaderHeight = 15.0
    private const val SplitRowHeight = 14.0
    private val SummaryColumns = listOf(
        PdfColumn("Pl", 30.0),
        PdfColumn("Bib", 40.0),
        PdfColumn("Competitor", 190.0),
        PdfColumn("Club", 80.0),
        PdfColumn("SI", 60.0),
        PdfColumn("Status", 45.0),
        PdfColumn("Pts", 32.0),
        PdfColumn("Total", 60.0),
        PdfColumn("Transmitters", 183.0)
    )
    private val SplitColumns = listOf(
        PdfColumn("#", 30.0),
        PdfColumn("From", 185.0),
        PdfColumn("Control", 185.0),
        PdfColumn("Punch", 55.0),
        PdfColumn("Leg", 75.0),
        PdfColumn("Total", 75.0),
        PdfColumn("Leg pl", 55.0)
    )

    fun pdf(
        raceData: EventRaceData,
        awardDisplayMode: EventAwardDisplayMode = EventAwardDisplayMode.FIRST_TO_THIRD,
        publicationStatus: PublicResultsPublicationStatus? = null,
        routeLengths: Map<String, org.openardf.radiooracle.shared.event.ResultRouteLength> = emptyMap()
    ): ByteArray = pdf(SplitResultExports.model(raceData, awardDisplayMode, publicationStatus, routeLengths))

    fun pdf(report: SplitResultReport, courses: Map<String, ProtectedCourseInfo> = emptyMap()): ByteArray =
        SimpleSplitPdf.bytes(pageContents(report, courses), PageWidth, PageHeight)

    private fun pageContents(report: SplitResultReport, courses: Map<String, ProtectedCourseInfo>): List<String> {
        // Give the unused card column's space to runner names on the public PDF.
        val identityColumns = if (report.includePersonalIdentifiers) SummaryColumns else SummaryColumns
            .filterNot { it.title == "SI" }
            .map { if (it.title == "Competitor") it.copy(width = it.width + 60.0) else it }
        // Preserve the page width by sharing the route column with the Score-O breakdown.
        val columns = if (report.hasScores) identityColumns.flatMap { column ->
            when (column.title) {
                "Pts" -> listOf(PdfColumn("Gross", 40.0), PdfColumn("Penalty", 44.0), PdfColumn("Net", 36.0))
                "Transmitters" -> listOf(PdfColumn("Punch order", 95.0))
                else -> listOf(column)
            }
        } else identityColumns
        val pages = mutableListOf<StringBuilder>()
        var page = StringBuilder()
        var y = Top

        fun newPage(categoryName: String? = null, continued: Boolean = false, course: ProtectedCourseInfo? = null) {
            page = StringBuilder()
            pages += page
            y = Top
            page.appendPdfText(Left, y, 16, report.raceName.ifBlank { "Split Results" }, bold = true)
            y -= 19.0
            page.appendPdfText(
                Left,
                y,
                9,
                "Split Results   Start: ${report.startDateTimeIso}   Level: ${report.raceLevel}"
            )
            y -= 15.0
            report.routeAnalysisNotice?.let {
                page.appendPdfText(Left, y, 8, fitText(it, PageWidth - Left - Right, 8))
                y -= 15.0
            }
            report.publicationNotice?.takeIf(String::isNotBlank)?.let { notice ->
                page.appendPdfText(Left, y, 9, fitText(notice, PageWidth - Left - Right, 9), bold = true)
                y -= 15.0
            }
            categoryName?.let { name ->
                page.appendPdfText(Left, y, 13, name + if (continued) " (continued)" else "", bold = true)
                y -= 18.0
                // Reserve space only on the first page of a course, never on continuations.
                if (course != null) y -= appendProfile(page, y, course, PageWidth)
                page.appendTableHeader(Left, y, columns)
                y -= SummaryHeaderHeight
            }
        }

        fun ensureCategorySpace(categoryName: String, space: Double, continued: Boolean = true) {
            if (y - space < Bottom) {
                newPage(categoryName, continued)
            }
        }

        fun drawSummary(result: SplitResultCompetitor, order: String, continued: Boolean = false) {
            page.appendTableRow(
                x = Left,
                y = y,
                height = SummaryRowHeight,
                columns = columns,
                values = listOf(
                    result.placeText,
                    result.bibNumber,
                    result.name + if (continued) " (continued)" else "",
                    result.club,
                    *if (report.includePersonalIdentifiers) arrayOf(result.siNumber) else emptyArray(),
                    result.statusText,
                    *if (report.hasScores) arrayOf(result.score?.gross?.toString().orEmpty(),
                        result.score?.penalty?.toString().orEmpty(), result.pointsText) else arrayOf(result.pointsText),
                    result.runTimeText,
                    order
                ),
                shaded = true
            )
            y -= SummaryRowHeight
            result.routeLength?.let {
                page.appendPdfText(Left + 4.0, y - 10.0, 9, "Estimated effective route length: ${it.text}")
                y -= 15.0
            }
        }

        if (report.categories.isEmpty()) {
            newPage()
            page.appendPdfText(Left, y, 10, "No result data is available.")
            y -= 14.0
        }

        report.categories.forEach { category ->
            newPage(category.displayName, course = courses[category.id])
            category.results.forEach { result ->
                // A clipped route can hide the finish beacon. Move longer orders to full-width
                // lines, keeping the final line with the split header and at least one split.
                val order = result.transmittersText
                val overflow = fitText(order, columns.last().width, 8) != order
                val splitSpace = SplitHeaderHeight + SplitRowHeight + 8.0
                val summarySpace = SummaryRowHeight + if (result.routeLength != null) 15.0 else 0.0
                ensureCategorySpace(category.displayName, summarySpace + splitSpace + if (overflow) SplitRowHeight else 0.0)
                drawSummary(result, if (overflow) "See below" else order)
                if (overflow) {
                    for (line in routeLines(order)) {
                        if (y - SplitRowHeight - splitSpace < Bottom) {
                            newPage(category.displayName, continued = true)
                            drawSummary(result, "See below", continued = true)
                        }
                        page.appendPdfText(Left + 4.0, y - 10.0, 8, line)
                        y -= SplitRowHeight
                    }
                }
                val splitX = Left + 30.0
                page.appendTableHeader(splitX, y, SplitColumns)
                y -= SplitHeaderHeight

                if (result.splits.isEmpty()) {
                    page.appendTableRow(
                        x = splitX,
                        y = y,
                        height = SplitRowHeight,
                        columns = SplitColumns,
                        values = listOf("", "", "No split details available", "", "", "", "")
                    )
                    y -= SplitRowHeight
                } else {
                    result.splits.forEachIndexed { index, split ->
                        if (y - SplitRowHeight < Bottom) {
                            newPage(category.displayName, continued = true)
                            drawSummary(result, if (overflow) "See splits" else order, continued = true)
                            page.appendTableHeader(splitX, y, SplitColumns)
                            y -= SplitHeaderHeight
                        }
                        page.appendTableRow(splitX, y, SplitRowHeight, SplitColumns, listOf(
                            (index + 1).toString(), split.from.label, split.control.label,
                            split.punchStatusText, split.legTime, split.cumulativeTime, split.legPlaceText
                        ))
                        y -= SplitRowHeight
                    }
                }
                y -= 8.0
            }
        }

        pages.forEachIndexed { index, content ->
            content.appendPdfText(PageWidth - Right - 70.0, 22.0, 8, "Page ${index + 1} of ${pages.size}")
        }
        return pages.map(StringBuilder::toString)
    }

    /** Draw with the same Helvetica resources in both the portrait and landscape report layouts. */
    fun appendProfile(page: StringBuilder, top: Double, course: ProtectedCourseInfo, pageWidth: Double): Double = with(page) {
        val profile = CourseElevationProfile.from(course)
        val right = pageWidth - 70.0
        if (profile == null) {
            appendPdfText(Left, top, 9, CourseElevationProfile.UNAVAILABLE)
            return@with 14.0
        }
        appendPdfText(Left, top, 10, "Elevation profile - Saved course route", bold = true)
        appendPdfText(Left, top - 17, 9, "Elevation (m)")
        val bottom = top - 90.0
        appendPdfText(Left, bottom + 54, 9, profile.high.toString())
        appendPdfText(Left, bottom, 9, profile.low.toString())
        appendPdfText(76.0, bottom - 12, 9, "0")
        appendPdfText(pageWidth / 2 - 26, bottom - 12, 9, "Distance (m)")
        appendPdfText(right - 6, bottom - 12, 9, profile.distance.toString())
        appendLine("q 0.5 G 0.5 w 76 ${bottom + 60} m 76 $bottom l $right $bottom l S")
        appendLine("0.03 0.41 0.37 RG 1.4 w 1 j")
        profile.points.forEachIndexed { index, point ->
            appendLine("${pdfNumber(76 + (right - 76) * point.x)} ${pdfNumber(bottom + 60 * point.y)} ${if (index == 0) "m" else "l"}")
        }
        appendLine("S Q")
        114.0
    }

    private val identifierLabel = Regex("""\((SI|Person ID)\) Tj""")

    // In our uncompressed split reports, the column heading is bold at the table font
    // size. A title or club can also read "SI". Treat an unscoped label as suspect.
    internal fun hasPersonalColumn(pdf: String): Boolean = identifierLabel.findAll(pdf).any { label ->
        val start = pdf.lastIndexOf("BT\n", label.range.first)
        start < 0 || pdf.startsWith("BT\n${fontCommand(TableHeaderFontSize, bold = true)}\n", start)
    }

    private fun StringBuilder.appendTableHeader(x: Double, y: Double, columns: List<PdfColumn>) {
        val height = if (columns === SplitColumns) SplitHeaderHeight else SummaryHeaderHeight
        val width = columns.sumOf(PdfColumn::width)
        val bottom = y - height
        appendLine("0.90 0.92 0.95 rg")
        appendLine("${pdfNumber(x)} ${pdfNumber(bottom)} ${pdfNumber(width)} ${pdfNumber(height)} re f")
        appendLine("0.35 0.40 0.46 RG")
        appendLine("0.6 w")
        appendLine("${pdfNumber(x)} ${pdfNumber(bottom)} ${pdfNumber(width)} ${pdfNumber(height)} re S")
        var columnX = x
        columns.forEach { column ->
            appendPdfText(columnX + 3.0, y - 11.0, TableHeaderFontSize,
                fitText(column.title, column.width, TableHeaderFontSize), bold = true)
            appendLine("${pdfNumber(columnX)} ${pdfNumber(bottom)} m ${pdfNumber(columnX)} ${pdfNumber(y)} l S")
            columnX += column.width
        }
        appendLine("${pdfNumber(columnX)} ${pdfNumber(bottom)} m ${pdfNumber(columnX)} ${pdfNumber(y)} l S")
    }

    private fun StringBuilder.appendTableRow(
        x: Double,
        y: Double,
        height: Double,
        columns: List<PdfColumn>,
        values: List<String>,
        shaded: Boolean = false
    ) {
        val bottom = y - height
        val width = columns.sumOf(PdfColumn::width)
        if (shaded) {
            appendLine("0.97 0.98 0.99 rg")
            appendLine("${pdfNumber(x)} ${pdfNumber(bottom)} ${pdfNumber(width)} ${pdfNumber(height)} re f")
        }
        appendLine("0.72 0.74 0.78 RG")
        appendLine("0.35 w")
        appendLine("${pdfNumber(x)} ${pdfNumber(bottom)} ${pdfNumber(width)} ${pdfNumber(height)} re S")
        var columnX = x
        columns.zip(values).forEach { (column, value) ->
            appendPdfText(columnX + 3.0, y - 10.5, 8, fitText(value, column.width, 8))
            appendLine("${pdfNumber(columnX)} ${pdfNumber(bottom)} m ${pdfNumber(columnX)} ${pdfNumber(y)} l S")
            columnX += column.width
        }
        appendLine("${pdfNumber(columnX)} ${pdfNumber(bottom)} m ${pdfNumber(columnX)} ${pdfNumber(y)} l S")
    }

    private fun fontCommand(size: Int, bold: Boolean) = "${if (bold) "/F2" else "/F1"} $size Tf"

    private fun StringBuilder.appendPdfText(x: Double, y: Double, size: Int, value: String, bold: Boolean = false) {
        appendLine("BT")
        appendLine(fontCommand(size, bold))
        appendLine("0 0 0 rg")
        appendLine("1 0 0 1 ${pdfNumber(x)} ${pdfNumber(y)} Tm")
        appendLine("(${pdfText(value)}) Tj")
        appendLine("ET")
    }

    // Allow one em per character even for wide fox names. Prefer breaks between visits,
    // but advance through an exceptionally long label without dropping any characters.
    private fun routeLines(order: String): Sequence<String> = sequence {
        val limit = ((PageWidth - Left - Right - 8.0) / 8).toInt()
        var start = 0
        while (order.length - start > limit) {
            val separator = order.substring(start, start + limit).lastIndexOf(", ")
            val end = start + if (separator >= 0) separator + 1 else limit
            yield(order.substring(start, end))
            start = if (separator >= 0) end + 1 else end
        }
        yield(order.substring(start))
    }

    private fun fitText(text: String, width: Double, fontSize: Int): String {
        val maxCharacters = (width / (fontSize * 0.52)).toInt().coerceAtLeast(3)
        return if (text.length <= maxCharacters) text else text.take(maxCharacters - 3).trimEnd() + "..."
    }

    private fun pdfText(value: String): String = buildString {
        value.forEach { character ->
            when (character) {
                '\\' -> append("\\\\")
                '(' -> append("\\(")
                ')' -> append("\\)")
                in ' '..'~' -> append(character)
                else -> append('?')
            }
        }
    }

    private fun pdfNumber(value: Double): String {
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    private data class PdfColumn(val title: String, val width: Double)

    private object SimpleSplitPdf {
        fun bytes(pageContents: List<String>, pageWidth: Double, pageHeight: Double): ByteArray {
            val safePages = pageContents.ifEmpty { listOf("") }
            val objects = mutableListOf<String>()
            objects += "<< /Type /Catalog /Pages 2 0 R >>"
            objects += "<< /Type /Pages /Kids ${safePages.indices.joinToString(" ", "[", "]") { "${4 + it * 2} 0 R" }} /Count ${safePages.size} >>"
            objects += "<< /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> /F2 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >> >> >>"
            safePages.forEachIndexed { index, content ->
                val pageObjectId = 4 + index * 2
                val contentObjectId = pageObjectId + 1
                objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${pdfNumber(pageWidth)} ${pdfNumber(pageHeight)}] /Resources 3 0 R /Contents $contentObjectId 0 R >>"
                objects += "<< /Length ${content.length} >>\nstream\n$content\nendstream"
            }

            val output = StringBuilder("%PDF-1.4\n")
            val offsets = mutableListOf<Int>()
            objects.forEachIndexed { index, value ->
                offsets += output.length
                output.append("${index + 1} 0 obj\n")
                output.append(value)
                output.append("\nendobj\n")
            }
            val xrefOffset = output.length
            output.append("xref\n0 ${objects.size + 1}\n")
            output.append("0000000000 65535 f \n")
            offsets.forEach { offset ->
                output.append(offset.toString().padStart(10, '0')).append(" 00000 n \n")
            }
            output.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\n")
            output.append("startxref\n$xrefOffset\n%%EOF\n")
            return output.toString().encodeToByteArray()
        }
    }
}
