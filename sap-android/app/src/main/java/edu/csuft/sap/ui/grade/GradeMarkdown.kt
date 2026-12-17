package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeDto
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val OTHER_TERM = "其它"
private const val ALL_TERMS = "全部学期"
private val exportTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

private fun GradeDto.exportTerm() = term?.trim().orEmpty().ifBlank { OTHER_TERM }

internal fun gradeExportTerms(grades: List<GradeDto>): List<String> =
    grades.map { it.exportTerm() }.distinct()
        .sortedWith(compareBy<String> { it == OTHER_TERM }.thenByDescending { it })

internal fun gradeMarkdownFileName(term: String?): String {
    val label = (term ?: ALL_TERMS).replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(50)
    return "成绩-$label.md"
}

// Encode special characters as text so even pipes next to backslashes cannot split a cell.
private fun markdownText(value: String?): String = buildString {
    value.orEmpty().replace("\r\n", "\n").forEach { ch ->
        when (ch) {
            '\r', '\n' -> append("<br>")
            in "\\|`*_~[]<>&" -> append("&#${ch.code};")
            else -> append(ch)
        }
    }
}

/** A null term explicitly selects all terms. Never fall back to all for an empty selection. */
internal fun gradeMarkdown(
    grades: List<GradeDto>,
    term: String?,
    exportedAt: LocalDateTime = LocalDateTime.now(),
): String? {
    val selected = if (term == null) grades else grades.filter { it.exportTerm() == term }
    if (selected.isEmpty()) return null
    val groups = selected.groupBy { it.exportTerm() }
    val stats = computeGradeStats(selected)
    val hasGpa = selected.any { (parseScore(it.credit) ?: 0.0) > 0 && parseScore(it.gradePoint) != null }
    val gpa = if (hasGpa) "%.2f".format(Locale.ROOT, stats.gpa) else "—"
    val credits = "%.2f".format(Locale.ROOT, stats.totalCredit).trimEnd('0').trimEnd('.')

    return buildString {
        appendLine("# 个人成绩")
        appendLine()
        appendLine("- 导出范围：${markdownText(term ?: ALL_TERMS)}")
        appendLine("- 导出时间：${exportedAt.format(exportTimeFormat)}")
        appendLine()
        appendLine("按成绩记录统计")
        appendLine()
        appendLine("- 课程数：${stats.totalCourses}")
        appendLine("- 总学分：$credits")
        appendLine("- 加权平均绩点：$gpa")
        for (name in gradeExportTerms(selected)) {
            appendLine()
            appendLine("## ${markdownText(name)}")
            appendLine()
            appendLine("| 课程名称 | 成绩 | 学分 | 绩点 | 课程属性 | 考试性质 | 成绩标志 |")
            appendLine("| --- | --- | --- | --- | --- | --- | --- |")
            for (row in groups.getValue(name)) {
                val fields = listOf(
                    row.courseName, row.score, row.credit, row.gradePoint,
                    row.courseAttr, row.examNature, row.flag,
                )
                appendLine(fields.joinToString(" | ", "| ", " |", transform = ::markdownText))
            }
        }
    }
}
