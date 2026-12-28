package app.parlance.feature.chatcheck

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.momentum.ChatMessage
import app.parlance.core.momentum.Sender
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Chat check in short, as Reply ideas shows it. TEST DATA only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatSignalsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var chat by mutableStateOf(emptyList<ChatMessage>())

    private fun show() = compose.setContent {
        ParlanceTheme { ChatSignals(chat) { step -> Text("TEST action for $step") } }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun itSaysWhatHeCouldDoNextOnceASenderIsKnown() {
        chat = listOf(ChatMessage(Sender.UNKNOWN, "TEST Are you free on Friday?"))
        show()
        chat = listOf(ChatMessage(Sender.THEM, "TEST Are you free on Friday?"))
        waitFor("You could answer their question")
        compose.onNodeWithText("TEST action for ANSWER_THEIR_QUESTION").assertIsDisplayed()
        compose.onNodeWithText("Don’t send money or share verification codes.").assertDoesNotExist()

        // Nobody known to have written: nothing to say.
        chat = listOf(ChatMessage(Sender.UNKNOWN, "TEST Something else"))
        compose.waitUntil(10_000) { compose.onAllNodesWithText("What now?").fetchSemanticsNodes().isEmpty() }
    }

    /** It used to come a moment later and push the button under it away (2026-12-28). */
    @Test
    fun itComesWithTheChat() {
        chat = listOf(ChatMessage(Sender.THEM, "TEST Are you free on Friday?"))
        show()
        compose.onNodeWithText("You could answer their question").assertIsDisplayed()
    }

    @Test
    fun aLongChatIsWorkedOutToo() {
        chat = List(60) { ChatMessage(if (it % 2 == 0) Sender.ME else Sender.THEM, "TEST Are you free on Friday? $it") }
        show()
        waitFor("You could answer their question")
    }

    @Test
    fun aRequestForACodeWarnsHimAndOffersNoNextMove() {
        chat = listOf(ChatMessage(Sender.ME, "TEST Hey"), ChatMessage(Sender.THEM, "TEST Please send me the verification code now."))
        show()
        waitFor("Don’t send money or share verification codes.")
        compose.onNodeWithTag(CHAT_SIGNALS_TAG).assertIsDisplayed()
        compose.onNodeWithText("TEST action", substring = true).assertDoesNotExist()
    }
}
