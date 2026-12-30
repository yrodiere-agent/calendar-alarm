package io.github.yrodiere.calendaralarm

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class WatchInventoryTest {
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
