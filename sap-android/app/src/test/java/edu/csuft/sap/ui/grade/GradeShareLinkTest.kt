package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeShareDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GradeShareLinkTest {
    private val origin = "https://sap.example.test"
    private val share = GradeShareDto("management-id", "api/jw/grade-share/receive#abc_12-34", 1000, 601000)

    @Test
    fun managedLinksKeepTheirOriginalScopeAndDeadline() {
        val dto = share.copy(scope = "2025-2026-2", format = "xlsx")
        val listing = checkNotNull(gradeShareListing(dto, origin))
        assertEquals("2025-2026-2", listing.scope)
        assertEquals(GradeExportFormat.EXCEL, listing.format)
        assertEquals(share.createdAt, listing.createdAt)
        assertEquals(gradeShareLink(share, origin), listing.link)
        val links = listOf(listing)
        assertEquals(links, links.activeAt(600999))
        assertEquals(emptyList<GradeShareListing>(), links.activeAt(601000))
        assertEquals(600L, gradeShareRemainingSeconds(601000, 1000))
        assertEquals(1L, gradeShareRemainingSeconds(601000, 600999))
        assertEquals(0L, gradeShareRemainingSeconds(601000, 601001))
    }

    @Test
    fun incompleteMetadataCannotBePresentedAsAnotherFormatOrScope() {
        assertNull(gradeShareListing(share.copy(scope = "全部学期", format = "unknown"), origin))
        assertNull(gradeShareListing(share.copy(scope = " ", format = "md"), origin))
        assertNull(gradeShareListing(share, origin))
    }

    @Test
    fun linksCreatedAtTheSameInstantWithMatchingScopeAndFormatHaveStableDistinctLabels() {
        val first = checkNotNull(gradeShareListing(share.copy(scope = "全部学期", format = "md"), origin))
        val second = first.copy(link = first.link.copy(id = "other-management-id"))
        val anotherTerm = first.copy(scope = "2025-2026-2")
        val displayed = listOf(first, second, anotherTerm).distinguishMatchingRows()

        assertNotEquals(displayed[0].creationLabel, displayed[1].creationLabel)
        assertEquals(displayed.reversed(), listOf(anotherTerm, second, first).distinguishMatchingRows())
        assertNull(displayed[2].discriminator)
    }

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
