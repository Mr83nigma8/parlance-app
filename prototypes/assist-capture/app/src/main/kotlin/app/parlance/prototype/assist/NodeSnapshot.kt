package app.parlance.prototype.assist

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Copies another app's accessibility tree into [ScreenNode]s. The sensitive check runs first,
 * so the text of password fields and of fields you can type in is never copied, and nothing
 * inside them is visited. Depth and size limits keep a huge screen from stalling the phone.
 */
object NodeSnapshot {
    private const val MAX_DEPTH = 80
    private const val MAX_NODES = 4000

    fun of(root: AccessibilityNodeInfo): ScreenNode = copy(root, 0, intArrayOf(MAX_NODES))

    private fun copy(node: AccessibilityNodeInfo, depth: Int, budget: IntArray): ScreenNode {
        budget[0]--
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val sensitive = SensitiveFieldFilter.isSensitive(node.isPassword, node.isEditable, node.inputType)
        val children = ArrayList<ScreenNode>()
        if (!sensitive && depth < MAX_DEPTH) {
            for (i in 0 until node.childCount) {
                if (budget[0] <= 0) break
                val child = node.getChild(i) ?: continue
                children += copy(child, depth + 1, budget)
            }
        }
        return ScreenNode(
            bounds = Box(rect.left, rect.top, rect.right, rect.bottom),
            // A hint ("Type a message") isn't something anyone wrote.
            text = if (sensitive || node.isShowingHintText) null else node.text?.toString(),
            description = if (sensitive) null else node.contentDescription?.toString(),
            visible = node.isVisibleToUser,
            sensitive = sensitive,
            editable = node.isEditable,
            list = node.isScrollable || node.collectionInfo != null,
            clickable = node.isClickable,
            children = children,
        )
    }
}
