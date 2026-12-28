package app.parlance.feature.reply

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.parlance.core.common.ConversationHandoff
import app.parlance.core.common.ReplyHandoff
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.gateway.ReplyOutcome
import app.parlance.core.gateway.ReplySuggestion
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w475dp-h751dp")
class FlakeHuntTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun replies() = FakeReplyRepository(ReplyOutcome.Suggestions(listOf(ReplySuggestion("TEST Friday can't come soon enough", null))))

    private fun model(replies: FakeReplyRepository, vault: app.parlance.core.vault.ConnectionVault = EmptyTestVault()) = ReplyViewModel(
        replies, FakeChatReader(), ReplyHandoff(), SharedConversationInbox(), ConversationHandoff(), FakeKeyboardSetup(),
        FakeScreenshotPreparer(), FakeMyUsernames(), FakeChatAreaFrames(), vault,
    )

    @Test
    fun taps() {
        Thread.setDefaultUncaughtExceptionHandler { t, e -> println("HUNT uncaught on ${t.name}: $e at ${e.stackTrace.take(6)}") }
        var current by mutableStateOf(model(replies()))
        var number by mutableStateOf(0)
        current.onConversationChange("Them: TEST You have no idea what you do to me")
        composeRule.setContent {
            ParlanceTheme { key(number) { ReplyScreen(onBack = {}, onOpenSettings = {}, viewModel = current) } }
        }
        var bad = 0
        repeat(250) { i ->
            val repo = replies()
            composeRule.runOnIdle {
                current = model(repo).also { it.onConversationChange("Them: TEST You have no idea what you do to me") }
                number = i + 1
            }
            composeRule.onNodeWithTag(ReplyScreenTags.GET_IDEAS).performScrollTo().performClick()
            val there = composeRule.onAllNodesWithTag(ReplyScreenTags.MAKE_SPICIER).fetchSemanticsNodes().size
            if (there != 1) {
                bad++
                println("HUNT taps $i: spicier=$there requests=${repo.requests.size} state=${current.state} stale=${current.state.ideasAreStale} can=${current.state.canAsk}")
            }
        }
        println("HUNT taps done, $bad bad")
    }

    @Test
    fun people() {
        Thread.setDefaultUncaughtExceptionHandler { t, e -> println("HUNT uncaught on ${t.name}: $e at ${e.stackTrace.take(6)}") }
        var bad = 0
        repeat(120) { i ->
            ReplyTestVault().use { people ->
                val cici = people.seedCici()
                val celine = people.seedCeline()
                val repo = replies()
                val vm = model(repo, people.vault)
                fun wait(what: String, done: () -> Boolean): Boolean {
                    val end = System.currentTimeMillis() + 6_000
                    while (!done()) {
                        shadowOf(Looper.getMainLooper()).idle()
                        if (System.currentTimeMillis() > end) {
                            bad++
                            println("HUNT people $i $what: work=${vm.state.work} error=${vm.state.personError} requests=${repo.requests.size} person=${vm.state.selectedPerson?.id == celine} state=${vm.state}")
                            return false
                        }
                        Thread.sleep(2)
                    }
                    return true
                }
                vm.onSelectPerson(cici)
                wait("first") { vm.state.selectedPerson?.id == cici }
                vm.onSelectPerson(celine)
                wait("second") { vm.state.selectedPerson?.id == celine }
                vm.onConversationChange("Them: Free Saturday?")
                vm.onGetReplies()
                wait("ideas") { vm.state.outcome is ReplyOutcome.Suggestions }
            }
        }
        println("HUNT people done, $bad bad")
    }
}
