package hu.ulpifex.rovidzar.detect

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The part of the screen that may be covered: below the status bar, above the mini player or the keyboard. */
data class Limits(val top: Int, val bottom: Int?) {
    /** The part of [feed] inside the limits; null if nothing is left. */
    fun cut(feed: Box): Box? =
        feed.copy(top = max(feed.top, top), bottom = min(feed.bottom, bottom ?: feed.bottom)).takeUnless { it.isEmpty }
}

/**
 * What to cover, as nodes of the YouTube window rather than as fixed places: where they are is read again for every
 * frame while the feed moves ([CoverTracker]).
 */
class CoverTarget(
    val feed: UiNode,
    /**
     * The covered rows (Shorts, their title, "show more"), top to bottom. Rows right below each other are one group,
     * which is covered as a whole.
     */
    val groups: List<List<UiNode>>,
    val limits: Limits,
    /** YouTube's own floating messages and buttons, which stay visible. */
    val holes: List<Box>,
    /** The first / last covered row was the first / last row on the screen, so the shelf may go on beyond it. */
    val openAbove: Boolean,
    val openBelow: Boolean,
) {
    /** The same, but nothing at or below [y] is covered (the keyboard is there). */
    fun above(y: Int) = CoverTarget(
        feed, groups, limits.copy(bottom = min(limits.bottom ?: y, y)), holes, openAbove, openBelow,
    )
}

/** Cuts the [boxes] to [area] and the [holes] out of them. */
fun visibleCovers(area: Box, boxes: List<Box>, holes: List<Box>): List<Box> =
    boxes.mapNotNull { it.intersect(area) }.flatMap { box ->
        holes.fold(listOf(box)) { parts, hole -> parts.flatMap { ShortsDetector.subtract(it, hole) } }
    }

/** The smallest box around all of these (at least one). */
fun List<Box>.around() = Box(minOf { it.left }, minOf { it.top }, maxOf { it.right }, maxOf { it.bottom })

/**
 * Keeps the covers on the Shorts while the feed moves. Looking through the whole YouTube window takes too long to do
 * for every frame, and Android reports a scroll only about ten times a second; so the detector decides now and then
 * which rows to cover, and this class only asks where those few rows are right now.
 *
 * YouTube reuses the views of rows that left the screen for new rows. A row that suddenly turns up somewhere else is
 * therefore another item: it is dropped, and the next look at the window decides about it.
 *
 * Asking where a row is means waiting for the YouTube app for a moment, so as little as possible is asked: only the
 * first and the last row of a group, and the feed itself (it grows when the top bar slides away) every other time.
 */
class CoverTracker(private val target: CoverTarget, private val screenHeight: Int, startLead: Int = 0) {
    /** [moved]: pixels since the last step (negative: up). [lost]: a row is gone, the window needs a new look. */
    class Step(val boxes: List<Box>, val area: Box?, val moved: Int, val lost: Boolean)

    private class Tracked(val node: UiNode, var box: Box)

    private val groups = target.groups.map { rows -> rows.map { Tracked(it, it.bounds) }.toMutableList() }.toMutableList()
    private val firstRow = groups.firstOrNull()?.firstOrNull()
    private val lastRow = groups.lastOrNull()?.lastOrNull()
    private var area: Box? = target.limits.cut(target.feed.bounds)
    private var steps = 0
    private var openAboveSince = 0L
    private var openBelowSince = 0L

    /** How far the leading edge is stretched, because the screen shows a frame a little later than it is read. */
    var lead = startLead
        private set

    fun step(now: Long): Step {
        // The first step comes after a look at the whole window: the feed may have moved far since, and every row was
        // read at a slightly different moment, so all of them are read again.
        val first = steps == 0
        val before = area
        val current = when {
            steps++ % FEED_EVERY != 0 && groups.isNotEmpty() -> before
            target.feed.refresh() && target.feed.isVisible -> target.limits.cut(target.feed.bounds)
            else -> null
        }
        area = current
        if (current == null || before == null) {
            val hadRows = groups.isNotEmpty()
            groups.clear()
            return Step(emptyList(), current, 0, hadRows || current == null)
        }

        var lost = false
        val moves = ArrayList<Int>()
        val read = HashSet<Tracked>()
        val far = if (first) current.height else current.height / 2
        for (rows in groups) {
            val ask = if (first) rows.toList() else listOf(rows.first(), rows.last()).distinct()
            for (row in ask) {
                val box = if (row.node.refresh() && row.node.isVisible) row.node.bounds.intersect(current) else null
                if (box == null || isElsewhere(row.box, box, far)) {
                    rows -= row
                    lost = true
                    continue
                }
                moveOf(row.box, before, box, current)?.let { moves += it }
                row.box = box
                read += row
            }
        }
        groups.removeAll { it.isEmpty() }
        val moved = moves.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }
        for (rows in groups) for (row in rows) if (row !in read) row.box = row.box.movedBy(moved)

        lead = min(max(if (first) 0 else abs(moved), (lead * LEAD_DECAY).toInt()), (screenHeight * MAX_LEAD).toInt())
        val boxes = groups.map { rows -> rows.map { it.box }.around() }.toMutableList()
        if (boxes.isNotEmpty()) openEnds(boxes, current, now)
        val stretched = boxes.map {
            when {
                moved < 0 -> it.copy(top = it.top - lead)
                moved > 0 -> it.copy(bottom = it.bottom + lead)
                else -> it
            }
        }
        return Step(visibleCovers(current, stretched, target.holes), current, moved, lost)
    }

    /**
     * A shelf that reached the edge of the screen may go on: what scrolls in right behind it stays covered for a
     * moment, until the next look at the window tells what it is.
     */
    private fun openEnds(boxes: MutableList<Box>, area: Box, now: Long) {
        if (target.openBelow && groups.last().last() === lastRow && boxes.last().bottom < area.bottom - EDGE) {
            if (openBelowSince == 0L) openBelowSince = now
            if (now - openBelowSince < OPEN_END_MS) boxes[boxes.size - 1] = boxes.last().copy(bottom = area.bottom)
        }
        if (target.openAbove && groups.first().first() === firstRow && boxes.first().top > area.top + EDGE) {
            if (openAboveSince == 0L) openAboveSince = now
            if (now - openAboveSince < OPEN_END_MS) boxes[0] = boxes.first().copy(top = area.top)
        }
    }

    private fun Box.movedBy(dy: Int) = copy(top = top + dy, bottom = bottom + dy)

    private fun isElsewhere(old: Box, new: Box, far: Int): Boolean =
        abs(new.top - old.top) > far && abs(new.bottom - old.bottom) > far

    /** How far the row moved, from an edge that was inside the feed both times; null if there is none. */
    private fun moveOf(old: Box, oldArea: Box, new: Box, newArea: Box): Int? = when {
        old.top > oldArea.top + EDGE && new.top > newArea.top + EDGE -> new.top - old.top
        old.bottom < oldArea.bottom - EDGE && new.bottom < newArea.bottom - EDGE -> new.bottom - old.bottom
        else -> null
    }

    private companion object {
        const val EDGE = 3
        const val LEAD_DECAY = 0.6
        const val MAX_LEAD = 0.08
        const val OPEN_END_MS = 1000L
        const val FEED_EVERY = 2
    }
}
