package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickPortal
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.ScheduleSettings
import edu.csuft.sap.di.Graph
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把快速课表的翻周状态接到应用依赖和 ViewModel 生命周期上。 */
internal class QuickScheduleViewModel(
    store: QuickScheduleStore,
    portal: QuickPortal,
    now: () -> Instant,
    isOnline: () -> Boolean = { true },
) : ViewModel() {
    constructor() : this(
        Graph.quickScheduleStore,
        QuickPortal { session, week ->
            withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) }
        },
        Instant::now,
        { ConnectivityState.online },
    )

    private val weeks = QuickScheduleWeeks(
        store = store,
        portal = portal,
        scope = viewModelScope,
        now = now,
        isOnline = isOnline,
        isCurrentOwner = { CurrentAccount.key == it },
    )

    val state = weeks.state

    fun onForeground(owner: String) = weeks.onForeground(owner)

    fun show(owner: String, week: PortalWeek) = weeks.show(owner, week)

    fun retry(owner: String) = weeks.retry(owner)

    fun selectIdentity(owner: String, identity: String) = weeks.selectIdentity(owner, identity)

    fun saveSettings(owner: String, identity: String, settings: ScheduleSettings) =
        weeks.saveSettings(owner, identity, settings)

    fun authenticated(owner: String, session: PortalSession) = weeks.authenticated(owner, session)

    fun close() = weeks.close()
}
