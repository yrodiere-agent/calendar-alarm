package io.github.yrodiere.calendaralarm

import android.content.Context
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker
import io.rebble.pebblekit2.client.DefaultPebbleInfoRetriever
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.select
import org.json.JSONObject
import java.time.Instant

internal object TestReminder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active: Job? = null

    fun start(context: Context) {
        active?.cancel()
        val status = context.getSharedPreferences("status", 0)
        fun report(message: String) = status.edit().putString("testResult", message).apply()
        active = scope.launch {
            try {
                withTimeout(30000) {
                    val picker = DefaultPebbleAndroidAppPicker.getInstance(context)
                    picker.enableAutoSelect = false
                    if ("coredevices.coreapp" !in picker.getAllEligibleApps()) {
                        report("Watch disconnected")
                        return@withTimeout
                    }
                    picker.selectApp("coredevices.coreapp")
                    val watches = DefaultPebbleInfoRetriever(context).getConnectedWatches().map { list -> list.map { it.id } }
                    runWhileConnected(watches, ::report) { watch ->
                        val due = Instant.now().plusSeconds(5).epochSecond
                        delay(5000)
                        WatchLink(context, listOf(watch)).use { link ->
                            link.openSession(true)
                            val config = alarmConfiguration(context.getSharedPreferences("settings", 0))
                            check(link.exchange(config.mapValues { WatchLink.number(it.value.toLong()) }))
                            val row = JSONObject().put("id", 0xffffffffL).put("due", due)
                                .put("start", due).put("title", "Test reminder").put("allDay", false)
                            check(link.exchange(WatchLink.reminder(row, false) +
                                (WatchProtocol.RING_NOW to WatchLink.number(1))))
                        }
                    }
                }
            } catch (failure: TimeoutCancellationException) {
                report("Test reminder expired")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                report("Test reminder unconfirmed")
            }
        }
    }

    internal suspend fun <T> runWhileConnected(watches: Flow<List<T>>, report: (String) -> Unit,
                                                deliver: suspend (T) -> Unit) = coroutineScope {
        val connections = watches.produceIn(this)
        try {
            val watch = connections.receive().firstOrNull()
            if (watch == null) {
                report("Watch disconnected")
                return@coroutineScope
            }
            report("Test reminder set for five seconds from now")
            val disconnected = async {
                while (watch in connections.receive()) { /* wait for this watch to leave */ }
            }
            val delivery = async { deliver(watch) }
            select<Unit> {
                disconnected.onAwait { delivery.cancel(); report("Test reminder expired") }
                delivery.onAwait { disconnected.cancel(); report("Watch confirmed the test reminder") }
            }
        } finally {
            connections.cancel()
        }
    }
}
