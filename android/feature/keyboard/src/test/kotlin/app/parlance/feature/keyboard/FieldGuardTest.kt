package app.parlance.feature.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The sensitive-box guard, ported from the prototype's tests (prototypes/keyboard-visit) and extended. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class FieldGuardTest {

    private val text = InputType.TYPE_CLASS_TEXT
    private val number = InputType.TYPE_CLASS_NUMBER

    @Test
    fun messageBoxesAreAllowed() {
        assertNull(FieldGuard.blockReason(text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE, 0, "Message"))
        assertNull(FieldGuard.blockReason(messageBox()))
    }

    @Test
    fun emailAndPlainTextBoxesAreAllowed() {
        assertNull(FieldGuard.blockReason(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, null))
        assertNull(FieldGuard.blockReason(text, 0, "Type a message", "Chat with Sam"))
    }

    @Test
    fun textPasswordBoxesAreRefused() {
        listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        ).forEach { variation ->
            assertEquals(BlockReason.PASSWORD, FieldGuard.blockReason(text or variation, 0, null))
        }
        assertEquals(BlockReason.PASSWORD, FieldGuard.blockReason(passwordBox()))
    }

    @Test
    fun numberPasswordBoxesAreRefused() {
        assertEquals(
            BlockReason.PASSWORD,
            FieldGuard.blockReason(number or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0, "PIN"),
        )
    }

    @Test
    fun oneTimeCodeBoxesAreRefused() {
        listOf("Enter the verification code", "OTP", "One-time code", "2FA code", "Security code", "Enter PIN")
            .forEach { hint ->
                assertEquals(hint, BlockReason.ONE_TIME_CODE, FieldGuard.blockReason(number, 0, hint))
                assertEquals(hint, BlockReason.ONE_TIME_CODE, FieldGuard.blockReason(text, 0, hint))
            }
    }

    @Test
    fun aCodeBoxIsFoundByItsLabelToo() {
        assertEquals(BlockReason.ONE_TIME_CODE, FieldGuard.blockReason(text, 0, null, "Login code"))
    }

    @Test
    fun wordsThatMerelyContainCodeWordsAreAllowed() {
        assertNull(FieldGuard.blockReason(text, 0, "Hotpot night?"))
        assertNull(FieldGuard.blockReason(text, 0, "Spinach or pinot?"))
        assertNull(FieldGuard.blockReason(text, 0, "Encoded thoughts"))
    }

    @Test
    fun numberOnlyBoxesAreRefused() {
        listOf(
            number,
            number or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE,
        ).forEach { inputType ->
            assertEquals(BlockReason.NUMBER_ONLY, FieldGuard.blockReason(inputType, 0, "Amount"))
        }
    }

    @Test
    fun boxesThatAskForNoLearningAreRefused() {
        assertEquals(
            BlockReason.PRIVATE_FIELD,
            FieldGuard.blockReason(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null),
        )
    }

    @Test
    fun placesWithoutATextBoxAreRefused() {
        assertEquals(BlockReason.NO_TEXT_FIELD, FieldGuard.blockReason(InputType.TYPE_NULL, 0, null))
        assertEquals(BlockReason.NO_TEXT_FIELD, FieldGuard.blockReason(null))
        // A kind of box Android doesn't define: refused rather than guessed at.
        assertEquals(BlockReason.NO_TEXT_FIELD, FieldGuard.blockReason(0x0000000f, 0, null))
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

    @Test
    fun aCodeTakesPriorityOverNumberOnly() {
        assertEquals(BlockReason.ONE_TIME_CODE, FieldGuard.blockReason(number, 0, "Verification code"))
    }

    @Test
    fun theGuardReadsWhatTheAppSaysAboutTheBoxInEditorInfo() {
        val incognito = messageBox().apply { imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
        val code = messageBox().apply { hintText = "SMS code" }

        assertEquals(BlockReason.PRIVATE_FIELD, FieldGuard.blockReason(incognito))
        assertEquals(BlockReason.ONE_TIME_CODE, FieldGuard.blockReason(code))
    }
}
