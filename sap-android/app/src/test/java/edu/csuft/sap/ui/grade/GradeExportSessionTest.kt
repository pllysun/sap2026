package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeDto
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeExportSessionTest {
    private val records = listOf(GradeDto(score = "优秀"))
    private val session = GradeExportSession("sap-a", "jw-a", 1, records)

    @Test fun checksLiveAccountAndPermissionsEvenBeforeTheScreenReloads() {
        assertTrue(session.isCurrent(session, "sap-a", "jw-a", 1, true))
        assertFalse(session.isCurrent(session, "sap-b", "jw-a", 1, true))
        assertFalse(session.isCurrent(session, "sap-a", "jw-b", 1, true))
        assertFalse(session.isCurrent(session, "sap-a", null, 1, true))
        assertFalse(session.isCurrent(session, "sap-a", "jw-a", 1, false))
        assertFalse(session.isCurrent(session, "sap-a", "jw-a", 2, true))
    }

    @Test fun returningToSameAccountCannotReviveAnOldPicker() {
        val reopened = GradeExportSession("sap-a", "jw-a", 1, records)
        assertFalse(session.isCurrent(reopened, "sap-a", "jw-a", 1, true))
        assertFalse(session.isCurrent(null, "sap-a", "jw-a", 1, true))
    }

    @Test fun anonymousCacheNamespaceIsNotAnOwner() {
        val anonymous = GradeExportSession("_", "jw-a", 1, records)
        assertFalse(anonymous.isCurrent(anonymous, "_", "jw-a", 1, true))
    }
}
