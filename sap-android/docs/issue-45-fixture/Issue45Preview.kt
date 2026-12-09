package edu.csuft.sap.design

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.remote.dto.MeData
import edu.csuft.sap.data.remote.dto.UserDto
import edu.csuft.sap.data.schedule.CachedCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.schedule.PersonalizationState
import edu.csuft.sap.ui.schedule.WeekLayout
import edu.csuft.sap.ui.theme.SapPalette
import java.io.File
import java.time.Instant
import java.time.LocalDate

internal fun prepareIssue45(context: Context, screen: String, seed: Boolean) {
    check(context.packageName.endsWith(".issue45qa"))
    val mode = screen.substringAfterLast('-')
    val owner = "issue45-$mode"
    CurrentAccount.set(owner)
    ConnectivityState.online = false
    Graph.accountManager.onUserChanged()
    MemberState.setAccess(listOf(4), 1)
    MemberState.setMode(context, if (mode == "quick") AppMode.QUICK else AppMode.CLASS)
    Graph.userStore.save(MeData(
        user = UserDto(id = 45, studentId = "20240045", name = "林知夏"),
        roles = listOf(4), appAccessLevel = 1, updatedAt = 1L,
    ))
    if (mode != "quick") Graph.accountManager.useClass("45-$mode")
    if (!seed) return

    PersonalizationState.selectLayout(context, WeekLayout.DayCards)
    PersonalizationState.selectPalette(context, SapPalette.Mist)
    PersonalizationState.selectCustomAccent(context, Color(0xFF864A62))
    val directory = File(context.filesDir, "schedule_backgrounds").apply { mkdirs() }
    val image = File(directory, "issue45-shared.jpg")
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(0xFFDAE7E8.toInt())
    image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    bitmap.recycle()
    val customized = ScheduleSettings(rowHeight = 82, cardFontSize = 16, cardCornerRadius = 20,
        showWeekend = true, backgroundImagePath = image.absolutePath)
    val week = PortalWeek.onDate(LocalDate.now(PORTAL_ZONE))
    when (mode) {
        "class" -> {
            for ((key, name) in listOf("45-class" to "软件工程一班", "45-other" to "软件工程二班")) {
                val account = AccountManager.CLASS_ACCOUNT_PREFIX + key
                Graph.scheduleStore.importClass(
                    account, "2026-2027-1", name,
                    listOf(
                        CachedCourse("数据结构与算法设计综合实验", location = "博文楼 402", day = 1, sectionIndex = 1, weeksRaw = "1-20"),
                        CachedCourse("操作系统", location = "求是楼 208", day = 2, sectionIndex = 3, weeksRaw = "1-20"),
                        CachedCourse("软件工程导论", location = "软件楼 305", day = 5, sectionIndex = 7, weeksRaw = "1-20"),
                    ),
                    week.monday.minusWeeks(5).toString(),
                )
                val active = checkNotNull(Graph.scheduleStore.accountData(account).activeProfileId)
                val settings = Graph.scheduleStore.accountData(account).profiles.first().settings
                Graph.scheduleStore.updateSettings(account, active, customized.copy(semesterStartDate = settings.semesterStartDate))
            }
        }
        "quick" -> {
            val store = Graph.quickScheduleStore
            for ((id, name) in listOf("student-b" to "学生 B", "student-a" to "学生 A")) {
                store.saveSession(store.beginLogin(owner), PortalSession(id, "fixture-$id", name))
                val session = checkNotNull(store.session(owner))
                store.saveSettings(owner, id, customized.copy(weekStartSunday = true, showNowLine = true, periodsPerDay = 13))
                store.saveWeek(owner, session, week, listOf(PortalCourse(
                    week.monday.toString(), "快速课表实验 $name", "陈老师", "实验楼 502", "08:00", "09:40", "1-2"
                )), Instant.now())
            }
        }
    }
}
