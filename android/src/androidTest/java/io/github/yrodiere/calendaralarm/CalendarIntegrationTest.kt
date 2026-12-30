package io.github.yrodiere.calendaralarm

import android.Manifest.permission.READ_CALENDAR
import android.Manifest.permission.WRITE_CALENDAR
import android.app.AlarmManager
import android.content.ContentUris
import android.content.ContentValues
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.test.platform.app.InstrumentationRegistry
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class CalendarIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver

    @Test fun providerReflectsReminderEditsAndCancellation() {
        val account = "calendar-alarm-test-" + UUID.randomUUID()
        val calendarUri = Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()
        instrumentation.uiAutomation.adoptShellPermissionIdentity(READ_CALENDAR, WRITE_CALENDAR)
        try {
            val calendar = requireNotNull(resolver.insert(calendarUri, ContentValues().apply {
                put(Calendars.ACCOUNT_NAME, account)
                put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(Calendars.NAME, account)
                put(Calendars.CALENDAR_DISPLAY_NAME, account)
                put(Calendars.OWNER_ACCOUNT, account)
                put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
                put(Calendars.VISIBLE, 1)
                put(Calendars.SYNC_EVENTS, 1)
            }))
            try {
                val now = System.currentTimeMillis() / 1000
                val start = now + 3600
                fun event(title: String) = requireNotNull(resolver.insert(Events.CONTENT_URI, ContentValues().apply {
                    put(Events.CALENDAR_ID, ContentUris.parseId(calendar))
                    put(Events.TITLE, title)
                    put(Events.DTSTART, start * 1000)
                    put(Events.DTEND, (start + 600) * 1000)
                    put(Events.EVENT_TIMEZONE, "UTC")
                }))
                val alert = event(account)
                event("$account silent")
                val reminder = requireNotNull(resolver.insert(Reminders.CONTENT_URI, ContentValues().apply {
                    put(Reminders.EVENT_ID, ContentUris.parseId(alert))
                    put(Reminders.MINUTES, 5)
                    put(Reminders.METHOD, Reminders.METHOD_ALERT)
                }))
                fun schedule(at: Long = now) = CalendarReader(context).read(at).values.map(::JSONObject)
                    .filter { it.getString("title").startsWith(account) }
                    .map { it.getString("title") to it.getLong("due") }
                val reader = CalendarReader(context)
                val occurrence = reader.read(now).values.map(::JSONObject).single { it.getString("title") == account }
                assertEquals(account, reader.calendarByOccurrence[occurrence.getLong("id")])
                assertEquals(listOf(account to start - 300), schedule())
                resolver.update(reminder, ContentValues().apply { put(Reminders.MINUTES, 10) }, null, null)
                assertEquals(listOf(account to start - 600), schedule())
                assertEquals(listOf(account to start - 600), schedule(start + 599))
                assertTrue(schedule(start + 600).isEmpty())
                assertTrue(schedule(start + 601).isEmpty())
                val days = 45L
                val distant = start + days * 86400
                resolver.update(alert, ContentValues().apply {
                    put(Events.DTSTART, distant * 1000)
                    put(Events.DTEND, (distant + 600) * 1000)
                }, null, null)
                resolver.update(reminder, ContentValues().apply { put(Reminders.MINUTES, days * 1440) }, null, null)
                // The only reminder has aged out of alarm catch-up, but the
                // event starts in one hour and must survive another agenda sync.
                assertTrue(reader.read(distant - 3600).isEmpty())
                val retained = reader.agenda.values.single { it.title == account }
                assertEquals(distant, retained.start)
                assertEquals(listOf(start), retained.reminders)
                assertEquals(listOf(account to start), schedule())
                resolver.update(alert, ContentValues().apply { put(Events.STATUS, Events.STATUS_CANCELED) }, null, null)
                assertTrue(schedule().isEmpty())

                val series = requireNotNull(resolver.insert(Events.CONTENT_URI, ContentValues().apply {
                    put(Events.CALENDAR_ID, ContentUris.parseId(calendar))
                    put(Events.TITLE, account)
                    put(Events.DTSTART, start * 1000)
                    put(Events.DURATION, "PT10M")
                    put(Events.EVENT_TIMEZONE, "UTC")
                    put(Events.RRULE, "FREQ=DAILY;COUNT=205")
                }))
                resolver.insert(Reminders.CONTENT_URI, ContentValues().apply {
                    put(Reminders.EVENT_ID, ContentUris.parseId(series))
                    put(Reminders.MINUTES, 5)
                    put(Reminders.METHOD, Reminders.METHOD_ALERT)
                })
                val scanned = schedule()
                assertEquals(200, scanned.size)
                assertEquals(start - 300, scanned.first().second)
                assertEquals(start - 300 + 199 * 86400L, scanned.last().second)
            } finally {
                resolver.delete(ContentUris.withAppendedId(calendarUri, ContentUris.parseId(calendar)), null, null)
            }
        } finally {
            instrumentation.uiAutomation.dropShellPermissionIdentity()
        }
    }

    @Test fun nextPhoneAlarmCanBeMovedAndCancelled() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis() / 1000
        try {
            for (deadline in listOf(now + 90, now + 45)) {
                DeadlineReceiver.schedule(context, deadline)
                assertEquals(deadline * 1000, alarms.nextAlarmClock.triggerTime)
            }
        } finally {
            DeadlineReceiver.schedule(context, null)
        }
        assertNotEquals((now + 45) * 1000, alarms.nextAlarmClock?.triggerTime)
    }

    @Test fun reminderMatchesWatchFixture() {
        val fixture = instrumentation.context.assets.open("reminder.json").bufferedReader().use { JSONObject(it.readText()) }
        val row = JSONObject().put("id", 2147483700L).put("due", 1800000000L)
            .put("start", 1800000600L).put("title", "Orbit review").put("allDay", false)
        val fields = WatchLink.reminder(row, false)
        assertEquals(fixture.keys().asSequence().filter { it != "0" }.map(String::toInt).toSet(), fields.keys)
        for ((key, item) in fields) {
            when (item) {
                is PebbleDictionaryItem.Text -> assertEquals(fixture.getString(key.toString()), item.value)
                is PebbleDictionaryItem.UInt32 -> assertEquals(fixture.getLong(key.toString()), item.value.toLong())
                else -> fail("Unexpected wire type for $key")
            }
        }
        val allDay = WatchLink.reminder(row.put("allDay", true), false)
        assertEquals(fields + (WatchProtocol.ALL_DAY to WatchLink.number(1)), allDay)
        val identity = JSONObject().put("id", row.getLong("id")).put("due", row.getLong("due"))
        assertEquals(mapOf(
            WatchProtocol.OCCURRENCE to WatchLink.number(row.getLong("id")),
            WatchProtocol.DEADLINE to WatchLink.number(row.getLong("due")),
            WatchProtocol.CANCEL to WatchLink.number(1)
        ), WatchLink.reminder(identity, true))
    }
}
