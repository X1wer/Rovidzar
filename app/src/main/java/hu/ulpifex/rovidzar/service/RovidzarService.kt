package hu.ulpifex.rovidzar.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import hu.ulpifex.rovidzar.BuildConfig
import hu.ulpifex.rovidzar.R
import hu.ulpifex.rovidzar.detect.Box
import hu.ulpifex.rovidzar.detect.CoverTarget
import hu.ulpifex.rovidzar.detect.PageMemory
import hu.ulpifex.rovidzar.detect.ReelsApp
import hu.ulpifex.rovidzar.detect.ReelsDetector
import hu.ulpifex.rovidzar.detect.ReelsMode
import hu.ulpifex.rovidzar.detect.ReelsPlayer
import hu.ulpifex.rovidzar.detect.Screen
import hu.ulpifex.rovidzar.detect.ShortsDetector
import hu.ulpifex.rovidzar.detect.UiNode
import hu.ulpifex.rovidzar.settings.AppSettings
import hu.ulpifex.rovidzar.settings.CoverColor
import kotlin.math.max

/**
 * The accessibility service. Android only sends it events of the YouTube app (accessibility_service.xml:
 * packageNames), and of Instagram and Facebook if the person chose something for their Reels ([watchChosenApps]).
 *
 * On each change it looks through the YouTube window once and decides what to cover: the Shorts rows and the Shorts
 * button. It also picks the "Videos" filter on the Subscriptions page and leaves the Shorts player. In Instagram and
 * Facebook it only looks for the open Reels player, and leaves it or keeps it on one video. Where the covered parts
 * are while something moves is followed by [CoverFollower]. It keeps nothing of what it sees: no file, no log, no
 * network (the app has no INTERNET permission).
 *
 * Looking through the window can take a tenth of a second, so it has its own thread. Every private function and
 * variable below belongs to that thread.
 */
class RovidzarService : AccessibilityService() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var settings: AppSettings
    private lateinit var covers: CoverFollower

    private var scanPending = false
    private var lastScan = 0L
    private var movingUntil = 0L
    private var misses = 0
    private var covering = false

    // For the quicker looks while the feed moves: the feed, what was found in it and when the whole window was seen.
    private var lastFeed: UiNode? = null
    private var lastTarget: CoverTarget? = null
    private var lastTab: Box? = null
    private var lastFullLook = 0L
    private var lastBack = 0L
    private var backBurstStart = 0L
    private var backsInBurst = 0
    private var chipDoneThisVisit = false
    private val pages = PageMemory()

    // The Reels player that is kept on one video, and when it was last recognised for sure.
    private var heldPlayer: ReelsPlayer? = null
    private var heldSeen = 0L
    private var restingGap = RESTING_GAP_MS

    private val scanRunnable = Runnable {
        scanPending = false
        val start = SystemClock.uptimeMillis()
        lastScan = start
        val quick = start < movingUntil && start - lastFullLook < FULL_LOOK_MS && scanFeed()
        if (!quick) {
            lastFeed = null
            scan()
            lastFullLook = SystemClock.uptimeMillis()
        }
        lastScan = SystemClock.uptimeMillis()
        if (BuildConfig.DEBUG) Log.d(TAG, "look took ${lastScan - start} ms${if (quick) " (feed only)" else ""}")
        // While the feed moves, new rows come in all the time.
        if (lastScan < movingUntil) requestScan()
    }

    // While covers are shown, look again now and then: Android sends no YouTube event when the person leaves
    // YouTube (for example to the home screen), and the covers must not stay over another app.
    private val watchdog = object : Runnable {
        override fun run() {
            if (covers.isShowing) {
                requestScan()
                handler.postDelayed(this, WATCHDOG_MS)
            }
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        watchChosenApps()
        handler.post { if (!settings.enabled) clearAll() else requestScan() }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (::covers.isInitialized) return
        settings = AppSettings(this)
        thread = HandlerThread("looks").apply { start() }
        handler = Handler(thread.looper)
        covers = CoverFollower(
            this,
            onMoving = { handler.post { moving() } },
            onLost = { handler.post { requestScan() } },
            onLeave = { handler.post { leavePlayer() } },
        )
        settings.register(prefsListener)
        watchChosenApps()
        running = true
        handler.post { requestScan() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::covers.isInitialized) return
        val name = event.packageName?.toString()
        val youtube = name == ShortsDetector.YOUTUBE_PACKAGE
        if (!youtube && reelsApp(name) == null) return
        val scrolled = event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        if (scrolled && settings.enabled) covers.follow()
        handler.post {
            when {
                !settings.enabled -> clearAll()
                scrolled && youtube -> moving()
                else -> requestScan()
            }
        }
    }

    override fun onInterrupt() {
        if (::covers.isInitialized) handler.post { clearAll() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::covers.isInitialized) handler.post { requestScan() } // light / dark theme or rotation
    }

    override fun onDestroy() {
        running = false
        if (::covers.isInitialized) {
            settings.unregister(prefsListener)
            handler.removeCallbacksAndMessages(null)
            thread.quitSafely()
            covers.shutDown()
        }
        super.onDestroy()
    }

    /** Asks Android for the events of the chosen apps only. */
    private fun watchChosenApps() {
        val info = serviceInfo ?: return
        val chosen = ReelsApp.entries.filter { settings.reels(it) != ReelsMode.OFF }.map { it.packageName }
        val names = listOf(ShortsDetector.YOUTUBE_PACKAGE) + chosen
        if (info.packageNames?.toList() == names) return
        info.packageNames = names.toTypedArray()
        serviceInfo = info
    }

    private fun reelsApp(packageName: String?): ReelsApp? = ReelsApp.entries.firstOrNull { it.packageName == packageName }

    private fun moving() {
        movingUntil = SystemClock.uptimeMillis() + MOVING_MS
        requestScan()
    }

    private fun requestScan() {
        val now = SystemClock.uptimeMillis()
        val gap = if (now < movingUntil) MOVING_GAP_MS else restingGap
        if (scanPending) {
            if (gap != MOVING_GAP_MS) return
            handler.removeCallbacks(scanRunnable) // planned for a resting feed, but it moves now
        }
        scanPending = true
        handler.postDelayed(scanRunnable, max(0L, lastScan + gap - now))
    }

    private fun clearAll() {
        handler.removeCallbacks(scanRunnable)
        handler.removeCallbacks(watchdog)
        scanPending = false
        covering = false
        lastFeed = null
        heldPlayer = null
        covers.remove()
    }

    /** The quicker look while the feed moves; false if the whole window has to be looked at. */
    private fun scanFeed(): Boolean {
        val feed = lastFeed ?: return false
        val last = lastTarget ?: return false
        if (!settings.enabled) return false
        val size = screenSize()
        val target = try {
            ShortsDetector.lookAgain(feed, last, size.x, size.y)
        } catch (e: RuntimeException) {
            null
        } ?: return false
        if (covering && target.groups.isEmpty() && misses == 0) {
            misses++
            return true // looks again right away, because the feed moves
        }
        misses = 0
        covering = target.groups.isNotEmpty()
        lastTarget = target
        covers.show(target, size.y, lastTab, style())
        return true
    }

    private fun scan() {
        if (!settings.enabled) {
            clearAll()
            return
        }
        val root = runCatching { rootInActiveWindow }.getOrNull()
        // No answer for a moment is normal while YouTube is busy: do not blink, ask again.
        if (root == null && covers.isShowing && misses < MAX_MISSES) {
            misses++
            requestScan()
            return
        }
        val reels = reelsApp(root?.packageName?.toString())
        if (root != null && reels != null) {
            chipDoneThisVisit = false
            scanReels(root, reels)
            return
        }
        heldPlayer = null
        restingGap = RESTING_GAP_MS
        if (root == null || root.packageName?.toString() != ShortsDetector.YOUTUBE_PACKAGE) {
            misses = 0
            covering = false
            covers.remove()
            chipDoneThisVisit = false
            return
        }
        val size = screenSize()
        val analysis = try {
            ShortsDetector.analyze(AccessibilityUiNode(root), size.x, size.y, settings.options(), pages, statusBarHeight())
        } catch (e: RuntimeException) {
            // The window changed under our feet (nodes vanish while YouTube redraws). The covers keep following
            // their rows; look again a bit later.
            if (++misses > MAX_MISSES) covers.hide()
            requestScan()
            return
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "screen=${analysis.screen} area=${analysis.feedArea} boxes=${analysis.coverBoxes} tab=${analysis.shortsTab}")
        }

        if (analysis.screen == Screen.SHORTS_PLAYER) {
            misses = 0
            covering = false
            covers.hide()
            if (settings.exitShortsPlayer) leavePlayer()
            return
        }

        if (analysis.screen != Screen.SUBSCRIPTIONS) {
            chipDoneThisVisit = false
        } else if (!chipDoneThisVisit) {
            val chip = analysis.videosChip
            // Picked once per visit: if the person chooses another filter afterwards, that is respected.
            if (chip == null) chipDoneThisVisit = analysis.feedArea != null && hasChips(root)
            else if (chip.click()) chipDoneThisVisit = true
        }

        // Rows can lose their description for a moment while YouTube redraws them. Covers only go when a second look
        // finds nothing either; until then they follow their rows (and vanish with them).
        val found = analysis.coverBoxes.isNotEmpty()
        if (covering && !found && analysis.target != null && misses == 0) {
            misses++
            requestScan()
            return
        }
        misses = 0
        covering = found

        // The keyboard may lie over the bottom of YouTube; never paint over it.
        val keyboard = keyboardBounds()
        val tab = analysis.shortsTab?.takeIf { keyboard == null || it.intersect(keyboard) == null }
        val target = analysis.target?.let { if (keyboard != null) it.above(keyboard.top) else it }
        lastFeed = target?.feed?.copy()
        lastTarget = target
        lastTab = tab
        covers.show(target, size.y, tab, style())
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, WATCHDOG_MS)
    }

    private fun hasChips(root: AccessibilityNodeInfo): Boolean =
        root.findAccessibilityNodeInfosByViewId("${ShortsDetector.YOUTUBE_PACKAGE}:id/chip_cloud_chip_modern_text")
            .isNotEmpty()

    /** Instagram or Facebook is on the screen: is a Reels player open in it? */
    private fun scanReels(root: AccessibilityNodeInfo, app: ReelsApp) {
        covering = false
        misses = 0
        val mode = settings.reels(app)
        val start = SystemClock.uptimeMillis()
        val size = screenSize()
        val seen = if (mode == ReelsMode.OFF) {
            null
        } else {
            runCatching { ReelsDetector.find(app, AccessibilityUiNode(root), size.x, size.y) }.getOrNull()
        }
        val now = SystemClock.uptimeMillis()
        // These apps have big windows that change all the time: spend no more than a small part of the time on them.
        restingGap = max(REELS_GAP_MS, (now - start) * 3)
        if (BuildConfig.DEBUG) Log.d(TAG, "$app $mode player=${seen != null} list=${seen?.pages?.bounds}")

        if (mode == ReelsMode.LEAVE && seen != null) leavePlayer()
        if (mode != ReelsMode.ONE_VIDEO) {
            heldPlayer = null
            covers.remove()
            return
        }
        if (seen?.pages != null) {
            heldPlayer = seen
            heldSeen = now
        }
        // With one video half out and the next half in, the player may not look like one: hold on for a moment.
        val player = heldPlayer?.takeIf { held ->
            now == heldSeen || now - heldSeen < HOLD_ON_MS &&
                runCatching { held.pages?.let { ReelsDetector.isStillOpen(it, size.x, size.y) } }.getOrNull() == true
        }
        if (player == null) {
            heldPlayer = null
            covers.remove()
            return
        }
        // The bare player is black.
        // A copy, because that runs on another thread.
        covers.holdVideo(player.copy(), CoverStyle(0xFF000000.toInt(), getString(R.string.cover_one_video), 0xFF8A8A8A.toInt()))
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, WATCHDOG_MS)
    }

    private fun leavePlayer() {
        val now = SystemClock.uptimeMillis()
        if (now - lastBack < BACK_PAUSE_MS) return
        if (now - backBurstStart > BACK_BURST_MS) {
            backBurstStart = now
            backsInBurst = 0
        }
        // Never fight the person: after a few tries in a short time, let them be.
        if (backsInBurst >= MAX_BACKS_IN_BURST) return
        backsInBurst++
        lastBack = now
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun keyboardBounds(): Box? {
        val windows = runCatching { windows }.getOrNull() ?: return null
        val ime = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ?: return null
        val r = Rect()
        ime.getBoundsInScreen(r)
        return if (r.isEmpty) null else Box(r.left, r.top, r.right, r.bottom)
    }

    private fun statusBarHeight(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets
            return insets.getInsets(WindowInsets.Type.statusBars()).top
        }
        @SuppressLint("DiscouragedApi", "InternalInsetResource") // older Android offers a service nothing better
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id != 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun screenSize(): Point {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            val p = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(p)
            p
        }
    }

    private fun style(): CoverStyle {
        val dark = when (settings.coverColor) {
            CoverColor.DARK -> true
            CoverColor.LIGHT -> false
            CoverColor.AUTO ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        // The YouTube app's own background colours.
        val color = if (dark) 0xFF0F0F0F.toInt() else 0xFFFFFFFF.toInt()
        val labelColor = if (dark) 0xFF717171.toInt() else 0xFF909090.toInt()
        val label = if (settings.showLabel) getString(R.string.cover_label) else null
        return CoverStyle(color, label, labelColor)
    }

    companion object {
        private const val TAG = "Rovidzar"
        private const val MOVING_GAP_MS = 30L
        private const val RESTING_GAP_MS = 150L
        private const val REELS_GAP_MS = 250L
        private const val HOLD_ON_MS = 2500L
        private const val MOVING_MS = 300L
        private const val MAX_MISSES = 3
        private const val FULL_LOOK_MS = 1000L
        private const val WATCHDOG_MS = 700L
        private const val BACK_PAUSE_MS = 1500L
        private const val BACK_BURST_MS = 10_000L
        private const val MAX_BACKS_IN_BURST = 3

        /** True while Android has the service running (for the app's screen). */
        @Volatile
        var running: Boolean = false
            private set
    }
}
