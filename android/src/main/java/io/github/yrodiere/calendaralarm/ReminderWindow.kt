package io.github.yrodiere.calendaralarm

import java.time.Duration

internal object ReminderWindow {
    private val lookahead = Duration.ofDays(1)

    fun deadlines(triggers: List<Long>, now: Long, cutoff: Long, firing: Long = 0, horizon: Long = now + lookahead.seconds): List<Long> {
        val latest = triggers.filter { it <= now }.maxOrNull()
        val overdue = latest?.takeIf { it >= cutoff || (it == firing && firing > 0) }
        val upcoming = triggers.filter { it > now && it <= horizon }
        return (listOfNotNull(overdue) + upcoming).distinct().sorted()
    }
}
