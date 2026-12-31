package io.github.yrodiere.calendaralarm

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DeliveryOrderTest {
    @Test fun earlierInsertionOpensSyncOnlyUntilConfirmed() {
        val existing = "7:500"
        val row = """{"title":"Review"}"""
        val saved = mapOf(existing to row, "1:90" to row)
        fun needsSync(key: String, records: Map<String, String> = saved): Boolean {
            val desired = mapOf(existing to row, key to row)
            return WatchInventory.needsForegroundSync(records, desired, 100)
        }
        assertTrue(needsSync("8:300"))
        assertTrue(needsSync("8:300", saved + ("8:300" to "pending:$row")))
        assertFalse(needsSync("8:300", saved + ("8:300" to row)))
        assertFalse(needsSync("8:600"))
        assertFalse(needsSync("8:500"))
    }

    @Test fun fullWatchReclaimsSlotAndAppliesSettingsBeforeItRings() {
        val slots = (1..24).map(Int::toString).toMutableSet()
        var timeout = 30
        var cutoff = 60
        val calls = mutableListOf<String>()
        DeliveryOrder.send(true, setOf("24"), listOf("25"),
            configure = { timeout = 5; cutoff = 120; calls.add("configure") },
            cancel = { slots.remove(it); calls.add("cancel") },
            ring = {
                assertTrue(slots.size < 24)
                assertTrue(90 <= cutoff)
                assertEquals(5, timeout)
                slots.add(it)
                calls.add("ring")
            })
        assertEquals(listOf("configure", "cancel", "ring"), calls)
        assertTrue("25" in slots)
    }

    @Test fun cachedDeadlineCanRetryItsExactSignalButCannotLaunchFromRoutineSync() {
        assertTrue(DeliveryOrder.canLaunch(cached = true, live = true))
        assertFalse(DeliveryOrder.canLaunch(cached = true, live = false))
        assertTrue(DeliveryOrder.canLaunch(cached = false, live = false))
    }

    @Test fun timelySignalSurvivesDispatchLatencyButStillRevalidatesTheDeadline() {
        val firing = 100L
        val now = 102L
        assertEquals(listOf(firing), ReminderWindow.deadlines(listOf(99L, firing), now, now, firing))
        assertEquals(emptyList<Long>(), ReminderWindow.deadlines(emptyList(), now, now, firing))
        assertEquals(listOf(110L), ReminderWindow.deadlines(listOf(110L), now, now, firing))
        assertEquals(emptyList<Long>(), ReminderWindow.deadlines(listOf(firing), now, now))
    }
}
