package edu.csuft.sap.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import edu.csuft.sap.data.account.AppMode
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.MemberState
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.di.Graph
import edu.csuft.sap.widget.WidgetRepository
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** 上课提醒的本地设置（全局，与账号/课表无关）。通知提醒与弹窗提醒可独立开关、并存。 */
object ReminderPrefs {
    private const val PREFS = "sap_reminder"
    private const val KEY_ENABLED = "enabled"        // 通知提醒（状态栏通知）
    private const val KEY_POPUP = "popup_enabled"    // 弹窗提醒（悬浮窗，盖在其它应用上）
    private const val KEY_LEAD = "lead_minutes"

    private fun p(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = p(context).getBoolean(KEY_ENABLED, false)
    fun popupEnabled(context: Context): Boolean = p(context).getBoolean(KEY_POPUP, false)
    /** 通知或弹窗任一开启即需要排闹钟。 */
    fun anyEnabled(context: Context): Boolean = enabled(context) || popupEnabled(context)
    fun leadMinutes(context: Context): Int = p(context).getInt(KEY_LEAD, 15)

    fun setEnabled(context: Context, v: Boolean) = p(context).edit().putBoolean(KEY_ENABLED, v).apply()
    fun setPopupEnabled(context: Context, v: Boolean) = p(context).edit().putBoolean(KEY_POPUP, v).apply()
    fun setLead(context: Context, m: Int) = p(context).edit().putInt(KEY_LEAD, m).apply()
}

/**
 * 上课提醒调度：用 [AlarmManager] 为「今日和明日的课」各排一个课前 N 分钟的精确闹钟，
 * 并排一个次日 00:05 的「重排」闹钟滚动续期。App 进后台、开机、数据变化时调用 [reschedule]。
 * 注意：国产 ROM 的省电策略可能延迟/拦截后台闹钟，必要时引导用户关闭对本 App 的电池优化。
 */
object ReminderScheduler {

    const val ACTION_SHOW = "edu.csuft.sap.notify.SHOW"
    const val ACTION_RESCHEDULE = "edu.csuft.sap.notify.RESCHEDULE"
    private const val BASE_CODE = 19000
    private const val MAX_SLOTS = 32
    private const val RESCHEDULE_CODE = 18999

    private const val EXTRA_QUICK_OWNER = "quick_owner"
    private const val EXTRA_QUICK_IDENTITY = "quick_identity"
    private const val EXTRA_QUICK_REVISION = "quick_revision"

    @Synchronized
    fun reschedule(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        for (slot in 0 until MAX_SLOTS) {
            val old = PendingIntent.getBroadcast(
                context, BASE_CODE + slot, reminderIntent(context),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: continue
            am.cancel(old)
            old.cancel()
        }

        val owner = activeQuickOwner()
        val now = ZonedDateTime.now(if (owner != null) PORTAL_ZONE else ZoneId.systemDefault())
        scheduleRearm(context, am, now)
        if (!ReminderPrefs.anyEnabled(context)) return

        val lead = ReminderPrefs.leadMinutes(context)
        val identity: String?
        val revision: Long
        val reminders = if (owner != null) {
            val plan = runCatching {
                planQuickScheduleReminders(
                    Graph.quickScheduleStore, owner, now, lead, Graph.academicCalendarRepository.cached(), Periods.current,
                )
            }.getOrNull() ?: return
            identity = plan.identity
            revision = plan.revision
            plan.reminders
        } else {
            identity = null
            revision = -1
            val data = WidgetRepository.loadLegacySchedule(context)
            if (!data.bound) return
            planReminders(now, lead) { date ->
                WidgetRepository.coursesOn(data, date).map { ReminderCourse(it.name, it.location, WidgetRepository.courseTime(it)) }
            }
        }

        reminders.take(MAX_SLOTS).forEachIndexed { slot, reminder ->
            val intent = reminderIntent(context).apply {
                putExtra(EXTRA_QUICK_OWNER, owner)
                putExtra(EXTRA_QUICK_IDENTITY, identity)
                putExtra(EXTRA_QUICK_REVISION, revision)
                putExtra("name", reminder.name)
                putExtra("location", reminder.location)
                putExtra("start", reminder.startText)
                putExtra("end", reminder.endText)
                putExtra("startMillis", reminder.startMillis)
                putExtra("lead", reminder.leadMinutes)
            }
            val pendingIntent = PendingIntent.getBroadcast(context, BASE_CODE + slot, intent, flags())
            setAlarm(am, reminder.triggerAtMillis, pendingIntent)
        }
    }

    internal fun activeQuickOwner(): String? =
        CurrentAccount.uid.value?.takeIf { it.isNotBlank() && it != "_" && MemberState.mode == AppMode.QUICK }

    internal fun isCurrentReminder(context: Context, intent: Intent): Boolean {
        val owner = activeQuickOwner()
        if (intent.getStringExtra(EXTRA_QUICK_OWNER) != owner) return false
        if (owner == null) return true
        val identity = intent.getStringExtra(EXTRA_QUICK_IDENTITY) ?: return false
        if (intent.getIntExtra("lead", -1) != ReminderPrefs.leadMinutes(context)) return false
        val revision = intent.getLongExtra(EXTRA_QUICK_REVISION, -1)
        return runCatching {
            Graph.quickScheduleStore.matchesReminderSchedule(owner, identity, revision)
        }.getOrDefault(false)
    }

    private fun scheduleRearm(context: Context, am: AlarmManager, now: ZonedDateTime) {
        val next = now.toLocalDate().plusDays(1).atTime(LocalTime.of(0, 5)).atZone(now.zone)
        val intent = Intent(context, ReminderReceiver::class.java).apply { action = ACTION_RESCHEDULE }
        val pi = PendingIntent.getBroadcast(context, RESCHEDULE_CODE, intent, flags())
        setAlarm(am, next.toInstant().toEpochMilli(), pi)
    }

    private fun setAlarm(am: AlarmManager, at: Long, intent: PendingIntent) {
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private fun reminderIntent(context: Context) =
        Intent(context, ReminderReceiver::class.java).apply { action = ACTION_SHOW }

    private fun flags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}
