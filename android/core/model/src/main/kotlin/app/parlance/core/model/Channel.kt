package app.parlance.core.model

import java.util.Locale

/**
 * The app a conversation happens in: the app's Android package name (such as
 * `com.example.chat`), or [SMS] for text messages in any messaging app. It names an app, never a
 * person.
 */
@JvmInline
value class Channel(val key: String) {
    init {
        require(KEY_PATTERN.matches(key)) { "A channel key is a lowercase app ID." }
    }

    companion object {
        private val KEY_PATTERN = Regex("[a-z0-9][a-z0-9._-]{0,99}")

        /** Text messages (SMS and RCS) in whichever messaging app. The handle is a phone number. */
        val SMS = Channel("sms")

        /** The channel for an app's Android package name. */
        fun forApp(packageName: String): Channel = Channel(packageName.trim().lowercase(Locale.ROOT))
    }
}
