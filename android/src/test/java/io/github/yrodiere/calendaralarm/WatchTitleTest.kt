package io.github.yrodiere.calendaralarm

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WatchTitleTest {
    @Test fun neverSplitsUtf8AtTheWatchBufferBoundary() {
        val exact = "a".repeat(59) + "📅"
        assertEquals(exact, WatchProtocol.title(exact + "!"))
        val prefix = "a".repeat(60)
        assertEquals(prefix, WatchProtocol.title(prefix + "📅"))
        assertEquals("Calendar event", WatchProtocol.title(null))
    }
}
