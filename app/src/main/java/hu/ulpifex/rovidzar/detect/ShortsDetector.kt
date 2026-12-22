package hu.ulpifex.rovidzar.detect

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Which YouTube page is on the screen. */
enum class Screen { HOME, SUBSCRIPTIONS, SEARCH, SHORTS_PLAYER, OTHER }

/** What the person switched on in the app. */
data class Options(
    val hideHome: Boolean = true,
    val hideSubscriptions: Boolean = true,
    val hideSearch: Boolean = false,
    val coverShortsTab: Boolean = true,
    val pickVideosChip: Boolean = true,
)

/** The result of one look at the YouTube window. Boxes are in screen pixels. */
data class Analysis(
    val screen: Screen,
    /** The visible part of the feed list; the cover boxes never leave it. */
    val feedArea: Box?,
    /** The Shorts shelf rows to cover, merged, top to bottom. */
    val coverBoxes: List<Box>,
    /** The Shorts button of the bottom bar, when it should be covered. */
    val shortsTab: Box?,
    /** The "Videos" filter chip of the Subscriptions page, when it is there and not chosen yet. */
    val videosChip: UiNode?,
)

/**
 * Finds the Shorts in the YouTube app's window, from what Android's accessibility tree shows (the same tree a screen
 * reader uses). Plain Kotlin without Android, so it is tested on the JVM with dumps of the real app.
 *
 * What the YouTube app (21.18, December 2026) looks like in that tree:
 * - the bottom bar is `pivot_bar`, its buttons are labelled Home / Shorts / Subscriptions / You (in Hungarian
 *   Kezdőlap / Shorts / Feliratkozások / Te); the selected one is the open page;
 * - the Home and Subscriptions feeds are a list with the id `results`; every row of it is one feed item: a video,
 *   a title, a row of filter chips (`chip_cloud_chip_modern_text`), or a row of Shorts side by side;
 * - a Short in the feed is described as "<title>, <views>, <channel>, <age> - play Short" (Hungarian:
 *   "… – rövid videó lejátszása"), and its picture is taller than wide;
 * - the Shorts player is `reel_watch_fragment_root` / `reel_recycler`;
 * - a search shows `search_query` in the top bar (the Home button stays selected), the start pages show `youtube_logo`.
 */
object ShortsDetector {
    const val YOUTUBE_PACKAGE = "com.google.android.youtube"

    private val SHORT_ENDINGS = listOf("play short", "rövid videó lejátszása")
    private val HOME_TAB = setOf("home", "kezdőlap")
    private val SUBSCRIPTIONS_TAB = setOf("subscriptions", "feliratkozások")
    private val VIDEOS_CHIP = setOf("videos", "videók")

    fun analyze(root: UiNode, screenWidth: Int, screenHeight: Int, options: Options): Analysis {
        if (isShortsPlayer(root, screenWidth, screenHeight)) {
            return Analysis(Screen.SHORTS_PLAYER, null, emptyList(), null, null)
        }
        val pivot = root.findAllById("pivot_bar").firstOrNull { it.isVisible && !it.bounds.isEmpty }
        val tabs = pivot?.let { tabButtons(it) }.orEmpty()
        val shortsTabNode = tabs.firstOrNull { it.label.contains("shorts", ignoreCase = true) }
        val shortsTab = if (options.coverShortsTab) shortsTabNode?.bounds?.takeUnless { it.isEmpty } else null

        val screen = screenOf(root, tabs, shortsTabNode)
        val wantFeed = when (screen) {
            Screen.HOME -> options.hideHome
            Screen.SUBSCRIPTIONS -> options.hideSubscriptions
            Screen.SEARCH -> options.hideSearch
            else -> false
        }
        val feed = if (wantFeed) visibleFeed(root) else null
        val area = feed?.let { feedArea(root, it, screenHeight) }
        val boxes = if (feed != null && area != null) {
            val holes = floatingParts(root, screenWidth, screenHeight)
            shortsBoxes(feed, area, screenWidth, screenHeight).flatMap { b -> holes.fold(listOf(b)) { acc, hole -> acc.flatMap { subtract(it, hole) } } }
        } else {
            emptyList()
        }
        val chip = if (screen == Screen.SUBSCRIPTIONS && options.hideSubscriptions && options.pickVideosChip) {
            videosChip(root)
        } else {
            null
        }
        return Analysis(screen, area, boxes, shortsTab, chip)
    }

    /** True if the full-screen Shorts player is open. */
    fun isShortsPlayer(root: UiNode, screenWidth: Int, screenHeight: Int): Boolean {
        val half = screenWidth.toLong() * screenHeight / 2
        return (root.findAllById("reel_recycler") + root.findAllById("reel_watch_fragment_root"))
            .any { it.isVisible && it.bounds.area > half }
    }

    /** True if [label] is how YouTube describes a Short in a feed. */
    fun isShortLabel(label: String): Boolean {
        val lower = label.trim().lowercase()
        return SHORT_ENDINGS.any { lower.endsWith(it) }
    }

    private fun tabButtons(pivot: UiNode): List<UiNode> {
        val out = ArrayList<UiNode>()
        walk(pivot, maxNodes = 200, maxDepth = 4) { node ->
            if (node !== pivot && node.isClickable) {
                if (!node.bounds.isEmpty) out += node
                false
            } else {
                true
            }
        }
        return out.sortedBy { it.bounds.left }
    }

    private fun screenOf(root: UiNode, tabs: List<UiNode>, shortsTab: UiNode?): Screen {
        if (tabs.isEmpty()) return Screen.OTHER // a video, a dialog, a settings page …
        val searching = (root.findAllById("search_query") + root.findAllById("search_box"))
            .any { it.isVisible && !it.bounds.isEmpty }
        if (searching) return Screen.SEARCH
        // Channel pages, playlists etc. keep the bottom bar but have no YouTube logo in the top bar.
        val startPage = root.findAllById("youtube_logo").any { it.isVisible && !it.bounds.isEmpty }
        if (!startPage) return Screen.OTHER
        val index = tabs.indexOfFirst { it.isSelected }
        if (index < 0) return Screen.OTHER
        val selected = tabs[index]
        val name = selected.label.lowercase()
        return when {
            name in HOME_TAB -> Screen.HOME
            name in SUBSCRIPTIONS_TAB -> Screen.SUBSCRIPTIONS
            selected === shortsTab -> Screen.OTHER
            // Another language: Home is always the first button, Subscriptions the one before "You".
            index == 0 -> Screen.HOME
            tabs.size >= 4 && index == tabs.size - 2 -> Screen.SUBSCRIPTIONS
            else -> Screen.OTHER
        }
    }

    private fun visibleFeed(root: UiNode): UiNode? =
        root.findAllById("results").filter { it.isVisible && !it.bounds.isEmpty }.maxByOrNull { it.bounds.area }

    /** The feed's visible part, without the mini player that may lie over its bottom. */
    private fun feedArea(root: UiNode, feed: UiNode, screenHeight: Int): Box {
        var area = feed.bounds
        for (player in root.findAllById("watch_player")) {
            val b = player.bounds
            if (!player.isVisible || b.isEmpty) continue
            if (b.height < screenHeight * 0.35 && b.top > area.top && b.top < area.bottom) {
                area = area.copy(bottom = b.top)
            }
        }
        return area
    }

    /**
     * YouTube's own messages and buttons that float over the feed (the "mealbar" / snackbar in `bottom_ui_container`,
     * floating buttons in `fab_container`). They are cut out of the covers, so they always stay visible.
     */
    private fun floatingParts(root: UiNode, w: Int, h: Int): List<Box> {
        val half = w.toLong() * h / 2
        return listOf("bottom_ui_container", "fab_container")
            .flatMap { root.findAllById(it) }
            .filter { it.isVisible }
            .flatMap { it.children }
            .filter { it.isVisible && !it.bounds.isEmpty && it.bounds.area < half }
            .map { it.bounds }
    }

    /** [box] without [hole]: up to four boxes (above, below, left and right of the hole). */
    fun subtract(box: Box, hole: Box): List<Box> {
        val cut = box.intersect(hole) ?: return listOf(box)
        val out = ArrayList<Box>(4)
        if (cut.top > box.top) out += Box(box.left, box.top, box.right, cut.top)
        if (cut.bottom < box.bottom) out += Box(box.left, cut.bottom, box.right, box.bottom)
        if (cut.left > box.left) out += Box(box.left, cut.top, cut.left, cut.bottom)
        if (cut.right < box.right) out += Box(cut.right, cut.top, box.right, cut.bottom)
        return out
    }

    private class Row(
        val box: Box,
        val shortLabel: Boolean,
        val portrait: Boolean,
        val titledShorts: Boolean,
        val chips: Boolean,
        val small: Boolean,
        val spacer: Boolean,
        val cellWidth: Int,
    )

    private fun describe(node: UiNode, box: Box, area: Box, w: Int, h: Int): Row {
        var shortLabel = false
        var portrait = false
        var titled = false
        var chips = false
        var largeImage = false
        walk(node, maxNodes = 400, maxDepth = 9) { c ->
            val label = c.label
            if (isShortLabel(label)) shortLabel = true
            if (label.equals("Shorts", ignoreCase = true)) titled = true
            if (c.viewId?.contains("chip_cloud") == true) chips = true
            if (c.className?.endsWith("ImageView") == true) {
                val b = c.bounds
                if (b.width >= w * 0.3) largeImage = true
                // A Short's picture: tall, and narrow because Shorts stand side by side. Only trusted when it is
                // not cut by the top or bottom edge of the feed (a cut picture has the wrong shape).
                val narrow = b.width >= w * 0.2 && b.width <= w * 0.6
                val uncut = b.top > area.top + 2 && b.bottom < area.bottom - 2
                if (narrow && uncut && b.height >= b.width * 1.3) portrait = true
            }
            true
        }
        return Row(
            box = box,
            shortLabel = shortLabel,
            portrait = portrait,
            titledShorts = titled,
            chips = chips,
            small = box.height < h * 0.12 && !largeImage,
            spacer = box.height < h * 0.03,
            cellWidth = gridCellWidth(node, w),
        )
    }

    /** The width of the cells if this row is a row of items side by side (like Shorts), else 0. */
    private fun gridCellWidth(row: UiNode, w: Int): Int {
        var result = 0
        val range = (w * 0.2).toInt()..(w * 0.6).toInt()
        walk(row, maxNodes = 60, maxDepth = 3) { c ->
            if (result != 0) return@walk false
            val kids = c.children.filter { !it.bounds.isEmpty }
            if (kids.size >= 2 && kids.all { it.bounds.width in range }) {
                result = kids.first().bounds.width
                false
            } else {
                true
            }
        }
        return result
    }

    private fun shortsBoxes(feed: UiNode, area: Box, w: Int, h: Int): List<Box> {
        val rows = feed.children
            .filter { it.isVisible }
            .mapNotNull { node -> node.bounds.intersect(area)?.let { describe(node, it, area, w, h) } }
            .sortedBy { it.box.top }
        if (rows.isEmpty()) return emptyList()

        fun previous(i: Int): Int? = (i - 1 downTo 0).firstOrNull { !rows[it].spacer }
        fun next(i: Int): Int? = (i + 1 until rows.size).firstOrNull { !rows[it].spacer }
        fun touchesTop(r: Row) = r.box.top <= area.top + 2
        fun touchesBottom(r: Row) = r.box.bottom >= area.bottom - 2

        val shortRow = BooleanArray(rows.size) { !rows[it].chips && (rows[it].shortLabel || rows[it].portrait) }

        // A row of the same side-by-side cells right next to a Shorts row belongs to the same shelf (its own label
        // may be in an unknown language and its pictures cut by the screen edge).
        var changed = true
        while (changed) {
            changed = false
            for (i in rows.indices) {
                if (shortRow[i] || rows[i].chips || rows[i].cellWidth == 0) continue
                val same = listOfNotNull(previous(i), next(i)).any { j ->
                    shortRow[j] && rows[j].cellWidth > 0 && abs(rows[j].cellWidth - rows[i].cellWidth) <= w * 0.05
                }
                if (same) {
                    shortRow[i] = true
                    changed = true
                }
            }
        }

        val cover = shortRow.copyOf()
        for (i in rows.indices) {
            val r = rows[i]
            if (r.chips) continue
            // The shelf's own title row ("Shorts").
            if (r.titledShorts && r.small) cover[i] = true
            if (!shortRow[i]) continue
            // The title above a shelf and the "show more" row below it. A small row cut by the edge may be a
            // video that is only peeking in, so it is left alone until it is fully visible.
            previous(i)?.let { p ->
                val pr = rows[p]
                if (!shortRow[p] && pr.small && !pr.chips && (!touchesTop(pr) || pr.titledShorts)) cover[p] = true
            }
            next(i)?.let { q ->
                val qr = rows[q]
                if (!shortRow[q] && qr.small && !qr.chips && !touchesBottom(qr)) cover[q] = true
            }
        }

        // Merge the covered rows into as few boxes as possible (and swallow thin spacer rows between them).
        val gap = (h * 0.03).toInt()
        val out = ArrayList<Box>()
        for (i in rows.indices) {
            if (!cover[i]) continue
            val b = rows[i].box
            val last = out.lastOrNull()
            if (last != null && b.top - last.bottom <= gap) {
                out[out.size - 1] = Box(min(last.left, b.left), last.top, max(last.right, b.right), max(last.bottom, b.bottom))
            } else {
                out += b
            }
        }
        return out
    }

    private fun videosChip(root: UiNode): UiNode? {
        for (text in root.findAllById("chip_cloud_chip_modern_text")) {
            if (!text.isVisible || text.label.lowercase() !in VIDEOS_CHIP) continue
            var node: UiNode? = text
            var selected = false
            var target: UiNode? = null
            var hops = 0
            while (node != null && hops < 4) {
                if (node.isSelected) selected = true
                if (node.isClickable) {
                    target = node
                    break
                }
                node = node.parent
                hops++
            }
            return if (selected) null else (target ?: text)
        }
        return null
    }
}
