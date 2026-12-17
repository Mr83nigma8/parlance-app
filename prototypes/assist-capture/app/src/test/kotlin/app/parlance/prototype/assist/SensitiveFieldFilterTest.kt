package app.parlance.prototype.assist

import android.text.InputType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveFieldFilterTest {

    @Test
    fun everyKindOfPasswordFieldIsExcluded() {
        val passwords = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            // Flags such as "no suggestions" don't hide a password.
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        for (type in passwords) {
            assertTrue("input type $type", SensitiveFieldFilter.isPasswordInputType(type))
            assertTrue("input type $type", SensitiveFieldFilter.isSensitive(isPassword = false, isEditable = false, inputType = type))
        }
    }

    @Test
    fun ordinaryInputTypesAreNotPasswords() {
        val ordinary = listOf(
            InputType.TYPE_NULL,
            InputType.TYPE_CLASS_TEXT,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER,
            InputType.TYPE_CLASS_PHONE,
        )
        for (type in ordinary) assertFalse("input type $type", SensitiveFieldFilter.isPasswordInputType(type))
    }

    @Test
    fun fieldsMarkedAsPasswordsAreExcluded() {
        assertTrue(SensitiveFieldFilter.isSensitive(isPassword = true, isEditable = false, inputType = InputType.TYPE_NULL))
    }

    @Test
    fun anythingYouCanTypeInIsExcluded() {
        assertTrue(SensitiveFieldFilter.isSensitive(isPassword = false, isEditable = true, inputType = InputType.TYPE_CLASS_TEXT))
    }

    @Test
    fun ordinaryChatTextIsRead() {
        assertFalse(SensitiveFieldFilter.isSensitive(isPassword = false, isEditable = false, inputType = InputType.TYPE_NULL))
        assertFalse(SensitiveFieldFilter.isSensitive(isPassword = false, isEditable = false, inputType = InputType.TYPE_CLASS_TEXT))
    }
}
