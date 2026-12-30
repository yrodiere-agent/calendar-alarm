package io.github.yrodiere.calendaralarm

import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReminderWindowTest {
    private val now = Instant.parse("2026-07-01T10:00:00Z").epochSecond
    private val cutoff = now - Duration.ofHours(12).seconds
    private val horizon = now + Duration.ofDays(1).seconds

    @Test fun keepsLatestDueReminderAndDistinctUpcomingDeadlines() {
        val upcoming = now + Duration.ofMinutes(15).seconds
        val triggers = listOf(cutoff, now - 1, now, upcoming, upcoming, horizon, horizon + 1)
        assertEquals(listOf(now, upcoming, horizon), ReminderWindow.deadlines(triggers, now, cutoff))
    }

    @Test fun includesExactCatchupBoundary() {
        assertEquals(listOf(cutoff), ReminderWindow.deadlines(listOf(cutoff - 1, cutoff), now, cutoff))
    }

    @Test fun delayedSignalCannotReviveAnOlderReminder() {
        assertEquals(emptyList<Long>(), ReminderWindow.deadlines(listOf(now - 2, now - 1), now, now, now - 2))
    }

    @Test fun excludesRemindersOutsideWindow() {
        assertEquals(emptyList<Long>(), ReminderWindow.deadlines(listOf(cutoff - 1, horizon + 1), now, cutoff))
    }
}
