package hu.ulpifex.rovidzar.detect

/** The apps whose Reels can be stopped, besides the YouTube Shorts. Android only reports them if they are chosen. */
enum class ReelsApp(val packageName: String) {
    INSTAGRAM("com.instagram.android"),
    FACEBOOK("com.facebook.katana"),
}

/** What happens to the Reels of one app. */
enum class ReelsMode {
    /** The app is not even watched. */
    OFF,

    /** The video that was opened may be watched, but there is no way on to the next one. */
    ONE_VIDEO,

    /** An opening Reels player is closed right away. */
    LEAVE,
}

/**
 * The open full-screen Reels player. Its videos are pages below each other in a list: [pages] is the node whose
 * children are the videos (null if it could not be told), [pager] the node around it that turns the pages (often the
 * same one).
 */
class ReelsPlayer(val pager: UiNode?, val pages: UiNode?) {
    /** The same player for use on another thread. */
    fun copy() = ReelsPlayer(pager?.copy(), pages?.copy())
}

/**
 * Finds the Reels player in the Instagram and the Facebook app. Like [ShortsDetector], plain Kotlin that only sees
 * what Android's accessibility tree shows. Neither feed is touched, nor are Stories.
 *
 * - Instagram (2026) names its views: the player is `clips_viewer_view_pager`, wherever a reel was opened from (the
 *   Reels button, the feed, the search page, a message). In its code "reel" means a Story (`reel_viewer_root`), and
 *   a reel that plays inside the feed is not in a pager.
 * - Facebook (2026) has no useful view ids. Its player is recognised by how it is built: a scrolling list as big as
 *   the screen, in it a page as big as the screen that can be long-pressed, and in that a video of nearly the same
 *   size. Some players have internal labels instead, and the open Reels tab is a selected button called "Reels, …".
 */
object ReelsDetector {
    fun find(app: ReelsApp, root: UiNode, screenWidth: Int, screenHeight: Int): ReelsPlayer? = when (app) {
        ReelsApp.INSTAGRAM -> instagram(root, screenWidth, screenHeight)
        ReelsApp.FACEBOOK -> FacebookLook(screenWidth, screenHeight).look(root)
    }

    /** True if [list] still looks like the list of an open player (its video may be on its way out). */
    fun isStillOpen(list: UiNode, screenWidth: Int, screenHeight: Int): Boolean =
        list.refresh() && isBig(list, screenWidth, screenHeight, 0.6)

    // ----- Instagram

    private val OVER_THE_PLAYER = listOf(
        "reel_viewer_root", // a Story
        "message_thread_container", // a chat
        "inbox_refreshable_thread_list_recyclerview", // the list of chats
    )

    private fun instagram(root: UiNode, w: Int, h: Int): ReelsPlayer? {
        val pager = root.findAllById("clips_viewer_view_pager").firstOrNull { isBig(it, w, h, 0.6) } ?: return null
        // Instagram keeps pages it left behind the open one. Going back then would throw the person out of a chat.
        val others = OVER_THE_PLAYER.flatMap { root.findAllById(it) }.filter { isBig(it, w, h, 0.4) }
        if (others.isNotEmpty() && isBehind(root, pager, others)) return null
        return ReelsPlayer(pager, pageList(pager))
    }

    /** True if one of [others] is drawn after [node], so it lies over it. */
    private fun isBehind(root: UiNode, node: UiNode, others: List<UiNode>): Boolean {
        val ids = others.map { it.identity }.toSet()
        var passed = false
        var behind = false
        walk(root, maxNodes = 4000, maxDepth = 80, done = { behind }) { c ->
            if (c.identity == node.identity) {
                passed = true
                false
            } else {
                if (passed && c.identity in ids) behind = true
                true
            }
        }
        return behind
    }

    /** The pager itself, or the list inside it that holds its pages (ViewPager2 has one). */
    private fun pageList(pager: UiNode): UiNode {
        var list = pager
        repeat(3) {
            val area = list.bounds
            list = list.children.firstOrNull {
                it.isVisible && isList(it) && it.bounds.height >= area.height * 0.9 && it.bounds.width >= area.width * 0.9
            } ?: return list
        }
        return list
    }

    // ----- Facebook

    private const val PLAYER_LABEL = "FbShortsComposerAttachmentComponentSpec"

    private class FacebookLook(private val w: Int, private val h: Int) {
        private var player: UiNode? = null
        private var fullPageList: UiNode? = null
        private var labelled = false
        private var seen = 0

        fun look(root: UiNode): ReelsPlayer? {
            go(root, 0, null, false)
            val list = player ?: if (labelled) fullPageList else null
            return if (player != null || labelled) ReelsPlayer(list, list) else null
        }

        private fun go(node: UiNode, depth: Int, listAbove: UiNode?, inPage: Boolean) {
            if (player != null || depth > 60 || ++seen > 2500) return
            var list = listAbove
            var page = inPage
            // An unseen wrapper may still have visible children.
            if (node.isVisible) {
                val label = node.contentDescription
                if (label != null) {
                    if (label.startsWith(PLAYER_LABEL)) labelled = true
                    if (node.isSelected && (label.startsWith("Reels,") || label == "Reels")) labelled = true
                }
                if (isBig(node, w, h, 0.75)) {
                    val name = node.className.orEmpty()
                    if (page && name.endsWith("SurfaceView")) {
                        player = list
                        return
                    }
                    if (list != null && node.isLongClickable && name.endsWith("Button")) page = true
                    if (isList(node) && node.isScrollable && !node.isSideways) {
                        list = node
                        page = false
                        val area = node.bounds
                        if (node.children.any { it.isVisible && it.bounds.height >= area.height * 0.9 }) fullPageList = node
                    }
                }
            }
            for (i in 0 until node.childCount) go(node.child(i) ?: continue, depth + 1, list, page)
        }
    }

    // ----- Both

    private fun isList(node: UiNode): Boolean =
        node.className.orEmpty().let { it.contains("RecyclerView") || it.contains("ViewPager") }

    private fun isBig(node: UiNode, w: Int, h: Int, part: Double): Boolean =
        node.isVisible && node.bounds.width >= w * 0.9 && node.bounds.height >= h * part
}
