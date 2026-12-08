package edu.csuft.sap.di

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.snapshotFlow
import com.google.gson.JsonObject
import edu.csuft.sap.BuildConfig
import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import edu.csuft.sap.data.local.JwCacheStore
import edu.csuft.sap.data.local.TokenStore
import edu.csuft.sap.data.local.UserStore
import edu.csuft.sap.data.remote.ApiClient
import edu.csuft.sap.data.repository.AuthRepository
import edu.csuft.sap.data.repository.AnnouncementRepository
import edu.csuft.sap.data.repository.FeedbackRepository
import edu.csuft.sap.data.repository.JwRepository
import edu.csuft.sap.data.repository.McpKeyRepository
import edu.csuft.sap.data.repository.ClassScheduleRepository
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.ScheduleStore
import edu.csuft.sap.data.schedule.ClassScheduleCache
import edu.csuft.sap.data.schedule.QuickScheduleClient
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.notify.ReminderScheduler
import edu.csuft.sap.ui.schedule.PersonalizationState
import edu.csuft.sap.ui.theme.ThemeState
import edu.csuft.sap.update.UpdateRepository
import edu.csuft.sap.widget.ScheduleWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** 极简手写依赖容器（无 DI 框架），由 SapApp 初始化。 */
object Graph {

    /** 应用级协程作用域：用于不应随某个 ViewModel 销毁而取消的后台任务（如退出登录的服务端通知）。 */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 应用级 Context：供 ViewModel 等无 Context 处触发上课提醒重排等。 */
    lateinit var appContext: Context
        private set

    lateinit var tokenStore: TokenStore
        private set
    lateinit var userStore: UserStore
        private set
    lateinit var authRepository: AuthRepository
        private set
    lateinit var registrationRepository: edu.csuft.sap.data.repository.RegistrationRepository
        private set
    lateinit var passwordRecoveryRepository: edu.csuft.sap.data.repository.PasswordRecoveryRepository
        private set
    lateinit var jwRepository: JwRepository
        private set
    lateinit var mcpKeyRepository: McpKeyRepository
        private set
    lateinit var classScheduleRepository: ClassScheduleRepository
        private set
    lateinit var academicCalendarRepository: edu.csuft.sap.data.repository.AcademicCalendarRepository
        private set
    lateinit var feedbackRepository: FeedbackRepository
        private set
    lateinit var announcementRepository: AnnouncementRepository
        private set
    lateinit var accountManager: AccountManager
        private set
    lateinit var scheduleStore: ScheduleStore
        private set
    internal lateinit var quickScheduleStore: QuickScheduleStore
        private set
    internal lateinit var quickScheduleClient: QuickScheduleClient
        private set
    lateinit var classScheduleCache: ClassScheduleCache
        private set
    lateinit var classScheduleSync: edu.csuft.sap.data.schedule.ClassScheduleSync
        private set
    lateinit var scheduleUsage: edu.csuft.sap.data.schedule.ScheduleUsageReporter
        private set
    lateinit var jwCacheStore: JwCacheStore
        private set
    lateinit var updateRepository: UpdateRepository
        private set

    /** 短超时(3s)探针客户端：仅用于进场/前台的「在线/离线」连通性探测，避免用 30s 超时卡住进场。 */
    lateinit var probeApi: edu.csuft.sap.data.remote.ApiService
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        // 先恢复当前会员账号命名空间，再建按账号隔离的本地存储（UserStore/AccountManager）。
        CurrentAccount.load(context.applicationContext)
        edu.csuft.sap.data.account.PrivacyConsents.load(context.applicationContext)
        tokenStore = TokenStore(context.applicationContext)
        scheduleUsage = edu.csuft.sap.data.schedule.ScheduleUsageReporter(context.applicationContext, tokenStore, appScope)
        userStore = UserStore(context.applicationContext)
        val api = ApiClient.create(BuildConfig.BASE_URL, { tokenStore.token })
        probeApi = ApiClient.create(BuildConfig.BASE_URL, { tokenStore.token },
            connectTimeoutSec = 3, readTimeoutSec = 3)
        val reminderHandler = Handler(Looper.getMainLooper())
        val rescheduleReminders = Runnable { ReminderScheduler.reschedule(appContext) }
        fun requestReminderReschedule() {
            reminderHandler.removeCallbacks(rescheduleReminders)
            reminderHandler.post(rescheduleReminders)
        }
        quickScheduleStore = QuickScheduleStore.encrypted(appContext) { owner ->
            if (owner == CurrentAccount.key && MemberState.isQuickScheduleSelected(appContext, owner)) {
                ScheduleWidgetProvider.notifyChanged(appContext)
                requestReminderReschedule()
            }
        }
        quickScheduleClient = QuickScheduleClient(
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .callTimeout(20, TimeUnit.SECONDS)
                .build(),
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty(),
            JsonObject().apply {
                addProperty("packagename", BuildConfig.APPLICATION_ID)
                addProperty("version", BuildConfig.VERSION_NAME)
                addProperty("system", "android")
            }.toString(),
        )
        authRepository = AuthRepository(api, tokenStore, userStore, quickScheduleStore::clearTokens)
        registrationRepository = edu.csuft.sap.data.repository.RegistrationRepository(api)
        passwordRecoveryRepository = edu.csuft.sap.data.repository.PasswordRecoveryRepository(
            ApiClient.create(BuildConfig.BASE_URL, { null }), context.applicationContext)
        jwRepository = JwRepository(api)
        mcpKeyRepository = McpKeyRepository(api)
        classScheduleRepository = ClassScheduleRepository(api, context)
        academicCalendarRepository = edu.csuft.sap.data.repository.AcademicCalendarRepository(appContext, probeApi) {
            if (MemberState.isQuickScheduleSelected(appContext, CurrentAccount.key)) {
                ScheduleWidgetProvider.notifyChanged(appContext)
                requestReminderReschedule()
            }
        }
        feedbackRepository = FeedbackRepository(api)
        announcementRepository = AnnouncementRepository(context.applicationContext, api)
        accountManager = AccountManager(context.applicationContext, jwRepository)
        // 会员账号切换（登录/登出）时，让 AccountManager 切到对应账号的教务激活号命名空间。
        // drop(1) 跳过订阅即发的当前值（构造时已读取，无需重复重载）。
        appScope.launch { CurrentAccount.uid.drop(1).collect { accountManager.onUserChanged() } }
        scheduleStore = ScheduleStore(context.applicationContext)
        classScheduleCache = ClassScheduleCache(scheduleStore, accountManager)
        classScheduleSync = edu.csuft.sap.data.schedule.ClassScheduleSync(classScheduleRepository, scheduleStore)
        jwCacheStore = JwCacheStore(context.applicationContext)
        updateRepository = UpdateRepository(api, BuildConfig.BASE_URL) { tokenStore.token }
        Periods.load(context.applicationContext) // 载入自定义节次时间
        PersonalizationState.loadLayout(context.applicationContext)
        ThemeState.load(context.applicationContext) // 载入自定义辅色（主题色）
        MemberState.load(context.applicationContext) // 恢复本账号模式；全新账号默认班级课表
        appScope.launch(Dispatchers.Main.immediate) {
            var previousMode = MemberState.mode
            combine(CurrentAccount.uid, snapshotFlow { MemberState.mode }) { owner, mode -> owner to mode }
                .drop(1)
                .collect { (_, mode) ->
                    if (mode == AppMode.QUICK || previousMode == AppMode.QUICK) requestReminderReschedule()
                    previousMode = mode
                }
        }
    }
}
