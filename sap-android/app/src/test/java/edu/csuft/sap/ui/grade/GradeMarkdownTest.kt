package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeDto
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeMarkdownTest {
    private val newer = "2025-2026-2"
    private val older = "2025-2026-1"
    private val first = GradeDto(
        term = newer, courseName = "数学", score = "55", credit = "3",
        gradePoint = "0", courseAttr = "必修", examNature = "正考",
    )
    private val second = first.copy(score = "72", gradePoint = "2.2", examNature = "补考", flag = "补考及格")
    private val other = GradeDto(courseName = "实习", score = "优秀", credit = "2")
    private val old = first.copy(term = older, courseName = "语文", score = "0", flag = "缓考", credit = "0", gradePoint = "4")
    private val grades = listOf(other, old, first, old.copy(flag = "缺考"), second)

    private fun renderMarkdown(
        grades: List<GradeDto>,
        term: String?,
        exportedAt: LocalDateTime = LocalDateTime.now(),
    ): String? = gradeExportReport(grades, term, exportedAt)?.let(::gradeMarkdown)

    @Test
    fun singleTermKeepsBothAttemptsInOrderAndUsesGenerationTime() {
        val md = renderMarkdown(grades, newer, LocalDateTime.of(2026, 8, 1, 10, 5))!!
        assertTrue(md.contains("导出时间：2026-08-01 10:05:00"))
        assertTrue(md.contains("导出范围：$newer"))
        assertTrue(md.contains("按成绩记录统计"))
        assertTrue(md.contains("课程数：2\n- 总学分：6\n- 加权平均绩点：1.10"))
        assertEquals(listOf("## $newer"), md.lines().filter { it.startsWith("## ") })
        assertEquals(
            listOf(
                "| 数学 | 55 | 3 | 0 | 必修 | 正考 |  |",
                "| 数学 | 72 | 3 | 2.2 | 必修 | 补考 | 补考及格 |",
            ),
            md.lines().filter { it.startsWith("| ") }.drop(2),
        )
        assertEquals("成绩-$newer.md", GradeExportFormat.MARKDOWN.fileName(newer))
        assertEquals("成绩-$newer.pdf", GradeExportFormat.PDF.fileName(newer))
        assertEquals("成绩-全部学期.pdf", GradeExportFormat.PDF.fileName(null))
    }

    @Test
    fun exportedBytesMarkUtf8ForDocumentViewers() {
        val report = gradeExportReport(listOf(first), newer)!!
        val bytes = GradeExportFormat.MARKDOWN.render(report)
        assertTrue(bytes.take(3).toByteArray().contentEquals(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())))
        assertEquals(gradeMarkdown(report), bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
    }

    @Test
    fun allTermsKeepDistinctFlagsAndExcludeMissingPointsAndZeroCreditsFromGpa() {
        val md = renderMarkdown(grades, null)!!
        assertEquals(listOf(newer, older, "其它"), gradeExportTerms(grades))
        assertEquals(listOf("## $newer", "## $older", "## 其它"), md.lines().filter { it.startsWith("## ") })
        assertEquals(3, md.lines().count { it == "| 课程名称 | 成绩 | 学分 | 绩点 | 课程属性 | 考试性质 | 成绩标志 |" })
        assertTrue(md.contains("导出范围：全部学期"))
        assertTrue(md.contains("课程数：5\n- 总学分：8\n- 加权平均绩点：1.10"))
        assertTrue(md.contains("| 语文 | 0 | 0 | 4 | 必修 | 正考 | 缓考 |"))
        assertTrue(md.contains("| 语文 | 0 | 0 | 4 | 必修 | 正考 | 缺考 |"))
        assertTrue(md.contains("| 实习 | 优秀 |"))
        assertEquals("成绩-全部学期.md", GradeExportFormat.MARKDOWN.fileName(null))
    }

    @Test
    fun emptySelectionNeverWidensAndMissingGpaIsDifferentFromZero() {
        assertNull(renderMarkdown(emptyList(), null))
        assertNull(renderMarkdown(grades, "无此学期"))
        assertTrue(renderMarkdown(listOf(other.copy(term = "  ")), "其它")!!.contains("加权平均绩点：—"))
        assertTrue(renderMarkdown(listOf(first), null)!!.contains("加权平均绩点：0.00"))
        val weighted = listOf(first, second.copy(credit = "1"), first.copy(gradePoint = "NaN"))
        assertTrue(renderMarkdown(weighted, null)!!.contains("加权平均绩点：0.55"))
    }

    @Test
    fun specialCharactersDoNotInjectColumnsOrMarkup() {
        val row = first.copy(courseName = "A\\|B\r\n<img>**&", courseNo = "omitted")
        val md = renderMarkdown(listOf(row), null)!!
        assertFalse(md.contains("omitted"))
        assertTrue(md.contains("A&#92;&#124;B<br>&#60;img&#62;&#42;&#42;&#38;"))
        assertEquals(8, md.lines().last { it.startsWith("|") }.count { it == '|' })
        assertFalse(GradeExportFormat.MARKDOWN.fileName("../路径").contains('/'))
    }
}
