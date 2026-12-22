package hu.ulpifex.rovidzar.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsDetectorTest {
    private val w = 1080
    private val h = 2400
    private val searchToo = Options(hideSearch = true)

    private fun analyze(root: UiNode, options: Options = Options()) = ShortsDetector.analyze(root, w, h, options)

    // ---- real dumps of the YouTube app (sanitized) ----

    @Test
    fun emptyHomeInEnglish() {
        val a = analyze(Fixtures.load("home_empty_en"))
        assertEquals(Screen.HOME, a.screen)
        assertEquals(emptyList<Box>(), a.coverBoxes)
        assertEquals(box(270, 2211, 540, 2337), a.shortsTab)
        assertNull(a.videosChip)
    }

    @Test
    fun emptyHomeInHungarian() {
        val a = analyze(Fixtures.load("home_empty_hu"))
        assertEquals(Screen.HOME, a.screen)
        assertEquals(box(270, 2211, 540, 2337), a.shortsTab)
    }

    @Test
    fun shortsTabIsLeftAloneWhenSwitchedOff() {
        assertNull(analyze(Fixtures.load("home_empty_en"), Options(coverShortsTab = false)).shortsTab)
    }

    @Test
    fun shortsPlayerIsRecognised() {
        val root = Fixtures.load("shorts_player_en")
        assertTrue(ShortsDetector.isShortsPlayer(root, w, h))
        val a = analyze(root)
        assertEquals(Screen.SHORTS_PLAYER, a.screen)
        assertEquals(emptyList<Box>(), a.coverBoxes)
    }

    @Test
    fun homeIsNotTheShortsPlayer() {
        // The home page keeps a full-screen "reel_time_bar" around; it must not count as the player.
        assertFalse(ShortsDetector.isShortsPlayer(Fixtures.load("home_empty_en"), w, h))
        assertFalse(ShortsDetector.isShortsPlayer(Fixtures.load("search_shorts_en"), w, h))
    }

    @Test
    fun videoPageIsLeftAlone() {
        val a = analyze(Fixtures.load("watch_en"), searchToo)
        assertEquals(Screen.OTHER, a.screen)
        assertEquals(emptyList<Box>(), a.coverBoxes)
        assertNull(a.shortsTab)
    }

    @Test
    fun searchResultsAreLeftAloneByDefault() {
        val a = analyze(Fixtures.load("search_shorts_en"))
        assertEquals(Screen.SEARCH, a.screen)
        assertEquals(emptyList<Box>(), a.coverBoxes)
        assertEquals(box(0, 189, 1080, 2211), analyze(Fixtures.load("search_shorts_en"), searchToo).feedArea)
    }

    @Test
    fun searchShortsInEnglish() {
        // The shelf's title row, the full row of two Shorts and the next row peeking in at the bottom.
        val a = analyze(Fixtures.load("search_shorts_en"), searchToo)
        assertEquals(listOf(box(0, 1076, 1080, 2211)), a.coverBoxes)
    }

    @Test
    fun searchShortsInHungarian() {
        // The filter chips (one of them is "Shorts") and the video above stay visible.
        val a = analyze(Fixtures.load("search_shorts_hu"), searchToo)
        assertEquals(Screen.SEARCH, a.screen)
        assertEquals(listOf(box(0, 1476, 1080, 2211)), a.coverBoxes)
    }

    @Test
    fun searchTopWithoutShorts() {
        assertEquals(emptyList<Box>(), analyze(Fixtures.load("search_top_en"), searchToo).coverBoxes)
    }

    @Test
    fun unknownLanguageFallsBackToThePictureShape() {
        // Same screen, but the descriptions are in a language the app does not know.
        val root = Fixtures.load("search_shorts_en") { it.replace("play Short", "Kurzvideo abspielen") }
        assertFalse(root.all().any { ShortsDetector.isShortLabel(it.label) })
        assertEquals(listOf(box(0, 1076, 1080, 2211)), analyze(root, searchToo).coverBoxes)
    }

    @Test
    fun youTubesOwnMessageBarStaysVisible() {
        // YouTube shows a message bar ("mealbar") over the feed; it must never be covered.
        val mealbar = box(0, 1827, 1080, 2148)
        val a = analyze(Fixtures.load("search_mealbar_hu"), searchToo)
        assertTrue(a.coverBoxes.isNotEmpty())
        assertTrue(a.coverBoxes.none { it.intersect(mealbar) != null })
        assertTrue(a.coverBoxes.any { it.bottom == 1827 })
        assertTrue(a.coverBoxes.any { it.top == 2148 })
    }

    @Test
    fun subtractCutsAHoleOutOfABox() {
        val b = box(0, 100, 1000, 900)
        assertEquals(listOf(b), ShortsDetector.subtract(b, box(0, 950, 1000, 1000)))
        assertEquals(emptyList<Box>(), ShortsDetector.subtract(b, box(-5, 0, 1005, 1000)))
        // A full-width bar in the middle: above and below remain.
        assertEquals(listOf(box(0, 100, 1000, 400), box(0, 500, 1000, 900)), ShortsDetector.subtract(b, box(0, 400, 1000, 500)))
        // A button on the right: above, below and the band left of it remain.
        assertEquals(
            listOf(box(0, 100, 1000, 700), box(0, 800, 1000, 900), box(0, 700, 850, 800)),
            ShortsDetector.subtract(b, box(850, 700, 1000, 800)),
        )
    }

    @Test
    fun shortLabels() {
        assertTrue(ShortsDetector.isShortLabel("Cats, 1.6 million views, Someone, 1 month ago - play Short"))
        assertTrue(ShortsDetector.isShortLabel("Macskák, 1 évvel ezelőtt – rövid videó lejátszása"))
        assertFalse(ShortsDetector.isShortLabel("Cats - 29 minutes - play video"))
        assertFalse(ShortsDetector.isShortLabel("Macskák – videó lejátszása"))
        assertFalse(ShortsDetector.isShortLabel("Shorts"))
    }

    // ---- hand-made trees for the cases a logged-out emulator cannot show ----

    private fun page(
        selected: String,
        rows: List<FakeNode>,
        logo: Boolean = true,
        tabs: List<String> = listOf("Home", "Shorts", "Subscriptions", "You"),
        extra: List<FakeNode> = emptyList(),
    ): FakeNode {
        val root = n(box(0, 0, 1080, 2400))
        if (logo) root.add(n(box(0, 63, 320, 189), id = "youtube_logo", cls = "android.widget.ImageView", cd = "YouTube"))
        root.add(n(box(0, 189, 1080, 2211), id = "results", cls = "androidx.recyclerview.widget.RecyclerView").add(*rows.toTypedArray()))
        val bar = n(box(0, 2211, 1080, 2337), cls = "android.widget.LinearLayout")
        val width = 1080 / tabs.size
        tabs.forEachIndexed { i, name ->
            bar.add(n(box(i * width, 2211, i * width + width, 2337), cls = "android.widget.Button", cd = name,
                clickable = true, selected = name == selected))
        }
        root.add(n(box(0, 2211, 1080, 2337), id = "pivot_bar", cls = "android.widget.HorizontalScrollView").add(bar))
        root.add(*extra.toTypedArray())
        return root
    }

    private fun video(top: Int, bottom: Int, label: String = "Long video - 20 minutes - play video") =
        n(box(0, top, 1080, bottom)).add(
            n(box(0, top, 1080, bottom - 40), cd = label, clickable = true).add(
                n(box(0, top, 1080, minOf(bottom, top + 608)), cls = "android.widget.ImageView"),
                n(box(32, top + 640, 127, top + 735), cls = "android.widget.ImageView", cd = "Go to channel"),
            ),
        )

    private fun shortsRow(top: Int, bottom: Int, label: String = "A short, 5 views, Someone, 1 day ago - play Short") =
        n(box(0, top, 1080, bottom)).add(
            n(box(0, top, 539, bottom)).add(
                n(box(32, top, 529, bottom - 20), cd = label, clickable = true).add(
                    n(box(32, top, 529, minOf(bottom, top + 746)), cls = "android.widget.ImageView"),
                ),
            ),
            n(box(542, top, 1080, bottom)).add(
                n(box(551, top, 1048, bottom - 20), cd = label, clickable = true).add(
                    n(box(551, top, 1048, minOf(bottom, top + 746)), cls = "android.widget.ImageView"),
                ),
            ),
        )

    private fun title(top: Int, text: String = "Shorts") =
        n(box(0, top, 1080, top + 126)).add(
            n(box(42, top + 30, 300, top + 96), cls = "android.widget.ImageView", cd = text),
        )

    @Test
    fun homeShelfWithItsTitleIsCovered() {
        val root = page("Home", listOf(video(189, 1100), title(1100), shortsRow(1226, 2100), video(2100, 2211)))
        val a = analyze(root)
        assertEquals(Screen.HOME, a.screen)
        assertEquals(listOf(box(0, 1100, 1080, 2100)), a.coverBoxes)
    }

    @Test
    fun subscriptionsShelfIsCovered() {
        val root = page("Subscriptions", listOf(title(189), shortsRow(315, 1200), video(1200, 2100)))
        val a = analyze(root)
        assertEquals(Screen.SUBSCRIPTIONS, a.screen)
        // The title touches the top edge, but it says "Shorts", so it goes too.
        assertEquals(listOf(box(0, 189, 1080, 1200)), a.coverBoxes)
    }

    @Test
    fun switchedOffPagesAreLeftAlone() {
        val home = page("Home", listOf(title(1100), shortsRow(1226, 2100)))
        assertEquals(emptyList<Box>(), analyze(home, Options(hideHome = false)).coverBoxes)
        val subs = page("Subscriptions", listOf(title(1100), shortsRow(1226, 2100)))
        assertEquals(emptyList<Box>(), analyze(subs, Options(hideSubscriptions = false)).coverBoxes)
    }

    @Test
    fun thinSpacerBetweenTitleAndShortsIsSwallowed() {
        val spacer = n(box(0, 1226, 1080, 1247))
        val root = page("Home", listOf(video(189, 1100), title(1100), spacer, shortsRow(1247, 2100), video(2100, 2211)))
        assertEquals(listOf(box(0, 1100, 1080, 2100)), analyze(root).coverBoxes)
    }

    @Test
    fun shelfTitleAloneAtTheBottomIsCovered() {
        // The Shorts are still below the screen edge; the title already says what comes.
        val root = page("Home", listOf(video(189, 2085), title(2085)))
        assertEquals(listOf(box(0, 2085, 1080, 2211)), analyze(root).coverBoxes)
    }

    @Test
    fun videosAroundTheShelfStayVisible() {
        val root = page("Home", listOf(video(189, 1100), shortsRow(1100, 2000), video(2000, 2211)))
        assertEquals(listOf(box(0, 1100, 1080, 2000)), analyze(root).coverBoxes)
    }

    @Test
    fun peekingVideoBelowTheShelfIsNotTakenForAFooter() {
        // Only 60 px of the next video are visible: small, but cut by the edge, so it is left alone.
        val peeking = n(box(0, 2151, 1080, 2211)).add(n(box(0, 2151, 1080, 2211), cd = "Next - play video", clickable = true))
        val root = page("Home", listOf(video(189, 1251), shortsRow(1251, 2151), peeking))
        assertEquals(listOf(box(0, 1251, 1080, 2151)), analyze(root).coverBoxes)
    }

    @Test
    fun showMoreRowBelowTheShelfIsCovered() {
        val more = n(box(0, 2000, 1080, 2110)).add(n(box(42, 2010, 1038, 2100), cd = "Show more", clickable = true))
        val root = page("Home", listOf(video(189, 1100), shortsRow(1100, 2000), more, video(2110, 2211)))
        assertEquals(listOf(box(0, 1100, 1080, 2110)), analyze(root).coverBoxes)
    }

    @Test
    fun communityPostWithATallPictureStaysVisible() {
        val post = n(box(0, 300, 1080, 2000)).add(
            n(box(0, 300, 1080, 2000), cd = "Post by someone", clickable = true).add(
                n(box(32, 400, 1048, 1900), cls = "android.widget.ImageView"),
            ),
        )
        assertEquals(emptyList<Box>(), analyze(page("Subscriptions", listOf(post))).coverBoxes)
    }

    @Test
    fun miniPlayerOverTheFeedIsNeverCovered() {
        val mini = n(box(0, 2063, 1080, 2211), id = "watch_player", cd = "Video player")
        val root = page("Home", listOf(video(189, 1100), title(1100), shortsRow(1226, 2211)), extra = listOf(mini))
        val a = analyze(root)
        assertEquals(box(0, 189, 1080, 2063), a.feedArea)
        assertEquals(listOf(box(0, 1100, 1080, 2063)), a.coverBoxes)
    }

    @Test
    fun aVideoPlayingInsideTheFeedDoesNotCutTheCovers() {
        // A preview that plays in the list has the same view id as the mini player, but belongs to its row.
        val preview = video(1300, 2211).add(n(box(0, 1300, 1080, 1908), id = "watch_player", cd = "Video player"))
        val a = analyze(page("Home", listOf(title(300), shortsRow(426, 1300), preview)))
        assertEquals(box(0, 189, 1080, 2211), a.feedArea)
        assertEquals(listOf(box(0, 300, 1080, 1300)), a.coverBoxes)
    }

    @Test
    fun floatingMiniPlayerIsCutOut() {
        val mini = n(box(500, 1500, 1040, 1800), id = "watch_player", cd = "Video player")
        val a = analyze(page("Home", listOf(video(189, 1100), title(1100), shortsRow(1226, 2211)), extra = listOf(mini)))
        assertEquals(box(0, 189, 1080, 2211), a.feedArea)
        assertTrue(a.coverBoxes.none { it.intersect(mini.bounds) != null })
        assertTrue(a.coverBoxes.any { it.top == 1100 } && a.coverBoxes.any { it.bottom == 2211 })
    }

    @Test
    fun productAdsAreNotShorts() {
        // Two tall pictures side by side, but described as ads: they stay, also right next to a shelf.
        for (label in listOf("Sponsored - A shirt - from Shop", "Szponzorált – Egy póló – a Bolt kínálata")) {
            val a = analyze(page("Home", listOf(shortsRow(189, 1080, label), title(1080), shortsRow(1206, 2100))))
            assertEquals(listOf(box(0, 1080, 1080, 2100)), a.coverBoxes)
        }
    }

    @Test
    fun titleAtTheTopEdgeIsCoveredWithItsShelf() {
        // No "Shorts" in it, but nothing to tap either, so it cannot be the last bit of a video.
        val own = title(189, "Funny cats")
        assertEquals(listOf(box(0, 189, 1080, 1200)), analyze(page("Home", listOf(own, shortsRow(315, 1200), video(1200, 2211)))).coverBoxes)
        // The last bit of a video above the shelf stays.
        val bit = n(box(0, 189, 1080, 260)).add(n(box(0, 189, 1080, 260), cd = "Long video - play video", clickable = true))
        assertEquals(listOf(box(0, 260, 1080, 1200)), analyze(page("Home", listOf(bit, shortsRow(260, 1200), video(1200, 2211)))).coverBoxes)
    }

    @Test
    fun rowThatIsStillLoadingBelongsToTheShelfAboveIt() {
        val loading = n(box(0, 2000, 1080, 2211)).add(n(box(0, 2000, 539, 2211)), n(box(542, 2000, 1080, 2211)))
        assertEquals(listOf(box(0, 1100, 1080, 2211)), analyze(page("Home", listOf(video(189, 1100), shortsRow(1100, 2000), loading))).coverBoxes)
        assertEquals(emptyList<Box>(), analyze(page("Home", listOf(video(189, 1100), video(1100, 2000), loading))).coverBoxes)
    }

    @Test
    fun quickLookFindsTheSameRowsAsTheFullOne() {
        val root = page("Home", listOf(video(189, 1100), title(1100), shortsRow(1226, 2100), video(2100, 2211)))
        val full = analyze(root).target!!
        val quick = ShortsDetector.lookAgain(full.feed, full, w, h)!!
        assertEquals(full.groups, quick.groups)
        assertFalse(quick.openAbove || quick.openBelow)
        // The last row on the screen is a Short: the shelf may go on.
        val open = analyze(page("Home", listOf(video(189, 1100), title(1100), shortsRow(1226, 2211)))).target!!
        assertTrue(open.openBelow)
        assertFalse(open.openAbove)
        // The feed is gone (another page): the whole window has to be looked at.
        (full.feed as FakeNode).moveTo(full.feed.bounds, false)
        assertNull(ShortsDetector.lookAgain(full.feed, full, w, h))
    }

    @Test
    fun channelPageWithoutTheLogoIsLeftAlone() {
        val root = page("Home", listOf(title(1100), shortsRow(1226, 2100)), logo = false)
        root.add(n(box(0, 63, 1080, 189), id = "toolbar"))
        val a = analyze(root)
        assertEquals(Screen.OTHER, a.screen)
        assertEquals(emptyList<Box>(), a.coverBoxes)
        assertEquals(box(270, 2211, 540, 2337), a.shortsTab)
    }

    @Test
    fun startPageStaysCoveredWhenItsTopBarSlidesAway() {
        val pages = PageMemory()
        fun look(root: UiNode) = ShortsDetector.analyze(root, w, h, Options(), pages, topLimit = 63)
        val home = page("Home", listOf(title(1100), shortsRow(1226, 2100)))
        assertEquals(Screen.HOME, look(home).screen)

        // Scrolled down: no logo and no top bar any more, and the same list reaches up under the status bar.
        home.kids.removeAll { it.viewId == YT + "youtube_logo" }
        val list = home.all().first { it.viewId == YT + "results" }
        list.moveTo(box(0, 0, 1080, 2211), true)
        list.kids.clear()
        list.add(shortsRow(0, 700), video(700, 1600))
        val scrolled = look(home)
        assertEquals(Screen.HOME, scrolled.screen)
        assertEquals(listOf(box(0, 63, 1080, 700)), scrolled.coverBoxes) // but never over the status bar

        // Half a top bar without the logo in between changes nothing.
        home.add(n(box(0, 0, 1080, 40), id = "toolbar"))
        assertEquals(Screen.HOME, look(home).screen)
    }

    @Test
    fun channelPageStaysAloneWhenItsTopBarSlidesAway() {
        val pages = PageMemory()
        fun look(root: UiNode) = ShortsDetector.analyze(root, w, h, Options(), pages)
        val channel = page("Home", listOf(title(1100), shortsRow(1226, 2100)), logo = false)
        val bar = n(box(0, 63, 1080, 189), id = "toolbar")
        channel.add(bar)
        assertEquals(Screen.OTHER, look(channel).screen)
        channel.kids.remove(bar)
        assertEquals(Screen.OTHER, look(channel).screen)
        // Back on a home page that is still scrolled down: a list not seen before, without any top bar.
        assertEquals(Screen.HOME, look(page("Home", listOf(shortsRow(189, 1100)), logo = false)).screen)
    }

    @Test
    fun pagesAreFoundByPositionInOtherLanguages() {
        val tabs = listOf("Startseite", "Shorts", "Erstellen", "Abos", "Du")
        assertEquals(Screen.HOME, analyze(page("Startseite", emptyList(), tabs = tabs)).screen)
        assertEquals(Screen.SUBSCRIPTIONS, analyze(page("Abos", emptyList(), tabs = tabs)).screen)
        assertEquals(Screen.OTHER, analyze(page("Du", emptyList(), tabs = tabs)).screen)
        assertEquals(Screen.OTHER, analyze(page("Shorts", emptyList(), tabs = tabs)).screen)
    }

    private fun chipRow(top: Int, selectedChip: String): FakeNode {
        val row = n(box(0, top, 1080, top + 120), cls = "android.widget.FrameLayout")
        val names = listOf("Mind", "Ma", "Videók", "Shorts", "Élő")
        names.forEachIndexed { i, name ->
            val chip = n(box(32 + i * 200, top + 18, 212 + i * 200, top + 102), cls = "android.widget.LinearLayout",
                clickable = true, selected = name == selectedChip)
            chip.add(n(chip.bounds, id = "chip_cloud_chip_modern_text", cls = "android.widget.TextView", text = name,
                selected = name == selectedChip))
            row.add(n(chip.bounds, cls = "android.widget.FrameLayout").add(chip))
        }
        return row
    }

    @Test
    fun videosChipIsPickedOnSubscriptions() {
        val root = page("Feliratkozások", listOf(chipRow(189, "Mind"), shortsRow(309, 1200)),
            tabs = listOf("Kezdőlap", "Shorts", "Feliratkozások", "Te"))
        val a = analyze(root)
        assertEquals(Screen.SUBSCRIPTIONS, a.screen)
        val chip = a.videosChip
        assertTrue(chip != null && chip.isClickable)
        assertSame(root.all().first { it.text == "Videók" }.parent, chip)
        // The chip row (with its own "Shorts" chip) stays, the Shorts below go.
        assertEquals(listOf(box(0, 309, 1080, 1200)), a.coverBoxes)
    }

    @Test
    fun videosChipIsNotPickedTwiceOrWhenSwitchedOff() {
        val tabs = listOf("Kezdőlap", "Shorts", "Feliratkozások", "Te")
        assertNull(analyze(page("Feliratkozások", listOf(chipRow(189, "Videók")), tabs = tabs)).videosChip)
        assertNull(analyze(page("Feliratkozások", listOf(chipRow(189, "Mind")), tabs = tabs), Options(pickVideosChip = false)).videosChip)
        assertNull(analyze(page("Feliratkozások", listOf(chipRow(189, "Mind")), tabs = tabs), Options(hideSubscriptions = false)).videosChip)
        // Never on the home page (its chips are topics).
        assertNull(analyze(page("Kezdőlap", listOf(chipRow(189, "Mind")), tabs = tabs)).videosChip)
    }
}
