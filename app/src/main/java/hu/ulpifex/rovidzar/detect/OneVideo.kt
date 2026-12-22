package hu.ulpifex.rovidzar.detect

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * Keeps an open Reels player on the one video that was opened. No app can forbid the finger to move another app's
 * list, so this does the next best thing: every other video that comes into sight is covered while it moves in, and
 * as soon as one has arrived, the list is turned back to the opened video. If the list cannot be turned back, the
 * player is left instead ([Step.leave]).
 *
 * A video's place is counted from the opened one: 0 is the opened video, 1 the next, -1 the one before. The list
 * usually tells the number of each page; where it does not, the pages are counted as they pass by.
 */
class OneVideo(player: ReelsPlayer, private val openedAt: Long) {
    /**
     * [boxes]: the parts of other videos to cover, inside [area]. [busy]: something moves or still has to happen, so
     * the next frame has to be looked at too. [lost]: the player is gone.
     */
    class Step(
        val boxes: List<Box> = emptyList(),
        val area: Box? = null,
        val busy: Boolean = false,
        val lost: Boolean = false,
        val leave: Boolean = false,
    )

    private val list = checkNotNull(player.pages)
    private val pager = player.pager ?: list

    /** The page that last filled the player, and its place. */
    private var current: UiNode? = null
    private var currentRow: Int? = null
    private var place = 0
    private var openedRow: Int? = null

    /** False once two pages claimed the same number. */
    private var numbered = true

    private var area = list.bounds
    private var touched = false
    private var moved = false
    private var lastWay = 1
    private var tries = 0
    private var nextTry = 0L
    private var gaveUpAt = 0L
    private var lastEdge: Int? = null
    private var lastEdgeAt = 0L
    private var lead = 0

    /** How often every page was read: the first times are slow, so they must not wait for the first pull. */
    private var practised = 0

    fun isFor(other: ReelsPlayer): Boolean = other.pages?.identity == list.identity

    /** A finger touched the screen: from now on another video is the person's doing, not the app's own loading. */
    fun touched() {
        touched = true
    }

    fun step(now: Long): Step {
        // Nearly always: the opened video fills the player. One question is enough to know that.
        val known = current
        if (known != null && place == 0 && practised >= PRACTICE && known.refresh() && known.isVisible && known.bounds.fills(area, 0.99) &&
            known.row == currentRow
        ) {
            rest()
            return Step(area = area)
        }

        if (!list.refresh() || !list.isVisible || list.bounds.isEmpty) return Step(lost = true)
        area = list.bounds
        practised++
        val pages = list.children
            .filter { it.refresh() && it.isVisible && !it.bounds.isEmpty && it.bounds.width >= area.width * 0.5 }
            .sortedBy { it.bounds.top }
        if (pages.isEmpty()) return Step(area = area)
        val full = pages.firstOrNull { it.bounds.fills(area, 0.9) }

        if (known == null || now - openedAt < LOADING_MS && !touched) {
            // The player is just opening: the app may still jump to the video that was chosen.
            if (full != null) {
                arrive(full, 0)
                openedRow = full.row
            }
            return Step(area = area)
        }
        // Pages side by side are pictures of one post, not the next video.
        if (pages.size > 1 && pages[1].bounds.top < pages[0].bounds.bottom - area.height / 2) return Step(area = area)
        if (pages.size > 1 || full == null) moved = true

        val places = placesOf(pages, known, full)
        if (full != null) {
            val before = place
            arrive(full, places[pages.indexOf(full)])
            if (abs(place) < abs(before)) { // on the way back
                tries = 0
                nextTry = now
            }
        }
        // One page moved out of the way of another: that way it goes on, if the pages cannot be counted.
        if (pages.size > 1) lastWay = if (places.first() >= 0) 1 else -1

        if (place == 0 && full != null && pages.size == 1) {
            rest()
            openedRow = full.row ?: openedRow
            return Step(area = area)
        }
        if (gaveUpAt != 0L && now - gaveUpAt > GIVE_UP_MS) return Step(area = area)

        var leave = false
        if (full != null && place != 0 && gaveUpAt == 0L && now >= nextTry) {
            val forward = place < 0
            if (tries < MAX_TRIES && (pager.scroll(forward) || pager !== list && list.scroll(forward))) {
                tries++
                nextTry = now + RETRY_MS
            } else {
                leave = true
                gaveUpAt = now
            }
        }
        return Step(boxes = covers(pages, places, now), area = area, busy = true, leave = leave)
    }

    private fun arrive(page: UiNode, at: Int) {
        current = page
        currentRow = page.row
        place = at
    }

    private fun rest() {
        moved = false
        tries = 0
        nextTry = 0L
        gaveUpAt = 0L
        lastEdge = null
        lead = 0
    }

    private fun placesOf(pages: List<UiNode>, known: UiNode, full: UiNode?): List<Int> {
        if (pages.map { it.row }.distinct().size < pages.size) numbered = false
        val opened = openedRow
        if (numbered && opened != null && pages.all { it.row != null }) return pages.map { it.row!! - opened }
        val index = pages.indexOfFirst { it.identity == known.identity }
        if (index >= 0) return pages.indices.map { place + it - index }
        // The app drew the same video into a new view: nothing has moved.
        if (!moved && full != null) return pages.indices.map { place + it - pages.indexOf(full) }
        // The page was gone between two looks. It went the way the pages were going, or were sent.
        val way = if (tries > 0 && place != 0) -place.sign else lastWay
        return if (way > 0) pages.indices.map { place + 1 + it } else pages.indices.map { place - pages.size + it }
    }

    /**
     * The other videos, stretched over the opened one while they move, the more the faster: the screen shows a frame
     * later than it is read, and reading takes a while in a busy app. The opened video is on its way out then anyway.
     */
    private fun covers(pages: List<UiNode>, places: List<Int>, now: Long): List<Box> {
        val opened = places.indexOf(0)
        val others = pages.filterIndexed { i, _ -> places[i] != 0 }.map { it.bounds }
        if (opened < 0) return others
        val box = pages[opened].bounds
        val below = others.any { it.top > box.top }
        val edge = if (below) box.bottom else box.top
        val from = lastEdge ?: if (below) area.bottom else area.top
        val speed = abs(edge - from).toDouble() / (now - lastEdgeAt).coerceIn(8L, 100L)
        lead = min(max((speed * AHEAD_MS).toInt(), lead / 2), area.height / 3)
        lastEdge = edge
        lastEdgeAt = now
        return others.map {
            if (it.top > box.top) it.copy(top = it.top - lead) else it.copy(bottom = it.bottom + lead)
        }
    }

    private fun Box.fills(area: Box, part: Double) = height >= area.height * part && width >= area.width * part

    private companion object {
        const val LOADING_MS = 800L
        const val AHEAD_MS = 60
        const val PRACTICE = 3
        const val RETRY_MS = 700L
        const val MAX_TRIES = 4
        const val GIVE_UP_MS = 1500L
    }
}
