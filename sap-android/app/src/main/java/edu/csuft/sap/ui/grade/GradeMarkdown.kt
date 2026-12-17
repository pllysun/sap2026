package edu.csuft.sap.ui.grade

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

internal fun gradeMarkdown(report: GradeExportReport): String = buildString {
    appendLine("# 个人成绩")
    appendLine()
    appendLine("- 导出范围：${markdownText(report.range)}")
    appendLine("- 导出时间：${report.exportedAt}")
    appendLine()
    appendLine("按成绩记录统计")
    appendLine()
    appendLine("- 课程数：${report.totalCourses}")
    appendLine("- 总学分：${report.credits}")
    appendLine("- 加权平均绩点：${report.gpa}")
    for ((name, rows) in report.groups) {
        appendLine()
        appendLine("## ${markdownText(name)}")
        appendLine()
        appendLine(gradeExportColumns.joinToString(" | ", "| ", " |"))
        appendLine(gradeExportColumns.joinToString(" | ", "| ", " |") { "---" })
        for (row in rows) {
            appendLine(row.gradeExportFields().joinToString(" | ", "| ", " |", transform = ::markdownText))
        }
    }
}
