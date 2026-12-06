package app.parlance.feature.reply

/** How long until the daily limit resets, rounded the way people say it. */
internal sealed interface RetryWait {
    data class Minutes(val count: Int) : RetryWait

    data class Hours(val count: Int) : RetryWait

    data object Unknown : RetryWait

    companion object {
        private const val HOUR = 60L * 60
        private const val WEEK = 7 * 24 * HOUR

        /** Under an hour rounds up to whole minutes; longer rounds to the nearest hour. */
        fun fromSeconds(seconds: Long?): RetryWait {
            if (seconds == null || seconds <= 0) return Unknown
            val wait = minOf(seconds, WEEK)
            return if (wait < HOUR) Minutes(((wait + 59) / 60).toInt()) else Hours(((wait + HOUR / 2) / HOUR).toInt())
        }
    }
}
