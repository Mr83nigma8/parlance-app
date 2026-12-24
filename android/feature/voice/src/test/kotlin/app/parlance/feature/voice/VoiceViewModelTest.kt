package app.parlance.feature.voice

import android.net.Uri
import app.parlance.core.common.StyleHandoff
import app.parlance.core.security.AesGcmKeyWrapper
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA. All messages and participant names (Maren Solberg, Dorian Hale) are invented. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class VoiceViewModelTest {

    private val folder = Files.createTempDirectory("voice-vm-test").toFile()
    private var keystoreKey: SecretKey? = null
    private var nextReadResult: ChatImportReadResult = ChatImportReadResult.EmptyOrUnsupported
    private lateinit var repository: VoiceStyleRepository
    private val recorded = StyleHandoff()
    private lateinit var viewModel: VoiceViewModel

    private val fakeReader = object : VoiceChatFileReader {
        override suspend fun read(uri: Uri): ChatImportReadResult = nextReadResult
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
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
        viewModel = VoiceViewModel(repository, fakeReader, recorded)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        folder.deleteRecursively()
    }

    @Test
    fun pastingMessagesBuildsStyleClearsInputAndServesGuidance() = runBlocking {
        viewModel.onPastedTextChanged(
            """
            hey wanna grab tacos tonight haha 😂
            hey that sounds super fun haha 😂
            hey see you around 7 haha 😂
            hey cant wait haha 😂
            """.trimIndent(),
        )
        viewModel.learnFromPastedText()

        assertEquals("", viewModel.pastedText)
        assertEquals(VoiceNotice.Learned(4), viewModel.notice)
        val dating = viewModel.selectedStyle
        assertNotNull(dating)
        assertEquals(4, dating!!.profile.messageCount)

        val guidance = repository.guidance()
        assertNotNull(guidance)
        assertTrue(guidance!!.contains("lowercase"))
        assertTrue(guidance.contains("😂"))
    }

    @Test
    fun messagesFromARecordingTeachThePickedStyleOnce() {
        viewModel.selectStyle(VoicePresets.FRIENDS_KEY)
        recorded.offer(listOf("hey first note", "hey second note", "hey third note"))
        viewModel.learnFromRecording()
        viewModel.learnFromRecording()
        assertEquals(VoiceNotice.Learned(3), viewModel.notice)
        assertEquals(VoicePresets.FRIENDS_KEY, viewModel.selectedStyle!!.key)
        assertEquals(3, viewModel.selectedStyle!!.profile.messageCount)
        assertTrue(recorded.take().isEmpty())
    }

    @Test
    fun addingMoreWritingBlendsIntoExistingStyleAndIncreasesCount() {
        viewModel.onPastedTextChanged("hey first note\nhey second note\nhey third note")
        viewModel.learnFromPastedText()
        assertEquals(3, viewModel.selectedStyle!!.profile.messageCount)

        viewModel.onPastedTextChanged("hey fourth note\nhey fifth note")
        viewModel.learnFromPastedText()
        assertEquals(5, viewModel.selectedStyle!!.profile.messageCount)
    }

    @Test
    fun separateStylesStayIsolatedAcrossDatingFriendsAndCustom() = runBlocking {
        viewModel.selectStyle(VoicePresets.DATING_KEY)
        viewModel.onPastedTextChanged("hey wanna get coffee haha 😂\nhey sounds fun haha 😂\nhey see you soon haha 😂")
        viewModel.learnFromPastedText()

        viewModel.selectStyle(VoicePresets.FRIENDS_KEY)
        viewModel.onPastedTextChanged(
            "Good morning everyone.\nPlease check the schedule.\nSee you at noon.\nThanks for coming.",
        )
        viewModel.learnFromPastedText()

        viewModel.openAddCustomStyle()
        viewModel.onCustomStyleDraftChanged("Close Friends")
        viewModel.confirmCustomStyle()
        assertEquals("close friends", viewModel.selectedStyleKey)
        assertEquals("Close Friends", viewModel.selectedStyleLabel)
        viewModel.onPastedTextChanged("yo game night?\nyo bring snacks!\nyo lets go!")
        viewModel.learnFromPastedText()

        assertEquals(3, viewModel.styles.size)
        assertTrue(repository.guidance(VoicePresets.DATING_KEY)!!.contains("lowercase"))
        assertTrue(repository.guidance(VoicePresets.FRIENDS_KEY)!!.contains("period"))
        assertTrue(repository.guidance("Close Friends")!!.contains("yo"))
    }

    @Test
    fun importNeverGuessesOwnerAndLearnsOnlyFromConfirmedParticipant() = runBlocking {
        val raw = """
            12/20/26, 9:00 PM - Maren Solberg: hey wanna grab ramen haha 😂
            12/20/26, 9:01 PM - Maren Solberg: hey sounds amazing haha 😂
            12/20/26, 9:02 PM - Maren Solberg: hey see you soon haha 😂
            12/20/26, 9:03 PM - Dorian Hale: Good evening. Please let me know when you arrive.
            12/20/26, 9:04 PM - Dorian Hale: I have reserved a quiet table by the window.
            12/20/26, 9:05 PM - Dorian Hale: Thank you for confirming our plans tonight.
        """.trimIndent()
        nextReadResult = VoiceChatParser.parse(raw, zone = ZoneOffset.UTC)

        viewModel.onImportFilePicked(Uri.EMPTY)

        val pending = viewModel.pendingImport
        assertNotNull(pending)
        assertEquals(2, pending!!.participants.size)
        // Must NEVER pre-select a participant.
        assertNull(pending.selectedParticipantId)

        // Confirming without choosing a participant does nothing.
        viewModel.confirmImportParticipant()
        assertNotNull(viewModel.pendingImport)
        assertTrue(viewModel.styles.isEmpty())

        // Choose Maren (lowercase + haha + 😂) and confirm.
        val maren = pending.participants.first { it.displayName == "Maren Solberg" }
        viewModel.selectImportParticipant(maren.id)
        viewModel.confirmImportParticipant()

        assertNull("Imported chat must be dropped from memory immediately", viewModel.pendingImport)
        assertEquals(VoiceNotice.Learned(3), viewModel.notice)
        val guidance = repository.guidance()!!
        assertTrue(guidance.contains("lowercase"))
        assertFalse("Dorian's formal period style must not leak into Maren's style", guidance.contains("usually ends with a period"))
    }

    @Test
    fun cancellingImportDropsChatFromMemory() {
        val raw = "12/20/26, 9:00 PM - Maren Solberg: hey there"
        nextReadResult = VoiceChatParser.parse(raw, zone = ZoneOffset.UTC)
        viewModel.onImportFilePicked(Uri.EMPTY)
        assertNotNull(viewModel.pendingImport)

        viewModel.cancelImport()
        assertNull(viewModel.pendingImport)
        assertTrue(viewModel.styles.isEmpty())
    }

    @Test
    fun removingAndRestoringTraitUpdatesSummaryAndGuidance() = runBlocking {
        viewModel.onPastedTextChanged(
            "hey wanna grab tacos haha 😂\nhey sounds fun haha 😂\nhey see you soon haha 😂\nhey cant wait haha 😂",
        )
        viewModel.learnFromPastedText()
        val key = VoicePresets.DATING_KEY
        assertTrue(VoiceSummary.traitsFor(viewModel.selectedStyle!!).any { it.key == VoiceTraitKey.LOWERCASE })

        viewModel.removeTrait(key, VoiceTraitKey.LOWERCASE)
        assertFalse(VoiceSummary.traitsFor(viewModel.selectedStyle!!).any { it.key == VoiceTraitKey.LOWERCASE })
        assertFalse(repository.guidance(key)!!.contains("lowercase"))

        viewModel.restoreTraits(key)
        assertTrue(VoiceSummary.traitsFor(viewModel.selectedStyle!!).any { it.key == VoiceTraitKey.LOWERCASE })
        assertTrue(repository.guidance(key)!!.contains("lowercase"))
    }

    @Test
    fun pauseDisablesGuidanceAndResumeReenablesIt() = runBlocking {
        viewModel.onPastedTextChanged("hey sounds great\nhey see you there\nhey awesome")
        viewModel.learnFromPastedText()
        assertNotNull(repository.guidance())

        viewModel.togglePaused(true)
        assertTrue(viewModel.paused)
        assertNull(repository.guidance())

        viewModel.togglePaused(false)
        assertFalse(viewModel.paused)
        assertNotNull(repository.guidance())
    }

    @Test
    fun deleteOneStyleKeepsOtherStylesAndDeleteAllWipesStore() = runBlocking {
        viewModel.selectStyle(VoicePresets.DATING_KEY)
        viewModel.onPastedTextChanged("hey coffee?\nhey sounds good\nhey see ya")
        viewModel.learnFromPastedText()

        viewModel.selectStyle(VoicePresets.FRIENDS_KEY)
        viewModel.onPastedTextChanged("yo game night\nyo im in\nyo bring pizza")
        viewModel.learnFromPastedText()

        viewModel.requestDeleteStyle(VoicePresets.DATING_KEY)
        assertEquals(VoicePresets.DATING_KEY, viewModel.confirmDeleteStyleKey)
        viewModel.confirmDeleteStyle()
        assertEquals(listOf(VoicePresets.FRIENDS_KEY), viewModel.styles.map { it.key })
        assertEquals(VoiceNotice.StyleDeleted, viewModel.notice)

        viewModel.requestDeleteAll()
        assertTrue(viewModel.confirmDeleteAll)
        viewModel.confirmDeleteAll()
        assertTrue(viewModel.styles.isEmpty())
        assertEquals(VoiceNotice.AllDeleted, viewModel.notice)
        assertFalse(File(folder, VOICE_FILE_NAME).exists())
        assertNull(repository.guidance())
    }

    @Test
    fun unreadableStoreLocksScreenWithoutOverwritingFileUntilExplicitDelete() = runBlocking {
        viewModel.onPastedTextChanged("hey one\nhey two\nhey three")
        viewModel.learnFromPastedText()
        val savedFile = File(folder, VOICE_FILE_NAME)
        val savedBytes = savedFile.readBytes()

        // Simulate lost Keystore key on next launch.
        keystoreKey = null
        val reopened = VoiceViewModel(repository, fakeReader, recorded)
        assertTrue(reopened.storageUnreadable)
        assertTrue(savedBytes.contentEquals(savedFile.readBytes()))

        reopened.requestDeleteAll()
        reopened.confirmDeleteAll()
        assertFalse(reopened.storageUnreadable)
        assertFalse(savedFile.exists())
    }

    @Test
    fun toStringNeverRevealsMessagesOrParticipantNames() {
        val secret = "copper-falcon-secret-message"
        val raw = "12/20/26, 9:00 PM - Maren Solberg: $secret"
        nextReadResult = VoiceChatParser.parse(raw, zone = ZoneOffset.UTC)
        viewModel.onPastedTextChanged(secret)
        viewModel.onImportFilePicked(Uri.EMPTY)

        val printed = listOf(
            viewModel.toString(),
            viewModel.pendingImport.toString(),
            viewModel.pendingImport!!.participants.single().toString(),
        ).joinToString("\n")

        assertFalse(printed.contains(secret))
        assertFalse(printed.contains("Maren"))
        assertFalse(printed.contains("Solberg"))
    }
}
