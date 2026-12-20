package app.parlance.feature.connections

import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import app.parlance.core.designsystem.adaptive.PaneLayout
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.core.model.ConnectionId
import app.parlance.core.vault.ConnectionVault
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * The People screens on the JVM with Robolectric, on Android 17 (SDK 37), over X Vault's real logic
 * on a TEST ONLY unencrypted database. The ViewModel gets the test activity's saved state, as Hilt
 * gives it the app's, so saved-state checks see what the app would save.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
abstract class PeopleTestBase {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    internal val people = PeopleTestVault()
    internal lateinit var model: PeopleViewModel

    /** How many times People asked to be left. */
    protected var leftPeople = 0

    /**
     * Shows People. With [paneLayout], the test decides the layout and can change it, as folding
     * and unfolding the phone does; without it, the window's size decides.
     */
    internal fun showPeople(vault: ConnectionVault = people.vault, paneLayout: (() -> PaneLayout)? = null) {
        composeRule.setContent {
            ParlanceTheme {
                val created = viewModel { PeopleViewModel(vault, createSavedStateHandle()) }
                model = created
                if (paneLayout == null) {
                    PeopleScreen(onBack = { leftPeople++ }, viewModel = created)
                } else {
                    PeopleScreen(viewModel = created, onBack = { leftPeople++ }, paneLayout = paneLayout())
                }
            }
        }
        waitFor { model.list !is ListState.Loading }
    }

    internal fun node(tag: String) = composeRule.onNodeWithTag(tag)

    internal fun text(value: String) = composeRule.onNodeWithText(value)

    /** Taps a node, scrolling it into view first when it's inside a scrolling area. */
    internal fun tap(tag: String) {
        val scrolls = composeRule.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasScrollAction()))
            .fetchSemanticsNodes().isNotEmpty()
        if (scrolls) node(tag).performScrollTo()
        node(tag).performClick()
        composeRule.waitForIdle()
    }

    /** Taps a node outside any scrolling area, such as a dialog's buttons. */
    internal fun click(tag: String) {
        node(tag).performClick()
        composeRule.waitForIdle()
    }

    /**
     * Waits for the vault. Its queries run on Room's background threads and their answers come back
     * to the main thread as messages. On Robolectric the test itself runs on the main thread, and
     * Compose's waitUntil only sleeps between checks, so each check first runs the main looper's
     * waiting messages, as Android's main thread does on its own on the phone.
     */
    internal fun waitFor(condition: () -> Boolean) {
        try {
            composeRule.waitUntil(timeoutMillis = TIMEOUT_MILLIS) {
                shadowOf(Looper.getMainLooper()).idle()
                condition()
            }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("Waited ${TIMEOUT_MILLIS / 1_000} s with the screens at ${screenState()}${recentWarnings()}", timeout)
        }
        composeRule.waitForIdle()
    }

    /** Where the screens are, by state class only: nothing about anyone. */
    private fun screenState(): String {
        if (!::model.isInitialized) return "no ViewModel yet"
        fun name(value: Any?) = value?.let { it::class.simpleName } ?: "none"
        return "list=${name(model.list)}, page=${name(model.page)}, dialog=${name(model.dialog)}, " +
            "flow=${name(model.flow)}, adding=${model.adding != null}, busy=${model.busy}, notice=${model.notice}"
    }

    /** Recent warnings and errors in Android's log, such as SQLite's, to show why a wait failed. */
    private fun recentWarnings(): String {
        val lines = ShadowLog.getLogs().filter { it.type >= Log.WARN }.takeLast(MAX_LOG_LINES)
            .map { "${it.tag}: ${it.msg}" }
        return if (lines.isEmpty()) "; no warnings in the log" else "; log warnings:\n" + lines.joinToString("\n")
    }

    @After
    fun closeTheVault() {
        // No vault work from this test may carry over into the next one.
        people.close()
    }

    internal fun waitForTag(tag: String) = waitFor { composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    internal fun waitForNoTag(tag: String) = waitFor { composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty() }

    internal fun waitForText(value: String) = waitFor { composeRule.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }

    /** Waits until no change is running and the open page, if any, has loaded. */
    internal fun waitUntilSettled() = waitFor {
        !model.busy && (model.selectedId == null || model.page is PageState.Ready)
    }

    /** Opens [id]'s page from the list and waits for it. */
    internal fun open(id: ConnectionId) {
        tap(PeopleTags.row(id))
        waitForPage(id)
    }

    internal fun waitForPage(id: ConnectionId) = waitFor {
        (model.page as? PageState.Ready)?.page?.id == id && composeRule.onAllNodesWithTag(PeopleTags.PERSON_PAGE).fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits until the open person's page shows [text] (not a dialog's field that holds it). */
    internal fun waitForOnPage(text: String, substring: Boolean = false) = waitFor {
        composeRule.onAllNodes(hasText(text, substring = substring) and hasAnyAncestor(hasTestTag(PeopleTags.PERSON_PAGE)))
            .fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits until the question or the typing step has closed and its change is done. */
    internal fun waitForDialogToClose() = waitFor {
        model.dialog == null && model.flow !is PeopleFlow.EditText && !model.busy
    }

    /** [text] is shown inside the node tagged [tag]. */
    internal fun assertInside(tag: String, text: String) {
        composeRule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag))).assertExists()
    }

    /** Nothing on the open person's page contains [text]. */
    internal fun assertNotOnPage(text: String) {
        composeRule.onAllNodes(hasText(text, substring = true) and hasAnyAncestor(hasTestTag(PeopleTags.PERSON_PAGE)))
            .assertCountEquals(0)
    }

    /** The confirm screen's two sides are next to each other, at the same height. */
    internal fun assertSideBySide() {
        val start = node(PeopleTags.CONFIRM_START).assertIsDisplayed().getBoundsInRoot()
        val end = node(PeopleTags.CONFIRM_END).assertIsDisplayed().getBoundsInRoot()
        assertEquals("Both sides should start at the same height", start.top.value, end.top.value, 1f)
        assertTrue("The two sides should be next to each other: $start and $end", start.right <= end.left)
    }

    /** The list and the page are next to each other. */
    internal fun assertListBesideThePage() {
        val list = node(PeopleTags.LIST_PANE).assertIsDisplayed().getBoundsInRoot()
        val page = node(PeopleTags.DETAIL_PANE).assertIsDisplayed().getBoundsInRoot()
        assertTrue("The list should be beside the page: $list and $page", list.right <= page.left)
    }

    /** The activity's saved state, as Android would write it. The last step of a test: nothing works after it. */
    internal fun savedState(): Bundle {
        val saved = Bundle()
        composeRule.runOnUiThread {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(composeRule.activity, saved)
        }
        return saved
    }

    internal companion object {
        const val MAX_LOG_LINES = 20
        // The Galaxy Z Fold8's screens as window sizes in dp (issue #28).
        const val COVER = "w475dp-h751dp"
        const val INNER = "w739dp-h979dp"
        const val INNER_SIDEWAYS = "w979dp-h739dp"
        const val TIMEOUT_MILLIS = 10_000L
    }
}
