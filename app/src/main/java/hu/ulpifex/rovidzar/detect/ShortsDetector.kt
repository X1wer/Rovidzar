package hu.ulpifex.rovidzar.detect

import kotlin.math.abs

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

/**
 * Remembers which feed belongs to a start page (Home, Subscriptions). The YouTube logo in the top bar tells that, but
 * the top bar slides away when the feed is scrolled down, while the list stays the same view.
 */
class PageMemory {
    private enum class Page { START, PROBABLY_START, OTHER }

    private val feeds = LinkedHashMap<Any, Page>()

    fun isStartPage(feed: UiNode?, logo: Boolean, topBar: Boolean): Boolean {
        if (feed == null) return logo
        val key = feed.identity
        val known = feeds[key]
        val page = when {
            logo || known == Page.START -> Page.START
            // A top bar without the logo: a channel, a playlist.
            known == Page.OTHER || topBar -> Page.OTHER
            // Already scrolled down when it is seen for the first time: most likely a start page.
            else -> Page.PROBABLY_START
        }
        if (page != known) {
            feeds.remove(key)
            feeds[key] = page
            if (feeds.size > MAX_FEEDS) feeds.remove(feeds.keys.first())
        }
        return page != Page.OTHER
    }

    private companion object {
        const val MAX_FEEDS = 12
    }
}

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
    /** The same covers as nodes, to follow them while the feed moves; null if this page is left alone. */
    val target: CoverTarget? = null,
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
 * - a search shows `search_query` in the top bar (the Home button stays selected), the start pages show `youtube_logo`;
 *   on the start pages the top bar slides away when the feed is scrolled down, and the feed then reaches up to the very
 *   top of the screen, under the status bar.
 */
object ShortsDetector {
    const val YOUTUBE_PACKAGE = "com.google.android.youtube"

    private val SHORT_ENDINGS = listOf("play short", "rövid videó lejátszása")
    private val VIDEO_ENDINGS = listOf("play video", "videó lejátszása")
    private val AD_BEGINNINGS = listOf("sponsored", "szponzorált", "hirdetés")
    private val HOME_TAB = setOf("home", "kezdőlap")
    private val SUBSCRIPTIONS_TAB = setOf("subscriptions", "feliratkozások")
    private val VIDEOS_CHIP = setOf("videos", "videók")

    /** [topLimit]: the height of the phone's status bar, which is never covered. */
    fun analyze(
        root: UiNode,
        screenWidth: Int,
        screenHeight: Int,
        options: Options,
        pages: PageMemory = PageMemory(),
        topLimit: Int = 0,
    ): Analysis {
        if (isShortsPlayer(root, screenWidth, screenHeight)) {
            return Analysis(Screen.SHORTS_PLAYER, null, emptyList(), null, null)
        }
        val pivot = root.findAllById("pivot_bar").firstOrNull { it.isVisible && !it.bounds.isEmpty }
        val tabs = pivot?.let { tabButtons(it) }.orEmpty()
        val shortsTabNode = tabs.firstOrNull { it.label.contains("shorts", ignoreCase = true) }
        val shortsTab = if (options.coverShortsTab) shortsTabNode?.bounds?.takeUnless { it.isEmpty } else null

        val list = visibleFeed(root)
        val screen = screenOf(root, tabs, shortsTabNode, list, pages)
        val wantFeed = when (screen) {
            Screen.HOME -> options.hideHome
            Screen.SUBSCRIPTIONS -> options.hideSubscriptions
            Screen.SEARCH -> options.hideSearch
            else -> false
        }
        val feed = if (wantFeed) list else null
        val players = if (feed != null) smallPlayers(root, feed, screenHeight) else emptyList()
        // The mini player is a bar over the feed's bottom, or (newer YouTube) a small window floating anywhere.
        val (bars, windows) = players.partition { p ->
            feed != null && p.width >= screenWidth * 0.9 && p.bottom >= feed.bounds.bottom - screenHeight * 0.05
        }
        val bottomLimit = bars.minOfOrNull { it.top }
        val limits = Limits(topLimit, bottomLimit)
        val area = feed?.bounds?.let { limits.cut(it) }
        val target = if (feed != null && area != null) {
            coverTarget(feed, area, limits, floatingParts(root, screenWidth, screenHeight) + windows, screenWidth, screenHeight)
        } else {
            null
        }
        val boxes = if (target != null && area != null) {
            visibleCovers(area, target.groups.map { rows -> rows.map { it.bounds }.around() }, target.holes)
        } else {
            emptyList()
        }
        val chip = if (screen == Screen.SUBSCRIPTIONS && options.hideSubscriptions && options.pickVideosChip) {
            videosChip(root)
        } else {
            null
        }
        return Analysis(screen, area, boxes, shortsTab, chip, target)
    }

    /**
     * A quicker look for a feed that moves: only its rows are read again, everything else is taken from [last].
     * Null if the feed is gone, so the whole window has to be looked at.
     */
    fun lookAgain(feed: UiNode, last: CoverTarget, screenWidth: Int, screenHeight: Int): CoverTarget? {
        if (!feed.refresh() || !feed.isVisible) return null
        val area = last.limits.cut(feed.bounds) ?: return null
        return coverTarget(feed, area, last.limits, last.holes, screenWidth, screenHeight)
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

    private fun isVideoLabel(label: String): Boolean {
        val lower = label.trim().lowercase()
        return VIDEO_ENDINGS.any { lower.endsWith(it) } && !isShortLabel(label)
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

    private fun screenOf(root: UiNode, tabs: List<UiNode>, shortsTab: UiNode?, feed: UiNode?, pages: PageMemory): Screen {
        if (tabs.isEmpty()) return Screen.OTHER // a video, a dialog, a settings page …
        val searching = (root.findAllById("search_query") + root.findAllById("search_box"))
            .any { it.isVisible && !it.bounds.isEmpty }
        if (searching) return Screen.SEARCH
        // Channel pages, playlists etc. keep the bottom bar but have no YouTube logo in the top bar.
        val logo = root.findAllById("youtube_logo").any { it.isVisible && !it.bounds.isEmpty }
        val topBar = logo || root.findAllById("toolbar").any { it.isVisible && !it.bounds.isEmpty }
        if (!pages.isStartPage(feed, logo, topBar)) return Screen.OTHER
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

    /**
     * The mini player over the feed. A video that plays inside the feed itself (a preview) is part of a row and must
     * not count: it comes and goes while the feed moves.
     */
    private fun smallPlayers(root: UiNode, feed: UiNode, screenHeight: Int): List<Box> {
        val area = feed.bounds
        val small = root.findAllById("watch_player").filter { it.isVisible }.map { it.bounds }
            .filter { !it.isEmpty && it.height < screenHeight * 0.35 && it.top > area.top && it.top < area.bottom }
        if (small.isEmpty()) return small
        val inFeed = feed.findAllById("watch_player").map { it.bounds }
        return small.filter { it !in inFeed }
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
        val node: UiNode,
        val box: Box,
        val shortLabel: Boolean,
        val portrait: Boolean,
        val ad: Boolean,
        val titledShorts: Boolean,
        val chips: Boolean,
        val small: Boolean,
        /** Nothing to tap in it: a title, not the last bit of a video. */
        val plain: Boolean,
        val spacer: Boolean,
        /** Nothing in it yet: YouTube is still filling the row. */
        val blank: Boolean,
        val cellWidth: Int,
    )

    private fun describe(node: UiNode, box: Box, area: Box, w: Int, h: Int): Row {
        var shortLabel = false
        var portrait = false
        var titled = false
        var chips = false
        var largeImage = false
        var ad = false
        var video = false
        var plain = true
        var blank = true
        // One look at the description settles most rows; every node more has to be asked from the YouTube app.
        walk(node, maxNodes = 400, maxDepth = 9, done = { shortLabel || video }) { c ->
            val label = c.label
            if (isShortLabel(label)) shortLabel = true
            if (isVideoLabel(label)) video = true
            if (c.isClickable) plain = false
            if (label.isNotEmpty() || c.className?.endsWith("ImageView") == true) blank = false
            // Product ads are tall pictures side by side too. They are not Shorts, so they stay.
            if (AD_BEGINNINGS.any { label.startsWith(it, ignoreCase = true) }) ad = true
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
            node = node,
            box = box,
            shortLabel = shortLabel,
            portrait = portrait,
            ad = ad,
            titledShorts = titled,
            chips = chips,
            small = box.height < h * 0.12 && !largeImage && !video,
            plain = plain,
            spacer = box.height < h * 0.03,
            blank = blank,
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

    private fun coverTarget(feed: UiNode, area: Box, limits: Limits, holes: List<Box>, w: Int, h: Int): CoverTarget {
        // In the list's own order: while the feed moves, every row is read at a slightly different moment, so their
        // places cannot be compared.
        val rows = feed.children
            .filter { it.isVisible }
            .mapNotNull { node -> node.bounds.intersect(area)?.let { describe(node, it, area, w, h) } }

        fun previous(i: Int): Int? = (i - 1 downTo 0).firstOrNull { !rows[it].spacer }
        fun next(i: Int): Int? = (i + 1 until rows.size).firstOrNull { !rows[it].spacer }
        fun touchesTop(r: Row) = r.box.top <= area.top + 2
        fun touchesBottom(r: Row) = r.box.bottom >= area.bottom - 2

        val shortRow = BooleanArray(rows.size) { !rows[it].chips && (rows[it].shortLabel || rows[it].portrait && !rows[it].ad) }

        // A row of the same side-by-side cells right next to a Shorts row belongs to the same shelf (its own label
        // may be in an unknown language and its pictures cut by the screen edge). So does, until it says otherwise, a
        // row that YouTube is still filling.
        var changed = true
        while (changed) {
            changed = false
            for (i in rows.indices) {
                if (shortRow[i] || rows[i].chips || rows[i].ad) continue
                val loading = rows[i].blank && !rows[i].spacer
                val same = listOfNotNull(previous(i), next(i)).any { j ->
                    shortRow[j] && !rows[j].blank && (loading || rows[i].cellWidth > 0 && rows[j].cellWidth > 0 &&
                        abs(rows[j].cellWidth - rows[i].cellWidth) <= w * 0.05)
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
            // video that is only peeking in, so it is left alone until it is fully visible (a title has nothing to
            // tap, so it is known at once).
            previous(i)?.let { p ->
                val pr = rows[p]
                if (!shortRow[p] && pr.small && !pr.chips && (!touchesTop(pr) || pr.titledShorts || pr.plain)) cover[p] = true
            }
            next(i)?.let { q ->
                val qr = rows[q]
                if (!shortRow[q] && qr.small && !qr.chips && !touchesBottom(qr)) cover[q] = true
            }
        }

        // Covered rows with nothing but thin spacers between them are covered as one.
        val covered = rows.filterIndexed { i, _ -> cover[i] }
        val groups = ArrayList<MutableList<UiNode>>()
        var goesOn = false
        for (i in rows.indices) {
            if (cover[i]) {
                if (!goesOn) groups += ArrayList<UiNode>()
                groups.last() += rows[i].node
                goesOn = true
            } else if (!rows[i].spacer) {
                goesOn = false
            }
        }
        return CoverTarget(
            feed = feed.copy(),
            groups = groups,
            limits = limits,
            holes = holes,
            openAbove = covered.isNotEmpty() && covered.first() === rows.first { !it.spacer || it in covered },
            openBelow = covered.isNotEmpty() && covered.last() === rows.last { !it.spacer || it in covered },
        )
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
