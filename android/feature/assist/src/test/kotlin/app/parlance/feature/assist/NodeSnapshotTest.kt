package app.parlance.feature.assist

import android.graphics.Rect
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Copying a real accessibility tree (Android 17's own AccessibilityNodeInfo, on Robolectric): the text
 * of password fields and of anything you can type in is never copied, nor anything inside them.
 * Every chat line here is made-up test data.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class NodeSnapshotTest {

    @Suppress("DEPRECATION") // obtain() is the way Robolectric's node shadow is set up.
    private fun node(left: Int, top: Int, right: Int, bottom: Int, text: String? = null, setUp: AccessibilityNodeInfo.() -> Unit = {}) =
        AccessibilityNodeInfo.obtain().apply {
            setBoundsInScreen(Rect(left, top, right, bottom))
            isVisibleToUser = true
            this.text = text
            setUp()
        }

    private fun AccessibilityNodeInfo.add(vararg children: AccessibilityNodeInfo): AccessibilityNodeInfo = apply {
        children.forEach { shadowOf(this).addChild(it) }
    }

    private fun ScreenNode.allWords(): List<String> =
        listOfNotNull(text, description) + children.flatMap { it.allWords() }

    @Test
    fun passwordAndTypingFieldsAreNeverCopied() {
        val chat = node(0, 200, 1000, 1700) { isScrollable = true }.add(
            node(40, 300, 600, 400, "See you at 7?"),
            node(400, 500, 960, 600, "Can't wait"),
        )
        val password = node(40, 1720, 600, 1780, "hunter2") {
            isPassword = true
            contentDescription = "password hint"
        }
        val numberPin = node(620, 1720, 960, 1780, "4321") {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        val messageBox = node(40, 1800, 900, 1900, "half-written reply") { isEditable = true }
            .add(node(40, 1800, 900, 1900, "text inside the box"))
        val root = node(0, 0, 1000, 2000).add(chat, password, numberPin, messageBox)

        val snapshot = NodeSnapshot.of(root)

        assertEquals(listOf("See you at 7?", "Can't wait"), snapshot.allWords())
        val extraction = ChatExtractor.extract(snapshot)
        assertEquals(listOf("See you at 7?", "Can't wait"), extraction.messages.map { it.text })
        assertTrue("The conversation sits above the message box", extraction.foundConversation)
    }

    @Test
    fun aHintIsNotSomethingAnyoneWrote() {
        val root = node(0, 0, 1000, 2000).add(
            node(40, 300, 600, 400, "Type a message") { isShowingHintText = true },
            node(40, 500, 600, 600, "Hello there"),
        )

        assertEquals(listOf("Hello there"), NodeSnapshot.of(root).allWords())
    }
}
