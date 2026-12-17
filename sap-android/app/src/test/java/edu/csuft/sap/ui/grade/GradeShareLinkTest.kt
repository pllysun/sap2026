package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeShareDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GradeShareLinkTest {
    private val origin = "https://sap.example.test"
    private val share = GradeShareDto("management-id", "api/jw/grade-share/receive#abc_12-34", 1000, 601000)

    @Test
    fun publicTokenStaysInFragment() {
        val link = gradeShareLink(share, origin)
        assertEquals(GradeShareLink("management-id",
            "https://sap.example.test/api/jw/grade-share/receive#abc_12-34", 601000), link)
    }

    @Test
    fun rejectsLinksOutsideTheReceiveEndpointAndInvalidExpiration() {
        assertNull(gradeShareLink(share.copy(path = "//other.example.test/#abc"), origin))
        assertNull(gradeShareLink(share.copy(path = "api/jw/grade-share/receive?token=abc"), origin))
        assertNull(gradeShareLink(share.copy(path = "api/jw/grade-share/receive#abc%20foo"), origin))
        assertNull(gradeShareLink(share.copy(expiresAt = 999), origin))
    }
}
