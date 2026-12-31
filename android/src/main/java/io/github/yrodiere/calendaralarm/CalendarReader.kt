package io.github.yrodiere.calendaralarm

import android.content.ContentUris
import android.database.Cursor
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
        const val MAX_OCCURRENCES = 200
        const val LAST_WATCH_SECOND = 0xffffffffL
        val VISIBLE_ALARMS = "${Events.VISIBLE}=1 AND ${Events.HAS_ALARM}=1 AND " +
            "(${Events.STATUS} IS NULL OR ${Events.STATUS}!=${Events.STATUS_CANCELED})"
    }

    val agenda = mutableMapOf<Long, AgendaEvent>()
    val calendarByOccurrence = mutableMapOf<Long, String>()

    private val preferences = context.getSharedPreferences("settings", 0)
    private val ids = context.getSharedPreferences("occurrences", 0)

    private fun query(uri: Uri, columns: Array<String>, where: String, vararg args: String, order: String? = null) =
        checkNotNull(context.contentResolver.query(uri, columns, where, args, order)) {
            "Calendar provider unavailable"
        }

    private fun included(group: String, choice: FilterChoice) =
        choice.alwaysIncluded || preferences.getBoolean("$group.${choice.key}", choice != Attendance.DECLINED)

    private fun occurrence(identity: String): Long {
        val existing = ids.getLong(identity, 0)
        if (existing != 0L) return existing
        val id = ids.getLong("sequence", 0) + 1
        check(ids.edit().putLong(identity, id).putLong("sequence", id).commit()) {
            "Could not save occurrence identity"
        }
        return id
    }

    private fun response(status: Int, event: Long, owner: String?, organizer: String?): Attendance {
        if (!owner.isNullOrBlank() && owner.equals(organizer, ignoreCase = true)) return Attendance.ORGANIZED_MYSELF
        return when (status) {
            Attendees.ATTENDEE_STATUS_ACCEPTED -> Attendance.ACCEPTED
            Attendees.ATTENDEE_STATUS_DECLINED -> Attendance.DECLINED
            Attendees.ATTENDEE_STATUS_TENTATIVE -> Attendance.TENTATIVE
            Attendees.ATTENDEE_STATUS_INVITED -> Attendance.UNANSWERED
            else -> if (owner.isNullOrBlank()) Attendance.UNKNOWN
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

    fun read(now: Long, firing: Long = 0): Map<String, String> = buildMap {
        agenda.clear()
        val cutoff = now - AlarmInterval.CATCHUP.secondsIn(preferences)
        // All-day dates are UTC midnight in the provider and local dates on the watch.
        var from = Instant.ofEpochSecond(now).minus(Duration.ofDays(1)).toEpochMilli()
        val last = LAST_WATCH_SECOND * 1000
        var firstPage = true
        var remaining = MAX_OCCURRENCES
        val excluded = preferences.all.mapNotNull { (key, enabled) ->
            if (enabled == false && key.startsWith("calendar.")) key.substringAfter('.').toLongOrNull() else null
        }
        val calendars = if (excluded.isEmpty()) VISIBLE_ALARMS else
            "$VISIBLE_ALARMS AND ${Events.CALENDAR_ID} NOT IN (${excluded.joinToString(",")})"
        val columns = arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.TITLE, Instances.DISPLAY_COLOR, Instances.CALENDAR_ID,
            Instances.CALENDAR_DISPLAY_NAME, Instances.ALL_DAY, Instances.SELF_ATTENDEE_STATUS, Instances.AVAILABILITY,
            Instances.OWNER_ACCOUNT, Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID,
            Instances.ORIGINAL_INSTANCE_TIME, Instances.ORGANIZER)
        while (remaining > 0 && from <= last) {
            // Jump empty gaps without expanding every intervening recurrence in the provider.
            val relevant = "$calendars AND (dtstart>=? OR dtend>=? OR lastDate>=? OR " +
                "(lastDate IS NULL AND (rrule IS NOT NULL OR rdate IS NOT NULL)))"
            val at = from.toString()
            val earliest = query(Events.CONTENT_URI, arrayOf(Events.DTSTART), relevant, at, at, at,
                order = Events.DTSTART).use { if (it.moveToFirst()) it.getLong(0) else null } ?: break
            val start = maxOf(from, earliest)
            if (start > last) break
            val end = minOf(last, start + Duration.ofDays(14).toMillis() - 1)
            val uri = Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(uri, start)
            ContentUris.appendId(uri, end)
            // Instances includes overlaps. Only the first page should admit an earlier start.
            val selection = if (firstPage) calendars else "$calendars AND begin>=?"
            val args = if (firstPage) emptyArray() else arrayOf(start.toString())
            query(uri.build(), columns, selection, *args, order = "begin, event_id").use { c ->
                while (remaining > 0 && c.moveToNext()) {
                    if (readOccurrence(c, now, cutoff, firing, this)) remaining--
                }
            }
            firstPage = false
            from = end + 1
        }
    }

    private fun readOccurrence(c: Cursor, now: Long, cutoff: Long, firing: Long,
                               rows: MutableMap<String, String>): Boolean {
        val event = c.long(Instances.EVENT_ID)
        val start = Instant.ofEpochMilli(c.long(Instances.BEGIN)).epochSecond
        val allDay = c.int(Instances.ALL_DAY) != 0
        val end = Instant.ofEpochMilli(c.long(Instances.END))
        val localEnd = if (allDay) end.atZone(ZoneOffset.UTC).toLocalDate()
            .atStartOfDay(ZoneId.systemDefault()).toEpochSecond() else end.epochSecond
        if (now >= localEnd) return false
        val availability = if (c.missing(Instances.AVAILABILITY)) Availability.UNKNOWN else when (c.int(Instances.AVAILABILITY)) {
            Events.AVAILABILITY_BUSY -> Availability.BUSY
            Events.AVAILABILITY_FREE -> Availability.FREE
            Events.AVAILABILITY_TENTATIVE -> Availability.TENTATIVE
            else -> Availability.UNKNOWN
        }
        if (!included("duration", if (allDay) EventLength.ALL_DAY else EventLength.TIMED) ||
            !included("availability", availability) ||
            !included("response", response(c.int(Instances.SELF_ATTENDEE_STATUS), event, c.text(Instances.OWNER_ACCOUNT), c.text(Instances.ORGANIZER)))) return true
        val localStart = if (allDay) Instant.ofEpochSecond(start).atZone(ZoneOffset.UTC).toLocalDate()
            .atStartOfDay(ZoneId.systemDefault()).toEpochSecond() else start
        val triggers = triggers(event, start, localStart).filter { it in 1..LAST_WATCH_SECOND }.distinct().sorted()
        val deadlines = ReminderWindow.deadlines(triggers, now, cutoff, firing, LAST_WATCH_SECOND)
        val forAgenda = localStart in (now + 1)..LAST_WATCH_SECOND && triggers.isNotEmpty()
        if (deadlines.isEmpty() && !forAgenda) return true
        val series = if (c.missing(Instances.ORIGINAL_ID)) event else c.long(Instances.ORIGINAL_ID)
        val instance = when {
            !c.missing(Instances.ORIGINAL_INSTANCE_TIME) -> c.long(Instances.ORIGINAL_INSTANCE_TIME)
            !c.missing(Instances.RRULE) || !c.missing(Instances.RDATE) -> c.long(Instances.BEGIN)
            else -> 0L
        }
        val id = occurrence("$series:$instance")
        val title = WatchProtocol.title(c.text(Instances.TITLE)).replace('\u0000', ' ')
        if (forAgenda) {
            val upcoming = triggers.filter { it > now }
            agenda[id] = AgendaEvent(id, localStart, title, upcoming.ifEmpty { listOf(triggers.last()) })
        }
        val calendar = c.text(Instances.CALENDAR_DISPLAY_NAME)
        if (!calendar.isNullOrBlank()) calendarByOccurrence[id] = calendar
        for (due in deadlines) {
            val row = JSONObject().put("id", id).put("due", due).put("start", start).put("end", localEnd)
                .put("title", WatchProtocol.title(c.text(Instances.TITLE))).put("allDay", allDay)
            if (!c.missing(Instances.DISPLAY_COLOR)) row.put("color", c.int(Instances.DISPLAY_COLOR).toLong() and 0xffffffL)
            rows["$id:$due"] = row.toString()
        }
        return true
    }
}
