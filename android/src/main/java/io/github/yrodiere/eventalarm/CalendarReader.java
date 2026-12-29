package io.github.yrodiere.eventalarm;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.*;
import org.json.*;
import java.util.*;
import java.time.*;

final class CalendarReader {
    private static final long DAY = 86400;
    private final Context context;
    private final SharedPreferences preferences;

    CalendarReader(Context context) {
        this.context = context;
        preferences = context.getSharedPreferences("settings", 0);
    }

    private Cursor query(Uri uri, String[] columns, String where, String... args) {
        Cursor c = context.getContentResolver().query(uri, columns, where, args, null);
        if (c == null) throw new IllegalStateException("Calendar provider unavailable");
        return c;
    }

    private boolean included(String group, String value) {
        return preferences.getBoolean(group + "." + value, !value.equals("declined"));
    }

    private long occurrence(String identity) {
        SharedPreferences ids = context.getSharedPreferences("occurrences", 0);
        long id = ids.getLong(identity, 0);
        if (id == 0) {
            id = ids.getLong("sequence", 0) + 1;
            if (!ids.edit().putLong(identity, id).putLong("sequence", id).commit())
                throw new IllegalStateException("Could not save occurrence identity");
        }
        return id;
    }

    private String response(int status, long event, String owner, String organizer) {
        switch (status) {
            case Attendees.ATTENDEE_STATUS_ACCEPTED: return "accepted";
            case Attendees.ATTENDEE_STATUS_DECLINED: return "declined";
            case Attendees.ATTENDEE_STATUS_TENTATIVE: return "tentative";
            case Attendees.ATTENDEE_STATUS_INVITED: return "unanswered";
            default:
                if (owner == null || owner.equalsIgnoreCase(organizer)) return "unknown";
                try (Cursor c = query(Attendees.CONTENT_URI, new String[]{Attendees.ATTENDEE_STATUS},
                        Attendees.EVENT_ID + "=? AND " + Attendees.ATTENDEE_EMAIL + "=? COLLATE NOCASE",
                        Long.toString(event), owner)) {
                    if (!c.moveToFirst() || c.isNull(0)) return "unknown";
                    int ownStatus = c.getInt(0);
                    if (ownStatus == Attendees.ATTENDEE_STATUS_NONE) return "unanswered";
                    return response(ownStatus, event, null, null);
                }
        }
    }

    private List<Integer> offsets(long event) {
        List<Integer> minutes = new ArrayList<>();
        try (Cursor c = query(Reminders.CONTENT_URI, new String[]{Reminders.MINUTES, Reminders.METHOD},
                Reminders.EVENT_ID + "=?", Long.toString(event))) {
            while (c.moveToNext()) {
                int method = c.getInt(1);
                if ((method == Reminders.METHOD_ALERT || method == Reminders.METHOD_DEFAULT)
                        && c.getInt(0) >= Reminders.MINUTES_DEFAULT) minutes.add(c.getInt(0));
            }
        }
        return minutes;
    }

    static String title(String value) {
        if (value == null || value.trim().isEmpty()) return "Calendar event";
        int end = 0, bytes = 0;
        while (end < value.length()) {
            int cp = value.codePointAt(end);
            bytes += cp <= 127 ? 1 : cp <= 2047 ? 2 : cp <= 65535 ? 3 : 4;
            if (bytes > 63) break;
            end += Character.charCount(cp);
        }
        return value.substring(0, end);
    }

    Map<String, String> read(long now) throws JSONException {
        long cutoff = now - preferences.getInt("catchup", 43200);
        Uri.Builder uri = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(uri, cutoff * 1000);
        ContentUris.appendId(uri, (now + 31 * DAY) * 1000);
        Map<String, String> result = new LinkedHashMap<>();
        String[] columns = {Instances.EVENT_ID, Instances.BEGIN, Instances.TITLE, Instances.CALENDAR_ID,
                Instances.ALL_DAY, Instances.SELF_ATTENDEE_STATUS, Instances.AVAILABILITY,
                Instances.OWNER_ACCOUNT, Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID,
                Instances.ORIGINAL_INSTANCE_TIME, Instances.ORGANIZER};
        try (Cursor c = query(uri.build(), columns, Instances.VISIBLE + "=1 AND " +
                Instances.HAS_ALARM + "=1 AND (" + Instances.STATUS + " IS NULL OR " +
                Instances.STATUS + "!=?)", Integer.toString(Events.STATUS_CANCELED))) {
            while (c.moveToNext()) {
                long event = c.getLong(0), start = c.getLong(1) / 1000;
                boolean allDay = c.getInt(4) != 0;
                String[] availability = {"busy", "free", "tentative"};
                int available = c.isNull(6) ? -1 : c.getInt(6);
                if (!included("calendar", c.getString(3)) || !included("duration", allDay ? "all-day" : "timed")
                        || !included("availability", available >= 0 && available < 3 ? availability[available] : "unknown")
                        || !included("response", response(c.getInt(5), event, c.getString(7), c.getString(12)))) continue;
                long latest = 0;
                SortedSet<Long> deadlines = new TreeSet<>();
                long localStart = allDay ? Instant.ofEpochSecond(start).atZone(ZoneOffset.UTC).toLocalDate()
                        .atStartOfDay(ZoneId.systemDefault()).toEpochSecond() : start;
                List<Long> triggers = new ArrayList<>();
                for (int offset : offsets(event)) {
                    if (offset >= 0) triggers.add(localStart - 60L * offset);
                    else {
                        // Providers may resolve their own default offset in CalendarAlerts.
                        try (Cursor alerts = query(CalendarAlerts.CONTENT_URI, new String[]{CalendarAlerts.ALARM_TIME},
                                CalendarAlerts.EVENT_ID + "=? AND " + CalendarAlerts.BEGIN + "=?",
                                Long.toString(event), Long.toString(start * 1000))) {
                            while (alerts.moveToNext()) triggers.add(alerts.getLong(0) / 1000);
                        }
                    }
                }
                for (long due : triggers) {
                    if (due < cutoff || due > now + DAY) continue;
                    if (due <= now) latest = Math.max(latest, due);
                    else deadlines.add(due);
                }
                if (latest != 0) deadlines.add(latest);
                if (deadlines.isEmpty()) continue;
                long series = c.isNull(10) ? event : c.getLong(10);
                long instance = !c.isNull(11) ? c.getLong(11) : !c.isNull(8) || !c.isNull(9) ? c.getLong(1) : 0;
                long id = occurrence(series + ":" + instance);
                for (long due : deadlines) {
                    JSONObject row = new JSONObject().put("id", id).put("due", due)
                            .put("start", start).put("title", title(c.getString(2))).put("allDay", allDay);
                    result.put(id + ":" + due, row.toString());
                }
            }
        }
        return result;
    }
}
