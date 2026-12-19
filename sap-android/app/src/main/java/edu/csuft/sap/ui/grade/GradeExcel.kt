package edu.csuft.sap.ui.grade

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val SHEET_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val PACKAGE_NS = "http://schemas.openxmlformats.org/package/2006"
private const val MIME_PREFIX = "application/vnd.openxmlformats-officedocument.spreadsheetml"

internal fun gradeExcel(report: GradeExportReport): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        zip.part("[Content_Types].xml") {
            append("""
                <Types xmlns="$PACKAGE_NS/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="$MIME_PREFIX.sheet.main+xml"/>
                  <Override PartName="/xl/styles.xml" ContentType="$MIME_PREFIX.styles+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="$MIME_PREFIX.worksheet+xml"/>
                  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="$MIME_PREFIX.worksheet+xml"/>
                </Types>
            """.trimIndent())
        }
        zip.part("_rels/.rels") {
            append("""
                <Relationships xmlns="$PACKAGE_NS/relationships">
                  <Relationship Id="rId1" Type="$REL_NS/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>
            """.trimIndent())
        }
        zip.part("xl/workbook.xml") {
            append("""
                <workbook xmlns="$SHEET_NS" xmlns:r="$REL_NS">
                  <sheets>
                    <sheet name="成绩明细" sheetId="1" r:id="rId1"/>
                    <sheet name="汇总" sheetId="2" r:id="rId2"/>
                  </sheets>
                </workbook>
            """.trimIndent())
        }
        zip.part("xl/_rels/workbook.xml.rels") {
            append("""
                <Relationships xmlns="$PACKAGE_NS/relationships">
                  <Relationship Id="rId1" Type="$REL_NS/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="$REL_NS/worksheet" Target="worksheets/sheet2.xml"/>
                  <Relationship Id="rId3" Type="$REL_NS/styles" Target="styles.xml"/>
                </Relationships>
            """.trimIndent())
        }
        zip.part("xl/styles.xml") { append(styles) }
        zip.part("xl/worksheets/sheet1.xml") { details(report) }
        zip.part("xl/worksheets/sheet2.xml") { summary(report) }
    }
    return bytes.toByteArray()
}

private fun ZipOutputStream.part(path: String, writeXml: Appendable.() -> Unit) {
    putNextEntry(ZipEntry(path))
    bufferedWriter(Charsets.UTF_8).apply(writeXml).flush()
    closeEntry()
}

private fun Appendable.details(report: GradeExportReport) {
    append("""
        <worksheet xmlns="$SHEET_NS">
          <sheetViews><sheetView workbookViewId="0">
            <pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/>
          </sheetView></sheetViews>
    """.trimIndent())
    columns(18, 19, 40, 12, 10, 10, 15, 15, 15, 12, 16, 20)
    append("<sheetData>")
    val headers = listOf("学期", "课程编号") + gradeExportColumns + listOf("总学时", "考核方式", "课程性质")
    row(1, headers, headings = headers.size)
    var lastRow = 1
    for ((term, grades) in report.groups) {
        for (grade in grades) {
            val values = listOf(term, grade.courseNo) + grade.gradeExportFields() +
                listOf(grade.hours, grade.assessMethod, grade.courseNature)
            row(++lastRow, values)
        }
    }
    append("""</sheetData><autoFilter ref="A1:L$lastRow"/></worksheet>""")
}

private fun Appendable.summary(report: GradeExportReport) {
    append("""<worksheet xmlns="$SHEET_NS">""")
    columns(20, 28)
    append("<sheetData>")
    row(1, listOf("导出范围", report.range), headings = 1)
    row(2, listOf("导出时间", report.exportedAt), headings = 1)
    row(3, listOf("统计口径", "按成绩记录统计"), headings = 1)
    row(4, listOf("课程数", report.totalCourses), headings = 1)
    row(5, listOf("总学分", report.credits), headings = 1)
    row(6, listOf("加权平均绩点", report.gpa), headings = 1)
    append("</sheetData></worksheet>")
}

private fun Appendable.columns(vararg widths: Int) {
    append("<cols>")
    widths.forEachIndexed { index, width ->
        val col = index + 1
        append("""<col min="$col" max="$col" width="$width" customWidth="1"/>""")
    }
    append("</cols>")
}

private fun Appendable.row(number: Int, values: List<Any?>, headings: Int = 0) {
    append("""<row r="$number">""")
    values.forEachIndexed { index, value ->
        val ref = ('A' + index).toString() + number
        val style = if (index < headings) 1 else 0
        if (value is Int) {
            append("""<c r="$ref"><v>$value</v></c>""")
        } else {
            // All school fields are literal text, even "00123", "0" and strings beginning with "=".
            append("""<c r="$ref" s="$style" t="inlineStr"><is><t xml:space="preserve">""")
            append(excelText(value?.toString().orEmpty()))
            append("</t></is></c>")
        }
    }
    append("</row>")
}

// Excel decodes _xHHHH_ once. Escape a literal prefix before encoding XML control characters.
private val excelEscape = Regex("_(?=x[0-9a-fA-F]{4}_)")
private val xmlControl = Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]")

private fun excelText(value: String): String = value
    .replace(excelEscape, "_x005F_")
    .replace(xmlControl) { "_x" + it.value[0].code.toString(16).padStart(4, '0') + "_" }
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\r", "&#13;")

private val styles = """
    <styleSheet xmlns="$SHEET_NS">
      <fonts count="2">
        <font><sz val="11"/><name val="Calibri"/></font>
        <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
      </fonts>
      <fills count="3">
        <fill><patternFill patternType="none"/></fill>
        <fill><patternFill patternType="gray125"/></fill>
        <fill><patternFill patternType="solid"><fgColor rgb="FF204960"/></patternFill></fill>
      </fills>
      <borders count="1"><border/></borders>
      <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
      <cellXfs count="2">
        <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
        <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
      </cellXfs>
      <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
    </styleSheet>
""".trimIndent()
