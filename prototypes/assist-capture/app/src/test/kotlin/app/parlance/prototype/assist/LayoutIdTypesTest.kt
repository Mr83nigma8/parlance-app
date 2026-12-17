package app.parlance.prototype.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Folding or unfolding swaps the result panel's layout, and Android restores each view's
 * saved state by id. A view that changes type under the same id (say a ScrollView that
 * becomes a LinearLayout) crashes the app on restore, so every shared id must keep its type.
 */
class LayoutIdTypesTest {

    private fun idTypes(path: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
        val types = mutableMapOf<String, String>()
        fun walk(element: Element) {
            val id = element.getAttribute("android:id")
            if (id.isNotEmpty()) types[id.substringAfter('/')] = element.tagName
            val children = element.childNodes
            for (i in 0 until children.length) (children.item(i) as? Element)?.let { walk(it) }
        }
        walk(document.documentElement)
        return types
    }

    @Test
    fun viewsSharingAnIdInTheOneColumnAndTwoPaneLayoutsHaveTheSameType() {
        val oneColumn = idTypes("src/main/res/layout/activity_result.xml")
        val twoPanes = idTypes("src/main/res/layout-w600dp/activity_result.xml")
        val shared = oneColumn.keys intersect twoPanes.keys
        assertTrue(shared.containsAll(listOf("root", "lines", "summary", "status", "read_screenshot", "show_left_out", "hide_bubble", "done")))
        for (id in shared) assertEquals("view type for id $id", oneColumn[id], twoPanes[id])
    }
}
