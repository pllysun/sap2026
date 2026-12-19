package edu.csuft.sap.ui.grade

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream

internal fun gradePdf(report: GradeExportReport): ByteArray {
    val document = PdfDocument()
    try {
        GradePdfWriter(document).write(report)
        return ByteArrayOutputStream().use { output ->
            document.writeTo(output)
            output.toByteArray()
        }
    } finally {
        document.close()
    }
}

private const val PAGE_WIDTH = 595
private const val PAGE_HEIGHT = 842
private const val MARGIN = 34
private const val BOTTOM = 802
private const val TABLE_WIDTH = PAGE_WIDTH - MARGIN * 2
private const val GROUP_HEIGHT = 26
private const val HEADER_HEIGHT = 25
private const val CELL_PADDING = 5
private const val LINE_HEIGHT = 15
private const val VERTICAL_PADDING = 4
private const val ROW_PADDING = VERTICAL_PADDING * 2
private const val MAX_FRESH_ROW_LINES =
    (BOTTOM - MARGIN - GROUP_HEIGHT - HEADER_HEIGHT - ROW_PADDING) / LINE_HEIGHT

private class GradePdfWriter(private val document: PdfDocument) {
    private val columnWidths = intArrayOf(183, 52, 36, 36, 72, 72, 76)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(26, 26, 26)
        textSize = 10.5f
    }
    private val bold = TextPaint(text).apply {
        typeface = Typeface.DEFAULT_BOLD
    }
    private val heading = TextPaint(bold).apply { textSize = 13f }
    private val title = TextPaint(bold).apply { textSize = 23f }
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(178, 178, 178)
        strokeWidth = 0.5f
    }
    private val shade = Paint().apply { color = Color.rgb(235, 235, 235) }

    private lateinit var page: PdfDocument.Page
    private val canvas: Canvas get() = page.canvas
    private var pageNumber = 0
    private var y = MARGIN

    fun write(report: GradeExportReport) {
        beginPage()
        try {
            paragraph("个人成绩", title, 30)
            paragraph("导出范围：${report.range}", text)
            paragraph("导出时间：${report.exportedAt}", text)
            y += 10
            paragraph("按成绩记录统计", heading, 19)
            paragraph("课程数：${report.totalCourses}    总学分：${report.credits}    加权平均绩点：${report.gpa}", text)

            for ((term, grades) in report.groups) {
                val rows = grades.asSequence().map { wrapRow(it.gradeExportFields()) }.iterator()
                if (!rows.hasNext()) continue
                val first = rows.next()
                y += 12
                val firstLines = rowLineCount(first)
                val linesToFit = if (firstLines > MAX_FRESH_ROW_LINES) 1 else firstLines
                if (y + GROUP_HEIGHT + HEADER_HEIGHT + ROW_PADDING + linesToFit * LINE_HEIGHT > BOTTOM) {
                    nextPage()
                }
                groupHeading(term)
                row(term, first)
                while (rows.hasNext()) row(term, rows.next())
            }
        } finally {
            document.finishPage(page)
        }
    }

    private fun beginPage() {
        pageNumber += 1
        page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        y = MARGIN
        drawLine("第 $pageNumber 页", MARGIN, 816, TABLE_WIDTH, text, Layout.Alignment.ALIGN_CENTER)
    }

    private fun nextPage() {
        document.finishPage(page)
        beginPage()
    }

    private fun paragraph(value: String, paint: TextPaint, lineHeight: Int = LINE_HEIGHT) {
        for (line in wrap(value, TABLE_WIDTH, paint)) {
            if (y + lineHeight > BOTTOM) nextPage()
            drawLine(line, MARGIN, y, TABLE_WIDTH, paint)
            y += lineHeight
        }
    }

    private fun groupHeading(term: String, continued: Boolean = false) {
        val label = if (continued) "$term（续）" else term
        drawLine(label, MARGIN, y + 3, TABLE_WIDTH, heading)
        y += GROUP_HEIGHT
        canvas.drawRect(MARGIN.toFloat(), y.toFloat(), (PAGE_WIDTH - MARGIN).toFloat(), (y + HEADER_HEIGHT).toFloat(), shade)
        grid(HEADER_HEIGHT)
        var x = MARGIN
        gradeExportColumns.forEachIndexed { index, column ->
            drawLine(column, x + CELL_PADDING, y + 5, columnWidths[index] - 2 * CELL_PADDING, bold)
            x += columnWidths[index]
        }
        y += HEADER_HEIGHT
    }

    private fun wrapRow(fields: List<String?>): List<List<String>> = fields.mapIndexed { index, value ->
        wrap(value.orEmpty(), columnWidths[index] - 2 * CELL_PADDING, text)
    }

    private fun rowLineCount(cells: List<List<String>>): Int = cells.maxOf { it.size }

    private fun row(term: String, cells: List<List<String>>) {
        val lineCount = rowLineCount(cells)
        var line = 0
        while (line < lineCount) {
            val available = (BOTTOM - y - ROW_PADDING).coerceAtLeast(0) / LINE_HEIGHT
            val remaining = lineCount - line
            if (available == 0 || (remaining <= MAX_FRESH_ROW_LINES && remaining > available)) {
                nextPage()
                groupHeading(term, continued = true)
                continue
            }
            val lines = minOf(remaining, available)
            val height = ROW_PADDING + lines * LINE_HEIGHT
            grid(height)
            var x = MARGIN
            cells.forEachIndexed { index, cell ->
                val width = columnWidths[index]
                for (position in line until minOf(cell.size, line + lines)) {
                    val top = y + VERTICAL_PADDING + (position - line) * LINE_HEIGHT
                    drawLine(cell[position], x + CELL_PADDING, top, width - 2 * CELL_PADDING, text)
                }
                x += width
            }
            y += height
            line += lines
        }
    }

    private fun grid(height: Int) {
        var x = MARGIN.toFloat()
        val top = y.toFloat()
        val bottom = top + height
        for (width in columnWidths) {
            canvas.drawLine(x, top, x, bottom, rule)
            x += width
        }
        canvas.drawLine(x, top, x, bottom, rule)
        canvas.drawLine(MARGIN.toFloat(), top, x, top, rule)
        canvas.drawLine(MARGIN.toFloat(), bottom, x, bottom, rule)
    }

    private fun wrap(value: String, width: Int, paint: TextPaint): List<String> {
        val normalized = value.replace("\r\n", "\n").replace('\r', '\n')
        val layout = layout(normalized, width, paint, Layout.Alignment.ALIGN_NORMAL)
        return List(layout.lineCount) { line ->
            normalized.substring(layout.getLineStart(line), layout.getLineVisibleEnd(line))
        }
    }

    private fun drawLine(
        value: String,
        x: Int,
        top: Int,
        width: Int,
        paint: TextPaint,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
    ) {
        if (value.isEmpty()) return
        val layout = layout(value, width, paint, alignment)
        canvas.save()
        canvas.translate(x.toFloat(), top.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }

    private fun layout(value: String, width: Int, paint: TextPaint, alignment: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
            .setAlignment(alignment)
            .setIncludePad(false)
            .build()
}
