package hu.ulpifex.rovidzar.detect

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pretend player whose pages move like a real one: pulled by a finger, snapping, reusing its views. */
class OneVideoTest {
    private val area = box(0, 100, 1080, 2100)
    private val height = area.height

    private inner class Player(
        start: Int = 5,
        val numbered: Boolean = true,
        val turns: Boolean = true,
        val views: Int = 3,
        val sideways: Boolean = false,
    ) {
        var at = start.toDouble()
        var asked = 0
        private val pool = List(views) { n(area) }
        val list: FakeNode = FakeNode(className = "androidx.recyclerview.widget.RecyclerView", bounds = area, onScroll = { forward ->
            asked++
            if (turns) goal = at.roundToInt() + if (forward) 1 else -1
            turns
        })
        var goal: Int? = null

        init {
            place()
        }

        fun place() {
            list.kids.clear()
            pool.forEach { it.isVisible = false } // Android does not find a view that left the list
            val first = floor(at).toInt()
            for (i in first..first + 1) {
                val from = ((i - at) * height).roundToInt()
                val whole = if (sideways) box((from * 1080.0 / height).roundToInt(), area.top, (from * 1080.0 / height).roundToInt() + 1080, area.bottom)
                else box(0, area.top + from, 1080, area.top + from + height)
                val seen = whole.intersect(area) ?: continue
                val view = pool[Math.floorMod(i, views)]
                view.moveTo(seen, true)
                view.row = if (numbered) i else null
                list.add(view)
            }
        }
    }

    private var now = 10_000L
    private lateinit var p: Player
    private lateinit var video: OneVideo
    private var left = false

    private fun open(player: Player) {
        p = player
        video = OneVideo(ReelsPlayer(p.list, p.list), now)
        repeat(3) { frame() }
        now += 1000
        frame()
    }

    /** One frame: a turn of the page that was asked for goes on, then the keeper looks. */
    private fun frame(): OneVideo.Step {
        now += 16
        p.goal?.let { goal ->
            val rest = goal - p.at
            if (abs(rest) < 0.12) {
                p.at = goal.toDouble()
                p.goal = null
            } else {
                p.at += if (rest > 0) 0.1 else -0.1
            }
            p.place()
        }
        return video.step(now).also { if (it.leave) left = true }
    }

    private fun drag(to: Double, frames: Int = 8, check: (OneVideo.Step) -> Unit = {}) {
        val from = p.at
        for (i in 1..frames) {
            p.at = from + (to - from) * i / frames
            p.place()
            check(frame())
        }
    }

    /** Every visible part of another video than [opened] is covered. */
    private fun assertOthersCovered(step: OneVideo.Step, opened: Int) {
        val first = floor(p.at).toInt()
        for (i in first..first + 1) {
            val top = area.top + ((i - p.at) * height).roundToInt()
            val seen = box(0, top, 1080, top + height).intersect(area) ?: continue
            val covered = step.boxes.any { it.intersect(seen) == seen }
            if (i != opened) assertTrue("video $i at ${p.at} must be covered by ${step.boxes}", covered)
        }
    }

    private fun waitUntilBack(opened: Int) {
        repeat(200) {
            val s = frame()
            assertOthersCovered(s, opened)
            if (p.at == opened.toDouble() && p.goal == null) return
        }
        error("not back, still at ${p.at}")
    }

    @Test
    fun openedVideoIsNotCoveredAndNothingIsAsked() {
        open(Player())
        repeat(50) {
            val s = frame()
            assertEquals(emptyList<Box>(), s.boxes)
            assertFalse(s.busy)
        }
        assertEquals(0, p.asked)
    }

    @Test
    fun nextVideoIsCoveredAllTheWayAndTurnedBack() {
        for (numbered in listOf(true, false)) {
            open(Player(numbered = numbered))
            drag(6.0) { assertOthersCovered(it, 5) }
            waitUntilBack(5)
            val s = frame()
            assertEquals(emptyList<Box>(), s.boxes)
            assertFalse(s.busy)
            assertFalse(left)
        }
    }

    @Test
    fun videoBeforeIsCoveredAndTurnedBackToo() {
        for (numbered in listOf(true, false)) {
            open(Player(numbered = numbered))
            drag(4.0) { assertOthersCovered(it, 5) }
            waitUntilBack(5)
            assertFalse(left)
        }
    }

    @Test
    fun pullingAgainAndAgainDoesNotHelp() {
        for (numbered in listOf(true, false)) {
            open(Player(numbered = numbered))
            repeat(6) {
                drag(6.0)
                waitUntilBack(5)
                repeat(5) { frame() }
            }
            assertFalse(left)
        }
    }

    @Test
    fun twoVideosFurtherIsTurnedBackTwice() {
        for (numbered in listOf(true, false)) {
            open(Player(numbered = numbered))
            drag(7.0, frames = 12) { assertOthersCovered(it, 5) }
            waitUntilBack(5)
            assertFalse(left)
        }
    }

    @Test
    fun lettingGoHalfWayNeedsNothing() {
        open(Player())
        drag(5.4)
        drag(5.0)
        frame()
        assertEquals(0, p.asked)
        assertEquals(emptyList<Box>(), frame().boxes)
    }

    @Test
    fun jumpWithoutAFrameInBetweenIsNoticed() {
        open(Player())
        p.at = 6.0
        p.place()
        assertOthersCovered(frame(), 5)
        waitUntilBack(5)
    }

    @Test
    fun aListThatCannotBeTurnedIsLeft() {
        open(Player(turns = false))
        drag(6.0) { assertOthersCovered(it, 5) }
        frame()
        assertTrue(left)
        // If even leaving did not help, the person is not kept in front of a black screen.
        now += 3000
        frame()
        now += 3000
        assertEquals(emptyList<Box>(), frame().boxes)
    }

    @Test
    fun appMayStillJumpWhileThePlayerIsOpening() {
        p = Player(start = 0)
        video = OneVideo(ReelsPlayer(p.list, p.list), now)
        frame()
        p.at = 12.0
        p.place()
        assertEquals(emptyList<Box>(), frame().boxes)
        now += 1000
        assertEquals(emptyList<Box>(), frame().boxes)
        assertEquals(0, p.asked)
        drag(13.0)
        waitUntilBack(12)
    }

    @Test
    fun quickPullRightAfterOpeningCounts() {
        p = Player()
        video = OneVideo(ReelsPlayer(p.list, p.list), now)
        frame()
        video.touched()
        drag(6.0) { assertOthersCovered(it, 5) }
        waitUntilBack(5)
    }

    @Test
    fun sameVideoInANewViewIsStillTheOpenedOne() {
        open(Player(numbered = false))
        p.list.kids.clear()
        p.list.add(n(area)) // the app drew it again
        assertEquals(emptyList<Box>(), frame().boxes)
        assertEquals(0, p.asked)
    }

    @Test
    fun commentsThatShrinkTheVideoAreNotCovered() {
        open(Player())
        p.list.kids.single().moveTo(box(0, 100, 1080, 900), true)
        assertEquals(emptyList<Box>(), frame().boxes)
        assertEquals(0, p.asked)
    }

    @Test
    fun picturesSideBySideAreLeftAlone() {
        open(Player(sideways = true))
        drag(5.5) { assertEquals(emptyList<Box>(), it.boxes) }
        assertEquals(0, p.asked)
    }

    @Test
    fun closedPlayerIsReported() {
        open(Player())
        p.list.kids.forEach { it.isVisible = false }
        p.list.isVisible = false
        assertTrue(frame().lost)
    }
}
