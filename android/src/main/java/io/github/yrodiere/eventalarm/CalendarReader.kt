package io.github.yrodiere.eventalarm

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

internal class CalendarReader(private val context: Context) {
    private val preferences = context.getSharedPreferences("settings", 0)
    private val ids = context.getSharedPreferences("occurrences", 0)

    private fun query(uri: Uri, columns: Array<String>, where: String, vararg args: String) =
        checkNotNull(context.contentResolver.query(uri, columns, where, args, null)) {
            "Calendar provider unavailable"
        }

    private fun included(group: String, value: String) =
        preferences.getBoolean("$group.$value", value != "declined")

    private fun occurrence(identity: String): Long {
        val existing = ids.getLong(identity, 0)
        if (existing != 0L) return existing
        val id = ids.getLong("sequence", 0) + 1
        check(ids.edit().putLong(identity, id).putLong("sequence", id).commit()) {
            "Could not save occurrence identity"
        }
        return id
    }

    private fun response(status: Int, event: Long, owner: String?, organizer: String?): String =
        when (status) {
            Attendees.ATTENDEE_STATUS_ACCEPTED -> "accepted"
            Attendees.ATTENDEE_STATUS_DECLINED -> "declined"
            Attendees.ATTENDEE_STATUS_TENTATIVE -> "tentative"
            Attendees.ATTENDEE_STATUS_INVITED -> "unanswered"
            else -> if (owner == null || owner.equals(organizer, ignoreCase = true)) "unknown"
            else query(Attendees.CONTENT_URI, arrayOf(Attendees.ATTENDEE_STATUS),
                "${Attendees.EVENT_ID}=? AND ${Attendees.ATTENDEE_EMAIL}=? COLLATE NOCASE",
                event.toString(), owner).use { cursor ->
                when {
                    !cursor.moveToFirst() || cursor.isNull(0) -> "unknown"
                    cursor.getInt(0) == Attendees.ATTENDEE_STATUS_NONE -> "unanswered"
                    else -> response(cursor.getInt(0), event, null, null)
                }
            }
        }

    private fun triggers(event: Long, start: Long, localStart: Long) = buildList {
        query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES, Reminders.METHOD),
            "${Reminders.EVENT_ID}=?", event.toString()).use { reminders ->
            while (reminders.moveToNext()) {
                val method = reminders.getInt(1)
                if (method != Reminders.METHOD_ALERT && method != Reminders.METHOD_DEFAULT) continue
                val minutes = reminders.getInt(0)
                if (minutes >= 0) add(localStart - minutes * 60L)
                else if (minutes == Reminders.MINUTES_DEFAULT) {
                    query(CalendarAlerts.CONTENT_URI, arrayOf(CalendarAlerts.ALARM_TIME),
                        "${CalendarAlerts.EVENT_ID}=? AND ${CalendarAlerts.BEGIN}=?",
                        event.toString(), (start * 1000).toString()).use { alerts ->
                        while (alerts.moveToNext()) add(alerts.getLong(0) / 1000)
                    }
                }
            }
        }
    }

    private fun title(value: String?): String {
        if (value.isNullOrBlank()) return "Calendar event"
        var end = 0
        var bytes = 0
        while (end < value.length) {
            val cp = value.codePointAt(end)
            bytes += when (cp) {
                in 0..127 -> 1
                in 128..2047 -> 2
                in 2048..65535 -> 3
                else -> 4
            }
            if (bytes > 63) break
            end += Character.charCount(cp)
        }
        return value.substring(0, end)
    }

    fun read(now: Long): Map<String, String> = buildMap {
        val cutoff = now - preferences.getInt("catchup", 43200)
        val uri = Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, cutoff * 1000)
        ContentUris.appendId(uri, (now + 31 * 86400) * 1000)
        val columns = arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.TITLE, Instances.CALENDAR_ID,
            Instances.ALL_DAY, Instances.SELF_ATTENDEE_STATUS, Instances.AVAILABILITY,
            Instances.OWNER_ACCOUNT, Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID,
            Instances.ORIGINAL_INSTANCE_TIME, Instances.ORGANIZER)
        query(uri.build(), columns, "${Instances.VISIBLE}=1 AND ${Instances.HAS_ALARM}=1 AND " +
            "(${Instances.STATUS} IS NULL OR ${Instances.STATUS}!=?)", Events.STATUS_CANCELED.toString()).use { c ->
            while (c.moveToNext()) {
                val event = c.getLong(0)
                val start = c.getLong(1) / 1000
                val allDay = c.getInt(4) != 0
                val availability = if (c.isNull(6)) "unknown" else when (c.getInt(6)) {
                    Events.AVAILABILITY_BUSY -> "busy"
                    Events.AVAILABILITY_FREE -> "free"
                    Events.AVAILABILITY_TENTATIVE -> "tentative"
                    else -> "unknown"
                }
                if (!included("calendar", c.getString(3)) || !included("duration", if (allDay) "all-day" else "timed") ||
                    !included("availability", availability) ||
                    !included("response", response(c.getInt(5), event, c.getString(7), c.getString(12)))) continue
                val localStart = if (allDay) Instant.ofEpochSecond(start).atZone(ZoneOffset.UTC).toLocalDate()
                    .atStartOfDay(ZoneId.systemDefault()).toEpochSecond() else start
                val deadlines = ReminderWindow.deadlines(triggers(event, start, localStart), now, cutoff)
                if (deadlines.isEmpty()) continue
                val series = if (c.isNull(10)) event else c.getLong(10)
                val instance = when {
                    !c.isNull(11) -> c.getLong(11)
                    !c.isNull(8) || !c.isNull(9) -> c.getLong(1)
                    else -> 0L
                }
                val id = occurrence("$series:$instance")
                for (due in deadlines) {
                    val row = JSONObject().put("id", id).put("due", due).put("start", start)
                        .put("title", title(c.getString(2))).put("allDay", allDay)
                    put("$id:$due", row.toString())
                }
            }
        }
    }
}
