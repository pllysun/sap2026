package edu.csuft.sap.ui.schedule

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import edu.csuft.sap.data.schedule.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleGridRowsTest {
    @Test
    fun roomyViewportDistributesEveryPixelAndKeepsDividerPositions() {
        val density = Density(2.625f)
        val rows = scheduleGridRows(12, 40.dp, 603.dp, density)

        with(density) {
            val heights = rows.map { it.height.roundToPx() }
            assertEquals(603.dp.roundToPx(), rows.last().bottom.roundToPx())
            assertTrue(heights.max() - heights.min() <= 1)
            rows.zipWithNext().forEachIndexed { index, (previous, next) ->
                val divider = if (index + 1 in setOf(Periods.LUNCH_AFTER_NODE, Periods.EVENING_AFTER_NODE)) {
                    18.dp.roundToPx()
                } else 0
                assertEquals(divider, next.top.roundToPx() - previous.bottom.roundToPx())
            }
        }
    }

    @Test
    fun shortViewportKeepsTheConfiguredMinimumRowHeight() {
        val density = Density(2f)
        val rows = scheduleGridRows(12, 45.dp, 250.dp, density)

        assertTrue(rows.all { it.height == 45.dp })
        assertEquals(576.dp, rows.last().bottom)
    }
}
