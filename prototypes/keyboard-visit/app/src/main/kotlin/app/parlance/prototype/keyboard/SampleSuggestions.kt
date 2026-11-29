package app.parlance.prototype.keyboard

/**
 * SAMPLE TEXT, not AI suggestions. The prototype only tests inserting a reply
 * and switching back to the user's keyboard, so these are fixed strings.
 */
object SampleSuggestions {

    val all: List<String> = listOf(
        "Sounds good to me!",
        "How was your weekend?",
        "Want to grab coffee this week?",
    )

    /** The sample at [index], or null if there isn't one. */
    fun textFor(index: Int): String? = all.getOrNull(index)
}
