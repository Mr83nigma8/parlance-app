package app.parlance.feature.aboutyou

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Opening ChatGPT with the question. The app is a stand-in: only its real one can say what it does with shared text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AssistantsTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val chatGpt = ComponentName(CHATGPT_APP, "$CHATGPT_APP.Main")

    @Before
    fun onlyWhatsInstalledOpens() {
        shadowOf(app).checkActivities(true)
    }

    private fun install(vararg filters: IntentFilter) {
        packages.addActivityIfNotPresent(chatGpt)
        filters.forEach { packages.addIntentFilterForActivity(chatGpt, it) }
    }

    private val icon = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
    private val takesText = IntentFilter(Intent.ACTION_SEND).apply {
        addCategory(Intent.CATEGORY_DEFAULT)
        addDataType("text/plain")
    }

    private fun opened(): Intent = shadowOf(app).nextStartedActivity

    @Test
    fun theQuestionGoesIntoTheAppWhereItTakesText() {
        install(icon, takesText)
        assertTrue(askChatGpt(app, QUESTION))
        val intent = opened()
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals(CHATGPT_APP, intent.`package`)
        assertEquals(QUESTION, intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("And it's copied, for an empty box", QUESTION, clipboardText(app))
        assertNull("Opened once", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun otherwiseTheAppOpensAndHePastesIt() {
        install(icon)
        assertTrue(askChatGpt(app, QUESTION))
        assertEquals(chatGpt, opened().component)
        assertEquals(QUESTION, clipboardText(app))
    }

    @Test
    fun withoutTheAppItsWebsiteOpensAndWithoutABrowserHeIsTold() {
        assertFalse(askChatGpt(app, QUESTION))
        assertEquals("Still copied", QUESTION, clipboardText(app))

        val browser = ComponentName("com.example.browser", "com.example.browser.Main")
        packages.addActivityIfNotPresent(browser)
        packages.addIntentFilterForActivity(
            browser,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
            },
        )
        assertTrue(askChatGpt(app, QUESTION))
        assertEquals("https://chatgpt.com/", opened().dataString)
    }

    @Test
    fun anEmptyClipboardIsNothing() {
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        clipboard.clearPrimaryClip()
        assertNull(clipboardText(app))
        clipboard.setPrimaryClip(ClipData.newPlainText("TEST", "- TEST plays bass"))
        assertEquals("- TEST plays bass", clipboardText(app))
    }
}
