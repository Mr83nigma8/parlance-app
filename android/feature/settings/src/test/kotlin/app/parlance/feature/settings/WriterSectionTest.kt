package app.parlance.feature.settings

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ChatGptConnect
import app.parlance.core.gateway.ChatGptModel
import app.parlance.core.gateway.ChatGptProblem
import app.parlance.core.gateway.ChatGptState
import app.parlance.core.gateway.Writer
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Who writes his replies, in Settings. The ChatGPT connection is a TEST FAKE: nothing here reaches OpenAI, and
 * signing in for real is awaiting physical-device verification.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class WriterSectionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class FakeConnect : ChatGptConnect {
        override val state = MutableStateFlow<ChatGptState>(ChatGptState.SignedOut)
        var open: (suspend (URI) -> Boolean)? = null
        var answered: (suspend () -> Unit)? = null
        var done: ((ChatGptProblem?) -> Unit)? = null
        var cancelled = 0
        var disconnected = 0

        override suspend fun refresh() = Unit

        override fun signIn(open: suspend (URI) -> Boolean, answered: suspend () -> Unit, done: (ChatGptProblem?) -> Unit) {
            this.open = open
            this.answered = answered
            this.done = done
            state.value = ChatGptState.SigningIn
        }

        override fun cancel() {
            cancelled++
            state.value = ChatGptState.SignedOut
        }

        override suspend fun choose(model: ChatGptModel) {
            state.value = (state.value as ChatGptState.Ready).copy(model = model.slug)
        }

        override suspend fun disconnect() {
            disconnected++
            state.value = ChatGptState.SignedOut
        }
    }

    private val chatGpt = FakeConnect()
    private val choice = SharedPreferencesWriterChoice(RuntimeEnvironment.getApplication())
    private val ready = ChatGptState.Ready(
        "test@example.com",
        listOf(ChatGptModel("gpt-9.2-sol", "TEST Sol"), ChatGptModel("gpt-9.2-astra", "TEST Astra")),
        "gpt-9.2-sol",
    )

    private fun show() {
        val model = WriterViewModel(chatGpt, choice)
        composeRule.setContent {
            ParlanceTheme { Column(Modifier.verticalScroll(rememberScrollState())) { WriterSection(model) } }
        }
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag)

    private fun tap(tag: String) = node(tag).performScrollTo().performClick()

    @Test
    fun signingInMakesChatGptTheWriterAndLeavesTheSwitch() {
        show()
        assertEquals("Gemini until he says so", Writer.GEMINI, choice.writer)
        node(WriterTags.SIGN_IN).assertTextContains("Sign in with ChatGPT")
        tap(WriterTags.SIGN_IN)
        node(WriterTags.CANCEL).performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle {
            chatGpt.state.value = ready
            chatGpt.done!!(null)
        }
        node(WriterTags.writer(Writer.CHATGPT)).performScrollTo().assertIsSelected()
        node(WriterTags.STATUS).performScrollTo().assertTextEquals("Signed in to ChatGPT as test@example.com")
        assertEquals(Writer.CHATGPT, choice.writer)

        tap(WriterTags.model("gpt-9.2-astra"))
        node(WriterTags.model("gpt-9.2-astra")).assertIsSelected()
        node(WriterTags.model("gpt-9.2-sol")).assertIsNotSelected()

        tap(WriterTags.writer(Writer.GEMINI))
        assertEquals(Writer.GEMINI, choice.writer)
        node(WriterTags.writer(Writer.GEMINI)).assertIsSelected()
    }

    @Test
    fun aSignInThatDidntWorkSaysWhyAndCanBeTriedAgain() {
        show()
        tap(WriterTags.SIGN_IN)
        composeRule.runOnIdle {
            chatGpt.state.value = ChatGptState.SignedOut
            chatGpt.done!!(ChatGptProblem.NOT_SIGNED_IN)
        }
        node(WriterTags.PROBLEM).assertTextEquals("You didn't finish signing in. Try again whenever you like.")
        assertEquals(Writer.GEMINI, choice.writer)
        tap(WriterTags.SIGN_IN)
        node(WriterTags.PROBLEM).assertDoesNotExist()
        tap(WriterTags.CANCEL)
        assertEquals(1, chatGpt.cancelled)
        node(WriterTags.SIGN_IN).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun anEndedSignInAsksForAnotherAndDisconnectingBringsGeminiBack() {
        choice.choose(Writer.CHATGPT)
        chatGpt.state.value = ChatGptState.SignInAgain("test@example.com")
        show()
        node(WriterTags.PROBLEM).assertTextEquals("ChatGPT needs you to sign in again. Until then, Gemini writes your replies.")
        node(WriterTags.SIGN_IN).assertTextContains("Sign in again")

        composeRule.runOnIdle { chatGpt.state.value = ChatGptState.NoPlanUse("test@example.com") }
        node(WriterTags.PROBLEM).assertTextContains("didn't let Parlance use your plan", substring = true)

        tap(WriterTags.DISCONNECT)
        assertEquals("Not before he confirms", 0, chatGpt.disconnected)
        node(WriterTags.CONFIRM_DISCONNECT).performClick()
        composeRule.waitForIdle()
        assertEquals(1, chatGpt.disconnected)
        assertEquals(Writer.GEMINI, choice.writer)
    }

    @Test
    fun thePageOpensInHisBrowserAndParlanceComesBackByItself() {
        val app = RuntimeEnvironment.getApplication()
        val browser = ComponentName("com.example.browser", "com.example.browser.Main")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(browser)
            addIntentFilterForActivity(
                browser,
                IntentFilter(Intent.ACTION_VIEW).apply {
                    addCategory(Intent.CATEGORY_DEFAULT)
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addDataScheme("https")
                },
            )
        }
        show()
        tap(WriterTags.SIGN_IN)
        val activity = composeRule.activity
        CoroutineScope(Dispatchers.Main).launch {
            assertTrue(chatGpt.open!!(URI("https://auth.example.com/authorize?state=TEST")))
            chatGpt.answered!!()
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        // The newest first.
        val back = shadowOf(activity).nextStartedActivity
        assertEquals(activity.javaClass.name, back.component!!.className)
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP, back.flags)
        assertNull("Nothing personal goes along", back.extras)

        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(Uri.parse("https://auth.example.com/authorize?state=TEST"), opened.data)
        assertEquals("Not the ChatGPT app", "com.example.browser", opened.`package`)
        assertTrue("A tab over Parlance", opened.hasExtra("android.support.customtabs.extra.SESSION"))
        assertEquals(SignInService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertFalse("test@example.com" in ready.toString())
    }
}
