package io.github.yrodiere.eventalarm

internal object ReminderWindow {
    @JvmStatic
    fun deadlines(triggers: List<Long>, now: Long, cutoff: Long): List<Long> {
        val eligible = triggers.filter { it in cutoff..(now + 86400) }
        val overdue = eligible.filter { it <= now }.maxOrNull()
        return (listOfNotNull(overdue) + eligible.filter { it > now }).distinct().sorted()
    }
}
