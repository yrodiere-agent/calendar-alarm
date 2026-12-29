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
        private const val TEST = 4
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

        fun testReminder(c: Context) {
            if (c.scheduler.getPendingJob(TEST) != null) return
            val result = c.scheduler.schedule(job(c, TEST).setOverrideDeadline(0).build())
            val message = if (result == JobScheduler.RESULT_SUCCESS) "Sending test reminder…" else "Could not start the test"
            c.getSharedPreferences("status", 0).edit().putString("testResult", message).apply()
        }
    }

    private val running = mutableMapOf<JobParameters, Future<*>>()

    private fun status(message: String?, key: String = "message") {
        getSharedPreferences("status", 0).edit().putString(key, message).apply()
    }

    private fun sendTestReminder() {
        WatchLink(this).use { link ->
            link.open()
            val due = Instant.now().plusSeconds(5).epochSecond
            val row = JSONObject().put("id", 0xffffffffL).put("due", due)
                .put("start", due).put("title", "Test reminder").put("allDay", false)
            link.apply(WatchLink.reminder(row, false))
            status("Watch confirmed the test reminder", "testResult")
            link.apply(mapOf(WatchProtocol.FINISH to WatchLink.number(1)))
        }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        running[params] = executor.submit {
            var retry = false
            try {
                if (params.jobId == TEST) sendTestReminder() else synchronize(params.extras.getBoolean("resend"))
            } catch (stopped: InterruptedException) {
                Thread.currentThread().interrupt()
                return@submit
            } catch (failure: Exception) {
                if (params.jobId == TEST) {
                    status("Test incomplete" + failure.message?.let { " — $it" }.orEmpty(), "testResult")
                } else {
                    retry = true
                    status(failure.message)
                }
                Log.w("EventAlarm", "Sync pending", failure)
            }
            Handler(Looper.getMainLooper()).post {
                if (running.remove(params) == null) return@post
                if (params.jobId == CHANGES) {
                    observe(this)
                    if (retry) request(this)
                }
                jobFinished(params, retry && params.jobId == NOW)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params)?.cancel(true)
        if (params.jobId == TEST) status("Test interrupted", "testResult")
        return params.jobId != TEST
    }

    private fun SharedPreferences.Editor.store() {
        check(commit()) { "Could not save sync progress" }
    }

    private fun synchronize(resend: Boolean) {
        val desired = CalendarReader(this).read(Instant.now().epochSecond)
        val known = getSharedPreferences("watch", 0)
        val settings = getSharedPreferences("settings", 0)
        val snooze = AlarmInterval.SNOOZE.secondsIn(settings).toLong()
        val timeout = AlarmInterval.AUTO_SNOOZE_TIMEOUT.secondsIn(settings).toLong()
        val catchup = AlarmInterval.CATCHUP.secondsIn(settings).toLong()
        val intervals = "$snooze:$timeout:$catchup"
        val previousConfig = known.getString("config", "").orEmpty()
        val obsolete = known.all.keys - "config" - desired.keys
        val changed = obsolete.isNotEmpty() || desired.any { (key, row) -> row != known.getString(key, "") }
        if (!resend && !changed && (intervals == previousConfig || (desired.isEmpty() && previousConfig.isEmpty()))) {
            status("${desired.size} calendar reminders · schedule current")
            return
        }
        status("${desired.size} calendar reminders · connecting to watch")
        WatchLink(this).use { link ->
            link.open()
            if (resend || intervals != previousConfig) {
                link.apply(mapOf(WatchProtocol.SNOOZE_SECONDS to WatchLink.number(snooze), WatchProtocol.TIMEOUT_SECONDS to WatchLink.number(timeout), WatchProtocol.CATCHUP_SECONDS to WatchLink.number(catchup)))
                known.edit().putString("config", intervals).store()
            }
            for (key in obsolete) {
                val (id, due) = key.split(':')
                val row = JSONObject().put("id", id.toLong()).put("due", due.toLong())
                link.apply(WatchLink.reminder(row, true))
                known.edit().remove(key).store()
            }
            for ((key, row) in desired) {
                if (!resend && row == known.getString(key, "")) continue
                // Keep the identity even if the watch applies the update and the reply is lost.
                known.edit().putString(key, "pending").store()
                link.apply(WatchLink.reminder(JSONObject(row), false))
                known.edit().putString(key, row).store()
            }
            link.apply(mapOf(WatchProtocol.FINISH to WatchLink.number(1)))
            status("${desired.size} calendar reminders · watch confirmed")
        }
    }
}
