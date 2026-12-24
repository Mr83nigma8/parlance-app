package app.parlance

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.os.Looper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.parlance.core.vault.di.VaultEntryPoint
import app.parlance.feature.keyboard.*
import app.parlance.feature.keyboard.di.KeyboardDependencies
import app.parlance.feature.reply.ReplyScreenTags
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** TEST DATA. Real app navigation and Hilt bindings with a test SQLite vault and in-memory
 * Keystore stand-in. Awaiting physical-device verification of SQLCipher, Keystore and IME.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [37],
    shadows = [JourneyVaultModule::class, JourneyKeystore::class],
    instrumentedPackages = ["app.parlance.core.vault.di", "app.parlance.core.security"],
)
class CrossScreenJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test @Config(qualifiers = "w475dp-h751dp") fun peopleCover() = people()
    @Test @Config(qualifiers = "w751dp-h475dp") fun peopleSideways() = people()
    @Test @Config(qualifiers = "w739dp-h979dp") fun peopleInner() = people()
    @Test @Config(qualifiers = "w475dp-h751dp") fun topicCover() = topic()
    @Test @Config(qualifiers = "w751dp-h475dp") fun topicSideways() = topic()
    @Test @Config(qualifiers = "w739dp-h979dp") fun topicInner() = topic()
    @Test @Config(qualifiers = "w475dp-h751dp") fun keyboardCover() = keyboard()
    @Test @Config(qualifiers = "w751dp-h475dp") fun keyboardSideways() = keyboard()
    @Test @Config(qualifiers = "w739dp-h979dp") fun keyboardInner() = keyboard()

    private fun await(matcher: SemanticsMatcher) {
        ui.waitUntil(timeoutMillis = 15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tap(matcher: SemanticsMatcher) {
        await(matcher and isEnabled())
        if (ui.onAllNodes(matcher and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            ui.onNode(matcher).performScrollTo()
        }
        ui.onNode(matcher).performClick()
        ui.waitForIdle()
    }

    private fun back() {
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.waitForIdle()
    }

    private fun people() {
        val vault = EntryPointAccessors.fromApplication(ui.activity.applicationContext, VaultEntryPoint::class.java)
            .connectionVault() as JourneyVault
        vault.use {
            // A pre-existing namesake. Add the second through the real People screen.
            val first = runBlocking { vault.createConnection(TEST_NAME) }
            tap(hasText("People"))
            tap(hasTestTag("people_add_person"))
            ui.onNodeWithTag("people_add_name").performScrollTo().performTextInput(TEST_NAME)
            tap(hasTestTag("people_add_confirm"))
            await(hasTestTag("people_person_name"))
            val both = runBlocking { vault.connections() }
            assertEquals(listOf(TEST_NAME, TEST_NAME), both.map { it.displayName })
            assertNotEquals(first.id, both.last().id)
            back()
            // A narrow screen goes via the list. A wide screen already showed that list.
            if (ui.onAllNodesWithTag("people_list_pane").fetchSemanticsNodes().isNotEmpty()) back()
            tap(hasText("Keep in touch"))
            await(hasText("journey_test_1", substring = true))
            tap(hasText("journey_test_2", substring = true))
            tap(hasText("They just wrote"))
            await(hasText("An option for today"))
            // The recorded card comes before the picker and only this person has one.
            val recorded = ui.onAllNodesWithText("journey_test_2", substring = true)
            recorded.assertCountEquals(2)
            recorded[0].performScrollTo().performClick()
            val banner = hasAnyAncestor(hasTestTag(ReplyScreenTags.PERSON_BANNER))
            await(hasTestTag(ReplyScreenTags.PERSON_BANNER))
            ui.onNode(banner and hasText("journey_test_2", substring = true), useUnmergedTree = true).assertExists()
            ui.onNode(hasText("journey_test_1", substring = true), useUnmergedTree = true).assertDoesNotExist()
            ui.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performTextInput(TEST_MESSAGE)
            ui.runOnIdle { ui.activity.checkJourneyPrivacy() }
        }
    }

    private fun topic() {
        tap(hasText("Things to talk about"))
        await(hasText("Ask it my way"))
        val button = ui.onAllNodesWithText("Ask it my way")[0]
        val id = button.fetchSemanticsNode().config[SemanticsProperties.TestTag].removePrefix("topics_ask_")
        val card = hasAnyAncestor(hasTestTag("topics_prompt_" + id))
        val prompt = ui.onAllNodes(card and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)[0]
            .fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        assertTrue(prompt.isNotBlank())
        button.performScrollTo().performClick()
        await(hasTestTag(ReplyScreenTags.TOPIC))
        ui.onNodeWithTag(ReplyScreenTags.TOPIC).assertTextContains(prompt, substring = true)
        ui.onNodeWithTag(ReplyScreenTags.CONVERSATION).performScrollTo().performTextInput(TEST_MESSAGE)
        tap(hasText("Leave out"))
        ui.onNodeWithTag(ReplyScreenTags.TOPIC).assertDoesNotExist()
        ui.onNodeWithTag(ReplyScreenTags.CONVERSATION).assert(hasText(TEST_MESSAGE, substring = true))
        ui.runOnIdle { ui.activity.checkJourneyPrivacy(prompt) }
    }

    @Suppress("DEPRECATION") // Test-only launcher entry supplied by Robolectric.
    private fun keyboard() {
        val targetApp = "test.example.sundialchat"
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val entry = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = targetApp
                name = targetApp + ".Chat"
                exported = true
                enabled = true
                applicationInfo = ApplicationInfo().apply {
                    packageName = targetApp
                    enabled = true
                    flags = ApplicationInfo.FLAG_INSTALLED
                    nonLocalizedLabel = "TEST DATA Sundial"
                }
            }
            nonLocalizedLabel = "TEST DATA Sundial"
        }
        shadowOf(ui.activity.packageManager).addResolveInfoForIntent(launcher, entry)
        val keyboard = EntryPointAccessors.fromApplication(ui.activity.applicationContext, KeyboardDependencies::class.java)
        val rules = keyboard.keyboardAppRules()
        assertTrue(runBlocking { rules.allows(targetApp) })
        tap(hasText("Keyboard rules"))
        tap(hasTestTag("keyboard_rules_app_" + targetApp))
        tap(hasTestTag("keyboard_rules_mode_blocked"))
        await(hasText("Rule saved on this phone."))
        ui.onNodeWithTag("keyboard_rules_detail_status").assertTextContains("Blocked by you")
        back()
        val allowed = runBlocking { keyboard.keyboardAppRules().allows(targetApp) }
        assertFalse(allowed)
        assertTrue(runBlocking { rules.allows("test.example.otherchat") })

        // Same entry point, session and insertion guard as the service. Android's editor and
        // keyboard switching are stand-ins. Refusal must precede even asking for a connection.
        val handoff = keyboard.replyHandoff()
        handoff.offer(TEST_MESSAGE)
        val target = object : InputTarget {
            override fun editorInfo() = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT
                packageName = targetApp
            }
            override fun connection(): InputConnection = error("Blocked editor was accessed")
        }
        val session = KeyboardSession(
            handoff, target, KeyboardReturn(unexpected<KeyboardSwitcher>(), unexpected<Scheduler>()),
            appBlock = { if (allowed) null else BlockReason.APP_NOT_ALLOWED },
        )
        try {
            assertEquals(PanelState.Refused(BlockReason.APP_NOT_ALLOWED), session.panelState())
            assertEquals(InsertResult.REFUSED, session.insert())
            assertEquals(TEST_MESSAGE, handoff.peek())
            ui.runOnIdle { ui.activity.checkJourneyPrivacy(targetApp) }
        } finally {
            session.close()
            handoff.clear()
        }
    }
}
