package app.parlance.feature.keyboard

/** The owner's rules for which apps Parlance Keyboard may insert a reply in (issue #167). */
fun interface KeyboardAppRules {
    suspend fun allows(packageName: String): Boolean
}
