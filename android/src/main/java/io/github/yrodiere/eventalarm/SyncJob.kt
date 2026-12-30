package io.github.yrodiere.eventalarm

import android.Manifest
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.util.Log
import io.rebble.pebblekit2.PebbleKitProviderContract
import io.rebble.pebblekit2.common.model.WatchIdentifier
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.Future

class SyncJob : JobService() {
    companion object {
        private const val CHANGES = 1
        private const val OFFLINE_LIMIT = 24
        private const val PERIODIC = 2
        private const val NOW = 3
        private const val DUE = 5
        private val executor = Executors.newSingleThreadExecutor()

        private val Context.scheduler get() = requireNotNull(getSystemService(JobScheduler::class.java))
        private fun job(c: Context, id: Int) = JobInfo.Builder(id, ComponentName(c, SyncJob::class.java))

        private val connectedWatches = PebbleKitProviderContract.ConnectedWatch.getContentUri("coredevices.coreapp")

        private fun observe(c: Context) {
            val trigger = JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
            c.scheduler.schedule(job(c, CHANGES).addTriggerContentUri(trigger)
                .addTriggerContentUri(JobInfo.TriggerContentUri(connectedWatches, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(Duration.ofSeconds(1).toMillis())
                .setTriggerContentMaxDelay(Duration.ofSeconds(3).toMillis()).build())
        }

        fun enable(c: Context) {
            if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
            if (c.scheduler.getPendingJob(CHANGES)?.triggerContentUris?.none { it.uri == connectedWatches } != false) observe(c)
            if (c.scheduler.getPendingJob(PERIODIC) == null)
                c.scheduler.schedule(job(c, PERIODIC).setPeriodic(Duration.ofMinutes(15).toMillis()).setPersisted(true).build())
            request(c)
        }

        fun request(c: Context, resend: Boolean = false) {
            val extras = PersistableBundle().apply { putBoolean("resend", resend) }
            c.scheduler.schedule(job(c, NOW).setExtras(extras).setOverrideDeadline(0).build())
        }

        fun deadline(c: Context, at: Long) {
            val signal = JobWorkItem(Intent().putExtra(DeadlineReceiver.DEADLINE, at))
            if (c.scheduler.enqueue(job(c, DUE).setExpedited(true).build(), signal) != JobScheduler.RESULT_SUCCESS)
                c.scheduler.enqueue(job(c, DUE).setOverrideDeadline(0).build(), signal)
        }
    }

    private val running = mutableMapOf<JobParameters, Future<*>>()

    private fun status(message: String?, key: String = "message") {
        getSharedPreferences("status", 0).edit().putString(key, message).apply()
    }

    override fun onStartJob(params: JobParameters): Boolean {
        running[params] = executor.submit {
            var retry = false
            try {
                if (params.triggeredContentUris?.any { it.authority == connectedWatches.authority } == true)
                    getSharedPreferences("status", 0).edit().remove("verifiedWatch").apply()
                if (params.jobId == DUE) {
                    var signal = params.dequeueWork()
                    while (signal != null) {
                        val firing = if (signal.deliveryCount == 1) signal.intent.getLongExtra(DeadlineReceiver.DEADLINE, 0) else 0
                        synchronize(false, firing)
                        params.completeWork(signal)
                        signal = params.dequeueWork()
                    }
                } else synchronize(params.extras.getBoolean("resend"))
            } catch (stopped: InterruptedException) {
                Thread.currentThread().interrupt()
                return@submit
            } catch (failure: Exception) {
                retry = true
                status(failure.message)
                Log.w("EventAlarm", "Sync pending", failure)
            }
            Handler(Looper.getMainLooper()).post {
                if (running.remove(params) == null) return@post
                if (params.jobId == CHANGES) {
                    observe(this)
                    if (retry) request(this)
                }
                jobFinished(params, retry && params.jobId in setOf(NOW, DUE))
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params)?.cancel(true)
        return true
    }

    private fun SharedPreferences.Editor.store() {
        check(commit()) { "Could not save sync progress" }
    }

    private fun synchronize(resend: Boolean, firing: Long = 0) {
        val now = Instant.now().epochSecond
        val desired = if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED)
            CalendarReader(this).read(now, firing, now + Duration.ofDays(31).seconds) else emptyMap()
        val delivered = getSharedPreferences("delivered", 0)
        // Keep ring history even if filters change or a zero catch-up window stops
        // returning the row between the exact alarm and a second provider signal.
        val historyCutoff = now - Duration.ofDays(7).seconds
        val expired = delivered.all.keys.filter { it.substringAfterLast(':').toLong() < historyCutoff }
        if (expired.isNotEmpty()) delivered.edit().apply { expired.forEach { remove(it) } }.store()
        val byDeadline = desired.entries.sortedBy { it.key.substringAfter(':').toLong() }
        val (elapsed, upcoming) = byDeadline.partition { it.key.substringAfter(':').toLong() <= now }
        DeadlineReceiver.schedule(this, upcoming.firstOrNull()?.key?.substringAfter(':')?.toLong())
        val state = getSharedPreferences("status", 0)
        val snapshot = JSONArray()
        upcoming.take(20).forEach { snapshot.put(JSONObject(it.value)) }
        state.edit().putString("upcoming", snapshot.toString()).apply()
        val watchId = contentResolver.query(connectedWatches, arrayOf(PebbleKitProviderContract.ConnectedWatch.ID),
            null, null, null)?.use { if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(PebbleKitProviderContract.ConnectedWatch.ID)) else null }
        state.edit().apply {
            if (watchId == null || state.getString("currentWatch", null) != watchId) remove("verifiedWatch")
            if (watchId != null) putString("currentWatch", watchId)
        }.apply()
        if (watchId == null) {
            status("Watch disconnected")
            return
        }
        val inventory = WatchInventory(this, watchId)
        val known = inventory.records
        val legacy = getSharedPreferences("watch", 0)

        fun canLaunch(key: String) = DeliveryOrder.canLaunch(
            cached = (known.getString(key, null) ?: legacy.getString(key, null))?.startsWith("{") == true,
            live = key.substringAfter(':').toLong() == firing,
            attempted = delivered.contains("attempt:$key")
        )
        val settings = getSharedPreferences("settings", 0)
        val snooze = AlarmInterval.SNOOZE.secondsIn(settings).toLong()
        val timeout = AlarmInterval.AUTO_SNOOZE_TIMEOUT.secondsIn(settings).toLong()
        val catchup = AlarmInterval.CATCHUP.secondsIn(settings).toLong()
        val intervals = "$snooze:$timeout:$catchup"
        val cache = upcoming.takeWhile { it.key.substringAfter(':').toLong() <= now + Duration.ofDays(1).seconds }.take(OFFLINE_LIMIT)
        val retained = (elapsed + cache).map { it.key }.toSet()
        status("${desired.size} calendar reminders · connecting to watch")
        WatchLink(this, listOf(WatchIdentifier(watchId))).use { link ->
            val launchable = elapsed.filter { !delivered.contains(it.key) && canLaunch(it.key) }
            if (!link.open(allowLaunch = launchable.isNotEmpty())) {
                status("${desired.size} calendar reminders · waiting for next alarm to refresh watch")
                return
            }
            inventory.identify(link.installation)
            state.edit().putString("verifiedWatch", watchId.takeIf { link.installation != null }).apply()
            val previousConfig = known.getString("config", "").orEmpty()
            val obsolete = (known.all.keys + legacy.all.keys) - "installation" - "config" - retained
            val due = elapsed.filter { !delivered.contains(it.key) && canLaunch(it.key) }
            fun cancel(key: String) {
                val (id, deadline) = key.split(':')
                val row = JSONObject().put("id", id.toLong()).put("due", deadline.toLong())
                known.edit().putString(key, "cancel-pending").store()
                link.apply(WatchLink.reminder(row, true))
                known.edit().remove(key).store()
            }
            DeliveryOrder.send(resend || link.installation == null || intervals != previousConfig, obsolete, due,
                configure = {
                    link.apply(mapOf(WatchProtocol.SNOOZE_SECONDS to WatchLink.number(snooze), WatchProtocol.TIMEOUT_SECONDS to WatchLink.number(timeout), WatchProtocol.CATCHUP_SECONDS to WatchLink.number(catchup)))
                    known.edit().putString("config", intervals).store()
                },
                cancel = ::cancel,
                ring = { (key, row) ->
                    if (known.getString(key, "")?.startsWith("{") == true)
                        delivered.edit().putBoolean("attempt:$key", true).store()
                    if (!known.contains(key)) known.edit().putString(key, "ring-pending").store()
                    link.apply(WatchLink.reminder(JSONObject(row), false) + (WatchProtocol.RING_NOW to WatchLink.number(1)))
                    known.edit().putString(key, row).store()
                    delivered.edit().putBoolean(key, true).store()
                })
            val admitted = cache.take(link.cacheCapacity)
            for ((key, _) in cache.drop(admitted.size)) {
                if (known.contains(key)) cancel(key)
            }
            for ((key, row) in admitted) {
                if (!resend && link.installation != null && row == known.getString(key, "")) continue
                // Keep the identity even if the watch applies the update and the reply is lost.
                known.edit().putString(key, "pending:$row").store()
                link.apply(WatchLink.reminder(JSONObject(row), false) + (WatchProtocol.OFFLINE_CACHE to WatchLink.number(1)))
                known.edit().putString(key, row).store()
            }
            legacy.edit().clear().store()
            link.apply(mapOf(WatchProtocol.FINISH to WatchLink.number(1)))
            status("${admitted.size} upcoming reminders · watch confirmed")
        }
    }
}
