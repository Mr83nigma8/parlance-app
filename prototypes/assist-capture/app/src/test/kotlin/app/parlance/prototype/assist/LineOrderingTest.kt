package app.parlance.prototype.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class LineOrderingTest {

    private data class Item(val name: String, val box: Box)

    private fun order(items: List<Item>, rtl: Boolean = false) = LineOrdering.order(items, rtl) { it.box }.map { it.name }

    @Test
    fun readsTopToBottomWhateverTheInputOrder() {
        val items = listOf(
            Item("third", Box(40, 500, 400, 560)),
            Item("first", Box(600, 100, 960, 160)),
            Item("second", Box(40, 300, 400, 360)),
        )
        assertEquals(listOf("first", "second", "third"), order(items))
    }

    @Test
    fun readsARowLeftToRightOrRightToLeft() {
        val items = listOf(Item("right", Box(600, 100, 900, 160)), Item("left", Box(40, 110, 300, 150)))
        assertEquals(listOf("left", "right"), order(items))
        assertEquals(listOf("right", "left"), order(items, rtl = true))
    }

    @Test
    fun aTimeBesideATallMessageStaysWithItsMessage() {
        val items = listOf(
            Item("next message", Box(40, 420, 400, 480)),
            Item("time", Box(420, 340, 500, 380)),
            Item("long message", Box(40, 100, 400, 400)),
        )
        assertEquals(listOf("long message", "time", "next message"), order(items))
    }

    @Test
    fun identicalPlacesKeepTheirOriginalOrder() {
        val box = Box(40, 100, 400, 160)
        assertEquals(listOf("a", "b"), order(listOf(Item("a", box), Item("b", box))))
    }
}
