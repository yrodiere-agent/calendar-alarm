# Publish Calendar Alarm to the Pebble Appstore

Use the same PBW that GitHub released alongside the signed Android companion. Obtainium reads the APK from that GitHub release. The Appstore submission is a separate step under the maintainer’s Pebble account.

1. Download **calendar-alarm.pbw** from the [GitHub release](https://github.com/yrodiere/calendar-alarm/releases).
2. Sign in to the [Pebble Developer Dashboard](https://developer.repebble.com/dashboard). For the first release choose **New**, upload the PBW, and use the listing below. Set the developer profile name to **yrodiere**. For later versions, open the existing listing and choose **New Release**. The PBW must keep its UUID and have a new watch version.
3. For the first listing, upload the native-size screenshots for [Pebble Time 2](emery_alarm.png), [Pebble Round 2](gabbro_alarm.png) and [Pebble 2 Duo](flint_alarm.png). The dashboard can generate the small and large store icons. Leave the optional Play Store companion field empty while the APK is distributed through GitHub.
4. Choose **Listed** and submit. For an update, choose **Publish immediately** when creating the release. Share the public listing URL returned by the dashboard. [Pebble publishing guide](https://developer.repebble.com/guides/appstore-publishing/publishing-an-app/)

## Listing

**Name** Calendar Alarm

**Category** Notifications

**Website and source** https://github.com/yrodiere/calendar-alarm

**Description**

Get a vibrating alarm on your Pebble when an Android calendar reminder is due. Snooze it from your wrist or dismiss it with one button. When your phone disconnects, reminders already cached on the watch can still ring.

Requires Android 15 or later and a Pebble Time 2, Pebble Round 2, or Pebble 2 Duo. There is no iPhone companion. Install Calendar Alarm Companion for Pebble from https://github.com/yrodiere/calendar-alarm/releases and grant calendar access. For Android updates, add https://github.com/yrodiere/calendar-alarm as a GitHub source in Obtainium.

This is a hobby project with no support service. Contributions are welcome if you need a fix. Reviews may take time.
