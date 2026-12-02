package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.account.AccountManager
import edu.csuft.sap.data.account.BoundAccount
import edu.csuft.sap.data.account.selectBoundAcademicAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeRequestTest {
    @Test fun classAndWebSlotsNeverRequestGradesEvenDuringModeTransitions() {
        for (account in listOf(null, "", AccountManager.DEFAULT_CLASS_ACCOUNT,
            AccountManager.CLASS_ACCOUNT_PREFIX + "saved-class", AccountManager.WEBVIEW_ACCOUNT)) {
            assertFalse(canSyncGrades(account, academicMode = true, online = true))
        }
    }

    @Test fun leavingAcademicModeOrGoingOfflineStopsAcademicRequests() {
        assertFalse(canSyncGrades("20260001", academicMode = false, online = true))
        assertFalse(canSyncGrades("20260001", academicMode = true, online = false))
        assertTrue(canSyncGrades("20260001", academicMode = true, online = true))
    }

    @Test fun quickGradesReuseTheSelectedBoundAccountAndIgnoreLocalSlots() {
        val web = BoundAccount(AccountManager.WEBVIEW_ACCOUNT, isLocal = true)
        val accounts = listOf(web, BoundAccount("20260001"), BoundAccount("20260002"))

        assertEquals("20260002", selectBoundAcademicAccount("20260002", accounts))
        assertEquals("20260001", selectBoundAcademicAccount("removed", accounts))
        assertNull(selectBoundAcademicAccount("20260002", listOf(web)))
    }
}
