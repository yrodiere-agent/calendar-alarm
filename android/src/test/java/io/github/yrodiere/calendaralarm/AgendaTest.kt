package io.github.yrodiere.calendaralarm

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgendaTest {
    @Test fun packsEligibleOccurrencesBeforeDistantEventsWithEarlierReminders() {
        val events = listOf(
            AgendaEvent(1, 150, "A", listOf(110, 125)),
            AgendaEvent(2, 100 + Agenda.DAY + 1, "B", listOf(99)),
            AgendaEvent(3, 100 + Agenda.DAY, "C", listOf(98)),
            AgendaEvent(4, 100, "D", listOf(97))
        )
        val bytes = ByteBuffer.wrap(Agenda.encode(events, 100)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(2, bytes.get().toInt())
        assertEquals(3, bytes.get().toInt())
        for (index in listOf(2, 0, 1)) {
            val event = events[index]
            assertEquals(event.id.toInt(), bytes.int)
            assertEquals(event.start.toInt(), bytes.int)
            assertEquals(event.reminders.first().toInt(), bytes.int)
            assertEquals(event.title.single().code, bytes.get().toInt())
            assertEquals(0, bytes.get().toInt())
        }
        assertEquals(1, bytes.get().toInt())
        assertEquals(125, bytes.int)
        assertEquals(0, bytes.remaining())
    }

    @Test fun fiveDistinctOccurrencesFitEvenWhenOneHasHundredsOfReminders() {
        val events = (1L..200).map { id ->
            AgendaEvent(id, 5000, "x".repeat(WatchProtocol.TITLE_BYTES), (id..1000L).toList())
        }
        val bytes = Agenda.encode(events, 0)
        assertTrue(bytes.size <= Agenda.BYTES)
        assertTrue((bytes[1].toInt() and 255) >= 5)
    }
}
