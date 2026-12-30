package io.github.yrodiere.calendaralarm

import android.content.Context
import android.content.SharedPreferences

internal class WatchInventory(context: Context, watchId: String) {
    val records: SharedPreferences = context.getSharedPreferences("watch.$watchId", 0)

    fun identify(installation: Long?) {
        if (records.getLong("installation", 0) == (installation ?: 0L)) return
        check(records.edit().clear().putLong("installation", installation ?: 0).commit())
    }

    companion object {
        fun delivery(records: SharedPreferences?, key: String, version: String, verified: Boolean): String {
            val receipt = records?.getString(key, null)
            return when {
                receipt == version && verified && records.getLong("installation", 0) != 0L -> "Sent to watch"
                receipt == "pending:$version" || receipt == version -> "Awaiting confirmation"
                else -> "Not sent"
            }
        }
    }
}
