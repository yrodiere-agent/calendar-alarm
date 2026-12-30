package io.github.yrodiere.calendaralarm

internal object DeliveryOrder {
    fun canLaunch(cached: Boolean, live: Boolean, attempted: Boolean) =
        !cached || (live && !attempted)

    fun <T> send(settingsChanged: Boolean, obsolete: Collection<String>, due: Collection<T>,
                 configure: () -> Unit, cancel: (String) -> Unit, ring: (T) -> Unit) {
        if (settingsChanged) configure()
        obsolete.forEach(cancel)
        due.forEach(ring)
    }
}
