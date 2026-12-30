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
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.Future

class SyncJob : JobService() {
    companion object {
        private const val CHANGES = 1
        private const val PERIODIC = 2
        private const val NOW = 3
        private const val DUE = 5
        private val executor = Executors.newSingleThreadExecutor()

        private val Context.scheduler get() = requireNotNull(getSystemService(JobScheduler::class.java))
        private fun job(c: Context, id: Int) = JobInfo.Builder(id, ComponentName(c, SyncJob::class.java))

        private fun observe(c: Context) {
            val trigger = JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
            c.scheduler.schedule(job(c, CHANGES).addTriggerContentUri(trigger)
                .setTriggerContentUpdateDelay(Duration.ofSeconds(1).toMillis())
                .setTriggerContentMaxDelay(Duration.ofSeconds(3).toMillis()).build())
        }

        fun enable(c: Context) {
            if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return
            if (c.scheduler.getPendingJob(CHANGES) == null) observe(c)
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

        fun testReminder(c: Context) {
            val status = c.getSharedPreferences("status", 0)
            val deadline = Instant.now().plusSeconds(5).epochSecond
            status.edit().putLong("testDeadline", deadline).putString("testResult", "Test reminder set for five seconds from now").apply()
            DeadlineReceiver.schedule(c, deadline, test = true)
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
                if (getSharedPreferences("status", 0).contains("testDeadline"))
                    status("Test reminder waiting for watch confirmation", "testResult")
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
            CalendarReader(this).read(now, firing).toMutableMap() else mutableMapOf()
        val progress = getSharedPreferences("status", 0)
        val testDue = progress.getLong("testDeadline", 0)
        val testKey = "4294967295:$testDue"
        if (testDue in 1..now) {
            desired[testKey] = JSONObject().put("id", 0xffffffffL).put("due", testDue)
                .put("start", testDue).put("title", "Test reminder").put("allDay", false).toString()
        }
        val delivered = getSharedPreferences("delivered", 0)
        // Keep ring history even if filters change or a zero catch-up window stops
        // returning the row between the exact alarm and a second provider signal.
        val historyCutoff = now - Duration.ofDays(7).seconds
        val expired = delivered.all.keys.filter { it.substringAfterLast(':').toLong() < historyCutoff }
        if (expired.isNotEmpty()) delivered.edit().apply { expired.forEach { remove(it) } }.store()
        val byDeadline = desired.entries.sortedBy { it.key.substringAfter(':').toLong() }
        val (elapsed, upcoming) = byDeadline.partition { it.key.substringAfter(':').toLong() <= now }
        val known = getSharedPreferences("watch", 0)
        val due = elapsed.filterNot { delivered.contains(it.key) }
        fun canLaunch(key: String) = DeliveryOrder.canLaunch(
            cached = known.contains(key) && known.getString(key, "") != "ring-pending",
            live = key.substringAfter(':').toLong() == firing,
            attempted = delivered.contains("attempt:$key")
        )
        DeadlineReceiver.schedule(this, upcoming.firstOrNull()?.key?.substringAfter(':')?.toLong())
        val settings = getSharedPreferences("settings", 0)
        val snooze = AlarmInterval.SNOOZE.secondsIn(settings).toLong()
        val timeout = AlarmInterval.AUTO_SNOOZE_TIMEOUT.secondsIn(settings).toLong()
        val catchup = AlarmInterval.CATCHUP.secondsIn(settings).toLong()
        val intervals = "$snooze:$timeout:$catchup"
        val previousConfig = known.getString("config", "").orEmpty()
        val obsolete = known.all.keys - "config" - desired.keys
        val changed = obsolete.isNotEmpty() || desired.any { (key, row) -> row != known.getString(key, "") }
        if (due.isEmpty() && !resend && !changed && (intervals == previousConfig || (desired.isEmpty() && previousConfig.isEmpty()))) {
            status("${desired.size} calendar reminders · schedule current")
            return
        }
        status("${desired.size} calendar reminders · connecting to watch")
        WatchLink(this).use { link ->
            val allowLaunch = due.any { canLaunch(it.key) }
            for ((key, _) in due) {
                if (known.contains(key) && canLaunch(key))
                    delivered.edit().putBoolean("attempt:$key", true).store()
            }
            if (!link.open(allowLaunch = allowLaunch)) {
                status("${desired.size} calendar reminders · waiting for next alarm to refresh watch")
                return
            }
            DeliveryOrder.send(resend || intervals != previousConfig, obsolete, due,
                configure = {
                    link.apply(mapOf(WatchProtocol.SNOOZE_SECONDS to WatchLink.number(snooze), WatchProtocol.TIMEOUT_SECONDS to WatchLink.number(timeout), WatchProtocol.CATCHUP_SECONDS to WatchLink.number(catchup)))
                    known.edit().putString("config", intervals).store()
                },
                cancel = { key ->
                    val (id, due) = key.split(':')
                    val row = JSONObject().put("id", id.toLong()).put("due", due.toLong())
                    link.apply(WatchLink.reminder(row, true))
                    known.edit().remove(key).store()
                },
                ring = { (key, row) ->
                    if (!known.contains(key)) known.edit().putString(key, "ring-pending").store()
                    link.apply(WatchLink.reminder(JSONObject(row), false) + (WatchProtocol.RING_NOW to WatchLink.number(1)))
                    known.edit().putString(key, row).store()
                    if (key == testKey && progress.getLong("testDeadline", 0) == testDue)
                        progress.edit().remove("testDeadline").putString("testResult", "Watch confirmed the test reminder").store()
                    delivered.edit().putBoolean(key, true).store()
                })
            for ((key, row) in upcoming) {
                if (!resend && row == known.getString(key, "")) continue
                // Keep the identity even if the watch applies the update and the reply is lost.
                known.edit().putString(key, "pending").store()
                link.apply(WatchLink.reminder(JSONObject(row), false) + (WatchProtocol.OFFLINE_CACHE to WatchLink.number(1)))
                known.edit().putString(key, row).store()
            }
            link.apply(mapOf(WatchProtocol.FINISH to WatchLink.number(1)))
            status("${desired.size} calendar reminders · watch confirmed")
        }
    }
}
