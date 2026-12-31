package io.github.yrodiere.calendaralarm

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class WatchInventoryTest {
    @Test fun onlyConfirmedFutureCorrectionsCanLaunchIncludingRetries() {
        val key = "42:200"
        val original = """{"title":"original"}"""
        val edited = """{"title":"edited"}"""
        fun launches(receipt: String?, desired: String?, now: Long = 100): Boolean {
            val saved = receipt?.let { mapOf(key to it) } ?: emptyMap()
            val calendar = desired?.let { mapOf(key to it) } ?: emptyMap()
            return WatchInventory.needsForegroundSync(saved, calendar, now)
        }
        assertEquals(false, launches(null, edited))
        assertEquals(false, launches(original, original))
        assertEquals(false, launches("pending:$original", edited))
        assertEquals(false, launches("cancel-pending", null))
        assertEquals(false, launches(original, null, now = 200))
        assertEquals(true, launches(original, edited))
        assertEquals(true, launches(original, null))
        assertEquals(true, launches(WatchInventory.pendingWrite(original, edited, edited), edited))
        assertEquals(true, launches(WatchInventory.pendingWrite(original, null, null), null))
        assertEquals(false, launches(edited, edited))
    }

    @Test fun evictionInvalidatesConfirmedRowsUntilTheirNextAcknowledgement() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val watch = UUID.randomUUID().toString()
        val inventory = WatchInventory(context, watch)
        val key = "77:200"
        val row = """{"title":"Upcoming"}"""
        try {
            inventory.identify(1)
            inventory.records.edit().putString(key, row).putString("config", "settings").commit()
            inventory.reconcileRevision(1)
            assertEquals("Awaiting confirmation", WatchInventory.delivery(inventory.records, key, row, true))
            assertEquals("settings", inventory.records.getString("config", null))
            assertEquals(false, WatchInventory.needsForegroundSync(inventory.records.all, mapOf(key to row), 100))
            assertEquals(true, WatchInventory.needsForegroundSync(inventory.records.all, emptyMap(), 100))
            inventory.records.edit().putString(key, row).commit()
            inventory.reconcileRevision(1)
            assertEquals("Sent to watch", WatchInventory.delivery(inventory.records, key, row, true))
        } finally {
            context.deleteSharedPreferences("watch.$watch")
        }
    }

    @Test fun reconnectReplacementResetAndEdits() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val watches = List(2) { UUID.randomUUID().toString() }
        val first = WatchInventory(context, watches[0])
        val second = WatchInventory(context, watches[1])
        fun label(inventory: WatchInventory, version: String = "row", verified: Boolean = true) =
            WatchInventory.delivery(inventory.records, "42:100", version, verified)
        try {
            first.identify(1)
            first.records.edit().putString("42:100", "pending:row").commit()
            assertEquals("Awaiting confirmation", label(first))
            assertEquals("Not sent", label(first, "edit"))
            first.records.edit().putString("42:100", "row").commit()
            WatchInventory(context, watches[0]).identify(1)
            assertEquals("Sent to watch", label(first))
            assertEquals("Awaiting confirmation", label(first, verified = false))
            second.identify(1)
            assertEquals("Not sent", label(second))
            first.identify(2)
            assertEquals("Not sent", label(first))
        } finally {
            watches.forEach { context.deleteSharedPreferences("watch.$it") }
        }
    }
}
