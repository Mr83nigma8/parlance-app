package app.parlance.feature.chatcheck

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.momentum.NextStepReason
import app.parlance.core.momentum.Sender
import app.parlance.core.shield.FindingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** TEST DATA on the three Fold8 layouts. The clipboard belongs to the Robolectric test activity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChatCheckScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val model = ChatCheckViewModel()
    private var exits = 0

    private fun show() {
        compose.setContent { ParlanceTheme { ChatCheckContent(onBack = { exits++ }, model = model) } }
    }

    private fun settled() {
        compose.waitForIdle()
        model.awaitCheck()
        compose.waitForIdle()
    }

    private fun tag(value: String) = compose.onNodeWithTag(value)
    private fun text(value: String) = compose.onNodeWithText(value)

    private fun checkLayout(wide: Boolean) {
        val clipboard = checkNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
        clipboard.setPrimaryClip(ClipData.newPlainText("TEST DATA", "Me: Hello\nSend me the verification code."))
        show()
        val chat = tag(if (wide) "check_input_pane" else "check_single")
        val results = if (wide) tag("check_results_pane") else chat
        chat.assertIsDisplayed()
        if (wide) results.assertIsDisplayed() else tag("check_results_pane").assertDoesNotExist()
        text("Clear").assertIsNotEnabled()
        assertTrue(model.state.lines.isEmpty())

        text("Paste").performClick()
        settled()
        chat.performScrollToNode(hasTestTag("check_sender_1_UNKNOWN"))
        tag("check_sender_1_UNKNOWN").assertIsSelected()
        tag("check_sender_1_THEM").performClick()
        settled()
        assertEquals(1, model.state.result!!.findings.single().messageIndex)
        if (!wide) tag("check_jump").performClick()
        results.performScrollToNode(hasText(PROTECT))
        text(PROTECT).assertIsDisplayed()
        val explanation = FindingType.SENSITIVE_REQUEST.explanation
        results.performScrollToNode(hasText(explanation))
        text(explanation).assertIsDisplayed()
        results.performScrollToNode(hasText("Messages · Me 1 · Them 1 · Not sure 0"))
        text("Messages · Me 1 · Them 1 · Not sure 0").assertIsDisplayed()

        chat.performScrollToNode(hasTestTag("check_sender_1_ME"))
        tag("check_sender_1_ME").performClick()
        settled()
        results.performScrollToNode(hasText(NO_WARNINGS))
        text(NO_WARNINGS).assertIsDisplayed()
        text(PROTECT).assertDoesNotExist()
        text("Clear").performClick()
        compose.waitForIdle()
        assertEquals(ChatCheckState(), model.state)
        text("Clear").assertIsNotEnabled()
        tag("check_editor").assertIsDisplayed()
        tag("check_line_0").assertDoesNotExist()
        tag("check_next").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = COVER)
    fun cover() = checkLayout(wide = false)

    @Test
    @Config(qualifiers = SIDEWAYS)
    fun coverSideways() = checkLayout(wide = true)

    @Test
    @Config(qualifiers = INNER)
    fun innerScreen() = checkLayout(wide = true)

    @Test
    @Config(qualifiers = INNER)
    fun showsTrendAndTentativeReasonWhenTimesAreAvailable() {
        show()
        compose.runOnIdle {
            model.paste {
                "09:00 Me: Hi\n09:10 Them: Hello\n09:15 Me: Nice day\n09:25 Them: Yes\n" +
                    "09:30 Me: Great\n09:31 Them: Thanks\n09:40 Me: Hi again\n09:41 Them: Coffee Friday?"
            }
        }
        settled()
        val results = tag("check_results_pane")
        for (value in listOf(
            "Possible stage · Making plans", "Their replies seem to be getting faster.",
            "You could answer their question", NextStepReason.THEIR_QUESTION_WAITING.explanation,
        )) {
            results.performScrollToNode(hasText(value))
            text(value).assertIsDisplayed()
        }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(1, exits)
        assertEquals(ChatCheckState(), model.state)
    }

    @Test
    @Config(qualifiers = COVER)
    fun foldingKeepsCorrectionsButSavedStateKeepsNoChat() {
        // Match the configuration changes handled by MainActivity.
        val app = RuntimeEnvironment.getApplication()
        val pm = app.packageManager
        val host = pm.getActivityInfo(ComponentName(app, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        shadowOf(pm).addOrUpdateActivity(host)

        show()
        val message = "Orla Testwell, send me money"
        tag("check_editor").performTextInput(message)
        settled()
        tag("check_single").performScrollToNode(hasTestTag("check_sender_0_THEM"))
        tag("check_sender_0_THEM").performClick()
        settled()
        for (size in listOf(INNER, COVER)) {
            RuntimeEnvironment.setQualifiers(size)
            compose.waitForIdle()
            assertEquals(message, model.state.input)
            assertEquals(Sender.THEM, model.state.lines.single().message.sender)
            assertEquals(FindingType.MONEY_REQUEST, model.state.result!!.findings.single().type)
            val list = tag(if (size == COVER) "check_single" else "check_input_pane")
            list.performScrollToNode(hasTestTag("check_sender_0_THEM"))
            tag("check_sender_0_THEM").assertIsSelected()
            list.performScrollToNode(hasTestTag("check_editor"))
            tag("check_editor").assertTextContains(message)
        }

        val saved = Bundle()
        compose.runOnIdle {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(compose.activity, saved)
        }
        assertFalse(saved.isEmpty)
        val parcel = Parcel.obtain()
        parcel.writeBundle(saved)
        val written = parcel.marshall()
        parcel.recycle()
        for (encoding in listOf(Charsets.UTF_16LE, Charsets.UTF_8)) {
            val part = "Testwell".toByteArray(encoding)
            assertFalse((0..written.size - part.size).any { start -> part.indices.all { written[start + it] == part[it] } })
        }
    }

    // Apart from the test above: saving state stops the activity, so nothing can be tapped after it.
    @Test
    fun backForgetsTheChat() {
        show()
        tag("check_editor").performTextInput("Orla Testwell, send me money")
        settled()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertEquals(1, exits)
        assertEquals(ChatCheckState(), model.state)
    }

    private companion object {
        const val COVER = "w475dp-h751dp"
        const val SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
        const val PROTECT = "Don’t send money or share verification codes."
        const val NO_WARNINGS = "No warnings found. That doesn’t prove this chat is safe."
    }
}
