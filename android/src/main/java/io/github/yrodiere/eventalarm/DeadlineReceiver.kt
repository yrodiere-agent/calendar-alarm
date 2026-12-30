package io.github.yrodiere.eventalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CalendarAlertReceiver : DeadlineReceiver()

open class DeadlineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val at = intent.getLongExtra(DEADLINE, 0).takeIf { it > 0 }
            ?: intent.data?.lastPathSegment?.toLongOrNull()?.div(1000)
        SyncJob.deadline(context, at ?: 0)
    }

    companion object {
        const val DEADLINE = "deadlineSeconds"

        fun schedule(context: Context, deadline: Long?, test: Boolean = false) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val operation = PendingIntent.getBroadcast(context, if (test) 1 else 0, Intent(context, DeadlineReceiver::class.java).putExtra(DEADLINE, deadline ?: 0L),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            if (deadline == null) {
                alarms.cancel(operation)
            } else {
                val settings = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE)
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(deadline * 1000, settings), operation)
            }
        }
    }
}
