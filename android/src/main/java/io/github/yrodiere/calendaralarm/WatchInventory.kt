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
            if (isReminderKey(key) && row is String && row.startsWith("{")) changes.putString(key, RECHECK + row)
        }
        check(changes.putLong("cacheRevision", revision).commit())
    }

    companion object {
        fun isReminderKey(key: String) = key.firstOrNull()?.isDigit() == true && ':' in key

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

        fun needsForegroundSync(records: Map<String, *>, desired: Map<String, String>, now: Long): Boolean {
            var firstConfirmed = Long.MAX_VALUE
            for ((key, value) in records) {
                if (!isReminderKey(key)) continue
                val deadline = key.substringAfter(':').toLongOrNull() ?: continue
                val receipt = value as? String
                if (deadline <= now || !previouslyConfirmed(receipt)) continue
                if (needsCorrection(receipt, desired[key])) return true
                firstConfirmed = minOf(firstConfirmed, deadline)
            }
            if (firstConfirmed == Long.MAX_VALUE) return false
            return desired.keys.any { key ->
                val deadline = key.substringAfter(':').toLong()
                deadline > now && deadline < firstConfirmed
            }
        }

        fun delivery(records: SharedPreferences?, key: String, version: String, format: java.text.DateFormat): String {
            if (records == null) return "Sync pending"
            val receipt = records.getString(key, null)
            if (records.getString("failed.$key", null) == version) return "Sync failed"
            if (receipt == version || receipt == RECHECK + version) {
                val time = records.getLong("confirmed.$key", 0)
                return if (time > 0) "Synced on ${format.format(java.util.Date(time))}" else "Synced"
            }
            return "Sync pending"
        }
    }

    fun sendReminder(key: String, row: String, send: () -> Unit) {
        val pending = pendingWrite(records.getString(key, null), row, row)
        check(records.edit().putString(key, pending).commit())
        try {
            send()
        } catch (failure: Exception) {
            check(records.edit().putString("failed.$key", row).commit())
            throw failure
        }
        check(records.edit().putString(key, row).putLong("confirmed.$key", System.currentTimeMillis())
            .remove("failed.$key").commit())
    }
}
