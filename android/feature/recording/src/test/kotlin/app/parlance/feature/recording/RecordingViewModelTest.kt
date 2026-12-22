package app.parlance.feature.recording

import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedSender
import app.parlance.core.gateway.ChatReadOutcome
import app.parlance.core.gateway.ConversationMessage
import app.parlance.core.gateway.GeminiProblem
import app.parlance.core.gateway.ProfileDetail
import app.parlance.core.gateway.ProfileDetailKind
import app.parlance.core.gateway.ProfileReadOutcome
import app.parlance.core.gateway.Speaker
import app.parlance.core.model.Channel
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The recording screen's steps, on Android 17 with Robolectric. TEST DATA: everyone here is invented. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class RecordingViewModelTest {

    private lateinit var world: RecordingTestWorld

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        world = RecordingTestWorld()
    }

    @After
    fun tearDown() {
        world.close()
        Dispatchers.resetMain()
    }

    private fun reviewing(frames: Int = 3, personId: String? = null): RecordingViewModel {
        world.found = FramesResult.Found(testFrames(frames), leftOut = 0)
        val model = world.viewModel()
        model.open(personId)
        if (personId != null) waitUntil("the person") { model.person != null }
        model.onPicked(TEST_VIDEO)
        assertEquals(RecordingStep.REVIEW, model.step)
        return model
    }

    private fun them(text: String) = ConversationMessage(Speaker.THEM, text)
    private fun me(text: String) = ConversationMessage(Speaker.ME, text)
    private fun detail(kind: ProfileDetailKind, text: String, frame: Int = 0, platform: String? = null) =
        ProfileDetail(kind, text, frame, platform)

    // Finding frames

    @Test
    fun framesAreShownForReviewAndNothingIsSent() {
        val model = reviewing()

        assertEquals(setOf(0, 1, 2), model.ticked)
        assertTrue(world.chatReadings.isEmpty() && world.profileReadings.isEmpty())
        assertTrue(world.savedToGallery.isEmpty())
    }

    @Test
    fun cancelWhileFindingFramesGoesBackAndTheLateAnswerIsIgnored() {
        val gate = CompletableDeferred<Unit>()
        world.findingGate = gate
        val model = world.viewModel()
        model.open(null)
        model.onPicked(TEST_VIDEO)
        assertEquals(RecordingStep.FINDING_FRAMES, model.step)

        assertTrue(model.onBack())
        gate.complete(Unit)

        assertEquals(RecordingStep.PICK, model.step)
        assertTrue(model.frames.isEmpty())
    }

    @Test
    fun problemsWithTheVideoAreExplained() {
        val expected = mapOf(
            FramesResult.TooLong to RecordingNotice.TooLong,
            FramesResult.NothingClear to RecordingNotice.NothingClear,
            FramesResult.Unreadable to RecordingNotice.Unreadable,
        )
        for ((result, notice) in expected) {
            world.found = result
            val model = world.viewModel()
            model.open(null)
            model.onPicked(TEST_VIDEO)
            assertEquals(RecordingStep.PICK, model.step)
            assertEquals(notice, model.notice)
        }
    }

    @Test
    fun aSharedVideoStartsAtOnceAndOnlyOnce() {
        world.inbox.deliver(TEST_VIDEO)
        val model = world.viewModel()
        model.open(null)
        assertEquals(RecordingStep.REVIEW, model.step)
        assertNull(world.inbox.take())
    }

    // A chat

    @Test
    fun onlyTickedFramesAreSent() {
        world.chatAnswer = { ChatReadOutcome.Read(listOf(them("Hello there"))) }
        val model = reviewing()
        model.onTick(1)
        model.onReadChat()
        assertEquals(listOf(listOf(0, 2)), world.chatReadings)
    }

    @Test
    fun aLongRecordingIsReadInPartsAndJoined() {
        val chat = List(24) { if (it % 2 == 0) them("Message number $it about kites") else me("Answer number $it about lanterns") }
        // Each frame shows two messages.
        world.chatAnswer = { shown -> ChatReadOutcome.Read(shown.flatMap { listOf(chat[it * 2], chat[it * 2 + 1]) }) }
        val model = reviewing(frames = 12)
        assertEquals(2, model.chatRequests)

        model.onReadChat()

        assertEquals(listOf((0..9).toList(), (9..11).toList()), world.chatReadings)
        val read = model.chat!!
        assertEquals(chat.map { it.text }, read.messages.map { it.text })
        assertEquals(emptyList<String>(), read.gapsAfter)

        assertTrue(model.onUseChat())
        val handed = world.handoff.take()!!
        assertEquals(CaptureMethod.RECORDING, handed.method)
        assertEquals(CapturedSender.THEM, handed.messages[0].sender)
        assertEquals(CapturedSender.ME, handed.messages[1].sender)
        assertTrue("The frames are forgotten once the chat is handed over", model.frames.isEmpty())
    }

    @Test
    fun aGapIsQuoted() {
        world.chatAnswer = { shown ->
            if (0 in shown) ChatReadOutcome.Read(listOf(them("How was the market"), me("Busy but lovely")))
            else ChatReadOutcome.Read(listOf(them("See you on the ferry"), me("Bring a jacket")))
        }
        val model = reviewing(frames = 12)
        model.onReadChat()
        assertEquals(listOf("Busy but lovely"), model.chat!!.gapsAfter)
    }

    @Test
    fun tryingAgainAfterAProblemPaysOnlyForTheRest() {
        var working = false
        world.chatAnswer = { shown ->
            if (0 in shown || working) ChatReadOutcome.Read(listOf(them("Part with frame ${shown.first()} in it"))) else ChatReadOutcome.Failed(GeminiProblem.NoConnection)
        }
        val model = reviewing(frames = 12)
        model.onReadChat()
        assertEquals(RecordingStep.REVIEW, model.step)
        assertEquals(RecordingNotice.Gemini(GeminiProblem.NoConnection), model.notice)

        working = true
        world.chatReadings.clear()
        model.onReadChat()
        assertEquals("Only the part that failed is sent again", 1, world.chatReadings.size)
        assertEquals(RecordingStep.CHAT_READY, model.step)
    }

    @Test
    fun noMessagesIsExplained() {
        val model = reviewing()
        model.onReadChat()
        assertEquals(RecordingNotice.NoMessages, model.notice)
        assertFalse(model.onUseChat())
    }

    // A profile

    @Test
    fun acceptedDetailsAreSavedToThatPersonOnly() {
        val cleo = world.person("Cleo Marrowick")
        val other = world.person("Cleona Marrowick")
        world.profileAnswer = {
            ProfileReadOutcome.Read(
                listOf(
                    detail(ProfileDetailKind.HOBBY, "Restoring brass telescopes", frame = 1),
                    detail(ProfileDetailKind.INTEREST, "Vintage synthesizers", frame = 2),
                    detail(ProfileDetailKind.AGE, "34"),
                ),
            )
        }
        val model = reviewing(personId = cleo.value)
        model.onBuildProfile()
        waitUntil("details") { model.step == RecordingStep.DETAILS }
        assertEquals("Nothing is saved until he accepts it", 0, world.facts(cleo).size)

        val hobby = model.details.single { it.category == FactCategory.HOBBY }
        assertEquals(listOf(1), hobby.frames)
        model.onSaveDetail(hobby.id)
        model.onDismissDetail(model.details.single { it.category == FactCategory.INTEREST }.id)
        waitUntil("saved") { model.details.first { it.id == hobby.id }.status == DetailStatus.SAVED }

        val saved = world.facts(cleo).single()
        assertEquals("Restoring brass telescopes", saved.text)
        assertTrue(saved.confirmed)
        assertEquals(Provenance.INFERRED, saved.provenance)
        assertEquals(0, world.facts(other).size)
        assertTrue(model.details.any { it.kind == ProfileDetailKind.AGE && it.text.startsWith("Age 34 in ") })
    }

    @Test
    fun aUsernameNeedsItsAppAndIsLinkedToThePersonShown() {
        val cleo = world.person("Cleo Marrowick")
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.USERNAME, "@starlit.quokka"))) }
        val model = reviewing(personId = cleo.value)
        model.onBuildProfile()
        waitUntil("details") { model.step == RecordingStep.DETAILS }

        model.onSaveDetail(0)
        assertEquals(DetailError.NEEDS_PLATFORM, model.details[0].error)
        model.onPlatformChange(0, "Lanternly")
        model.onSaveDetail(0)
        waitUntil("linked") { model.details[0].status == DetailStatus.SAVED }
        assertEquals(cleo, runBlocking { world.vault.findByChannel(Channel("lanternly"), "starlit.quokka") })
    }

    @Test
    fun someoneElsesUsernameIsRefused() {
        val cleo = world.person("Cleo Marrowick")
        val other = world.person("Odran Velisk")
        runBlocking { world.vault.confirmLink(world.vault.proposeLink(other, Channel("lanternly"), "starlit.quokka")) }
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.USERNAME, "starlit.quokka", platform = "Lanternly"))) }
        val model = reviewing(personId = cleo.value)
        model.onBuildProfile()
        waitUntil("details") { model.step == RecordingStep.DETAILS }
        model.onSaveDetail(0)
        waitUntil("refused") { model.details[0].error != null }
        assertEquals(DetailError.TAKEN, model.details[0].error)
        assertEquals(other, runBlocking { world.vault.findByChannel(Channel("lanternly"), "starlit.quokka") })
    }

    @Test
    fun aRealNameReplacesTheUsernameHeWasUsing() {
        val id = world.person("starlit.quokka")
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.NAME, "Cleo"))) }
        val model = reviewing(personId = id.value)
        model.onBuildProfile()
        waitUntil("details") { model.step == RecordingStep.DETAILS }
        model.onSaveDetail(0)
        waitUntil("renamed") { model.person?.name == "Cleo" }
        assertEquals("Cleo", world.nameOf(id))
    }

    @Test
    fun aDifferentBirthdayIsOfferedAsAReplacement() {
        val cleo = world.person("Cleo Marrowick")
        runBlocking { world.vault.withConnection(cleo) { it.facts.add(FactCategory.BIRTHDAY, "March 3", Provenance.USER_ENTERED) } }
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.BIRTHDAY, "March 8"))) }
        val model = reviewing(personId = cleo.value)
        model.onBuildProfile()
        waitUntil("details") { model.step == RecordingStep.DETAILS }
        assertTrue(model.details.single().replaces != null)
        model.onSaveDetail(0)
        waitUntil("replaced") { model.details[0].status == DetailStatus.SAVED }
        assertEquals(listOf("March 8"), world.facts(cleo).map { it.text })
    }

    @Test
    fun whatsAlreadySavedIsntOfferedAgain() {
        val cleo = world.person("Cleo Marrowick")
        runBlocking { world.vault.withConnection(cleo) { it.facts.add(FactCategory.HOBBY, "Flying kites", Provenance.USER_ENTERED) } }
        world.profileAnswer = {
            ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.HOBBY, "flying kites"), detail(ProfileDetailKind.NAME, "Cleo Marrowick")))
        }
        val model = reviewing(personId = cleo.value)
        model.onBuildProfile()
        waitUntil("an answer") { model.notice != null }
        assertEquals(RecordingNotice.NothingNew, model.notice)
    }

    @Test
    fun aLongBioIsKeptWhole() {
        val cleo = world.person("Cleo Marrowick")
        val bio = "I build kites. ".repeat(60).trim()
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.BIO, bio))) }
        val model = reviewing(personId = cleo.value)
        model.onBuildProfile()
        waitUntil("details") { model.step == RecordingStep.DETAILS }
        assertEquals(bio, model.details.single().text)
        assertEquals(FactCategory.NOTE, model.details.single().category)
    }

    @Test
    fun nothingIsSuggestedForSomeoneUnder18() {
        val id = world.person("Someone Invented")
        world.profileAnswer = {
            ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.AGE, "17"), detail(ProfileDetailKind.HOBBY, "Skating")))
        }
        val model = reviewing(personId = id.value)
        model.onBuildProfile()
        waitUntil("an answer") { model.notice != null }
        assertEquals(RecordingNotice.Under18, model.notice)
        assertTrue(model.details.isEmpty())
    }

    @Test
    fun fromTheReplyScreenHeChoosesThePerson() {
        val cleo = world.person("Cleo Marrowick")
        world.person("Odran Velisk")
        world.profileAnswer = { ProfileReadOutcome.Read(listOf(detail(ProfileDetailKind.HOBBY, "Kites"))) }
        val model = reviewing()
        model.onBuildProfile()
        waitUntil("people") { model.step == RecordingStep.CHOOSE_PERSON }
        assertEquals(listOf("Cleo Marrowick", "Odran Velisk"), model.people.map { it.name })
        assertTrue("Nothing is sent before he chooses", world.profileReadings.isEmpty())
        model.onChoosePerson(cleo)
        waitUntil("details") { model.step == RecordingStep.DETAILS }
        assertEquals(cleo, model.person?.id)
    }

    // The gallery, and leaving

    @Test
    fun onlyTickedFramesAreSavedAndOnlyOnTap() {
        val model = reviewing()
        model.onTick(0)
        model.onSaveToGallery()
        assertEquals(listOf("TEST-FRAME-1", "TEST-FRAME-2"), world.savedToGallery.single().map { String(it.bytes) })
        assertEquals(RecordingNotice.Saved(2, 2), model.notice)
    }

    @Test
    fun withNothingTickedNothingHappens() {
        val model = reviewing(frames = 1)
        model.onTick(0)
        model.onReadChat()
        model.onBuildProfile()
        model.onSaveToGallery()
        assertEquals(RecordingStep.REVIEW, model.step)
        assertTrue(world.chatReadings.isEmpty() && world.profileReadings.isEmpty() && world.savedToGallery.isEmpty())
    }

    @Test
    fun choosingAnotherRecordingForgetsTheFrames() {
        val model = reviewing()
        model.onStartOver()
        assertEquals(RecordingStep.PICK, model.step)
        assertTrue(model.frames.isEmpty())
    }

    @Test
    fun nothingPrintsPersonalText() {
        val printed = listOf(
            DetailOffer(0, ProfileDetailKind.USERNAME, null, "starlit.quokka", listOf(0), platform = "Lanternly"),
            RecordedChat(emptyList(), listOf("Busy but lovely"), 0),
            RecordingPerson(world.person("Cleo Marrowick"), "Cleo Marrowick"),
        ).joinToString()
        for (secret in listOf("quokka", "Lanternly", "lovely", "Cleo")) assertFalse(secret in printed)
    }
}
