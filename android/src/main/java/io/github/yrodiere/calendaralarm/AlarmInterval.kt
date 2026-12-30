package io.github.yrodiere.calendaralarm

import android.content.SharedPreferences
import java.time.Duration

internal enum class AlarmInterval(
    val key: String, val default: Duration, val minimum: Duration, val maximum: Duration
) {
    SNOOZE("snooze", Duration.ofMinutes(10), Duration.ofSeconds(1), Duration.ofDays(1)),
    AUTO_SNOOZE_TIMEOUT("timeout", Duration.ofSeconds(30), Duration.ofSeconds(1), Duration.ofDays(1)),
    CATCHUP("catchup", Duration.ofHours(12), Duration.ZERO, Duration.ofDays(7)),
    BACKLIGHT("backlight", Duration.ofSeconds(5), Duration.ZERO, Duration.ofMinutes(1));

    fun secondsIn(settings: SharedPreferences) = settings.getInt(key, default.seconds.toInt())
}

internal enum class VibrationPattern(val label: String, val wireId: Int) {
    TRIPLE("Triple pulse", 0), SHORT("Short pulse", 1), DOUBLE("Double pulse", 2),
    LONG("Long pulse", 3), SHORT_LONG("Short–long", 4), LONG_SHORT("Long–short", 5);

    companion object {
        const val KEY = "vibrationPattern"
        fun selected(settings: SharedPreferences) =
            entries.find { it.wireId == settings.getInt(KEY, TRIPLE.wireId) } ?: TRIPLE
    }
}

internal fun alarmConfiguration(settings: SharedPreferences) = mapOf(
    WatchProtocol.SNOOZE_SECONDS to AlarmInterval.SNOOZE.secondsIn(settings),
    WatchProtocol.TIMEOUT_SECONDS to AlarmInterval.AUTO_SNOOZE_TIMEOUT.secondsIn(settings),
    WatchProtocol.CATCHUP_SECONDS to AlarmInterval.CATCHUP.secondsIn(settings),
    WatchProtocol.BACKLIGHT_SECONDS to AlarmInterval.BACKLIGHT.secondsIn(settings),
    WatchProtocol.VIBRATION_PATTERN to VibrationPattern.selected(settings).wireId
)
