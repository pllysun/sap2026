package edu.csuft.sap.design

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.remote.dto.MeData
import edu.csuft.sap.data.remote.dto.UserDto
import edu.csuft.sap.data.schedule.CachedCourse
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.schedule.PersonalizationPreviewSource
import edu.csuft.sap.ui.schedule.PersonalizationState
import edu.csuft.sap.ui.schedule.SchedulePersonalizationScreen
import edu.csuft.sap.ui.schedule.personalizationExampleCourses
import java.time.LocalDate

internal fun seedPersonalizationHomePreview(context: Context, withSchedule: Boolean) {
    PersonalizationState.resetForTest()
    val owner = if (withSchedule) "qa-personalization-41" else "qa-personalization-41-empty"
    CurrentAccount.set(owner)
    ConnectivityState.online = false
    Graph.accountManager.onUserChanged()
    MemberState.setAccess(listOf(4), 1)
    MemberState.setMode(context, AppMode.CLASS)
    Graph.userStore.save(
        MeData(
            user = UserDto(id = 41, studentId = "20240041", name = "林知夏"),
            roles = listOf(4),
            appAccessLevel = 1,
            updatedAt = 1L,
        ),
    )
    Graph.classScheduleCache.delete(Graph.scheduleStore.cachedClassAccounts().map { it.first }.toSet())
    if (withSchedule) {
        val classKey = "qa-41-class"
        Graph.scheduleStore.importClass(
            account = AccountManager.CLASS_ACCOUNT_PREFIX + classKey,
            term = "2026-2027-1",
            className = "2024软件工程1班",
            courses = listOf(
                CachedCourse("数据结构与算法设计综合实验", teacher = "王明远", location = "博文楼 402", day = 1, sectionIndex = 1, weeksRaw = "1-16"),
                CachedCourse("操作系统原理", teacher = "陈清河", location = "求是楼 208", day = 2, sectionIndex = 3, weeksRaw = "1-16"),
                CachedCourse("计算机网络", teacher = "周景行", location = "树人楼南 501", day = 3, sectionIndex = 5, weeksRaw = "1-16"),
                CachedCourse("软件工程导论", teacher = "林静姝", location = "软件楼 305", day = 4, sectionIndex = 7, weeksRaw = "1-16"),
                CachedCourse("数据库系统实践", teacher = "张子墨", location = "逸夫楼 604", day = 5, sectionIndex = 9, weeksRaw = "1-16"),
            ),
            startDate = "2026-09-07",
            displayName = "计算机学院 · 2024 · 软件工程 · 1班",
        )
        Graph.accountManager.useClass(classKey)
    } else {
        Graph.accountManager.useClass("qa-41-missing")
    }
}

@Composable
internal fun PersonalizationPreview(screen: String) {
    val context = LocalContext.current
    val source = when (screen) {
        "personalization-empty" -> PersonalizationPreviewSource.Empty
        "personalization-example" -> PersonalizationPreviewSource.Example
        else -> PersonalizationPreviewSource.Schedule
    }
    var settings by remember { mutableStateOf(defaultQuickScheduleSettings) }
    val courses = if (source == PersonalizationPreviewSource.Schedule) {
        personalizationExampleCourses.mapIndexed { index, course ->
            when (index) {
                0 -> course.copy(name = "数据结构与算法设计综合实验", location = "博文楼 402")
                1 -> course.copy(name = "大学英语", location = "外语楼 302", sourceId = "qa-changed", isCustom = false)
                else -> course
            }
        }
    } else emptyList()
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        SchedulePersonalizationScreen(
            settings = settings,
            courses = courses,
            selectedWeek = 15,
            fixedWeekStart = if (source == PersonalizationPreviewSource.Example) null else LocalDate.of(2026, 12, 7),
            onSave = { settings = it },
            previewSource = source,
            highlightedCourseIds = setOf("qa-changed"),
            canEditAppearance = source != PersonalizationPreviewSource.Example,
            contextDetail = when (source) {
                PersonalizationPreviewSource.Example -> "当前缺少可预览课表"
                else -> "第 15 周"
            },
            useSharedState = false,
            onBack = { (context as DesignGalleryActivity).finish() },
        )
    }
}
