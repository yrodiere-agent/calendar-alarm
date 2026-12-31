# Publish Calendar Alarm to the Pebble Appstore

Use the same PBW that GitHub released alongside the signed Android companion. Obtainium reads the APK from that GitHub release. Prerelease PBWs are available from the GitHub prerelease for sideloading. After a successful stable release, the **Publish to Pebble Appstore** workflow downloads that run’s PBW and calls `pebble publish --non-interactive --is-published`. It reads the version from the bundle and submits the matching GitHub release notes as the Pebble changelog. If those notes are empty, add them to the tagged GitHub release and rerun the store job. The workflow passes the committed listing text to `--description`. Pebble CLI 5.5.1 uses that flag only when creating a listing. When the [listing text](description.txt) changes, open Calendar Alarm in the Developer Dashboard, choose **Edit**, paste the new description and save. On existing listings the workflow updates the release notes and replaces the screenshot set. [Pebble publishing guide](https://developer.repebble.com/guides/appstore-publishing/publishing-an-app/)

### One-time setup

Sign in to the [Developer Dashboard](https://developer.repebble.com/dashboard) with the account that owns Calendar Alarm. Under **Settings → Publish from GitHub Actions**, register **yrodiere/calendar-alarm**, workflow file **pebble-appstore.yml** (under `.github/workflows/`), and branch **main**. The store workflow runs on the default branch after the tagged build. Its job obtains a short-lived GitHub OIDC token. The Android signing vault is separate. If the store job fails, fix the configuration and rerun that job from GitHub Actions. [Pebble CLI trusted-publisher setup](https://github.com/coredevices/pebble-tool/pull/92)

### Manual submission

1. Download **calendar-alarm.pbw** from the [GitHub release](https://github.com/yrodiere/calendar-alarm/releases).
2. Sign in to the [Pebble Developer Dashboard](https://developer.repebble.com/dashboard). For the first release choose **New**, upload the PBW, and use the listing below. Set the developer profile name to **yrodiere**. For later versions, open the existing listing and choose **New Release**. The PBW must keep its UUID and have a new watch version.
3. For the first listing, upload the Pebble Time 2 screenshots in order, starting with [Design review](emery_alarm.png), followed by [Design review follow-up](emery_alarm_2_long_title.png) and [Art fair tomorrow](emery_alarm_3_all_day.png). Also upload the native-size screenshots for [Pebble Round 2](gabbro_alarm.png) and [Pebble 2 Duo](flint_alarm.png). Upload the [80 × 80 small icon](pebble-80.png) and [144 × 144 large icon](pebble-144.png) for the Pebble app. Use the [144 × 144 Android launcher icon](companion-144.png) for the companion icon field. Leave the optional Play Store companion field empty while the APK is distributed through GitHub.
4. Choose **Listed** and submit. For an update, choose **Publish immediately** when creating the release. Share the public listing URL returned by the dashboard. [Pebble publishing guide](https://developer.repebble.com/guides/appstore-publishing/publishing-an-app/)

## Listing

**Name** Calendar Alarm

**Category** Notifications

**Website and source** https://github.com/yrodiere/calendar-alarm

**Description** [Listing text](description.txt)
