package io.github.yrodiere.calendaralarm

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class AgendaEvent(val id: Long, val start: Long, val title: String, val reminders: List<Long>)

internal object Agenda {
    const val BYTES = 1900
    const val DAY = 86400L

    // Version, occurrence count, then id/start/first deadline/title (NUL-terminated).
    // Later deadlines are five-byte (occurrence index, deadline) pairs.
    fun encode(events: Collection<AgendaEvent>, now: Long): ByteArray {
        val out = ByteBuffer.allocate(BYTES).order(ByteOrder.LITTLE_ENDIAN)
        out.put(2).put(0)
        val ranked = events.filter { it.start > now }.sortedWith(compareBy(
            { it.start > now + DAY },
            { if (it.start <= now + DAY) it.reminders.first() else it.start },
            { it.id }
        ))
        val extra = mutableListOf<Pair<Int, Long>>()
        var count = 0
        for (event in ranked) {
            val title = event.title.toByteArray(Charsets.UTF_8)
            val later = event.reminders.drop(1)
            // Reserve room for the first five occurrences' reminder chains before
            // filling spare bytes with later candidates.
            val reserved = extra.size * 5
            if (out.remaining() - reserved < 13 + title.size) break
            out.putInt(event.id.toInt()).putInt(event.start.toInt()).putInt(event.reminders.first().toInt())
            out.put(title).put(0)
            val spare = out.remaining() - reserved
            // Five maximum-size base records always fit, even on a provider with
            // an unusually large number of reminder rules on one event.
            val reserveBases = (4 - count).coerceAtLeast(0) * (13 + WatchProtocol.TITLE_BYTES)
            val slots = ((spare - reserveBases).coerceAtLeast(0)) / 5
            later.take(slots).forEach { extra.add(count to it) }
            count++
        }
        out.put(1, count.toByte())
        for ((index, deadline) in extra) out.put(index.toByte()).putInt(deadline.toInt())
        return out.array().copyOf(out.position())
    }
}
