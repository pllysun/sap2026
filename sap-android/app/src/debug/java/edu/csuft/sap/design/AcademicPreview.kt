package edu.csuft.sap.design

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import edu.csuft.sap.data.remote.dto.EvalFormDto
import edu.csuft.sap.data.remote.dto.EvalOptionDto
import edu.csuft.sap.data.remote.dto.EvalQuestionDto
import edu.csuft.sap.data.remote.dto.EvalResultDto
import edu.csuft.sap.data.remote.dto.EvalRoundDto
import edu.csuft.sap.data.remote.dto.EvalTaskDto
import edu.csuft.sap.data.remote.dto.ExamDto
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.data.remote.dto.TermDto
import edu.csuft.sap.ui.eval.EvalPage
import edu.csuft.sap.ui.eval.EvalViewModel
import edu.csuft.sap.ui.exam.ExamPage
import edu.csuft.sap.ui.exam.ExamViewModel
import edu.csuft.sap.ui.grade.AcademicShell
import edu.csuft.sap.ui.grade.GradeViewModel
import edu.csuft.sap.ui.grade.GradesPage

@Composable
internal fun AcademicPreview(screen: String) {
    var tab by remember { mutableIntStateOf(when {
        screen.startsWith("academic-exam") -> 1
        screen.startsWith("academic-eval") -> 2
        else -> 0
    }) }
    var scenario by remember { mutableStateOf(screen.substringAfterLast('-')) }
    var formOpen by remember { mutableStateOf(scenario in listOf("form", "submission")) }
    var showResults by remember { mutableStateOf(scenario == "results") }
    var term by remember { mutableStateOf("current") }
    var round by remember { mutableStateOf(1L) }
    val noAccount = scenario == "auth"
    val syncing = scenario == "loading"
    val error = if (scenario == "error" || scenario == "stale") "连接教务平台超时，请稍后重试。" else null
    val hasData = scenario !in listOf("auth", "loading", "empty", "error")
    val syncedAt = if (hasData || scenario == "empty") 1796665200000L else null
    val sync = { scenario = "ready" }

    AcademicShell(tab, { tab = it }, Modifier.safeDrawingPadding()) {
        when (tab) {
            0 -> GradesPage(
                GradeViewModel.UiState(
                    syncing = syncing, noAccount = noAccount, error = error, syncedAt = syncedAt,
                    grades = if (hasData) sampleGrades else emptyList(),
                ),
                onSync = sync,
            )
            1 -> ExamPage(
                ExamViewModel.UiState(
                    syncing = syncing, noAccount = noAccount, error = error, syncedAt = syncedAt,
                    terms = listOf(TermDto("current", "2026–2027 学年第一学期", true), TermDto("previous", "2025–2026 学年第二学期")),
                    selectedTerm = term,
                    exams = if (hasData && term == "current") sampleExams else emptyList(),
                ),
                onSync = sync,
                onSelectTerm = { term = it },
            )
            2 -> EvalPage(
                EvalViewModel.UiState(
                    syncing = syncing, noAccount = noAccount, error = error, syncedAt = syncedAt,
                    rounds = listOf(EvalRoundDto(1, "2026 年秋季教学评价", status = "进行中"), EvalRoundDto(2, "2026 年春季教学评价")),
                    selectedRoundId = round,
                    pending = if (hasData && round == 1L) samplePending else emptyList(),
                    done = if (hasData && round == 1L) sampleDone else emptyList(),
                    form = sampleForm.takeIf { formOpen },
                    formLoading = scenario == "questionnaire",
                    manualError = if (scenario == "submission") "提交失败。当前填写内容已保留。" else null,
                    submitting = scenario == "pending",
                    results = if (showResults) listOf(EvalResultDto(courseName = samplePending.first().courseName, success = true, score = "94")) else null,
                ),
                onSync = sync,
                onSelectRound = { round = it },
                onAutoEvaluate = { showResults = true },
                onOpenForm = { formOpen = true },
                onCloseForm = { formOpen = false },
                onSubmitManual = { formOpen = false; showResults = true },
                onDismissResults = { showResults = false },
            )
        }
    }
}

private const val longCourse = "数据结构与算法设计综合实验"

private val sampleGrades = listOf(
    GradeDto(term = "2026–2027 学年第一学期", courseName = longCourse, score = "92", credit = "3", gradePoint = "4.2", courseAttr = "必修"),
    GradeDto(term = "2026–2027 学年第一学期", courseName = "大学英语（四）", score = "58", credit = "2", gradePoint = "0", courseAttr = "必修"),
    GradeDto(term = "2025–2026 学年第二学期", courseName = "线性代数", score = "88", credit = "2.5", gradePoint = "3.8", courseAttr = "必修"),
)

private val sampleExams = listOf(
    ExamDto(courseName = longCourse, time = "12 月 18 日 09:00–11:00", room = "博文楼 207", seat = "18", admissionTicket = "202612180207018"),
    ExamDto(courseName = "大学英语（四）", time = "12 月 22 日 14:00–16:00", room = "博文楼 318", seat = "07"),
)

private val samplePending = listOf(
    EvalTaskDto(courseId = 1, courseName = longCourse, teacher = "陈老师", typeName = "理论课", college = "计算机与信息工程学院"),
    EvalTaskDto(courseId = 2, courseName = "大学英语（四）", teacher = "林老师", status = 1, statusText = "评价中"),
)

private val sampleDone = listOf(EvalTaskDto(courseId = 3, courseName = "线性代数", teacher = "周老师", score = "96"))

private val sampleForm = EvalFormDto(
    courseId = 1, courseName = longCourse, teacher = "陈老师", typeName = "理论课", maxTotal = 100.0,
    questions = listOf(
        EvalQuestionDto(1, 1, type = "打分题", title = "教学内容与授课组织", required = true, scored = true, maxScore = 80.0),
        EvalQuestionDto(2, 2, type = "单选题", title = "反馈是否及时", required = true, scored = true,
            options = listOf(EvalOptionDto(1, "及时", 20.0), EvalOptionDto(2, "基本及时", 15.0))),
        EvalQuestionDto(3, 3, type = "多选题", title = "哪些环节有帮助",
            options = listOf(EvalOptionDto(3, "案例讲解"), EvalOptionDto(4, "课堂练习"))),
        EvalQuestionDto(4, 4, type = "填空题", title = "关键词"),
        EvalQuestionDto(5, 5, type = "问答题", title = "意见与建议"),
    ),
)
