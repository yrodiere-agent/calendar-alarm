package io.github.yrodiere.calendaralarm

import android.content.Context
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.common.model.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger

internal class WatchLink(private val context: Context, private val targets: List<WatchIdentifier>? = null) : AutoCloseable {
    private val sender = DefaultPebbleSender(context)
    private val picker = DefaultPebbleAndroidAppPicker.getInstance(context).apply { enableAutoSelect = false }

    var installation: Long? = null
        private set
    private val candidate = ThreadLocalRandom.current().nextLong(1, 0x100000000L)

    var releaseVersion: String? = null
        private set

    var supportsAgenda = false
        private set

    var cacheCapacity = 24
        private set

    companion object {
        private data class Reply(val watch: String, val capacity: Int?, val installation: Long?, val revision: Long?, val agenda: Boolean, val releaseVersion: String?)
        val APP: UUID = UUID.fromString("e2ca6b4e-92b1-4216-b1e1-2f264c1ed97f")
        private const val PHONE = "coredevices.coreapp"
        private val transmissionTimeout = 12.seconds
        private val acknowledgementTimeout = 4.seconds
        private val selectionTimeout = 5.seconds
        private val launchPollInterval = 500.milliseconds
        private const val LAUNCH_ATTEMPTS = 8
        private val sequence = AtomicInteger(ThreadLocalRandom.current().nextInt(1, Int.MAX_VALUE))
        private val pending = ConcurrentHashMap<Int, Channel<Reply>>()

        fun applied(request: Int, watch: String, capacity: Int?, installation: Long?, revision: Long?, agenda: Boolean = false, releaseVersion: String? = null) {
            pending[request]?.trySend(Reply(watch, capacity, installation, revision, agenda, releaseVersion))
        }

        fun number(value: Long) = PebbleDictionaryItem.UInt32(value.toUInt())

        fun reminder(row: JSONObject, cancel: Boolean): Map<Int, PebbleDictionaryItem> = buildMap {
            put(WatchProtocol.OCCURRENCE, number(row.getLong("id")))
            put(WatchProtocol.DEADLINE, number(row.getLong("due")))
            if (cancel) put(WatchProtocol.CANCEL, number(1))
            else {
                put(WatchProtocol.EVENT_START, number(row.getLong("start")))
                if (row.has("color")) put(WatchProtocol.COLOR, number(row.getLong("color")))
                if (row.has("end")) put(WatchProtocol.EVENT_END, number(row.getLong("end")))
                if (row.getBoolean("allDay")) put(WatchProtocol.ALL_DAY, number(1))
                put(WatchProtocol.TITLE, PebbleDictionaryItem.Text(row.getString("title")))
            }
        }
    }

    suspend fun exchange(fields: Map<Int, PebbleDictionaryItem>): Boolean {
        val request = sequence.updateAndGet { if (it == Int.MAX_VALUE) 1 else it + 1 }
        val packet = fields.mapKeys { it.key.toUInt() } + mapOf(
            WatchProtocol.VERSION.toUInt() to number(WatchProtocol.CURRENT_VERSION),
            WatchProtocol.REQUEST.toUInt() to number(request.toLong())
        )
        val replies = Channel<Reply>(Channel.UNLIMITED)
        pending[request] = replies
        try {
            val results = withTimeout(transmissionTimeout) { sender.sendDataToPebble(APP, packet, targets) }
            check(!results.isNullOrEmpty()) { "Waiting for the paired Pebble" }
            val outstanding = mutableSetOf<String>()
            for ((watch, result) in results) {
                when (result) {
                    TransmissionResult.FailedDifferentAppOpen -> return false
                    TransmissionResult.FailedNoPermissions -> error("Allow the Calendar Alarm companion in the Pebble app")
                    TransmissionResult.Success -> outstanding.add(watch.value)
                    else -> error("PebbleKit 2 delivery failed: $result")
                }
            }
            var capacity = 24
            withTimeout(acknowledgementTimeout) {
                while (outstanding.isNotEmpty()) {
                    val reply = replies.receive()
                    if (!outstanding.remove(reply.watch)) continue
                    check(installation == null || installation == reply.installation) { "Watch installation changed during sync" }
                    releaseVersion = reply.releaseVersion
                    supportsAgenda = reply.agenda
                    installation = reply.installation
                    val inventory = WatchInventory(context, reply.watch)
                    inventory.identify(installation)
                    inventory.reconcileRevision(reply.revision)
                    if (reply.capacity != null) capacity = minOf(capacity, reply.capacity.coerceAtLeast(0))
                }
            }
            cacheCapacity = capacity
            return true
        } finally {
            pending.remove(request)
            replies.close()
        }
    }

    // SyncJob serializes calls on its interruptible background executor.
    fun open(allowLaunch: Boolean): Boolean = runBlocking { openSession(allowLaunch) }

    suspend fun openSession(allowLaunch: Boolean): Boolean {
        check(PHONE in picker.getAllEligibleApps()) { "Install the Pebble mobile app" }
        withTimeout(selectionTimeout) { picker.selectApp(PHONE) }
        if (exchange(mapOf(WatchProtocol.INSTALLATION to number(candidate)))) return true
        if (!allowLaunch) return false
        withTimeout(transmissionTimeout) { sender.startAppOnTheWatch(APP, targets) }
        repeat(LAUNCH_ATTEMPTS) {
            delay(launchPollInterval)
            if (exchange(mapOf(WatchProtocol.INSTALLATION to number(candidate)))) return true
        }
        error("Waiting for Calendar Alarm to open on the watch")
    }

    fun apply(fields: Map<Int, PebbleDictionaryItem>) = runBlocking {
        check(exchange(fields)) { "Calendar Alarm closed during sync" }
    }

    override fun close() = sender.close()
}
