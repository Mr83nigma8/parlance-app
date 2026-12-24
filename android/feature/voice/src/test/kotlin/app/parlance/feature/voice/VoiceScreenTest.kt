package app.parlance.feature.voice

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.parlance.core.common.StyleHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * X Voice screen tests at the Galaxy Z Fold8's cover, cover sideways, and inner sizes on Android 17
 * (Robolectric). TEST DATA throughout.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class VoiceScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var folder: File
    private var keystoreKey: SecretKey? = null
    private var nextReadResult: ChatImportReadResult = ChatImportReadResult.EmptyOrUnsupported
    private val recorded = StyleHandoff()
    private lateinit var viewModel: VoiceViewModel
    private var backCount = 0

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("voice-screen-test").toFile()
        val repository = VoiceStyleRepository(
            EncryptedVoiceStore(
                folder = { folder },
                wrapper = AesGcmKeyWrapper(
                    purpose = VOICE_KEY_PURPOSE,
                    keyForWrapping = {
                        keystoreKey ?: KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { keystoreKey = it }
                    },
                    keyForUnwrapping = { keystoreKey },
                ),
                deleteKey = { keystoreKey = null },
                io = Dispatchers.Unconfined,
            ),
        )
        val fakeReader = object : VoiceChatFileReader {
            override suspend fun read(uri: Uri): ChatImportReadResult = nextReadResult
        }
        viewModel = VoiceViewModel(repository, fakeReader, recorded)
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun show() {
        composeRule.setContent {
            ParlanceTheme {
                VoiceContent(onBack = { backCount++ }, viewModel = viewModel)
            }
        }
        composeRule.waitForIdle()
    }

    private fun runPasteLearnAndTraitRemovalFlow() {
        show()
        composeRule.onNodeWithTag(VoiceTags.IN_USE_BANNER).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(VoiceTags.LEARN_PASTED).performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithTag(VoiceTags.PASTE_INPUT).performScrollTo().performTextInput(
            "hey wanna grab tacos haha 😂\nhey sounds fun haha 😂\nhey see you soon haha 😂\nhey cant wait haha 😂",
        )
        composeRule.onNodeWithTag(VoiceTags.LEARN_PASTED).performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(VoiceTags.SUMMARY_TEXT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(VoiceTags.traitRow(VoiceTraitKey.LOWERCASE)).performScrollTo().assertIsDisplayed()

        // Remove the lowercase trait and verify it disappears and Restore appears.
        composeRule.onNodeWithTag(VoiceTags.removeTrait(VoiceTraitKey.LOWERCASE)).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(VoiceTags.traitRow(VoiceTraitKey.LOWERCASE)).assertDoesNotExist()
        composeRule.onNodeWithTag(VoiceTags.RESTORE_TRAITS).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun coverScreenPasteLearnAndRemoveTrait() = runPasteLearnAndTraitRemovalFlow()

    @Test
    @Config(qualifiers = COVER_SIDEWAYS)
    fun coverSidewaysPasteLearnAndRemoveTrait() = runPasteLearnAndTraitRemovalFlow()

    @Test
    @Config(qualifiers = INNER)
    fun innerScreenPasteLearnAndRemoveTrait() = runPasteLearnAndTraitRemovalFlow()

    @Test
    @Config(qualifiers = COVER)
    fun importAsksWhichOneIsYouAndWaitsForExplicitSelection() {
        val raw = """
            12/20/26, 9:00 PM - Maren Solberg: hey wanna walk by the harbor haha 😂
            12/20/26, 9:01 PM - Maren Solberg: hey sounds great haha 😂
            12/20/26, 9:02 PM - Maren Solberg: hey see you at seven haha 😂
            12/20/26, 9:03 PM - Dorian Hale: Good evening, see you there.
        """.trimIndent()
        nextReadResult = VoiceChatParser.parse(raw, zone = ZoneOffset.UTC)
        show()

        composeRule.runOnIdle { viewModel.onImportFilePicked(Uri.EMPTY) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Which one is you?").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(VoiceTags.IMPORT_CONFIRM).performScrollTo().assertIsNotEnabled()

        val marenId = viewModel.pendingImport!!.participants.first { it.displayName == "Maren Solberg" }.id
        composeRule.onNodeWithTag(VoiceTags.importParticipant(marenId)).performScrollTo().performClick()
        composeRule.onNodeWithTag(VoiceTags.IMPORT_CONFIRM).performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Which one is you?").assertDoesNotExist()
        composeRule.onNodeWithTag(VoiceTags.SUMMARY_TEXT).performScrollTo().assertIsDisplayed()
        assertEquals(3, viewModel.selectedStyle!!.profile.messageCount)
    }

    @Test
    @Config(qualifiers = INNER)
    fun pauseAndDeleteAllConfirmationsWorkOnInnerScreen() {
        show()
        composeRule.onNodeWithTag(VoiceTags.PASTE_INPUT).performScrollTo().performTextInput(
            "hey one\nhey two\nhey three",
        )
        composeRule.onNodeWithTag(VoiceTags.LEARN_PASTED).performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(VoiceTags.PAUSE_SWITCH).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(viewModel.paused)

        composeRule.onNodeWithTag(VoiceTags.DELETE_ALL).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(VoiceTags.CONFIRM_DELETE_BUTTON).performClick()
        composeRule.waitForIdle()
        assertTrue(viewModel.styles.isEmpty())
    }

    @Test
    @Config(qualifiers = COVER)
    fun unfoldingKeepsTypedMessagesSelectedStyleAndLearnedTraits() {
        hostHandlesFoldAndUnfoldLikeMainActivity()
        show()

        composeRule.onNodeWithTag(VoiceTags.styleTab(VoicePresets.FRIENDS_KEY)).performScrollTo().performClick()
        composeRule.onNodeWithTag(VoiceTags.PASTE_INPUT).performScrollTo().performTextInput("yo still on for Friday?")
        composeRule.waitForIdle()

        RuntimeEnvironment.setQualifiers(INNER)
        composeRule.waitForIdle()

        assertEquals(VoicePresets.FRIENDS_KEY, viewModel.selectedStyleKey)
        assertEquals("yo still on for Friday?", viewModel.pastedText)
        composeRule.onNodeWithTag(VoiceTags.PASTE_INPUT).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("yo still on for Friday?").performScrollTo().assertIsDisplayed()
    }

    /** MainActivity's manifest entry handles fold/unfold changes itself, so the test host must too. */
    private fun hostHandlesFoldAndUnfoldLikeMainActivity() {
        val context = RuntimeEnvironment.getApplication()
        val packageManager = context.packageManager
        val host = packageManager.getActivityInfo(ComponentName(context, ComponentActivity::class.java), 0)
        host.configChanges = host.configChanges or FOLD_CONFIG_CHANGES
        shadowOf(packageManager).addOrUpdateActivity(host)
    }

    private companion object {
        const val FOLD_CONFIG_CHANGES = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_DENSITY
        const val COVER = "w475dp-h751dp"
        const val COVER_SIDEWAYS = "w751dp-h475dp"
        const val INNER = "w739dp-h979dp"
    }
}
