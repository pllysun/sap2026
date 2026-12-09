package edu.csuft.sap.ui.home

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.safeDrawingPadding
import edu.csuft.sap.ui.common.SapDestination as Tab
import edu.csuft.sap.ui.common.SapNavigationBar
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.account.ModeGuideKind
import edu.csuft.sap.data.account.ModeGuideState
import edu.csuft.sap.data.schedule.AccountData
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import edu.csuft.sap.data.schedule.withDisplaySettings
import edu.csuft.sap.di.Graph
import edu.csuft.sap.ui.grade.GradeScreen
import edu.csuft.sap.ui.grade.QuickGradeScreen
import edu.csuft.sap.ui.profile.ProfileScreen
import edu.csuft.sap.ui.profile.ProfileViewModel
import edu.csuft.sap.ui.schedule.CalendarScreen
import edu.csuft.sap.ui.schedule.PeriodTimesScreen
import edu.csuft.sap.ui.schedule.QuickCalendarScreen
import edu.csuft.sap.ui.schedule.QuickPortalLoginDialog
import edu.csuft.sap.ui.schedule.QuickScheduleScreen
import edu.csuft.sap.ui.schedule.QuickScheduleViewModel
import edu.csuft.sap.ui.schedule.SchedulePersonalizationScreen
import edu.csuft.sap.ui.schedule.ScheduleScreen
import edu.csuft.sap.ui.schedule.ScheduleViewModel
import edu.csuft.sap.ui.schedule.WeekLayout
import edu.csuft.sap.ui.schedule.quickWeekPresentation
import edu.csuft.sap.ui.schedule.resolveQuickPersonalizationContext
import edu.csuft.sap.ui.schedule.resolveStandardPersonalizationContext
import edu.csuft.sap.update.UpdateDialog
import edu.csuft.sap.update.UpdateViewModel
import java.time.LocalDate

/** 选择降级快照来源；仅“从未导入过”的空 Web 空间允许用上次教务缓存做旧版本兼容恢复。 */
internal fun downgradeSnapshotSource(active: String?, lastJw: String?, web: AccountData): String? =
    active?.takeUnless(AccountManager::isLocalOrClass)
        ?: lastJw?.takeIf { web.profiles.isEmpty() && !web.scanned }

@Composable
fun HomeScreen(onLoggedOut: () -> Unit) {
    var current by rememberSaveable { mutableStateOf(Tab.Schedule.name) }
    var openModePicker by rememberSaveable { mutableStateOf(false) }
    var guide by remember { mutableStateOf<ModeGuideKind?>(null) }
    // 进首页即恢复已缓存的头像，首次点“我的”时也无需等待图片解码。
    val profileVm: ProfileViewModel = viewModel()
    val scheduleVm: ScheduleViewModel = viewModel()
    val quickScheduleVm: QuickScheduleViewModel = viewModel()
    val scheduleScrollOffsets = remember { mutableStateMapOf<Triple<WeekLayout, String?, Int>, Int>() }
    val quickScrollOffsets = remember { mutableStateMapOf<Triple<WeekLayout, String?, LocalDate>, Int>() }

    val mode = MemberState.effectiveMode
    val canShowGrades = MemberState.canShowGrades
    val visibleTabs = buildList {
        add(Tab.Calendar)
        add(Tab.Schedule)
        if (canShowGrades) add(Tab.Grade)
        add(Tab.Profile)
    }
    val idx = visibleTabs.indexOfFirst { it.name == current }.takeIf { it >= 0 } ?: visibleTabs.indexOf(Tab.Schedule)
    val owner = CurrentAccount.uid.collectAsState().value
    var scheduleDate by rememberSaveable(mode, owner) { mutableStateOf<String?>(null) }
    val openScheduleDate: (LocalDate) -> Unit = { scheduleDate = it.toString() }
    var lastTabContext by rememberSaveable { mutableStateOf("${mode.name}|${owner.orEmpty()}") }
    LaunchedEffect(mode, owner) {
        val nextContext = "${mode.name}|${owner.orEmpty()}"
        if (nextContext != lastTabContext) {
            lastTabContext = nextContext
            current = Tab.Schedule.name
        }
    }
    LaunchedEffect(canShowGrades) {
        if (!canShowGrades && current == Tab.Grade.name) current = Tab.Schedule.name
    }
    LaunchedEffect(
        mode,
        MemberState.appAccessLevel,
        MemberState.isMember,
        MemberState.accessResolved,
        ConnectivityState.online,
    ) {
        // 云控 2→1 时先把当前教务缓存无损继承到 Web 本地空间，再切换数据源。
        // 源教务缓存与服务端绑定均保留；再次升到 2 仍可原样恢复并继续同步。
        // 冷启动会先乐观进入首页；身份尚未从服务端解析前不能执行继承，否则真实会员会被误当成游客。
        when (mode) {
            AppMode.WEB -> {
                if (!ConnectivityState.online || MemberState.accessResolved) {
                val active = Graph.accountManager.activeAccount
                if (!ConnectivityState.online || !MemberState.hasFullAppFeatures) {
                    // 兼容已被旧版本直接切到空 Web 源的用户。scanned=true 但无 profile 代表用户主动删空，
                    // 此时不能擅自恢复；只有从未导入过的全新空空间才尝试上次教务缓存。
                    val source = downgradeSnapshotSource(
                        active,
                        Graph.accountManager.lastJwAccount(),
                        Graph.scheduleStore.accountData(AccountManager.WEBVIEW_ACCOUNT),
                    )
                    source?.let(Graph.scheduleStore::inheritIntoWebview)
                }
                }
                // 掉线时也切到本地 Web 槽，避免仍拿着教务账号而触发网络扫描。
                Graph.accountManager.useWebview()
            }
            AppMode.CLASS -> {
                Graph.accountManager.activateClassAccount()
                Graph.classScheduleSync.request()
            }
            AppMode.QUICK -> Unit
            AppMode.JW -> if (ConnectivityState.online) {
                Graph.accountManager.activateJwAccount()
                Graph.accountManager.refresh()
                if (MemberState.isJw) Graph.accountManager.activateJwAccount()
            }
                else Graph.accountManager.useWebview()
        }
    }

    // 完整 App 能力账号检查更新；真实角色不参与界面文案。
    val updateVm: UpdateViewModel = viewModel()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(mode, owner, lifecycle, ConnectivityState.online) {
        if (mode == AppMode.QUICK && owner != null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                quickScheduleVm.onForeground(owner)
            }
        } else {
            quickScheduleVm.close()
        }
    }
    MemberState.pendingQuickOwner?.takeIf { it == owner }?.let { requestedOwner ->
        if (Graph.quickScheduleStore.selectedIdentity(requestedOwner) != null) {
            LaunchedEffect(requestedOwner) {
                MemberState.finishQuickRequest(context, requestedOwner, authenticated = true)
            }
        } else {
            val attempt = remember(requestedOwner) { quickScheduleVm.beginLogin(requestedOwner) }
            QuickPortalLoginDialog(requestedOwner, onDismiss = {
                MemberState.finishQuickRequest(context, requestedOwner, authenticated = false)
                current = Tab.Schedule.name
            }) { session ->
                if (MemberState.pendingQuickOwner == requestedOwner && quickScheduleVm.authenticated(attempt, session)) {
                    MemberState.finishQuickRequest(context, requestedOwner, authenticated = true)
                }
            }
        }
    }
    LaunchedEffect(owner, MemberState.accessResolved, MemberState.isMember,
        MemberState.appAccessLevel, ConnectivityState.online) {
        guide = ModeGuideState.pending(context, owner ?: "_", MemberState.accessResolved,
            ConnectivityState.online, MemberState.isMember, MemberState.appAccessLevel)
    }
    fun finishGuide(openPicker: Boolean) {
        val active = guide ?: return
        ModeGuideState.complete(context, owner ?: "_", active, MemberState.hasFullAppFeatures)
        guide = null
        if (openPicker) {
            openModePicker = true
            current = Tab.Profile.name
        }
    }
    LaunchedEffect(MemberState.hasFullAppFeatures) {
        if (MemberState.hasFullAppFeatures) updateVm.check(manual = false)
    }

    val openedDate = scheduleDate?.let(LocalDate::parse)
    if (openedDate != null) {
        val returnToSchedule = { scheduleDate = null }
        BackHandler(onBack = returnToSchedule)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val calendarModifier = Modifier.fillMaxSize().safeDrawingPadding()
            if (mode == AppMode.QUICK && owner != null) {
                QuickCalendarScreen(
                    owner = owner, vm = quickScheduleVm, modifier = calendarModifier,
                    initialDate = openedDate, onBack = returnToSchedule,
                )
            } else {
                CalendarScreen(
                    modifier = calendarModifier, vm = scheduleVm,
                    initialDate = openedDate, onBack = returnToSchedule,
                )
            }
        }
    } else Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            SapNavigationBar(visibleTabs, visibleTabs[idx]) { current = it.name }
        },
    ) { innerPadding ->
        Column(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).fillMaxSize()) {
            AnimatedContent(
                targetState = visibleTabs[idx],
                label = "tab",
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    // 底部 Tab 切换用淡入淡出，自然不突兀
                    fadeIn(tween(220)) togetherWith fadeOut(tween(220))
                },
            ) { tab ->
                when (tab) {
                    Tab.Calendar -> {
                        val activeOwner = owner
                        if (mode == AppMode.QUICK && activeOwner != null) {
                            QuickCalendarScreen(activeOwner, quickScheduleVm, Modifier.fillMaxSize())
                        } else {
                            CalendarScreen(Modifier.fillMaxSize())
                        }
                    }
                    Tab.Schedule -> {
                        val activeOwner = owner
                        if (mode == AppMode.QUICK && activeOwner != null) {
                            QuickScheduleScreen(
                                owner = activeOwner,
                                vm = quickScheduleVm,
                                modifier = Modifier.fillMaxSize(),
                                savedScrollOffsets = quickScrollOffsets,
                                onOpenDate = openScheduleDate,
                            )
                        } else {
                            ScheduleScreen(
                                modifier = Modifier.fillMaxSize(),
                                vm = scheduleVm,
                                savedScrollOffsets = scheduleScrollOffsets,
                                onOpenDate = openScheduleDate,
                            )
                        }
                    }
                    Tab.Grade -> if (canShowGrades && current == Tab.Grade.name) {
                        if (mode == AppMode.QUICK && owner != null) {
                            QuickGradeScreen(owner, profileVm, onCancel = { current = Tab.Schedule.name })
                        } else if (mode == AppMode.JW) {
                            GradeScreen(Modifier.fillMaxSize())
                        }
                    }
                    Tab.Profile -> ProfileScreen(
                        modifier = Modifier.fillMaxSize(),
                        onLoggedOut = onLoggedOut,
                        vm = profileVm,
                        openModePicker = openModePicker,
                        onModePickerOpened = { openModePicker = false },
                        personalizationContent = { onBack ->
                            UnifiedPersonalizationHost(
                                mode = mode,
                                owner = owner,
                                scheduleVm = scheduleVm,
                                quickScheduleVm = quickScheduleVm,
                                onBack = onBack,
                            )
                        },
                    )
                }
            }
        }
    }

    UpdateDialog(
        state = updateVm.state.collectAsState().value,
        onDownload = { updateVm.download(context) },
        onInstall = { updateVm.install(context) },
        onDismiss = { updateVm.dismiss() },
    )
    guide?.let { kind ->
        ModeGuideOverlay(kind, MemberState.availableModes,
            onDismiss = { finishGuide(false) }, onOpenModePicker = { finishGuide(true) })
    }
}

/**
 * 「我的 → 设置 → 个性化」（及非教务快捷磁贴）的统一宿主：
 * 复用同一个原生 SchedulePersonalizationScreen，按当前模式和实际浏览周解析预览来源与保存路径。
 */
@Composable
private fun UnifiedPersonalizationHost(
    mode: AppMode,
    owner: String?,
    scheduleVm: ScheduleViewModel,
    quickScheduleVm: QuickScheduleViewModel,
    onBack: () -> Unit,
) {
    if (mode == AppMode.QUICK) {
        val current by quickScheduleVm.state.collectAsState()
        val quickState = current.takeIf { it.owner == owner } ?: LocalDate.now(PORTAL_ZONE).let { today ->
            QuickScheduleWeeks.State(week = PortalWeek.onDate(today), today = today)
        }
        val scheduleRoot by Graph.scheduleStore.root.collectAsState()
        val legacySettings = scheduleRoot.displaySettings?.let(defaultQuickScheduleSettings::withDisplaySettings)
            ?.copy(showWeekend = true)
        val baseSettings = quickState.settings ?: legacySettings ?: defaultQuickScheduleSettings
        val fallbackPeriods = Periods.current
        val presentation = remember(quickState, baseSettings, fallbackPeriods) {
            quickWeekPresentation(quickState, baseSettings, fallbackPeriods)
        }
        val previewContext = remember(owner, quickState, presentation) {
            resolveQuickPersonalizationContext(owner, quickState, presentation)
        }
        val identity = quickState.identity
        var showPeriodTimes by remember(owner, identity) { mutableStateOf(false) }
        BackHandler(enabled = showPeriodTimes) { showPeriodTimes = false }
        if (showPeriodTimes && owner != null && identity != null) {
            val periods = presentation.periods
            val periodTable = Periods.tableFor(presentation.settings.dailyPeriods, periods)
            PeriodTimesScreen(
                initial = periodTable,
                onSave = { edited ->
                    if (edited != periodTable) {
                        quickScheduleVm.savePeriodTimes(owner, identity, edited + periods.drop(edited.size))
                    }
                },
                onReset = { quickScheduleVm.savePeriodTimes(owner, identity, Periods.FULL_TEMPLATE) },
                onBack = { showPeriodTimes = false },
                saveOnSystemBack = true,
            )
            return
        }
        SchedulePersonalizationScreen(
            settings = previewContext.settings,
            courses = previewContext.courses,
            selectedWeek = previewContext.selectedWeek,
            onSave = { updated ->
                if (owner != null && identity != null) {
                    quickScheduleVm.saveSettings(owner, identity, updated)
                }
            },
            fixedWeekStart = previewContext.fixedWeekStart,
            appearanceScope = "$owner/$identity",
            onResetAppearance = {
                owner != null && identity != null && quickScheduleVm.resetAppearance(owner, identity, baseSettings)
            },
            onEditPeriodTimes = if (owner != null && identity != null) ({ showPeriodTimes = true }) else null,
            periods = previewContext.periods,
            previewSource = previewContext.previewSource,
            highlightedCourseIds = previewContext.highlightedCourseIds,
            canEditAppearance = previewContext.canEditAppearance,
            contextDetail = previewContext.contextDetail,
            onBack = onBack,
        )
    } else {
        val scheduleState by scheduleVm.state.collectAsState()
        val previewContext = remember(scheduleState) {
            resolveStandardPersonalizationContext(scheduleState, scheduleState.selectedWeek)
        }
        SchedulePersonalizationScreen(
            settings = previewContext.settings,
            courses = previewContext.courses,
            selectedWeek = previewContext.selectedWeek,
            onSave = scheduleVm::saveSettings,
            appearanceScope = "${scheduleState.account}/${scheduleState.activeProfileId}",
            onResetAppearance = { scheduleVm.resetAppearance(scheduleState.account, scheduleState.activeProfileId) },
            fixedWeekStart = previewContext.fixedWeekStart,
            periods = previewContext.periods,
            previewSource = previewContext.previewSource,
            highlightedCourseIds = previewContext.highlightedCourseIds,
            canEditAppearance = previewContext.canEditAppearance,
            contextDetail = previewContext.contextDetail,
            onBack = onBack,
        )
    }
}
