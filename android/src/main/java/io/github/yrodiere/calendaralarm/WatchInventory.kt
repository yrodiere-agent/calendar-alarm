package io.github.yrodiere.calendaralarm

import android.content.Context
import android.content.SharedPreferences

internal class WatchInventory(context: Context, watchId: String) {
    val records: SharedPreferences = context.getSharedPreferences("watch.$watchId", 0)

    fun identify(installation: Long?) {
        if (records.getLong("installation", 0) == (installation ?: 0L)) return
        check(records.edit().clear().putLong("installation", installation ?: 0).commit())
    }

    fun reconcileRevision(revision: Long?) {
        if (revision == null || revision == records.getLong("cacheRevision", 0)) return
        val changes = records.edit()
        for ((key, row) in records.all) {
            if (row is String && row.startsWith("{")) changes.putString(key, RECHECK + row)
        }
        check(changes.putLong("cacheRevision", revision).commit())
    }

    companion object {
        private const val RECHECK = "recheck:"
        private const val CORRECTION = "correcting:"

        fun previouslyConfirmed(receipt: String?) =
            receipt != null && (receipt.startsWith("{") || receipt.startsWith(RECHECK) || receipt.startsWith(CORRECTION))

        private fun needsCorrection(receipt: String?, desired: String?) =
            previouslyConfirmed(receipt) && receipt?.removePrefix(RECHECK) != desired

        fun pendingWrite(receipt: String?, desired: String?, sending: String?): String = when {
            needsCorrection(receipt, desired) -> CORRECTION + sending.orEmpty()
            sending == null -> "cancel-pending"
            receipt == sending || receipt == RECHECK + sending -> receipt
            else -> "pending:$sending"
        }

        fun hasStaleFutureRows(records: Map<String, *>, desired: Map<String, String>, now: Long) =
            records.any { (key, value) ->
                val deadline = key.substringAfter(':', "").toLongOrNull()
                deadline != null && deadline > now && needsCorrection(value as? String, desired[key])
            }

        fun delivery(records: SharedPreferences?, key: String, version: String, verified: Boolean): String {
            val receipt = records?.getString(key, null)
            return when {
                receipt == version && verified && records.getLong("installation", 0) != 0L -> "Sent to watch"
                receipt == "pending:$version" || receipt == CORRECTION + version || receipt == RECHECK + version || receipt == version -> "Awaiting confirmation"
                else -> "Not sent"
            }
        }
    }
}
