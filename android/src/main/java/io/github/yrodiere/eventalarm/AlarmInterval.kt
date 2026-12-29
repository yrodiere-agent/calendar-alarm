package io.github.yrodiere.eventalarm

import android.content.SharedPreferences
import java.time.Duration

internal enum class AlarmInterval(
    val key: String, val default: Duration, val minimum: Duration, val maximum: Duration
) {
    SNOOZE("snooze", Duration.ofMinutes(10), Duration.ofSeconds(1), Duration.ofDays(1)),
    AUTO_SNOOZE_TIMEOUT("timeout", Duration.ofSeconds(30), Duration.ofSeconds(1), Duration.ofDays(1)),
    CATCHUP("catchup", Duration.ofHours(12), Duration.ZERO, Duration.ofDays(7));

    fun secondsIn(settings: SharedPreferences) = settings.getInt(key, default.seconds.toInt())
}
