package io.github.yrodiere.eventalarm

import android.content.Context
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.common.model.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger

internal class WatchLink(context: Context) : AutoCloseable {
    private val sender = DefaultPebbleSender(context)
    private val picker = DefaultPebbleAndroidAppPicker.getInstance(context).apply { enableAutoSelect = false }

    companion object {
        @JvmField val APP: UUID = UUID.fromString("e2ca6b4e-92b1-4216-b1e1-2f264c1ed97f")
        private const val PHONE = "coredevices.coreapp"
        private val sequence = AtomicInteger(ThreadLocalRandom.current().nextInt(1, Int.MAX_VALUE))
        private val pending = ConcurrentHashMap<Int, Channel<String>>()

        fun applied(request: Int, watch: String) {
            pending[request]?.trySend(watch)
        }

        @JvmStatic fun number(value: Long) = PebbleDictionaryItem.UInt32(value.toUInt())

        @JvmStatic fun reminder(row: JSONObject, cancel: Boolean): Map<Int, PebbleDictionaryItem> = buildMap {
            put(1, number(row.getLong("id")))
            put(2, number(row.getLong("due")))
            if (cancel) put(4, number(1))
            else {
                put(8, number(row.getLong("start")))
                put(12, number(if (row.getBoolean("allDay")) 1 else 0))
                put(3, PebbleDictionaryItem.Text(row.getString("title")))
            }
        }
    }

    private suspend fun exchange(fields: Map<Int, PebbleDictionaryItem>): Boolean {
        val request = sequence.updateAndGet { if (it == Int.MAX_VALUE) 1 else it + 1 }
        val packet = fields.mapKeys { it.key.toUInt() } + mapOf(0u to number(1), 9u to number(request.toLong()))
        val replies = Channel<String>(Channel.UNLIMITED)
        pending[request] = replies
        try {
            val results = withTimeout(12000) { sender.sendDataToPebble(APP, packet) }
            check(!results.isNullOrEmpty()) { "Waiting for the paired Pebble" }
            val outstanding = mutableSetOf<String>()
            for ((watch, result) in results) {
                when (result) {
                    TransmissionResult.FailedDifferentAppOpen -> return false
                    TransmissionResult.FailedNoPermissions -> error("Allow the Event Alarm companion in the Pebble app")
                    TransmissionResult.Success -> outstanding.add(watch.value)
                    else -> error("PebbleKit 2 delivery failed: $result")
                }
            }
            withTimeout(4000) {
                while (outstanding.isNotEmpty()) outstanding.remove(replies.receive())
            }
            return true
        } finally {
            pending.remove(request)
            replies.close()
        }
    }

    // SyncJob serializes calls on its interruptible background executor.
    fun open() = runBlocking {
        check(PHONE in picker.getAllEligibleApps()) { "Install the Pebble mobile app" }
        withTimeout(5000) { picker.selectApp(PHONE) }
        if (exchange(emptyMap())) return@runBlocking
        withTimeout(12000) { sender.startAppOnTheWatch(APP) }
        repeat(8) {
            delay(500)
            if (exchange(emptyMap())) return@runBlocking
        }
        error("Waiting for Event Alarm to open on the watch")
    }

    fun apply(fields: Map<Int, PebbleDictionaryItem>) = runBlocking {
        check(exchange(fields)) { "Event Alarm closed during sync" }
    }

    override fun close() = sender.close()
}
