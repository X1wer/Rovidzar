package hu.ulpifex.rovidzar.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Moves a pretend feed and checks where the covers are, frame by frame. */
class CoverTrackerTest {
    private val area = box(0, 189, 1080, 2211)

    /** A row of the list at a place that may be partly or fully outside the feed, like in a real list. */
    private inner class Row(var top: Int, val height: Int) {
        val node = n(box(0, 0, 1, 1))
        var gone = false
        fun place() {
            val visible = box(0, top, 1080, top + height).intersect(area)
            node.moveTo(visible ?: box(0, 0, 0, 0), visible != null && !gone)
        }
    }

    private val feed = n(area, id = "results")
    private val rows = ArrayList<Row>()
    private var now = 1000L

    private fun row(top: Int, height: Int) = Row(top, height).also { rows += it; it.place() }

    private fun scroll(dy: Int) = rows.forEach { it.top += dy; it.place() }

    private fun tracker(
        vararg groups: List<Row>,
        holes: List<Box> = emptyList(),
        bottomLimit: Int? = null,
        openAbove: Boolean = false,
        openBelow: Boolean = false,
    ) = CoverTracker(
        CoverTarget(feed, groups.map { g -> g.map { it.node } }, Limits(0, bottomLimit), holes, openAbove, openBelow), 2400,
    )

    private fun CoverTracker.next(ms: Long = 16): CoverTracker.Step {
        now += ms
        return step(now)
    }

    @Test
    fun restingFeedKeepsItsCoverExactly() {
        val shelf = listOf(row(1100, 126), row(1226, 874))
        val t = tracker(shelf)
        repeat(20) {
            val s = t.next()
            assertEquals(listOf(box(0, 1100, 1080, 2100)), s.boxes)
            assertEquals(0, s.moved)
            assertFalse(s.lost)
        }
    }

    @Test
    fun coverIsWhereTheRowsAreInEveryFrame() {
        val shelf = listOf(row(1100, 126), row(1226, 874))
        val t = tracker(shelf)
        t.next()
        for (i in 1..12) {
            scroll(-40)
            val s = t.next()
            assertEquals(-40, s.moved)
            // The edge that goes ahead is stretched by one frame's way, the other one is exact.
            assertEquals(listOf(box(0, 1100 - 40 * i - 40, 1080, 2100 - 40 * i)), s.boxes)
        }
        // Standing still, the stretch is gone at once: no slow creeping.
        assertEquals(listOf(box(0, 620, 1080, 1620)), t.next().boxes)
    }

    @Test
    fun scrollingBackStretchesTheOtherEdge() {
        val shelf = listOf(row(400, 800))
        val t = tracker(shelf)
        t.next()
        scroll(50)
        assertEquals(listOf(box(0, 450, 1080, 1300)), t.next().boxes)
    }

    @Test
    fun aRowThatIsReusedElsewhereIsDropped() {
        // The title left at the top; YouTube reuses its view for a new row at the bottom.
        val title = row(150, 126)
        val shorts = row(276, 874)
        val t = tracker(listOf(title, shorts))
        t.next()
        scroll(-20)
        title.top = 2100
        title.place()
        val s = t.next()
        assertTrue(s.lost)
        assertTrue(s.boxes.all { it.bottom <= 1130 })
    }

    @Test
    fun rowsBetweenTheFirstAndTheLastStayCovered() {
        val a = row(300, 126)
        val b = row(426, 700)
        val c = row(1126, 700)
        val t = tracker(listOf(a, b, c))
        t.next()
        for (i in 1..30) {
            scroll(-60)
            val s = t.next()
            assertTrue("frame $i: ${s.boxes}", s.boxes.size <= 1) // never a gap in the middle
        }
    }

    @Test
    fun shelfThatGoesOnBelowTheScreenStaysCoveredUntilTheNextLook() {
        val shorts = row(1500, 800)
        val t = tracker(listOf(shorts), openBelow = true)
        t.next()
        scroll(-300)
        // What came in below the row is not known yet.
        assertEquals(2211, t.next().boxes.single().bottom)
        // But not for ever, should the next look never come.
        t.next(1100)
        assertEquals(2000, t.next().boxes.single().bottom)
    }

    @Test
    fun aVideoBelowTheShelfIsNotCovered() {
        val shorts = row(1200, 800)
        val t = tracker(listOf(shorts), openBelow = false)
        t.next()
        scroll(-300)
        assertEquals(1700, t.next().boxes.single().bottom)
    }

    @Test
    fun coversVanishWithTheirRowsAndWithTheFeed() {
        val shorts = row(300, 800)
        val t = tracker(listOf(shorts))
        t.next()
        shorts.gone = true
        shorts.place()
        val s = t.next()
        assertEquals(emptyList<Box>(), s.boxes)
        assertTrue(s.lost)

        val other = row(300, 800)
        val u = tracker(listOf(other))
        feed.moveTo(area, false) // another page was opened
        val v = u.next()
        assertEquals(emptyList<Box>(), v.boxes)
        assertTrue(v.lost)
    }

    @Test
    fun messageBarAndMiniPlayerStayVisible() {
        val shorts = row(300, 1900)
        val bar = box(0, 1000, 1080, 1100)
        val s = tracker(listOf(shorts), holes = listOf(bar), bottomLimit = 2000).next()
        assertEquals(listOf(box(0, 300, 1080, 1000), box(0, 1100, 1080, 2000)), s.boxes)
    }

    @Test
    fun nothingToCover() {
        val s = tracker().next()
        assertEquals(emptyList<Box>(), s.boxes)
        assertFalse(s.lost)
    }
}
