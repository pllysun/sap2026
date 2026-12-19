package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeDto
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val OTHER_TERM = "其它"
internal const val ALL_TERMS = "全部学期"
private val exportTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

internal enum class GradeExportFormat(val label: String, val extension: String, val mimeType: String) {
    MARKDOWN("Markdown (.md)", "md", "text/markdown"),
    PDF("PDF (.pdf)", "pdf", "application/pdf"),
    EXCEL("Excel (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ;

    fun fileName(term: String?): String {
        val scope = (term ?: ALL_TERMS).replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(50)
        return "成绩-$scope.$extension"
    }
}

internal data class GradeExportReport(
    val range: String,
    val exportedAt: String,
    val totalCourses: Int,
    val credits: String,
    val gpa: String,
    val groups: Map<String, List<GradeDto>>,
)

private fun GradeDto.exportTerm() = term?.trim().orEmpty().ifBlank { OTHER_TERM }

internal fun GradeExportFormat.render(report: GradeExportReport): ByteArray = when (this) {
    // Android file viewers may get a content URI without the download's charset metadata.
    GradeExportFormat.MARKDOWN -> ("\uFEFF" + gradeMarkdown(report)).toByteArray(Charsets.UTF_8)
    GradeExportFormat.PDF -> gradePdf(report)
    GradeExportFormat.EXCEL -> gradeExcel(report)
}

internal fun gradeExportTerms(grades: List<GradeDto>): List<String> =
    grades.map { it.exportTerm() }.distinct()
        .sortedWith(compareBy<String> { it == OTHER_TERM }.thenByDescending { it })

internal val gradeExportColumns = listOf("课程名称", "成绩", "学分", "绩点", "课程属性", "考试性质", "成绩标志")

internal fun GradeDto.gradeExportFields(): List<String?> =
    listOf(courseName, score, credit, gradePoint, courseAttr, examNature, flag)

/** A null term explicitly selects all terms. An empty selection ends the export. */
internal fun gradeExportReport(
    grades: List<GradeDto>,
    term: String?,
    exportedAt: LocalDateTime = LocalDateTime.now(),
): GradeExportReport? {
    val selected = if (term == null) grades else grades.filter { it.exportTerm() == term }
    if (selected.isEmpty()) return null
    val groups = selected.groupBy { it.exportTerm() }
    val stats = computeGradeStats(selected)
    val hasGpa = selected.any { (parseScore(it.credit) ?: 0.0) > 0 && parseScore(it.gradePoint) != null }
    return GradeExportReport(
        range = term ?: ALL_TERMS,
        exportedAt = exportedAt.format(exportTimeFormat),
        totalCourses = stats.totalCourses,
        credits = "%.2f".format(Locale.ROOT, stats.totalCredit).trimEnd('0').trimEnd('.'),
        gpa = if (hasGpa) "%.2f".format(Locale.ROOT, stats.gpa) else "—",
        groups = gradeExportTerms(selected).associateWith { groups.getValue(it) },
    )
}
