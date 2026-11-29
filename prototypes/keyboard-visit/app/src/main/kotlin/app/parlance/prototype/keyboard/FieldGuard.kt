package app.parlance.prototype.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Why the test keyboard refuses to insert text into the current field. */
enum class BlockReason { NO_TEXT_FIELD, PASSWORD, ONE_TIME_CODE, PRIVATE_FIELD }

/**
 * Decides whether the keyboard may insert text into a field, using only the
 * values the app reports in EditorInfo. Pure logic, so plain JVM tests cover it.
 */
object FieldGuard {

    private val oneTimeCodeHint = Regex(
        "\\b(one[- ]time|otp|verification code|security code|passcode|2fa|two[- ]factor|" +
            "authentication code|login code|sms code)\\b",
    )

    /** Returns why insertion is blocked, or null when it is allowed. */
    fun blockReason(inputType: Int, imeOptions: Int, hintText: CharSequence?): BlockReason? {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (inputClass == InputType.TYPE_NULL) return BlockReason.NO_TEXT_FIELD

        val isPassword = when (inputClass) {
            InputType.TYPE_CLASS_TEXT ->
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        if (isPassword) return BlockReason.PASSWORD

        val hint = hintText?.toString()?.lowercase().orEmpty()
        if (oneTimeCodeHint.containsMatchIn(hint)) return BlockReason.ONE_TIME_CODE

        // The app asked keyboards not to learn from this field (for example, incognito tabs).
        if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) {
            return BlockReason.PRIVATE_FIELD
        }
        return null
    }
}
