package hu.ulpifex.rovidzar.service

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import hu.ulpifex.rovidzar.BuildConfig
import hu.ulpifex.rovidzar.R
import hu.ulpifex.rovidzar.detect.Box
import hu.ulpifex.rovidzar.detect.Screen
import hu.ulpifex.rovidzar.detect.ShortsDetector
import hu.ulpifex.rovidzar.settings.AppSettings
import hu.ulpifex.rovidzar.settings.CoverColor
import kotlin.math.max
import kotlin.math.min

/**
 * The accessibility service. Android only sends it events of the YouTube app (accessibility_service.xml:
 * packageNames). On each change it looks at the YouTube window once, covers the Shorts rows, covers the Shorts
 * button, picks the "Videos" filter on the Subscriptions page and leaves the Shorts player. It keeps nothing of
 * what it sees: no file, no log, no network (the app has no INTERNET permission).
 */
class RovidzarService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var settings: AppSettings
    private lateinit var overlay: CoverOverlay

    private var scanPending = false
    private var lastScan = 0L
    private var lastBack = 0L
    private var backBurstStart = 0L
    private var backsInBurst = 0
    private var chipDoneThisVisit = false

    private val scanRunnable = Runnable {
        scanPending = false
        lastScan = SystemClock.uptimeMillis()
        scan()
    }

    // While covers are shown, look again now and then: Android sends no YouTube event when the person leaves
    // YouTube (for example to the home screen), and the covers must not stay over another app.
    private val watchdog = object : Runnable {
        override fun run() {
            if (overlay.isShowing) {
                requestScan()
                handler.postDelayed(this, WATCHDOG_MS)
            }
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (!settings.enabled) clearAll() else requestScan()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        settings = AppSettings(this)
        overlay = CoverOverlay(this)
        settings.register(prefsListener)
        running = true
        requestScan()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::settings.isInitialized) return
        if (event.packageName?.toString() != ShortsDetector.YOUTUBE_PACKAGE) return
        if (!settings.enabled) {
            clearAll()
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dy = event.scrollDeltaY
            if (dy != 0 && dy != -1) overlay.shift(dy)
        }
        requestScan()
    }

    override fun onInterrupt() {
        clearAll()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::overlay.isInitialized) requestScan() // light / dark theme or rotation
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        if (::settings.isInitialized) settings.unregister(prefsListener)
        if (::overlay.isInitialized) overlay.remove()
        super.onDestroy()
    }

    private fun requestScan() {
        if (scanPending) return
        scanPending = true
        val wait = max(0L, lastScan + MIN_GAP_MS - SystemClock.uptimeMillis())
        handler.postDelayed(scanRunnable, wait)
    }

    private fun clearAll() {
        handler.removeCallbacks(scanRunnable)
        handler.removeCallbacks(watchdog)
        scanPending = false
        overlay.remove()
    }

    private fun scan() {
        if (!settings.enabled) {
            clearAll()
            return
        }
        val root = runCatching { rootInActiveWindow }.getOrNull()
        if (root == null || root.packageName?.toString() != ShortsDetector.YOUTUBE_PACKAGE) {
            overlay.remove()
            chipDoneThisVisit = false
            return
        }
        val size = screenSize()
        val analysis = try {
            ShortsDetector.analyze(AccessibilityUiNode(root), size.x, size.y, settings.options())
        } catch (e: RuntimeException) {
            // The window changed under our feet (nodes vanish while YouTube redraws). Try again a bit later.
            overlay.hideCovers()
            requestScan()
            return
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "screen=${analysis.screen} area=${analysis.feedArea} boxes=${analysis.coverBoxes} tab=${analysis.shortsTab}")
        }

        if (analysis.screen == Screen.SHORTS_PLAYER) {
            overlay.hideCovers()
            if (settings.exitShortsPlayer) leaveShorts()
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

        // The keyboard may lie over the bottom of YouTube; never paint over it.
        val keyboard = keyboardBounds()
        val clip = analysis.feedArea?.let { area ->
            if (keyboard != null) area.copy(bottom = min(area.bottom, keyboard.top)) else area
        }
        val tab = analysis.shortsTab?.takeIf { keyboard == null || it.intersect(keyboard) == null }
        overlay.show(analysis.coverBoxes, clip, tab, style())
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, WATCHDOG_MS)
    }

    private fun hasChips(root: android.view.accessibility.AccessibilityNodeInfo): Boolean =
        root.findAccessibilityNodeInfosByViewId("${ShortsDetector.YOUTUBE_PACKAGE}:id/chip_cloud_chip_modern_text")
            .isNotEmpty()

    private fun leaveShorts() {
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
        private const val MIN_GAP_MS = 60L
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
