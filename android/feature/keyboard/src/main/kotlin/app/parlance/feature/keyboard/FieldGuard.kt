package app.parlance.feature.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Why Parlance Keyboard refuses to insert a reply into the box it's open over. */
enum class BlockReason {
    /** There's no text box here, or the app describes it in a way Parlance doesn't know. */
    NO_TEXT_FIELD,

    /** A password or PIN box. */
    PASSWORD,

    /** A box for a one-time, verification or other code. */
    ONE_TIME_CODE,

    /** A box for numbers only: numbers, phone numbers, dates and times. */
    NUMBER_ONLY,

    /** The app asked keyboards not to learn from this box, as incognito tabs do. */
    PRIVATE_FIELD,

    /** The owner's rules, or Parlance's starting rules, keep the keyboard out of this app (issue #167). */
    APP_NOT_ALLOWED,

    /** The rule for this app is still being read, which takes a moment. */
    CHECKING_APP,
}

/**
 * Decides whether Parlance Keyboard may insert a reply into a box. It looks only at what the app
 * says about the box in EditorInfo (its type, options, hint and label), never at the text already
 * in it. Ported from the visit-mode prototype (prototypes/keyboard-visit) and extended to refuse
 * number-only boxes (issue #27).
 */
object FieldGuard {

    // Hints and labels of code and PIN boxes. Whole words only, so "hotpot" and "spinach" pass.
    private val codeHint = Regex("\\b(one[- ]?time|otp|codes?|passcode|pin|2fa|two[- ]factor)\\b")

    /** Why insertion is refused in the box [info] describes, or null when it's allowed. */
    fun blockReason(info: EditorInfo?): BlockReason? =
        if (info == null) {
            BlockReason.NO_TEXT_FIELD
        } else {
            blockReason(info.inputType, info.imeOptions, info.hintText, info.label)
        }

    /** Why insertion is refused, or null when it's allowed. Checked in the order of [BlockReason]. */
    fun blockReason(
        inputType: Int,
        imeOptions: Int,
        hintText: CharSequence?,
        label: CharSequence? = null,
    ): BlockReason? {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val isText = inputClass == InputType.TYPE_CLASS_TEXT
        val isNumberOnly = inputClass == InputType.TYPE_CLASS_NUMBER ||
            inputClass == InputType.TYPE_CLASS_PHONE ||
            inputClass == InputType.TYPE_CLASS_DATETIME
        if (!isText && !isNumberOnly) return BlockReason.NO_TEXT_FIELD
        if (isPassword(inputClass, variation)) return BlockReason.PASSWORD
        if (looksLikeCode(hintText) || looksLikeCode(label)) return BlockReason.ONE_TIME_CODE
        if (isNumberOnly) return BlockReason.NUMBER_ONLY
        if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return BlockReason.PRIVATE_FIELD
        return null
    }

    private fun isPassword(inputClass: Int, variation: Int): Boolean = when (inputClass) {
        InputType.TYPE_CLASS_TEXT ->
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }

    private fun looksLikeCode(text: CharSequence?): Boolean =
        text != null && codeHint.containsMatchIn(text.toString().lowercase())
}
