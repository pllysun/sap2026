package edu.csuft.sap.ui.feedback

import edu.csuft.sap.ui.theme.SapPalette
import edu.csuft.sap.ui.theme.contrastRatio
import edu.csuft.sap.ui.theme.sapColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackFormValidationTest {

    @Test
    fun rejectsShortTitleAndShortContentWithFieldSpecificMessages() {
        val errors = validateFeedbackForm("  abc  ", "   123456789 ")
        assertTrue(errors.hasErrors)
        assertEquals("标题须为 4～120 个字符", errors.titleError)
        assertEquals("请用 10～5000 个字符描述问题或建议", errors.contentError)
    }

    @Test
    fun acceptsValidTrimmedTitleAndContent() {
        val errors = validateFeedbackForm("  设置页分组清晰  ", "  个人页和设置页的个性化入口很容易找到，表单反馈也很明确。 ")
        assertFalse(errors.hasErrors)
        assertNull(errors.titleError)
        assertNull(errors.contentError)
    }

    @Test
    fun rejectsOverlongTitleWhileKeepingContentValid() {
        val errors = validateFeedbackForm("a".repeat(121), "有效描述内容不少于十个字符。")
        assertTrue(errors.hasErrors)
        assertNotNull(errors.titleError)
        assertNull(errors.contentError)
    }

    @Test
    fun statusAndCategoryPillsMeetWcagContrastAcrossAllPalettes() {
        val statuses = listOf("OPEN", "CLOSED")
        val categories = listOf("BUG", "FEATURE", "EXPERIENCE", "OTHER")
        SapPalette.entries.forEach { palette ->
            val scheme = sapColorScheme(palette)
            statuses.forEach { status ->
                val tone = feedbackStatusTone(status, scheme)
                val ratio = contrastRatio(tone.content, tone.container)
                assertTrue(
                    "Status $status on $palette contrast expected >= 4.5, got $ratio",
                    ratio >= 4.5f,
                )
            }
            categories.forEach { category ->
                val tone = feedbackCategoryTone(category, scheme)
                val ratio = contrastRatio(tone.content, tone.container)
                assertTrue(
                    "Category $category on $palette contrast expected >= 4.5, got $ratio",
                    ratio >= 4.5f,
                )
            }
        }
    }
}
