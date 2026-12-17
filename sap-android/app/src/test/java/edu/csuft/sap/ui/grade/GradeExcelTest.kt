package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeDto
import java.time.LocalDateTime
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class GradeExcelTest {
    private val older = "2025-2026-1"
    private val newer = "2025-2026-2"
    private val first = GradeDto(
        term = older, courseNo = "00123", courseName = "数学", score = "55", credit = "3",
        gradePoint = "0", courseAttr = "必修", examNature = "正考", hours = "48",
        assessMethod = "考试", courseNature = "基础课",
    )
    private val makeup = first.copy(score = "72", gradePoint = "2.2", examNature = "补考", flag = "补考及格")
    private val retake = first.copy(term = newer, score = "83", gradePoint = "3.3", examNature = "重修")
    private val zero = GradeDto(term = newer, courseName = "实习", score = "0", credit = "0", gradePoint = "4")
    private val grades = listOf(
        GradeDto(courseName = "写作", score = "优秀", credit = "2"),
        first, zero.copy(flag = "缓考"), makeup, retake, zero.copy(flag = "缺考"),
    )
    private val exportedAt = LocalDateTime.of(2026, 8, 1, 10, 5)

    @Test
    fun singleTermFiltersOnlyDetailRowsAndPreservesCourseNumbersAsText() {
        val sheets = readSheets(gradeExportReport(grades, older, exportedAt)!!)
        val detail = sheets.getValue("sheet1.xml")
        assertEquals("A1:L3", detail.elements("autoFilter").single().getAttribute("ref"))
        assertEquals(
            listOf(
                listOf("学期", "课程编号", "课程名称", "成绩", "学分", "绩点", "课程属性", "考试性质", "成绩标志", "总学时", "考核方式", "课程性质"),
                listOf(older, "00123", "数学", "55", "3", "0", "必修", "正考", "", "48", "考试", "基础课"),
                listOf(older, "00123", "数学", "72", "3", "2.2", "必修", "补考", "补考及格", "48", "考试", "基础课"),
            ),
            detail.rows(),
        )
        val number = detail.elements("c").single { it.getAttribute("r") == "B2" }
        assertEquals("inlineStr", number.getAttribute("t"))
        assertEquals(
            listOf(
                listOf("导出范围", older), listOf("导出时间", "2026-08-01 10:05:00"),
                listOf("统计口径", "按成绩记录统计"), listOf("课程数", "2"),
                listOf("总学分", "6"), listOf("加权平均绩点", "1.10"),
            ),
            sheets.getValue("sheet2.xml").rows(),
        )
    }

    @Test
    fun allTermsKeepListOrderAndDistinctFlagsAndMatchMarkdownTotals() {
        val report = gradeExportReport(grades, null, exportedAt)!!
        val sheets = readSheets(report)
        val detail = sheets.getValue("sheet1.xml")
        assertEquals("A1:L7", detail.elements("autoFilter").single().getAttribute("ref"))
        assertEquals(
            listOf(
                listOf(newer, "0", "", "缓考"), listOf(newer, "83", "重修", ""),
                listOf(newer, "0", "", "缺考"), listOf(older, "55", "正考", ""),
                listOf(older, "72", "补考", "补考及格"), listOf("其它", "优秀", "", ""),
            ),
            detail.rows().drop(1).map { listOf(it[0], it[3], it[7], it[8]) },
        )
        val summary = sheets.getValue("sheet2.xml").rows()
        assertEquals("全部学期", summary.first()[1])
        assertEquals(listOf("6", "11", "1.83"), summary.takeLast(3).map { it[1] })
        val markdown = gradeMarkdown(report).lines()
        for ((label, value) in summary.takeLast(3)) assertTrue("- $label：$value" in markdown)
    }

    @Test
    fun formulaLikeTextAndXmlMarkupRemainOneLiteralCell() {
        val name = "=1+2 & <f>3</f> \"实验\""
        val row = first.copy(courseName = name, flag = "_x0001_\u0001")
        val report = gradeExportReport(listOf(row), null, exportedAt)!!
        val detail = readSheets(report).getValue("sheet1.xml")
        assertTrue(detail.elements("f").isEmpty())
        assertEquals(name, detail.rows()[1][2])
        // Excel must distinguish a literal escape sequence from the control character itself.
        assertEquals("_x005F_x0001__x0001_", detail.rows()[1][8])
    }

    @Test
    fun pickerUsesWorkbookMimeTypeAndOnlyScopeInDefaultName() {
        val format = GradeExportFormat.EXCEL
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", format.mimeType)
        assertEquals("成绩-$older.xlsx", format.fileName(older))
        assertEquals("成绩-全部学期.xlsx", format.fileName(null))
    }

    private fun readSheets(report: GradeExportReport): Map<String, Element> {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val sheets = mutableMapOf<String, Element>()
        ZipInputStream(gradeExcel(report).inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.startsWith("xl/worksheets/")) {
                    sheets[entry.name.substringAfterLast('/')] = parser.parse(zip.readBytes().inputStream()).documentElement
                }
            }
        }
        return sheets
    }

    private fun Element.elements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private fun Element.rows() = elements("row").map { row -> row.elements("c").map { it.textContent } }
}
