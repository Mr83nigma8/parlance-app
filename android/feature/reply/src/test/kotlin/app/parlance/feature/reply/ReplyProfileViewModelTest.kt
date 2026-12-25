package app.parlance.feature.reply

import android.os.Looper
import app.parlance.core.common.CaptureMethod
import app.parlance.core.common.CapturedConversation
import app.parlance.core.common.CapturedMessage
import app.parlance.core.common.CapturedSender
import app.parlance.core.common.ChatSource
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.OwnUsername
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.gateway.PreparedReplyRequest
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplyRepository
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import app.parlance.core.gateway.Speaker
import app.parlance.core.gateway.SuggestedFact
import app.parlance.core.model.Channel
import app.parlance.core.model.ConnectionId
import app.parlance.core.model.FactCategory
import app.parlance.core.model.Provenance
import app.parlance.core.vault.ConnectionVault
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * ViewModel tests for issue #62 over the real X Vault logic (TEST ONLY unencrypted Robolectric DB):
 * profile selection, auto-detection, wrong-person firewall, openers, masking toggle, stale-ideas
 * detection, names-to-hide validation, quick-create, learned facts, and privacy.
 * All people, handles, notes and messages are invented TEST DATA.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ReplyProfileViewModelTest {

    private lateinit var testVault: ReplyTestVault
    private val captures = ConversationHandoff()
    private val usernames = FakeMyUsernames()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        testVault = ReplyTestVault()
    }

    @After
    fun tearDown() {
        testVault.close()
        Dispatchers.resetMain()
    }

    private fun viewModel(
        repository: ReplyRepository = FakeReplyRepository(
            ReplyOutcome.Suggestions(
                suggestions = listOf(ReplySuggestion("TEST DATA How is the telescope coming along?", "Uses confirmed hobby.")),
                learnedFacts = listOf(SuggestedFact("favorite_color", "Midnight teal")),
            ),
        ),
        vault: ConnectionVault = testVault.vault,
        shared: SharedConversationInbox = SharedConversationInbox(),
    ): ReplyViewModel = ReplyViewModel(
        repository = repository,
        chatReader = FakeChatReader(),
        keyboardHandoff = ReplyHandoff(),
        sharedConversations = shared,
        capturedConversations = captures,
        keyboardSetup = FakeKeyboardSetup(),
        screenshotPreparer = FakeScreenshotPreparer(),
        myUsernames = usernames,
        chatAreas = FakeChatAreaFrames(),
        vault = vault,
    )

    private fun waitUntil(timeoutMs: Long = 30_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out waiting for async vault/ViewModel state.")
            }
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    // ---- 1. Confirmed-only profile facts & wrong-person protection ----

    @Test
    fun sendsOnlyConfirmedDetailsForChosenPersonAndNeverOtherPersonsOrUnconfirmedFacts() {
        val ciciId = testVault.seedCici()
        testVault.seedCeline()
        val repo = FakeReplyRepository(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST DATA Sounds great!", null))),
        )
        val vm = viewModel(repo)

        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }

        vm.onConversationChange("Them: Hey there!")
        vm.onGetReplies()
        waitUntil { vm.state.outcome is ReplyOutcome.Suggestions }

        val sent = repo.requests.single()
        val factTexts = sent.profileFacts.map { it.text }
        assertTrue(ReplyTestPeople.CICI_HOBBY in factTexts)
        assertTrue(ReplyTestPeople.CICI_FOOD in factTexts)
        assertTrue(ReplyTestPeople.CICI_NICKNAME in factTexts)
        assertFalse("Unconfirmed INFERRED fact must never be sent", ReplyTestPeople.CICI_UNCONFIRMED_SECRET in factTexts)
        assertFalse("Unconfirmed IMPORTED fact must never be sent", ReplyTestPeople.CICI_IMPORTED_UNCONFIRMED in factTexts)
        assertFalse("Another person's note must never leak", ReplyTestPeople.CELINE_NOTE in factTexts)
        assertFalse("Another person's date idea must never leak", ReplyTestPeople.CELINE_DATE_IDEA in factTexts)
        assertTrue(sent.askForLearnedFacts)
    }

    @Test
    fun openingForSomeoneFromAnotherScreenChoosesOnlyThem() {
        val ciciId = testVault.seedCici()
        testVault.seedCeline()
        val vm = viewModel(shared = SharedConversationInbox().apply { deliverStart(ReplyStart(ciciId)) })
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        assertTrue(vm.state.isOpenerMode)
    }

    @Test
    fun switchingPeopleSendsOnlyTheSecondPersonsProfile() {
        val ciciId = testVault.seedCici()
        val celineId = testVault.seedCeline()
        val repo = FakeReplyRepository(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST DATA Sounds lovely!", null))),
        )
        val vm = viewModel(repo)

        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        vm.onSelectPerson(celineId)
        waitUntil { vm.state.selectedPerson?.id == celineId }

        vm.onConversationChange("Them: Free Saturday?")
        vm.onGetReplies()
        waitUntil { vm.state.outcome is ReplyOutcome.Suggestions }

        val factTexts = repo.requests.single().profileFacts.map { it.text }
        assertTrue(ReplyTestPeople.CELINE_NOTE in factTexts)
        assertTrue(ReplyTestPeople.CELINE_DATE_IDEA in factTexts)
        assertFalse(ReplyTestPeople.CICI_HOBBY in factTexts)
        assertFalse(ReplyTestPeople.CICI_FOOD in factTexts)
    }

    @Test
    fun switchingPersonMidRequestDropsLateSuggestionsAndLearnedFacts() {
        val ciciId = testVault.seedCici()
        val celineId = testVault.seedCeline()
        val gate = CompletableDeferred<ReplyOutcome>()
        val gatedRepo = object : ReplyRepository {
            override suspend fun suggestReplies(request: PreparedReplyRequest): ReplyOutcome = gate.await()
        }
        val vm = viewModel(gatedRepo)

        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        vm.onConversationChange("Them: Just got home from the observatory.")
        vm.onGetReplies()
        waitUntil { vm.state.work == ChatWork.GETTING_IDEAS }

        // Switch to Celine before Cici's reply returns.
        vm.onSelectPerson(celineId)
        waitUntil { vm.state.selectedPerson?.id == celineId }

        gate.complete(
            ReplyOutcome.Suggestions(
                suggestions = listOf(ReplySuggestion("TEST DATA Cici's late reply", null)),
                learnedFacts = listOf(SuggestedFact("note", "Cici's late learned fact")),
            ),
        )
        waitUntil { vm.state.work == null }

        assertNull("Late reply for Cici must be dropped under Celine", vm.state.outcome)
        assertTrue("Late learned facts for Cici must never show under Celine", vm.state.learnedFacts.isEmpty())
    }

    // ---- 2. Masking toggle for the chosen person ----

    @Test
    fun personNameNicknameAndHandleAreMaskedByDefaultAndUnmaskedWhenToggledOff() {
        val ciciId = testVault.seedCici()
        val repo = FakeReplyRepository(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST DATA Hi!", null))),
        )
        val vm = viewModel(repo)
        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        vm.onConversationChange("Them: Hi there!")
        vm.onNamesChange("ManualFriend")

        vm.onGetReplies()
        waitUntil { repo.requests.size == 1 }
        val maskedRequest = repo.requests[0]
        assertTrue(ReplyTestPeople.CICI_REAL in maskedRequest.names)
        assertTrue(ReplyTestPeople.CICI_NICKNAME in maskedRequest.names)
        assertTrue(ReplyTestPeople.CICI_HANDLE in maskedRequest.names)
        assertTrue("ManualFriend" in maskedRequest.names)

        vm.onToggleMaskPersonName(false)
        assertTrue("Toggling masking marks existing ideas stale", vm.state.ideasAreStale)
        vm.onGetReplies()
        waitUntil { repo.requests.size == 2 }
        val unmaskedRequest = repo.requests[1]
        assertFalse(ReplyTestPeople.CICI_REAL in unmaskedRequest.names)
        assertFalse(ReplyTestPeople.CICI_NICKNAME in unmaskedRequest.names)
        assertFalse(ReplyTestPeople.CICI_HANDLE in unmaskedRequest.names)
        assertTrue("Manually typed Names to hide still stay masked", "ManualFriend" in unmaskedRequest.names)
    }

    // ---- 3. Profile before chat (Start the conversation) ----

    @Test
    fun emptyChatWithChosenPersonOffersStartTheConversationOpenerMode() {
        val ciciId = testVault.seedCici()
        val repo = FakeReplyRepository(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST DATA What telescope are you restoring?", null))),
        )
        val vm = viewModel(repo)
        assertFalse(vm.state.canAsk)
        assertFalse(vm.state.isOpenerMode)

        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }

        assertTrue(vm.state.isOpenerMode)
        assertTrue(vm.state.canAsk)

        vm.onGetReplies()
        waitUntil { vm.state.outcome is ReplyOutcome.Suggestions }

        val sent = repo.requests.single()
        assertTrue(sent.isOpener)
        assertTrue(sent.messages.isEmpty())
        assertFalse(sent.askForLearnedFacts)
        assertTrue(sent.profileFacts.any { it.text == ReplyTestPeople.CICI_HOBBY })
    }

    // ---- 4. Auto-detection from #61 usernames (requires owner confirmation) ----

    @Test
    fun autoDetectsPersonByConfirmedUsernameFromWebsiteChatAndWaitsForConfirmation() {
        val ciciId = testVault.seedCici(channel = ReplyTestPeople.SITE_CHANNEL)
        val site = ChatSource("com.android.chrome", "nightowl-social.example")
        usernames.stored = listOf(OwnUsername("nightowl-social.example", "MyOwnerHandle"))
        captures.offer(
            CapturedConversation(
                messages = listOf(
                    CapturedMessage(ReplyTestPeople.CICI_HANDLE, CapturedSender.UNKNOWN),
                    CapturedMessage("TEST DATA Hey! Love your profile.", CapturedSender.UNKNOWN),
                    CapturedMessage("MyOwnerHandle", CapturedSender.UNKNOWN),
                    CapturedMessage("TEST DATA Thanks! Yours too.", CapturedSender.UNKNOWN),
                ),
                method = CaptureMethod.SCREEN_READING,
                source = site,
                names = listOf(ReplyTestPeople.CICI_HANDLE, "MyOwnerHandle"),
            ),
        )
        val repo = FakeReplyRepository(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST DATA What do you enjoy most?", null))),
        )
        val vm = viewModel(repo)

        waitUntil { vm.state.detectedPerson?.id == ciciId }
        assertNull("Profile must NOT be active until confirmed", vm.state.selectedPerson)
        assertEquals(ReplyTestPeople.CICI_REAL, vm.state.detectedPerson?.displayName)

        // Confirming selects Cici and clears the banner.
        vm.onConfirmDetectedPerson()
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        assertNull(vm.state.detectedPerson)
    }

    @Test
    fun dismissingAutoDetectedMatchKeepsProfileUnselected() {
        val ciciId = testVault.seedCici(channel = ReplyTestPeople.SITE_CHANNEL)
        val site = ChatSource("com.android.chrome", "nightowl-social.example")
        usernames.stored = listOf(OwnUsername("nightowl-social.example", "MyOwnerHandle"))
        captures.offer(
            CapturedConversation(
                messages = listOf(
                    CapturedMessage(ReplyTestPeople.CICI_HANDLE, CapturedSender.UNKNOWN),
                    CapturedMessage("TEST DATA Hi!", CapturedSender.UNKNOWN),
                    CapturedMessage("MyOwnerHandle", CapturedSender.UNKNOWN),
                    CapturedMessage("TEST DATA Hey!", CapturedSender.UNKNOWN),
                ),
                method = CaptureMethod.SCREEN_READING,
                source = site,
                names = listOf(ReplyTestPeople.CICI_HANDLE, "MyOwnerHandle"),
            ),
        )
        val vm = viewModel()
        waitUntil { vm.state.detectedPerson?.id == ciciId }

        vm.onDismissDetectedPerson()

        assertNull(vm.state.detectedPerson)
        assertNull(vm.state.selectedPerson)
    }

    // ---- 5. Learning from chat (unconfirmed suggestions only) ----

    @Test
    fun savingLearnedFactStoresUnconfirmedInferredFactOnChosenPersonOnly() {
        val ciciId = testVault.seedCici()
        val celineId = testVault.seedCeline()
        val vm = viewModel()

        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        vm.onConversationChange("Them: My favorite color is midnight teal.")
        vm.onGetReplies()
        waitUntil { vm.state.learnedFacts.isNotEmpty() }

        val item = vm.state.learnedFacts.single()
        assertEquals(FactCategory.FAVORITE_COLOR, item.category)
        assertEquals("Midnight teal", item.text)

        vm.onSaveLearnedFact(item.id)
        waitUntil { vm.state.learnedFacts.single().status == LearnedFactStatus.SAVED }

        val ciciFacts = testVault.facts(ciciId)
        val saved = ciciFacts.single { it.text == "Midnight teal" }
        assertEquals(Provenance.INFERRED, saved.provenance)
        assertFalse("Saved suggestion must stay unconfirmed until confirmed in People", saved.confirmed)
        assertTrue("Celine's facts must be completely untouched", testVault.facts(celineId).none { it.text == "Midnight teal" })
    }

    // ---- 6. No stale ideas (every kind of change tested) ----

    @Test
    fun everyKindOfChangeMarksShownIdeasStaleAndRefreshingClearsStaleness() {
        val ciciId = testVault.seedCici()
        val celineId = testVault.seedCeline()
        val repo = FakeReplyRepository(
            ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST DATA Sounds great!", null))),
        )
        val vm = viewModel(repo)

        fun askFresh() {
            vm.onGetReplies()
            waitUntil { vm.state.outcome is ReplyOutcome.Suggestions && !vm.state.ideasAreStale }
        }

        vm.onConversationChange("Them: Free Friday?\nMe: Maybe!")
        askFresh()
        assertFalse(vm.state.ideasAreStale)

        // 1. Edit text
        vm.onConversationChange("Them: Free Saturday?\nMe: Maybe!")
        assertTrue("Editing text must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 2. Flip a sender
        vm.onSwitchSpeaker(0)
        assertTrue("Flipping a sender must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 3. Swap all senders
        vm.onSwapSpeakers()
        assertTrue("Swapping senders must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 4. Remove a message, then undo
        vm.onRemoveMessage(1)
        assertTrue("Removing a message must mark ideas stale", vm.state.ideasAreStale)
        vm.onUndoRemoval()
        assertFalse("Undoing back to the exact sent chat clears staleness", vm.state.ideasAreStale)

        // 5. Add a message via paste
        vm.onPaste("Them: Tacos at 7?")
        assertTrue("Adding a message must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 6. Choose a person
        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        assertTrue("Choosing a person must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 7. Switch to a different person
        vm.onSelectPerson(celineId)
        waitUntil { vm.state.selectedPerson?.id == celineId }
        assertTrue("Switching to a different person must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 8. Change goal / tone
        vm.onGoalChange(ReplyGoal.MAKE_PLANS)
        assertTrue("Changing goal must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        vm.onToneChange(ReplyTone.PLAYFUL)
        assertTrue("Changing tone must mark ideas stale", vm.state.ideasAreStale)
        askFresh()

        // 9. Change Names to hide
        vm.onNamesChange("Sam")
        assertTrue("Changing Names to hide must mark ideas stale", vm.state.ideasAreStale)
        askFresh()
    }

    // ---- 7. Names-to-hide limits ----

    @Test
    fun reportsNamesTooLongAndOverTenCountInsteadOfDroppingSilently() {
        val vm = viewModel()
        val longName = "A".repeat(61)
        val twelveValid = (1..12).joinToString(", ") { "Person$it" }
        vm.onNamesChange("$longName, $twelveValid")

        assertEquals(1, vm.state.namesTooLongCount)
        assertEquals(2, vm.state.namesOverLimitCount)
    }

    // ---- 8. Quick-create person with confirmed username link & duplicate rejection ----

    @Test
    fun quickCreateWithUsernameGoesThroughLinkProposalAndSelectsPerson() {
        val vm = viewModel()
        vm.onOpenPersonPicker()
        vm.onStartCreatePerson()
        vm.onCreatePersonNameChange("TEST DATA Ottoline Brack")
        vm.onCreatePersonPlatformChange(ReplyPlatformChoice(other = true, otherName = "Lanternly"))
        vm.onCreatePersonHandleChange("starlit.quokka")

        vm.onSubmitCreatePerson()
        waitUntil { vm.state.personPicker is PersonPickerStep.ConfirmLink }

        val confirm = vm.state.personPicker as PersonPickerStep.ConfirmLink
        assertEquals("TEST DATA Ottoline Brack", confirm.personName)
        assertEquals("starlit.quokka", confirm.proposal.handle)
        assertEquals(Channel("lanternly"), confirm.proposal.channel)

        vm.onConfirmCreateLink()
        waitUntil { vm.state.selectedPerson?.displayName == "TEST DATA Ottoline Brack" }
        assertNull(vm.state.personPicker)
        assertEquals("starlit.quokka", vm.state.selectedPerson?.handles?.single()?.handle)
    }

    @Test
    fun quickCreateRefusesAlreadyLinkedUsernameWithoutNamingItsOwner() {
        testVault.seedCeline(channel = ReplyTestPeople.HINGE)
        val vm = viewModel()
        vm.onOpenPersonPicker()
        vm.onStartCreatePerson()
        vm.onCreatePersonNameChange("TEST DATA Someone Else")
        vm.onCreatePersonPlatformChange(ReplyPlatformChoice(listed = ReplyTestPeople.HINGE))
        vm.onCreatePersonHandleChange(ReplyTestPeople.CELINE_HANDLE)

        vm.onSubmitCreatePerson()
        waitUntil {
            val step = vm.state.personPicker as? PersonPickerStep.CreatePerson
            step != null && !step.busy && step.error != null
        }

        val step = vm.state.personPicker as PersonPickerStep.CreatePerson
        assertEquals(CreatePersonError.USERNAME_TAKEN, step.error)
    }

    // ---- 9. Vault LinkageError safety & privacy checks ----

    @Test
    fun vaultLinkageErrorShowsPlainErrorInsteadOfCrashing() {
        val brokenVault = object : ConnectionVault by EmptyTestVault() {
            override suspend fun connections() = throw UnsatisfiedLinkError("Simulated SQLCipher unavailable on JVM")
        }
        val vm = viewModel(vault = brokenVault)
        vm.onOpenPersonPicker()
        waitUntil { (vm.state.personPicker as? PersonPickerStep.ListPeople)?.loading == false }

        val step = vm.state.personPicker as PersonPickerStep.ListPeople
        assertEquals(PersonVaultError.UNAVAILABLE, step.error)
    }

    @Test
    fun toStringNeverLeaksNamesHandlesOrProfileTextAndMainCodeNeverLogsOrUsesTestVault() {
        val ciciId = testVault.seedCici()
        val vm = viewModel()
        vm.onSelectPerson(ciciId)
        waitUntil { vm.state.selectedPerson?.id == ciciId }
        vm.onConversationChange("Them: ${ReplyTestPeople.CICI_REAL} likes ${ReplyTestPeople.CICI_FOOD}")
        vm.onGetReplies()
        waitUntil { vm.state.learnedFacts.isNotEmpty() }

        val secrets = listOf(
            ReplyTestPeople.CICI_REAL,
            ReplyTestPeople.CICI_HANDLE,
            ReplyTestPeople.CICI_HOBBY,
            ReplyTestPeople.CICI_FOOD,
            "Midnight teal",
        )
        val outputs = listOf(
            vm.state.toString(),
            vm.state.selectedPerson.toString(),
            vm.state.learnedFacts.single().toString(),
        )
        for (secret in secrets) {
            for (shown in outputs) {
                assertFalse("toString() leaked '$secret': $shown", secret in shown)
            }
        }

        val mainSources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(mainSources.isNotEmpty())
        for (file in mainSources) {
            val text = file.readText()
            assertFalse("${file.name} must not log", Regex("""\bLog\.|println\(|printStackTrace|Timber""").containsMatchIn(text))
            assertFalse("${file.name} must not reference unencryptedVaultForTests", text.contains("unencryptedVaultForTests", ignoreCase = true))
        }
    }
}
