package io.github.yrodiere.calendaralarm

internal interface FilterChoice {
    val key: String
    val alwaysIncluded: Boolean get() = false
}

internal enum class Attendance(override val key: String, override val alwaysIncluded: Boolean = false) : FilterChoice {
    ACCEPTED("accepted", alwaysIncluded = true), TENTATIVE("tentative"), DECLINED("declined"), UNANSWERED("unanswered"),
    ORGANIZED_MYSELF("organized-myself", alwaysIncluded = true), UNKNOWN("unknown", alwaysIncluded = true)
}

internal enum class EventLength(override val key: String, override val alwaysIncluded: Boolean = false) : FilterChoice {
    TIMED("timed", alwaysIncluded = true), ALL_DAY("all-day")
}

internal enum class Availability(override val key: String) : FilterChoice {
    BUSY("busy"), FREE("free"), TENTATIVE("tentative"), UNKNOWN("unknown")
}
