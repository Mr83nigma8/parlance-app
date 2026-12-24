package app.parlance.feature.reply

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** TEST DATA only. Checks Android 13+ clipboard sensitivity and SecurityException handling. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyClipboardTest {

    @Test
    fun copyToClipboardMarksClipAsSensitive() {
        val context = RuntimeEnvironment.getApplication()
        val text = "TEST DATA Let's grab coffee Friday evening"

        copyToClipboard(context, "Reply", text)

        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = checkNotNull(clipboard?.primaryClip)
        assertEquals(text, clip.getItemAt(0).text.toString())
        assertTrue(
            "Copied replies must be marked sensitive so Android hides clipboard previews",
            clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true,
        )
    }

    @Test
    fun copyAndReadClipboardSurviveSecurityException() {
        val refused = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.CLIPBOARD_SERVICE) {
                    throw SecurityException("TEST DATA clipboard access refused")
                } else {
                    super.getSystemService(name)
                }
        }

        copyToClipboard(refused, "Reply", "TEST DATA private reply")
        assertNull(readClipboardText(refused))
    }
}
