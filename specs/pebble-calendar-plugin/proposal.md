# Upstream Calendar plugin proposal

Deferred work for Core Devices. Calendar Alarm can ship using its Android companion independently of these changes.

## Public reminder data

The shared calendar model already carries reminders and calendar, event and recurrence information. The plugin observes changes and filters enabled calendars, but its event feed orders by start time, defaults to ten events over seven days and identifies entries by list position. A meeting tomorrow can have a reminder due before any of today's meetings. Preserve the existing feed and its positional bindings. [Calendar model](https://github.com/coredevices/mobileapp/blob/master/libpebble3/src/commonMain/kotlin/io/rebble/libpebblecommon/calendar/CalendarEvent.kt) and [plugin implementation](https://github.com/coredevices/mobileapp/blob/master/libpebble3/src/commonMain/kotlin/io/rebble/libpebblecommon/plugin/CalendarPlugin.kt).

| Candidate change | Complexity and scope | Estimated acceptance |
| --- | --- | --- |
| Offer one entry per configured reminder, with event title and trigger instant. Query by reminder deadline, honor enabled calendars and calendar permission, and expose any truncation. | Moderate. Useful for agendas, countdowns and alarms. Test multiple reminders, recurrence, all-day events and long lead times. | Moderate. Strongest first proposal because it adds a distinct source and preserves existing bindings. |
| Include opaque calendar and occurrence identifiers and a way to distinguish reminders within an occurrence. | Low to moderate. Useful for filtering and reconciliation. Define identity across recurring-instance edits and test moving an occurrence. | Moderate to good as part of the feed contract. |
| Expose the enabled-calendar catalog, including calendars with no upcoming events. | Low to moderate. Useful for calendar pickers that must distinguish duplicate names. | Moderate as a separate follow-up. |
| Propagate reminder edits and deletions to active subscribers. | Low if existing observation covers reminder-only changes, moderate otherwise. Verify Android and iOS before proposing code. | Good for a focused fix supported by a failing test. |
| Update a closed watchapp's wakeup schedule silently. | High. Delivery and watch scheduling span the platform. A background worker cannot receive AppMessage. | Low as a Calendar plugin change. Pursue separately if multiple apps need it. |

For a future plugin-backed attendance filter (CORE-006), the feed would also need the calendar user’s response or a selectable response filter. Confirm whether upstream selection hides declined events before consumers can request them. Snooze, vibration, dismissal and supersession belong in calendar-alarm. [Pebble worker capabilities](https://developer.repebble.com/guides/events-and-services/background-worker/).

## Contribution approach

These estimates express project judgment. Core Devices has limited review and maintenance capacity, and its public mirror may lag internal development. Seek feedback on the interface before writing code. Submit small, tested changes with architectural trade-offs and test results. Contributors must meet the CLA and identity requirements, understand and review their changes, and disclose AI-written code. [Contribution policy](https://github.com/coredevices/mobileapp/blob/master/CONTRIBUTING.md) and [repository overview](https://github.com/coredevices/mobileapp/blob/master/README.md).
