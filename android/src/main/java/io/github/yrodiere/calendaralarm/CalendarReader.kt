package io.github.yrodiere.calendaralarm

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import java.time.Duration
import android.provider.CalendarContract.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

internal class CalendarReader(private val context: Context) {
    private companion object {
        val INSTANCE_LOOKAHEAD: Duration = Duration.ofDays(31)
    }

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

    private fun response(status: Int, event: Long, owner: String?, organizer: String?): Attendance =
        when (status) {
            Attendees.ATTENDEE_STATUS_ACCEPTED -> Attendance.ACCEPTED
            Attendees.ATTENDEE_STATUS_DECLINED -> Attendance.DECLINED
            Attendees.ATTENDEE_STATUS_TENTATIVE -> Attendance.TENTATIVE
            Attendees.ATTENDEE_STATUS_INVITED -> Attendance.UNANSWERED
            else -> if (owner == null || owner.equals(organizer, ignoreCase = true)) Attendance.UNKNOWN
            else query(Attendees.CONTENT_URI, arrayOf(Attendees.ATTENDEE_STATUS),
                "${Attendees.EVENT_ID}=? AND ${Attendees.ATTENDEE_EMAIL}=? COLLATE NOCASE",
                event.toString(), owner).use { cursor ->
                when {
                    !cursor.moveToFirst() || cursor.missing(Attendees.ATTENDEE_STATUS) -> Attendance.UNKNOWN
                    cursor.int(Attendees.ATTENDEE_STATUS) == Attendees.ATTENDEE_STATUS_NONE -> Attendance.UNANSWERED
                    else -> response(cursor.int(Attendees.ATTENDEE_STATUS), event, null, null)
                }
            }
        }

    private fun triggers(event: Long, start: Long, localStart: Long) = buildList {
        query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES, Reminders.METHOD),
            "${Reminders.EVENT_ID}=?", event.toString()).use { reminders ->
            while (reminders.moveToNext()) {
                val method = reminders.int(Reminders.METHOD)
                if (method != Reminders.METHOD_ALERT && method != Reminders.METHOD_DEFAULT) continue
                val minutes = reminders.int(Reminders.MINUTES)
                if (minutes >= 0) add(localStart - Duration.ofMinutes(minutes.toLong()).seconds)
                else if (minutes == Reminders.MINUTES_DEFAULT) {
                    query(CalendarAlerts.CONTENT_URI, arrayOf(CalendarAlerts.ALARM_TIME),
                        "${CalendarAlerts.EVENT_ID}=? AND ${CalendarAlerts.BEGIN}=?",
                        event.toString(), Instant.ofEpochSecond(start).toEpochMilli().toString()).use { alerts ->
                        while (alerts.moveToNext()) add(Instant.ofEpochMilli(alerts.long(CalendarAlerts.ALARM_TIME)).epochSecond)
                    }
                }
            }
        }
    }

    fun read(now: Long, firing: Long = 0, horizon: Long = now + Duration.ofDays(1).seconds): Map<String, String> = buildMap {
        val cutoff = now - AlarmInterval.CATCHUP.secondsIn(preferences)
        val uri = Instances.CONTENT_URI.buildUpon()
        // Provider all-day bounds are UTC dates. Their local end may be on the next UTC day.
        val from = if (firing in 1..now) minOf(cutoff, firing) else cutoff
        ContentUris.appendId(uri, Instant.ofEpochSecond(from).minus(Duration.ofDays(1)).toEpochMilli())
        ContentUris.appendId(uri, Instant.ofEpochSecond(now).plus(INSTANCE_LOOKAHEAD).toEpochMilli())
        val columns = arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.TITLE, Instances.DISPLAY_COLOR, Instances.CALENDAR_ID,
            Instances.ALL_DAY, Instances.SELF_ATTENDEE_STATUS, Instances.AVAILABILITY,
            Instances.OWNER_ACCOUNT, Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID,
            Instances.ORIGINAL_INSTANCE_TIME, Instances.ORGANIZER)
        query(uri.build(), columns, "${Instances.VISIBLE}=1 AND ${Instances.HAS_ALARM}=1 AND " +
            "(${Instances.STATUS} IS NULL OR ${Instances.STATUS}!=?)", Events.STATUS_CANCELED.toString()).use { c ->
            while (c.moveToNext()) {
                val event = c.long(Instances.EVENT_ID)
                val start = Instant.ofEpochMilli(c.long(Instances.BEGIN)).epochSecond
                val allDay = c.int(Instances.ALL_DAY) != 0
                val end = Instant.ofEpochMilli(c.long(Instances.END))
                val localEnd = if (allDay) end.atZone(ZoneOffset.UTC).toLocalDate()
                    .atStartOfDay(ZoneId.systemDefault()).toEpochSecond() else end.epochSecond
                if (now >= localEnd) continue
                val availability = if (c.missing(Instances.AVAILABILITY)) Availability.UNKNOWN else when (c.int(Instances.AVAILABILITY)) {
                    Events.AVAILABILITY_BUSY -> Availability.BUSY
                    Events.AVAILABILITY_FREE -> Availability.FREE
                    Events.AVAILABILITY_TENTATIVE -> Availability.TENTATIVE
                    else -> Availability.UNKNOWN
                }
                if (!included("calendar", c.text(Instances.CALENDAR_ID)) || !included("duration", (if (allDay) EventLength.ALL_DAY else EventLength.TIMED).key) ||
                    !included("availability", availability.key) ||
                    !included("response", response(c.int(Instances.SELF_ATTENDEE_STATUS), event, c.text(Instances.OWNER_ACCOUNT), c.text(Instances.ORGANIZER)).key)) continue
                val localStart = if (allDay) Instant.ofEpochSecond(start).atZone(ZoneOffset.UTC).toLocalDate()
                    .atStartOfDay(ZoneId.systemDefault()).toEpochSecond() else start
                val deadlines = ReminderWindow.deadlines(triggers(event, start, localStart), now, cutoff, firing, horizon)
                if (deadlines.isEmpty()) continue
                val series = if (c.missing(Instances.ORIGINAL_ID)) event else c.long(Instances.ORIGINAL_ID)
                val instance = when {
                    !c.missing(Instances.ORIGINAL_INSTANCE_TIME) -> c.long(Instances.ORIGINAL_INSTANCE_TIME)
                    !c.missing(Instances.RRULE) || !c.missing(Instances.RDATE) -> c.long(Instances.BEGIN)
                    else -> 0L
                }
                val id = occurrence("$series:$instance")
                for (due in deadlines) {
                    val row = JSONObject().put("id", id).put("due", due).put("start", start).put("end", localEnd)
                        .put("title", WatchProtocol.title(c.text(Instances.TITLE))).put("allDay", allDay)
                    if (!c.missing(Instances.DISPLAY_COLOR)) row.put("color", c.int(Instances.DISPLAY_COLOR).toLong() and 0xffffffL)
                    put("$id:$due", row.toString())
                }
            }
        }
    }
}
