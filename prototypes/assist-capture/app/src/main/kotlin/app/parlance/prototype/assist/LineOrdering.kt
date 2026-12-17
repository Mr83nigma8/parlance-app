package app.parlance.prototype.assist

/** Puts pieces of text into the order a person reads them on screen. */
object LineOrdering {

    /**
     * Rows from top to bottom, and within a row from left to right (right to left for
     * right-to-left languages). An item joins the current row when its vertical middle falls
     * inside the row's first item, such as a time printed beside a message. Apps often list
     * chat messages in a different order from the screen, so the tree order is ignored.
     */
    fun <T> order(items: List<T>, rtl: Boolean = false, boxOf: (T) -> Box): List<T> {
        val byTop = items.sortedWith(compareBy<T> { boxOf(it).top }.thenBy { boxOf(it).left })
        val rows = mutableListOf<MutableList<T>>()
        var rowTop = 0
        var rowBottom = 0
        for (item in byTop) {
            val box = boxOf(item)
            val row = rows.lastOrNull()
            if (row != null && box.centerY >= rowTop && box.centerY < rowBottom) {
                row += item
            } else {
                rows += mutableListOf(item)
                rowTop = box.top
                rowBottom = box.bottom
            }
        }
        return rows.flatMap { row ->
            if (rtl) row.sortedByDescending { boxOf(it).right } else row.sortedBy { boxOf(it).left }
        }
    }
}
