package app.parlance.feature.keyboard

import android.content.Context
import android.graphics.Insets
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.parlance.core.common.ReplyHandoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Parlance Keyboard's insert and switch back, on Android 17 (SDK 37) with Robolectric. The chat
 * app's box (FakeInputConnection), Android's switch calls (FakeSwitcher) and the clock
 * (FakeScheduler) are test fakes; the reply handoff and the panel are the real ones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class KeyboardSessionTest {

    private var now = 0L
    private val handoff = ReplyHandoff(clock = { now })
    private val target = FakeInputTarget()
    private val switcher = FakeSwitcher()
    private val scheduler = FakeScheduler()
    private var appBlock: BlockReason? = null
    private val session = KeyboardSession(handoff, target, KeyboardReturn(switcher, scheduler), appBlock = { appBlock })

    private val reply = "Friday at 7 works for me!"
    private val switchToMain = "switchInputMethod($TEST_MAIN_KEYBOARD)"

    /** Opens the keyboard the way Android does: build the panel, then start it over the box. */
    private fun openKeyboard(): View {
        val context = ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Context>(),
            android.R.style.Theme_DeviceDefault_InputMethod,
        )
        val root = session.createView(LayoutInflater.from(context))
        session.startView()
        return root
    }

    private fun View.insertButton(): Button = findViewById(R.id.keyboard_insert)

    private fun View.backButton(): Button = findViewById(R.id.keyboard_back)

    private fun View.message(): String = findViewById<TextView>(R.id.keyboard_message).text.toString()

    private fun View.shownReply(): TextView = findViewById(R.id.keyboard_reply)

    @Test
    fun anAppThatsOffLimitsNeverGetsTheReplyUntilItsRuleAllowsIt() {
        handoff.offer(reply)
        for (reason in listOf(BlockReason.CHECKING_APP, BlockReason.APP_NOT_ALLOWED)) {
            appBlock = reason
            openKeyboard()
            assertEquals(PanelState.Refused(reason), session.currentPanel!!.state)
            assertEquals(InsertResult.REFUSED, session.insert())
        }
        assertTrue(target.box!!.committed.isEmpty())

        appBlock = null
        session.startView()
        assertEquals(InsertResult.INSERTED, session.insert())
    }

    @Test
    fun insertPutsTheReplyInTheBoxThenSwitchesBackToTheMainKeyboard() {
        handoff.offer(reply)
        val panel = openKeyboard()
        assertEquals(reply, panel.shownReply().text.toString())

        panel.insertButton().performClick()

        assertEquals(listOf(reply), target.box!!.committed)
        assertNull("The reply is forgotten once it's inserted", handoff.peek())
        assertEquals(listOf(switchToMain), switcher.calls)
        assertEquals(PanelState.Inserted, session.currentPanel!!.state)
        assertEquals("", panel.shownReply().text.toString())
        assertEquals(View.GONE, panel.insertButton().visibility)
    }

    @Test
    fun severalIdeasAreShownOneAtATimeAndOnlyTheShownOneGoesIn() {
        handoff.offer(listOf(reply, "TEST Second idea"))
        val panel = openKeyboard()
        val next = panel.findViewById<Button>(R.id.keyboard_next)
        assertEquals(View.VISIBLE, next.visibility)
        assertEquals("Next idea (this is 1 of 2)", next.text.toString())
        assertEquals("Your reply ideas. Nothing is sent until you send it.", panel.message())

        next.performClick()
        assertEquals("TEST Second idea", panel.shownReply().text.toString())
        assertTrue("Looking inserts nothing", target.box!!.committed.isEmpty())
        panel.insertButton().performClick()

        assertEquals(listOf("TEST Second idea"), target.box!!.committed)
        assertEquals(View.GONE, next.visibility)
        assertEquals(0, handoff.count)
    }

    @Test
    fun oneReplyHasNoNext() {
        handoff.offer(reply)
        assertEquals(View.GONE, openKeyboard().findViewById<Button>(R.id.keyboard_next).visibility)
    }

    @Test
    fun ifTheMainKeyboardDoesNotComeBackThePreviousOneThenTheKeyboardListAreTried() {
        handoff.offer(reply)
        switcher.stillShowing = true
        openKeyboard().insertButton().performClick()

        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)
        scheduler.advanceBy(KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(switchToMain, "switchToPreviousInputMethod", "showInputMethodPicker"), switcher.calls)
    }

    @Test
    fun whenAndroidClosesTheKeyboardAfterTheSwitchNothingElseRuns() {
        handoff.offer(reply)
        switcher.stillShowing = true
        openKeyboard().insertButton().performClick()

        session.close()
        scheduler.advanceBy(10 * KeyboardReturn.CHECK_DELAY_MILLIS)

        assertEquals(listOf(switchToMain), switcher.calls)
    }

    @Test
    fun aPasswordBoxIsRefusedInOneLineWithTheWayBackOffered() {
        handoff.offer(reply)
        target.info = passwordBox()
        val panel = openKeyboard()

        assertEquals(PanelState.Refused(BlockReason.PASSWORD), session.currentPanel!!.state)
        assertEquals("Not available in password boxes.", panel.message())
        assertEquals(View.GONE, panel.insertButton().visibility)
        assertEquals(View.GONE, panel.shownReply().visibility)
        assertEquals(View.VISIBLE, panel.backButton().visibility)

        assertEquals(InsertResult.REFUSED, session.insert())
        assertTrue(target.box!!.committed.isEmpty())
        assertEquals("The reply stays for a box that takes it", reply, handoff.peek())

        panel.backButton().performClick()
        assertEquals(listOf(switchToMain), switcher.calls)
    }

    @Test
    fun theBoxIsCheckedAgainAtTheMomentOfInserting() {
        handoff.offer(reply)
        val panel = openKeyboard()

        // The app turned the box into a password box while the panel was open.
        target.info = passwordBox()
        panel.insertButton().performClick()

        assertTrue(target.box!!.committed.isEmpty())
        assertEquals(PanelState.Refused(BlockReason.PASSWORD), session.currentPanel!!.state)
        assertTrue(switcher.calls.isEmpty())
    }

    @Test
    fun withoutAReplyThePanelSaysWhereToChooseOne() {
        val panel = openKeyboard()

        assertEquals(PanelState.NoReply, session.currentPanel!!.state)
        assertEquals("No reply waiting. In Parlance, tap Use with Parlance Keyboard under a reply.", panel.message())
        assertEquals(View.GONE, panel.insertButton().visibility)
        assertEquals(InsertResult.NO_REPLY, session.insert())
        assertTrue(target.box!!.committed.isEmpty())
    }

    @Test
    fun aReplyOlderThanTenMinutesIsNeitherShownNorInserted() {
        handoff.offer(reply)
        now = ReplyHandoff.DEFAULT_TIME_TO_LIVE_MILLIS + 1

        openKeyboard()

        assertEquals(PanelState.NoReply, session.currentPanel!!.state)
        assertEquals(InsertResult.NO_REPLY, session.insert())
        assertTrue(target.box!!.committed.isEmpty())
    }

    @Test
    fun aReplyThatExpiresWhileThePanelIsOpenIsNotInserted() {
        handoff.offer(reply)
        val panel = openKeyboard()

        now = ReplyHandoff.DEFAULT_TIME_TO_LIVE_MILLIS + 1
        panel.insertButton().performClick()

        assertTrue(target.box!!.committed.isEmpty())
        assertEquals(PanelState.NoReply, session.currentPanel!!.state)
        assertEquals("", panel.shownReply().text.toString())
        assertTrue(switcher.calls.isEmpty())
    }

    @Test
    fun ifTheAppDoesNotTakeTheReplyItStaysWaitingAndThePanelSaysSo() {
        handoff.offer(reply)
        target.box!!.takesText = false
        val panel = openKeyboard()

        panel.insertButton().performClick()

        assertEquals(reply, handoff.peek())
        assertTrue(switcher.calls.isEmpty())
        assertEquals("This box didn't take the reply. Tap the message box and try again.", panel.message())
        assertEquals(View.VISIBLE, panel.insertButton().visibility)
    }

    @Test
    fun withNoBoxConnectedNothingIsInserted() {
        handoff.offer(reply)
        target.box = null
        openKeyboard()

        assertEquals(InsertResult.NOT_TAKEN, session.insert())
        assertEquals(reply, handoff.peek())
        assertTrue(switcher.calls.isEmpty())
    }

    @Test
    fun backToMyKeyboardWorksWithoutInserting() {
        handoff.offer(reply)

        openKeyboard().backButton().performClick()

        assertEquals(listOf(switchToMain), switcher.calls)
        assertEquals("Going back doesn't use up the reply", reply, handoff.peek())
    }

    @Test
    fun closingTheKeyboardTakesTheReplyOffThePanelButKeepsItWaiting() {
        handoff.offer(reply)
        val panel = openKeyboard()

        session.finishView()
        assertEquals("", panel.shownReply().text.toString())
        assertEquals(reply, handoff.peek())

        session.startView()
        assertEquals(reply, panel.shownReply().text.toString())
    }

    @Test
    fun thePanelKeepsClearOfTheNavigationBar() {
        val panel = openKeyboard()
        val before = panel.paddingBottom

        panel.dispatchApplyWindowInsets(
            WindowInsets.Builder().setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 48)).build(),
        )

        assertEquals(before + 48, panel.paddingBottom)
    }

    @Test
    fun thePanelStateNeverShowsTheReplyInText() {
        assertEquals("Ready(1 of 1, notTaken=false)", PanelState.Ready(reply).toString())
    }
}
