package app.parlance.core.framepick

import app.parlance.core.photoquality.ArgbImage
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scrolls over made-up pages: dark bars for words and blocks of noise for photos. No real screen is in here. */
class ScrollPickerTest {

    /** What a picture shows, instead of the picture: which page, and how far down. */
    private data class Shot(val page: Page, val at: Int)

    private class Page(val width: Int, val rows: IntArray) {
        val tall: Int get() = rows.size / width

        /** The page with [more] put in at [place], as when Read more opens. */
        fun with(more: Page, place: Int) =
            Page(width, rows.copyOfRange(0, place * width) + more.rows + rows.copyOfRange(place * width, rows.size))
    }

    private fun page(seed: Int, tall: Int = 4_000, scale: Int = 1): Page {
        val random = Random(seed)
        val width = WIDTH * scale
        val rows = IntArray(width * tall) { PAPER }
        fun fill(left: Int, top: Int, right: Int, bottom: Int, color: Int) {
            for (y in top until minOf(bottom, tall)) rows.fill(color, y * width + left, y * width + minOf(right, width))
        }
        var y = 20 * scale
        while (y < tall) {
            if (random.nextInt(8) == 0) {
                val photo = (90 + random.nextInt(70)) * scale
                for (top in y until y + photo step 12 * scale) {
                    for (left in 16 * scale until width - 16 * scale step 12 * scale) {
                        fill(left, top, minOf(left + 12 * scale, width - 16 * scale), minOf(top + 12 * scale, y + photo), grey(random.nextInt(256)))
                    }
                }
                y += photo + 20 * scale
            } else {
                repeat(1 + random.nextInt(5)) {
                    var x = 16 * scale
                    val end = width - (16 + random.nextInt(130)) * scale
                    while (x < end) {
                        val word = (8 + random.nextInt(40)) * scale
                        fill(x, y, minOf(x + word, end), y + 9 * scale, INK)
                        x += word + 6 * scale
                    }
                    y += 17 * scale
                }
                y += 16 * scale
            }
        }
        return Page(width, rows)
    }

    /** A chat: gray bubbles on either side, whose lines of thin text look much alike. */
    private fun chat(seed: Int, tall: Int = 6_000): Page {
        val random = Random(seed)
        val rows = IntArray(WIDTH * tall) { 0xFF0B141A.toInt() }
        var y = 12
        while (y < tall) {
            val mine = random.nextBoolean()
            val lines = 1 + random.nextInt(6)
            val wide = if (lines == 1) 60 + random.nextInt(190) else 235 + random.nextInt(20)
            val left = if (mine) WIDTH - 10 - wide else 10
            val bubble = if (mine) 0xFF005C4B.toInt() else 0xFF202C33.toInt()
            val bottom = minOf(tall, y + 12 + lines * 17)
            for (row in y until bottom) {
                rows.fill(bubble, row * WIDTH + left, row * WIDTH + left + wide)
                val line = (row - y - 6) / 17
                if (row < y + 6 || line >= lines || (row - y - 6) % 17 >= 11) continue
                // Letters cover about a fifth of a line, a little differently on every row of it.
                val written = if (line == lines - 1 && lines > 1) wide / 2 + seed * 7 % 40 else wide - 20
                val letters = Random(seed * 100_000 + y * 7 + line)
                var x = left + 10
                while (x < left + 10 + written) {
                    if (letters.nextInt(5) == 0) rows[row * WIDTH + x] = 0xFFE9EDEF.toInt()
                    x++
                }
            }
            y = bottom + if (random.nextInt(3) == 0) 14 else 4
        }
        return Page(WIDTH, rows)
    }

    /** The screen while [page] is scrolled [at] rows down, under a menu [top] rows tall and buttons [bottom] rows tall. */
    private fun screen(page: Page, at: Int, top: Int = 0, bottom: Int = 0, height: Int = HEIGHT): ArgbImage {
        val width = page.width
        val pixels = page.rows.copyOfRange(at * width, (at + height) * width)
        fun bar(from: Int, until: Int) {
            for (y in from until until) {
                for (x in 0 until width) {
                    val icon = (y - from) in (until - from) / 3..(until - from) * 2 / 3 && (x * 9 / width) % 2 == 1
                    pixels[y * width + x] = if (icon) PAPER else BAR
                }
            }
        }
        bar(0, top)
        bar(height - bottom, height)
        return ArgbImage(width, height, pixels)
    }

    private val dropped = ArrayList<Shot>()

    private fun picker(max: Int = 30) = ScrollPicker<Shot, Shot>(max, keep = { it }, drop = { dropped += it })

    private fun ScrollPicker<Shot, Shot>.scroll(page: Page, places: List<Int>, top: Int = 0, bottom: Int = 0, height: Int = HEIGHT) {
        for (at in places) add(screen(page, at, top, bottom, height), Shot(page, at))
    }

    private fun uneven(from: Int, to: Int, seed: Int = 7, most: Int = 260): List<Int> {
        val random = Random(seed)
        val places = arrayListOf(from)
        while (places.last() != to) {
            val step = 15 + random.nextInt(most)
            places += if (to > from) minOf(to, places.last() + step) else maxOf(to, places.last() - step)
        }
        return places
    }

    private fun List<ScrolledPicture<Shot>>.places() = map { it.picture.at }

    /** Every row from the first picture's top to the last one's bottom shows, clear of the bars, with some overlap. */
    private fun assertCovers(pictures: List<ScrolledPicture<Shot>>, from: Int, to: Int, top: Int = 0, bottom: Int = 0, height: Int = HEIGHT) {
        val places = pictures.places()
        assertEquals(places.sorted(), places)
        assertTrue("starts at ${places.first()}", places.first() <= from + height / 10)
        assertTrue("ends at ${places.last()}", places.last() >= to - height / 10)
        val room = height - top - bottom
        places.zipWithNext { one, next -> assertTrue("$one to $next leaves something out", next - one <= room) }
        assertTrue("no gaps", pictures.none { it.gapBefore })
    }

    @Test
    fun aScrollDownIsCoveredByAFewPictures() {
        for (seed in 1..6) {
            val picker = picker()
            picker.scroll(page(seed), uneven(0, 3_000, seed))
            val pictures = picker.finish()
            assertCovers(pictures, 0, 3_000)
            assertTrue("${pictures.size} pictures", pictures.size <= 8)
        }
    }

    @Test
    fun menusThatStayPutHideNothing() {
        val picker = picker()
        picker.scroll(page(11), uneven(0, 3_000), top = 110, bottom = 80)
        assertCovers(picker.finish(), 0, 3_000, top = 110, bottom = 80)
    }

    @Test
    fun aRealScreensSizeWorksToo() {
        val picker = picker()
        val tall = page(12, tall = 12_000, scale = 3)
        picker.scroll(tall, uneven(0, 9_000, most = 780), top = 300, bottom = 200, height = 3 * HEIGHT)
        assertCovers(picker.finish(), 0, 9_000, top = 300, bottom = 200, height = 3 * HEIGHT)
    }

    @Test
    fun scrollingBackAddsNothing() {
        val page = page(13)
        val once = picker().apply { scroll(page, uneven(0, 2_400)) }.finish()
        val back = picker().apply { scroll(page, uneven(0, 2_400) + uneven(2_400, 0, seed = 8)) }.finish()
        assertEquals(once.places(), back.places())
    }

    @Test
    fun aChatScrolledUpwardStillRunsFromTopToBottom() {
        val picker = picker()
        picker.scroll(page(14), uneven(3_000, 0))
        assertCovers(picker.finish(), 0, 3_000)
    }

    @Test
    fun aJumpLeavesAGapUntilHeGoesBackForIt() {
        val page = page(15)
        val jumped = uneven(0, 800) + uneven(2_600, 3_100)
        val withGap = picker().apply { scroll(page, jumped) }.finish()
        assertEquals(1, withGap.count { it.gapBefore })
        assertEquals(withGap.places().sorted(), withGap.places())

        val filled = picker().apply { scroll(page, jumped + uneven(3_100, 500, seed = 9)) }.finish()
        assertCovers(filled, 0, 3_100)
        assertEquals("nothing twice", filled.places().distinct(), filled.places())
    }

    @Test
    fun oneMessageLooksMuchLikeAnotherButPlacesArentMixedUp() {
        for (seed in 1..12) {
            val chat = chat(seed)
            val slowly = picker().apply { scroll(chat, uneven(0, 3_000, seed), top = 70, bottom = 60) }.finish()
            assertCovers(slowly, 0, 3_000, top = 70, bottom = 60)

            val places = uneven(0, 700, seed) + uneven(1_700, 2_300, seed + 1) + uneven(3_400, 4_100, seed + 2) + uneven(5_100, 5_200, seed + 3)
            val jumped = picker().apply { scroll(chat, places, top = 70, bottom = 60) }.finish()
            assertEquals("chat $seed", jumped.places().sorted(), jumped.places())
            assertEquals("chat $seed: ${jumped.places()}", 3, jumped.count { it.gapBefore })
        }
    }

    @Test
    fun aListOfRowsThatLookAlikeIsFollowedToo() {
        val random = Random(3)
        val rows = IntArray(WIDTH * 4_000) { PAPER }
        for (top in 20 until 3_950 step 37) {
            val label = 40 + random.nextInt(70)
            val value = 30 + random.nextInt(110)
            for (y in top until top + 9) {
                rows.fill(INK, y * WIDTH + 14, y * WIDTH + 14 + label)
                rows.fill(INK, y * WIDTH + WIDTH - 14 - value, y * WIDTH + WIDTH - 14)
            }
            rows.fill(grey(200), (top + 22) * WIDTH, (top + 23) * WIDTH)
        }
        val pictures = picker().apply { scroll(Page(WIDTH, rows), uneven(0, 3_000), top = 60, bottom = 50) }.finish()
        assertCovers(pictures, 0, 3_000, top = 60, bottom = 50)
    }

    @Test
    fun somethingInBetweenIsntKeptUnlessItStays() {
        val page = page(16)
        val other = page(17)
        val passing = picker().apply {
            scroll(page, uneven(0, 700))
            scroll(other, listOf(40))
            scroll(page, uneven(700, 1_400))
        }.finish()
        assertTrue(passing.none { it.picture.page === other })
        assertCovers(passing, 0, 1_400)

        val opened = picker().apply {
            scroll(page, uneven(0, 700))
            scroll(other, listOf(40, 40))
            scroll(page, uneven(700, 1_400))
        }.finish()
        assertEquals(1, opened.count { it.picture.page === other })
    }

    @Test
    fun whatReadMoreShowsIsKept() {
        for (place in listOf(260, 400, 560)) {
            val page = page(18)
            val opened = page.with(page(19, tall = 230), place + 500)
            val pictures = picker().apply {
                scroll(page, uneven(0, 500))
                scroll(opened, listOf(500) + uneven(560, 2_000))
            }.finish()
            val rows = (place + 500 until place + 730).toMutableSet()
            pictures.filter { it.picture.page === opened }.forEach { one -> rows -= (one.picture.at until one.picture.at + HEIGHT).toSet() }
            assertTrue("opened at $place: ${rows.size} rows are missing", rows.isEmpty())
        }
    }

    @Test
    fun aMenuThatSlidesInWhileGoingUpIsntNew() {
        val page = page(20)
        val picker = picker()
        picker.scroll(page, uneven(0, 1_200))
        picker.scroll(page, uneven(1_200, 1_000, most = 60), top = 120)
        picker.scroll(page, uneven(1_000, 2_600))
        val pictures = picker.finish()
        assertCovers(pictures, 0, 2_600, top = 120)
        assertTrue("${pictures.size} pictures", pictures.size <= 8)
    }

    @Test
    fun aScreenThatStaysPutIsOnePicture() {
        val page = page(21)
        val picker = picker()
        repeat(12) { round ->
            val look = screen(page, 300)
            // A cursor that blinks, and a small advertisement that changes.
            if (round % 2 == 0) for (y in 500 until 520) look.pixels.fill(INK, y * WIDTH + 40, y * WIDTH + 43)
            for (y in 700 until 760) look.pixels.fill(grey(40 * (round % 5)), y * WIDTH, (y + 1) * WIDTH)
            picker.add(look, Shot(page, round))
        }
        assertEquals(1, picker.finish().size)
    }

    @Test
    fun aPlayingVideoTakesOnlyAFewPictures() {
        val page = page(22)
        val picker = picker()
        picker.scroll(page, uneven(0, 900))
        val before = picker.count
        val random = Random(5)
        val video = page(23)
        repeat(60) { picker.add(ArgbImage(WIDTH, HEIGHT, IntArray(WIDTH * HEIGHT) { grey(random.nextInt(200)) }.also { smear(it) }), Shot(video, it)) }
        assertTrue("${picker.count - before} for the video", picker.count - before <= 10)
        picker.scroll(page, uneven(900, 2_000))
        assertTrue(picker.finish().any { it.picture.page === page && it.picture.at >= 1_900 })
    }

    /** Blocks 40 rows tall, so each made-up video picture has shapes in it. */
    private fun smear(pixels: IntArray) {
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) pixels[y * WIDTH + x] = pixels[(y - y % 40) * WIDTH + x - x % 40]
    }

    @Test
    fun unfoldingGoesOnWithThePage() {
        val page = page(24)
        val picker = picker()
        picker.scroll(page, uneven(0, 900))
        picker.scroll(page, uneven(900, 1_800), height = HEIGHT - 200)
        val pictures = picker.finish()
        assertEquals(1, pictures.count { it.gapBefore })
        assertTrue(pictures.places().last() >= 1_800 - HEIGHT / 10)
    }

    @Test
    fun everyPictureIsKeptOrGivenBackAndNoMoreThanFit() {
        val picker = picker(max = 3)
        val places = uneven(0, 3_000)
        picker.scroll(page(25), places)
        assertTrue(picker.isFull)
        assertEquals(3, picker.count)
        val pictures = picker.finish()
        assertEquals(3, pictures.size)
        assertEquals(places.sorted(), (pictures.places() + dropped.map { it.at }).sorted())

        dropped.clear()
        val given = picker()
        given.scroll(page(26), listOf(0, 90, 180))
        given.clear()
        assertEquals(0, given.count)
        assertEquals("the first was turned into a small one already", listOf(90, 180), dropped.map { it.at }.sorted())
        assertFalse(given.isFull)
        assertTrue(given.finish().isEmpty())
    }

    @Test
    fun nothingPrintsWhatWasOnTheScreen() {
        assertEquals("ScrolledPicture(gapBefore=true)", ScrolledPicture("TEST Lorem", gapBefore = true).toString())
    }

    private companion object {
        const val WIDTH = 360
        const val HEIGHT = 800
        const val PAPER = 0xFFFFFFFF.toInt()
        const val INK = 0xFF202020.toInt()
        const val BAR = 0xFF701C2E.toInt()

        fun grey(level: Int): Int = (0xFF shl 24) or (level shl 16) or (level shl 8) or level
    }
}
