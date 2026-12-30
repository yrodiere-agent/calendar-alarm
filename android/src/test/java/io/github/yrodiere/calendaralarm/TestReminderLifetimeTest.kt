package io.github.yrodiere.calendaralarm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TestReminderLifetimeTest {
    @Test fun reconnectCannotReviveCountdown() = runBlocking {
        withTimeout(5000) {
            val changes = Channel<List<String>>(Channel.UNLIMITED)
            val reports = mutableListOf<String>()
            val started = CompletableDeferred<Unit>()
            val deadline = CompletableDeferred<Unit>()
            val rings = mutableListOf<String>()
            val attempt = async {
                TestReminder.runWhileConnected(changes.receiveAsFlow(), reports::add) {
                    started.complete(Unit)
                    deadline.await()
                    rings.add(it)
                }
            }
            changes.send(listOf("watch"))
            started.await()
            changes.send(emptyList())
            changes.send(listOf("watch"))
            attempt.await()
            deadline.complete(Unit)
            assertEquals("Test reminder expired", reports.last())
            assertEquals(emptyList<String>(), rings)
            val retry = Channel<List<String>>(Channel.UNLIMITED)
            retry.send(listOf("watch"))
            TestReminder.runWhileConnected(retry.receiveAsFlow(), reports::add) { rings.add(it) }
            assertEquals(listOf("watch"), rings)
        }
    }
}
