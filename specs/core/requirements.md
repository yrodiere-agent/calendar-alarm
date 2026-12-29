# Product requirements

## CORE-001 Calendar reminders

At the configured reminder time, the watch displays a persistent, vibrating alarm that identifies the event, even when the watchapp was closed. An event without a reminder produces no alarm.

## CORE-002 Calendar selection

Include all calendars enabled in Pebble by default when its selection is available through a supported interface. Otherwise, the Android companion defaults to all calendars marked visible in Android. The user can exclude individual calendars in the Android companion. Excluding a calendar cancels its pending calendar reminders; CORE-003 governs existing snoozes.

## CORE-003 Snooze and dismiss

Each alarm offers Snooze and Dismiss on the watch. Snooze stops the current alert and rings again after the configured interval, measured from the button press. The interval defaults to ten minutes and can be changed in app settings. Dismiss ends the current reminder.

An unanswered alarm automatically snoozes after a configurable timeout, 30 seconds by default. Its snooze interval starts when the timeout expires. When a later reminder for the same event occurrence triggers, dismiss any earlier ringing or snoozed reminders for that occurrence. Supersession also removes earlier queued reminders for that occurrence. Show one reminder at a time. Queue due reminders for other occurrences until the foreground reminder is snoozed (manually or automatically) or dismissed. Start each reminder’s unanswered timeout when it becomes visible. A snoozed reminder keeps its deadline across calendar edits, deletions and filter changes; a later reminder that triggers for the same occurrence still supersedes it.

## CORE-004 Schedule maintenance

Refresh upcoming reminders on startup and when relevant settings change. Keep the schedule current while the watchapp is closed without requiring continuous watchapp execution. On receiving updated calendar data, replace obsolete pending alarms and avoid scheduling the same reminder twice.

On late discovery, reconciliation or watch startup, consider only the latest scheduled reminder at or before the current time for each eligible event occurrence. Ring it if its deadline falls within the configurable catch-up window (12 hours by default) and it has not already been handled. Never fall back to an older reminder when the latest has already been handled. A pending snooze has its own deadline; syncing must not replay its original alarm.

While connected, propagate reminder additions, edits and cancellations promptly enough to handle edits made shortly before the reminder falls due. For example, with the watch connected and the phone locked, if Android exposes a 09:45 edit moving a reminder to 09:50, ring at 09:50 and suppress the old alarm. If the reminder is cancelled instead, suppress it.

Prefer applying an urgent schedule change while the current watch screen stays visible throughout the update. If background delivery is unavailable, an urgent change may briefly launch the watchapp. When launched solely for sync, it closes automatically after the update or a communication timeout. If an alarm becomes due during sync, handle it before closing.

## CORE-005 Distribution

Users can obtain both the Android companion and its compatible Pebble watchapp from the selected release channel. Prefer Google Play, then the main F-Droid repository, when publishing requires neither a publisher fee nor admission approval. Otherwise distribute project releases with Android updates available through Obtainium.

## CORE-006 Reminder filters

The Android companion is the primary place to configure which reminders reach the watch, including calendar selection and event filters. Within the selected calendars, users can independently include or exclude events according to their own attendance response. The choices are accepted, tentative, declined, unanswered invitation, and no known invitation response. Personal events without attendees belong in the last group.

Users can also filter by event duration type (all-day or timed) and calendar availability (free, busy, tentative, or unknown). Availability describes how the event blocks calendar time and is independent of the user's attendance response.

Within each filter, any selected value matches. Across filters, every filter must match, including calendar selection. Selecting all values leaves that filter unrestricted. Selecting none suppresses all reminders. For example, an accepted all-day meeting is excluded when all-day events are disabled. An accepted timed meeting can still qualify if its calendar and availability are included.

When a filter or a relevant event property changes, reconcile the watch schedule under CORE-004. Remove pending calendar reminders that no longer qualify, preserve existing snoozes under CORE-003 and apply the CORE-004 catch-up rule to newly eligible reminders.
