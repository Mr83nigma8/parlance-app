package app.parlance.core.framepick

import app.parlance.core.photoquality.ArgbImage

/** One picture kept from a scroll. [gapBefore]: something may be missing between it and the one before. */
class ScrolledPicture<K>(val picture: K, val gapBefore: Boolean) {
    override fun toString(): String = "ScrolledPicture(gapBefore=$gapBefore)"
}

/**
 * Chooses which screenshots to keep while someone scrolls through a page (owner request, 2026-12-27). It
 * follows where on the page each one was taken, keeps just enough to cover everything that was shown, with
 * some overlap, and keeps nothing twice when he scrolls back. The kept ones come out in reading order, so a
 * chat that was scrolled upward still runs from its oldest message to its newest.
 *
 * Give it a screenshot every few tenths of a second. At most one full-size picture waits at a time: [keep]
 * turns a chosen one into something small enough to hold, and [drop] gets every other one back. Not
 * thread-safe.
 */
class ScrollPicker<T, K>(
    private val maxPictures: Int,
    private val keep: (T) -> K,
    private val drop: (T) -> Unit,
) {
    init {
        require(maxPictures > 0)
    }

    /**
     * Where a screenshot was taken: [position] lines down a [stretch] of page that's known to hang together.
     * [top] and [bottom] lines of it are bars that hide the page, only [guessed] until the page moves.
     */
    private class View(
        val lines: ScreenLines,
        var stretch: Int,
        var position: Int,
        var top: Int,
        var bottom: Int,
        var guessed: Boolean = false,
    ) {
        val from: Int get() = position + top
        val until: Int get() = position + lines.height - bottom

        fun shows(place: Int): Boolean = place >= from && place < until
    }

    private class Kept<K>(val view: View, val picture: K)

    private val kept = ArrayList<Kept<K>>()
    private var held: View? = null
    private var heldPicture: T? = null
    private var last: View? = null

    /** The stretches in reading order: a new one goes the way he was scrolling. */
    private val order = arrayListOf(0)
    private var stretches = 1
    private var down = true

    /** A stretch that only one screenshot has shown so far. It may be a page sliding in. */
    private var doubtful: Int? = null
    private var lostInARow = 0

    /** Stretches that started when something opened up on the page. */
    private val changed = HashSet<Int>()

    /** Pictures so far, with the one still waiting. */
    val count: Int get() = kept.size + if (held != null) 1 else 0

    /** No more fit. */
    val isFull: Boolean get() = kept.size >= maxPictures

    /** Looks at [look], which may be reused right away, and takes over [picture] of the same moment. */
    fun add(look: ArgbImage, picture: T) {
        if (isFull) return drop(picture)
        val lines = ScreenLines.of(look)
        val before = last
        if (before == null) {
            val usual = lines.height / USUAL_BAR
            val first = View(lines, 0, 0, usual, usual, guessed = true)
            last = first
            kept += Kept(first, keep(picture))
            return
        }
        if (before.lines.samePlaceAs(lines)) {
            // It stayed there, so it wasn't something in between.
            if (doubtful == before.stretch) doubtful = null
            return drop(picture)
        }
        val view = placed(before, lines)
        last = view
        if (share(view) > WORTH_KEEPING) joinUp(view)
        val waiting = held
        if (waiting != null) {
            val missing = share(waiting, alsoShown = view)
            if (missing > WORTH_KEEPING || share(view) > FULL_STEP) keepHeld()
        }
        val fresh = if (isFull) 0.0 else share(view)
        val stillWaiting = held
        if (fresh > WORTH_KEEPING && (stillWaiting == null || fresh >= share(stillWaiting))) hold(view, picture) else drop(picture)
    }

    /** Where [lines] is: moved on from [before], back somewhere already seen, or somewhere new. */
    private fun placed(before: View, lines: ScreenLines): View {
        before.lines.moveTo(lines)?.let { move ->
            if (doubtful == before.stretch) doubtful = null
            lostInARow = 0
            if (before.guessed) before.learnBars(move)
            val view = View(lines, before.stretch, before.position + move.distance, move.top, move.bottom)
            if (move.distance < 0 && opensUp(view, -move.distance)) {
                // The page isn't what it was, so this part is never joined to what was seen before.
                return somewhereNew(before, lines).also { changed += it.stretch }
            }
            down = move.distance > 0
            return view
        }
        val seen = found(lines)
        val waiting = held
        val passing = waiting != null && waiting.stretch == doubtful
        if (seen != null) {
            // It was something in between, such as a page sliding in.
            if (passing) dropHeld()
            doubtful = null
            lostInARow = 0
            return seen
        }
        lostInARow++
        // A playing video never matches anything. A few pictures of it are enough.
        if (passing && lostInARow > MOST_LOST_IN_A_ROW) dropHeld()
        return somewhereNew(before, lines).also { doubtful = it.stretch }
    }

    private fun View.learnBars(move: Move) {
        top = move.top
        bottom = move.bottom
        guessed = false
    }

    /** A new stretch beside the one [before] is in, on the side he was scrolling to. */
    private fun somewhereNew(before: View, lines: ScreenLines): View {
        val stretch = stretches++
        order.add(order.indexOf(before.stretch) + if (down) 1 else 0, stretch)
        return View(lines, stretch, 0, before.top, before.bottom, guessed = true)
    }

    /**
     * Something opened up in the middle of the page, such as Read more: what's below it moved down as if
     * he'd scrolled up by [moved] lines, but what came into view isn't what was there before. Menus that
     * slide in at the top look different too, so the first part of the screen doesn't count.
     */
    private fun opensUp(view: View, moved: Int): Boolean {
        val height = view.lines.height
        var expected = 0
        var there = 0
        for (line in maxOf(view.top, height * MENUS / 100) until minOf(view.top + moved, height - view.bottom)) {
            if (!view.lines.isBusy(line)) continue
            val place = view.position + line
            val earlier = seenViews().filter { it.stretch == view.stretch && it.shows(place) }
            if (earlier.isEmpty()) continue
            expected++
            if (earlier.any { view.lines.showsAt(line, it.lines, place - it.position) }) there++
        }
        return expected > height / 25 && there * 2 < expected
    }

    /** The best match among everything seen so far. */
    private fun found(lines: ScreenLines, except: Int? = null): View? {
        var best: View? = null
        var score = 0f
        for (view in seenViews()) {
            if (view.stretch == except || view.stretch == doubtful) continue
            if (view.lines.samePlaceAs(lines)) return View(lines, view.stretch, view.position, view.top, view.bottom)
            val move = view.lines.moveTo(lines) ?: continue
            if (move.score > score) {
                score = move.score
                best = View(lines, view.stretch, view.position + move.distance, move.top, move.bottom)
            }
        }
        return best
    }

    private fun seenViews(): List<View> = kept.map { it.view } + listOfNotNull(held)

    /** When [view]'s stretch has reached another one, such as after he went back for a part he skipped, they become one. */
    private fun joinUp(view: View) {
        val from = view.stretch
        if (from == doubtful || from in changed || seenViews().none { it.stretch != from }) return
        val there = found(view.lines, except = from) ?: return
        val by = there.position - view.position
        for (one in (seenViews() + view).distinct()) {
            if (one.stretch != from) continue
            one.stretch = there.stretch
            one.position += by
        }
        order.remove(from)
    }

    /** How much of what [view] shows of the page isn't on a kept picture, or on [alsoShown]: 0 to 1. */
    private fun share(view: View, alsoShown: View? = null): Double {
        val shown = view.from until view.until
        if (shown.isEmpty()) return 0.0
        val others = (kept.map { it.view } + listOfNotNull(alsoShown)).filter { it.stretch == view.stretch }
        return shown.count { place -> others.none { it.shows(place) } }.toDouble() / shown.count()
    }

    private fun hold(view: View, picture: T) {
        dropHeld()
        held = view
        heldPicture = picture
    }

    private fun keepHeld() {
        val view = held ?: return
        val picture = heldPicture ?: return
        held = null
        heldPicture = null
        kept += Kept(view, keep(picture))
    }

    private fun dropHeld() {
        heldPicture?.let(drop)
        held = null
        heldPicture = null
    }

    /** The kept pictures, in reading order. Nothing can be added afterward. */
    fun finish(): List<ScrolledPicture<K>> {
        val waiting = held
        if (waiting != null && !isFull && share(waiting) > WORTH_KEEPING) keepHeld() else dropHeld()
        val inOrder = kept.sortedWith(compareBy({ order.indexOf(it.view.stretch) }, { it.view.position }))
        val pictures = inOrder.mapIndexed { index, one ->
            val previous = inOrder.getOrNull(index - 1)?.view
            val joined = previous == null || (previous.stretch == one.view.stretch && one.view.from <= previous.until)
            ScrolledPicture(one.picture, gapBefore = !joined)
        }
        clear()
        return pictures
    }

    /** Lets go of everything. */
    fun clear() {
        dropHeld()
        kept.clear()
        last = null
        doubtful = null
    }

    private companion object {
        /** Bars usually take up to an eighth at each end. Used until a scroll shows what they really take. */
        const val USUAL_BAR = 8

        /** Menus that come and go take up to this much of the screen, in percent. */
        const val MENUS = 28

        /** Less new page than this isn't worth another picture. */
        const val WORTH_KEEPING = 0.08

        /** This much new page: keep the picture waiting, so the next one still overlaps it. */
        const val FULL_STEP = 0.72
        const val MOST_LOST_IN_A_ROW = 8
    }
}
