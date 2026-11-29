package app.parlance.prototype.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FieldGuardTest {

    private val text = InputType.TYPE_CLASS_TEXT
    private val number = InputType.TYPE_CLASS_NUMBER

    @Test
    fun messageFieldIsAllowed() {
        assertNull(FieldGuard.blockReason(text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, 0, "Message"))
    }

    @Test
    fun emailFieldIsAllowed() {
        assertNull(FieldGuard.blockReason(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, null))
    }

    @Test
    fun textPasswordFieldsAreBlocked() {
        listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        ).forEach { variation ->
            assertEquals(BlockReason.PASSWORD, FieldGuard.blockReason(text or variation, 0, null))
        }
    }

    @Test
    fun numberPasswordFieldIsBlocked() {
        assertEquals(
            BlockReason.PASSWORD,
            FieldGuard.blockReason(number or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0, "PIN"),
        )
    }

    @Test
    fun oneTimeCodeFieldsAreBlocked() {
        listOf("Enter the verification code", "OTP", "One-time code", "2FA code", "Security code")
            .forEach { hint ->
                assertEquals(BlockReason.ONE_TIME_CODE, FieldGuard.blockReason(number, 0, hint))
            }
    }

    @Test
    fun wordsThatMerelyContainOtpAreAllowed() {
        assertNull(FieldGuard.blockReason(text, 0, "Hotpot night?"))
    }

    @Test
    fun fieldsThatAskForNoLearningAreBlocked() {
        assertEquals(
            BlockReason.PRIVATE_FIELD,
            FieldGuard.blockReason(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null),
        )
    }

    @Test
    fun placesWithoutATextFieldAreBlocked() {
        assertEquals(BlockReason.NO_TEXT_FIELD, FieldGuard.blockReason(InputType.TYPE_NULL, 0, null))
    }

    @Test
    fun passwordTakesPriorityOverOtherReasons() {
        assertEquals(
            BlockReason.PASSWORD,
            FieldGuard.blockReason(
                text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
                "Verification code",
            ),
        )
    }
}
