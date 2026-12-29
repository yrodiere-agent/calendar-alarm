package io.github.yrodiere.eventalarm

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReminderWindowTest {
    @Test fun keepsLatestMissedReminderAndDistinctUpcomingDeadlines() {
        val times = listOf(70L, 80L, 90L, 100L, 101L, 101L, 86500L, 86501L)
        assertEquals(listOf(100L, 101L, 86500L), ReminderWindow.deadlines(times, 100, 80))
        assertEquals(listOf(80L), ReminderWindow.deadlines(listOf(79L, 80L), 100, 80))
        assertEquals(emptyList<Long>(), ReminderWindow.deadlines(times, 99000, 98990))
    }
}
