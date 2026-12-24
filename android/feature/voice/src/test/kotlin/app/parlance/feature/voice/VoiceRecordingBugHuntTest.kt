package app.parlance.feature.voice

import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.StyleHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.security.AesGcmKeyWrapper
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** TEST DATA only. Verifies StyleHandoff target binding across recreation and all Fold8 sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class VoiceRecordingBugHuntTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val folder = Files.createTempDirectory("voice-recording-hunt").toFile()
    private var keystoreKey: SecretKey? = null
    private lateinit var repository: VoiceStyleRepository
    private val handoff = StyleHandoff()
    private val fakeReader = object : VoiceChatFileReader {
        override suspend fun read(uri: Uri): ChatImportReadResult = ChatImportReadResult.EmptyOrUnsupported
    }

    @Before
    fun setUp() {
        repository = VoiceStyleRepository(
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
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun recordingLearnsIntoLaunchingStyleEvenAfterViewModelRecreation() {
        val firstVm = VoiceViewModel(repository, fakeReader, handoff)
        idle()
        // Seed Dating style so activeStyleKey on disk is "dating".
        firstVm.onPastedTextChanged("TEST DATA hey grab coffee tonight?\nTEST DATA sounds awesome!")
        firstVm.learnFromPastedText()
        idle()
        assertEquals(2, firstVm.styles.single { it.key == VoicePresets.DATING_KEY }.profile.messageCount)

        // Owner selects unsaved Friends style and taps Add from a screen recording.
        firstVm.selectStyle(VoicePresets.FRIENDS_KEY)
        firstVm.onStartRecording()
        assertFalse(handoff.toString().contains("Friends"))

        // Recording screen offers only the owner's own messages.
        handoff.offer(listOf("TEST DATA yo see you at the game", "TEST DATA bringing snacks bro"))

        // Simulate activity/ViewModel recreation after a trip to another app: refresh loads Dating as active.
        val recreatedVm = VoiceViewModel(repository, fakeReader, handoff)
        idle()
        assertEquals(VoicePresets.DATING_KEY, recreatedVm.selectedStyleKey)

        recreatedVm.learnFromRecording()
        idle()

        assertEquals(VoicePresets.FRIENDS_KEY, recreatedVm.selectedStyleKey)
        assertEquals(2, recreatedVm.styles.single { it.key == VoicePresets.DATING_KEY }.profile.messageCount)
        assertEquals(2, recreatedVm.styles.single { it.key == VoicePresets.FRIENDS_KEY }.profile.messageCount)
        assertEquals(VoiceNotice.Learned(2), recreatedVm.notice)

        // Calling again (e.g. after fold or resume) must never learn twice.
        recreatedVm.learnFromRecording()
        idle()
        assertEquals(2, recreatedVm.styles.single { it.key == VoicePresets.FRIENDS_KEY }.profile.messageCount)
    }

    @Test
    fun backingOutWithoutMessagesClearsPreparedStyle() {
        val vm = VoiceViewModel(repository, fakeReader, handoff)
        idle()
        vm.openAddCustomStyle()
        vm.onCustomStyleDraftChanged("Work Crew")
        vm.confirmCustomStyle()
        vm.onStartRecording()

        // Owner backed out of Recording without learning: handoff has no messages.
        vm.learnFromRecording()
        idle()
        assertNull(vm.notice)

        // Later delivery without a prepared style uses the current selected style (Dating), not Work Crew.
        vm.selectStyle(VoicePresets.DATING_KEY)
        handoff.offer(listOf("TEST DATA Friday works great for me"))
        vm.learnFromRecording()
        idle()

        assertEquals(VoicePresets.DATING_KEY, vm.selectedStyleKey)
        assertNotNull(vm.styles.firstOrNull { it.key == VoicePresets.DATING_KEY })
        assertNull(vm.styles.firstOrNull { it.key == "work_crew" })
    }

    @Test @Config(qualifiers = "w475dp-h751dp") fun recordingFlowCover() = exerciseRecordingLaunch()
    @Test @Config(qualifiers = "w751dp-h475dp") fun recordingFlowSideways() = exerciseRecordingLaunch()
    @Test @Config(qualifiers = "w739dp-h979dp") fun recordingFlowInner() = exerciseRecordingLaunch()

    private fun exerciseRecordingLaunch() {
        val vm = VoiceViewModel(repository, fakeReader, handoff)
        idle()
        var launched = 0
        compose.setContent {
            ParlanceTheme {
                VoiceContent(onBack = {}, viewModel = vm, onAddRecording = { launched++ })
            }
        }
        compose.onNodeWithTag(VoiceTags.styleTab(VoicePresets.FRIENDS_KEY)).performScrollTo().performClick()
        compose.onNodeWithTag(VoiceTags.ADD_RECORDING).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, launched)

        handoff.offer(listOf("TEST DATA on my way now", "TEST DATA save me a seat"))
        val recreated = VoiceViewModel(repository, fakeReader, handoff)
        idle()
        recreated.learnFromRecording()
        idle()
        assertEquals(VoicePresets.FRIENDS_KEY, recreated.selectedStyleKey)
        assertEquals(2, recreated.styles.single { it.key == VoicePresets.FRIENDS_KEY }.profile.messageCount)
    }
}
