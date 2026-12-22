package hu.ulpifex.rovidzar.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Hand-made trees, built like the players of Instagram and Facebook. */
class ReelsDetectorTest {
    private val w = 1080
    private val h = 2400
    private val screen = box(0, 0, w, h)
    private val player = box(0, 0, w, 2200)

    private fun ig(id: String?, b: Box, cls: String = "android.widget.FrameLayout", visible: Boolean = true, vararg kids: FakeNode) =
        FakeNode(viewId = id?.let { "com.instagram.android:id/$it" }, className = cls, bounds = b, isVisible = visible).add(*kids)

    private fun fb(
        cls: String,
        b: Box,
        cd: String? = null,
        selected: Boolean = false,
        long: Boolean = false,
        scrolls: Boolean = false,
        sideways: Boolean = false,
        vararg kids: FakeNode,
    ) = FakeNode(
        className = cls, contentDescription = cd, bounds = b, isSelected = selected, isLongClickable = long,
        isScrollable = scrolls, isSideways = sideways,
    ).add(*kids)

    private fun findIg(root: FakeNode) = ReelsDetector.find(ReelsApp.INSTAGRAM, root, w, h)
    private fun findFb(root: FakeNode) = ReelsDetector.find(ReelsApp.FACEBOOK, root, w, h)

    private val list = ig(null, player, "androidx.recyclerview.widget.RecyclerView", kids = arrayOf(ig(null, player)))
    private fun igPlayer(b: Box = player, visible: Boolean = true) =
        ig("clips_viewer_view_pager", b, "androidx.viewpager.widget.ViewPager", visible, list)

    @Test
    fun instagramPlayerAndItsPages() {
        val pager = igPlayer()
        val found = findIg(ig(null, screen, kids = arrayOf(pager)))
        assertSame(pager, found?.pager)
        assertSame(list, found?.pages)
    }

    @Test
    fun instagramPagerWithoutAListInside() {
        val pager = ig("clips_viewer_view_pager", player, kids = arrayOf(ig(null, player)))
        assertSame(pager, findIg(ig(null, screen, kids = arrayOf(pager)))?.pages)
    }

    @Test
    fun instagramFeedStoriesAndHiddenPlayerAreLeftAlone() {
        assertNull(findIg(ig(null, screen, kids = arrayOf(ig("clips_video_container", box(0, 300, w, 1500))))))
        assertNull(findIg(ig(null, screen, kids = arrayOf(ig("reel_viewer_root", screen)))))
        assertNull(findIg(ig(null, screen, kids = arrayOf(igPlayer(visible = false)))))
        assertNull(findIg(ig(null, screen, kids = arrayOf(igPlayer(box(0, 300, w, 1200))))))
    }

    @Test
    fun instagramChatOverThePlayerIsLeftAlone() {
        val chat = ig("message_thread_container", screen)
        assertNull(findIg(ig(null, screen, kids = arrayOf(igPlayer(), chat))))
        // The other way round: a reel opened from the chat lies over it.
        assertNotNull(findIg(ig(null, screen, kids = arrayOf(chat, igPlayer()))))
    }

    private fun fbPage(surface: Box = player) = fb(
        "android.widget.Button", player, long = true,
        kids = arrayOf(fb("android.view.ViewGroup", surface, kids = arrayOf(fb("android.view.SurfaceView", surface)))),
    )

    private fun fbList(vararg pages: FakeNode, sideways: Boolean = false) =
        fb("androidx.recyclerview.widget.RecyclerView", player, scrolls = true, sideways = sideways, kids = pages)

    @Test
    fun facebookPlayerIsFoundByItsBuild() {
        val pages = fbList(fbPage())
        val tabs = fb("androidx.viewpager.widget.ViewPager", player, scrolls = true, sideways = true, kids = arrayOf(pages))
        assertSame(pages, findFb(fb("root", screen, kids = arrayOf(tabs)))?.pages)
    }

    @Test
    fun facebookFeedWithAVideoIsLeftAlone() {
        val post = fb(
            "android.view.ViewGroup", player,
            kids = arrayOf(fb("android.widget.Button", box(0, 500, w, 1850), long = true, kids = arrayOf(fb("android.view.SurfaceView", box(0, 500, w, 1850))))),
        )
        val home = fb("android.view.View", box(0, 100, 180, 220), cd = "Home, tab 1 of 6", selected = true)
        val reels = fb("android.view.View", box(180, 100, 360, 220), cd = "Reels, tab 2 of 6")
        assertNull(findFb(fb("root", screen, kids = arrayOf(home, reels, fbList(post)))))
    }

    @Test
    fun facebookReelsTabAndInternalLabel() {
        val page = fb("android.view.ViewGroup", player)
        val pages = fbList(page)
        val tab = fb("android.view.View", box(180, 100, 360, 220), cd = "Reels, 2. lap, összesen: 6", selected = true)
        assertSame(pages, findFb(fb("root", screen, kids = arrayOf(tab, pages)))?.pages)
        val label = fb("android.view.View", box(0, 2100, 100, 2200), cd = "FbShortsComposerAttachmentComponentSpec_STICKER")
        assertSame(pages, findFb(fb("root", screen, kids = arrayOf(pages, label)))?.pages)
        // Known to be the player, but not where its pages are.
        val bare = findFb(fb("root", screen, kids = arrayOf(label)))
        assertNotNull(bare)
        assertNull(bare?.pages)
    }

    @Test
    fun facebookPicturesSideBySideAreNotTheListOfVideos() {
        val pictures = fbList(fb("android.view.ViewGroup", player), sideways = true)
        val pages = fbList(fb("android.view.ViewGroup", player, kids = arrayOf(pictures)))
        val tab = fb("android.view.View", box(180, 100, 360, 220), cd = "Reels, tab 2 of 6", selected = true)
        assertSame(pages, findFb(fb("root", screen, kids = arrayOf(tab, pages)))?.pages)
    }

    @Test
    fun stillOpenOnlyWhileTheListIsThere() {
        val pages = fbList(fbPage())
        assertEquals(true, ReelsDetector.isStillOpen(pages, w, h))
        pages.isVisible = false
        assertEquals(false, ReelsDetector.isStillOpen(pages, w, h))
    }
}
