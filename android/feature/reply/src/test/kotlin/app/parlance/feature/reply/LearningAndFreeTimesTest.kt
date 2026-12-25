package app.parlance.feature.reply

import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.common.UseLearning
import app.parlance.core.gateway.ReplyGoal
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import app.parlance.core.gateway.ReplyTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TEST DATA and fakes only. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class LearningAndFreeTimesTest {
    private val replies = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST Saturday at 2?", null))))
    private val learned = mutableListOf<String>()
    private var calendarReads = 0

    private fun model() = ReplyViewModel(
        replies, FakeChatReader(), ReplyHandoff(), SharedConversationInbox(), ConversationHandoff(), FakeKeyboardSetup(),
        FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), EmptyTestVault(),
        calendar = PhoneCalendar { _, _ -> calendarReads++; emptyList() },
        learning = object : UseLearning {
            override suspend fun favoriteTone() = "FUNNY"
            override suspend fun ideaUsed(tone: String) { learned += tone }
            override suspend fun ownMessageUsed(text: String) { learned += text }
        },
    )

    @Test
    fun hisUsualToneStartsAndOnlyHisOwnWordsAreLearned() {
        val model = model()
        assertEquals(ReplyTone.FUNNY, model.state.tone)
        model.onConversationChange("Them: TEST Hi")
        model.onGetReplies()
        model.onCopied(0)
        model.onDraftCheckChange("TEST my words")
        model.onDraftCheckCopied()
        model.onRewriteDraft()
        model.onUseRewrite(0)
        model.onDraftCheckCopied()
        assertEquals("Gemini's rewrite isn't his writing", listOf("FUNNY", "TEST my words"), learned)
    }

    @Test
    fun freeTimesAreReadOnlyWhenAskedAndUsedOnlyForPlans() {
        val model = model()
        model.onConversationChange("Them: TEST Drinks soon?")
        assertEquals(0, calendarReads)
        model.onUseFreeTimes()
        val offered = model.state.freeTimes!!
        assertTrue(offered.isNotEmpty())
        model.onRemoveFreeTime(0)
        model.onGetReplies()
        assertTrue("Not for a chat that isn't about meeting", replies.requests.last().freeTimes.isEmpty())
        model.onGoalChange(ReplyGoal.MAKE_PLANS)
        model.onGetReplies()
        assertEquals(offered.drop(1).map { it.inWords() }, replies.requests.last().freeTimes)
    }
}
