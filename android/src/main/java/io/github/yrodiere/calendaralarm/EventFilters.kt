package io.github.yrodiere.calendaralarm

internal interface FilterChoice { val key: String }

internal enum class Attendance(override val key: String) : FilterChoice {
    ACCEPTED("accepted"), TENTATIVE("tentative"), DECLINED("declined"), UNANSWERED("unanswered"), UNKNOWN("unknown")
}

internal enum class EventLength(override val key: String) : FilterChoice {
    TIMED("timed"), ALL_DAY("all-day")
}

internal enum class Availability(override val key: String) : FilterChoice {
    BUSY("busy"), FREE("free"), TENTATIVE("tentative"), UNKNOWN("unknown")
}
