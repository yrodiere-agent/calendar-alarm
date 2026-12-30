package io.github.yrodiere.eventalarm

import java.time.Duration

internal object ReminderWindow {
    private val lookahead = Duration.ofDays(1)

    fun deadlines(triggers: List<Long>, now: Long, cutoff: Long, firing: Long = 0): List<Long> {
        val eligible = triggers.filter { it in cutoff..(now + lookahead.seconds) || (it == firing && firing in 1..now) }
        val overdue = eligible.filter { it <= now }.maxOrNull()
        return (listOfNotNull(overdue) + eligible.filter { it > now }).distinct().sorted()
    }
}
