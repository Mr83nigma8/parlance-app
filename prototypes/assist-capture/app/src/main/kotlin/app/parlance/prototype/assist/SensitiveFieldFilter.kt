package app.parlance.prototype.assist

import android.text.InputType

/**
 * Decides which on-screen fields are never read. Password fields are always skipped, and so
 * is anything you can type in: a half-written message or a login box isn't chat history.
 * (The InputType values are compile-time constants, so this runs in plain JVM tests.)
 */
object SensitiveFieldFilter {

    /** True for password, visible-password, web-password and number-password input types. */
    fun isPasswordInputType(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** True if Parlance must not read this node's text at all. */
    fun isSensitive(isPassword: Boolean, isEditable: Boolean, inputType: Int): Boolean =
        isPassword || isEditable || isPasswordInputType(inputType)
}
