package hu.ulpifex.rovidzar.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import hu.ulpifex.rovidzar.detect.Box
import hu.ulpifex.rovidzar.detect.shiftCovers

/** How the covers look. */
data class CoverStyle(val color: Int, val label: String?, val labelColor: Int)

/**
 * The covers over the YouTube app: accessibility overlay windows, which an accessibility service may show without
 * the "display over other apps" permission.
 *
 * - The feed cover is one full-screen, transparent window that lets every touch through (scrolling keeps working)
 *   and paints the boxes of the Shorts rows in the feed's background colour.
 * - The Shorts button cover is a small window over the bottom bar's Shorts button; it swallows the taps.
 */
class CoverOverlay(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private var feedView: FeedCoverView? = null
    private var tabView: TabCoverView? = null
    private var tabBox: Box? = null

    val isShowing: Boolean get() = feedView != null || tabView != null

    fun show(boxes: List<Box>, clip: Box?, tab: Box?, style: CoverStyle) {
        val feed = feedView ?: addFeedView() ?: return
        feed.update(boxes, clip, style)
        if (tab == null) removeTab() else showTab(tab, style, feed)
    }

    /** Moves the feed covers with a scroll right away, before the next look at the screen. */
    fun shift(dy: Int) {
        feedView?.shift(dy)
    }

    /** Hides every cover but keeps the windows (cheap to show again while YouTube stays open). */
    fun hideCovers() {
        feedView?.update(emptyList(), null, null)
        removeTab()
    }

    /** Removes the windows (YouTube is gone, or the app is switched off). */
    fun remove() {
        removeTab()
        feedView?.let { view -> runCatching { windowManager.removeView(view) } }
        feedView = null
    }

    private fun baseParams(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun addFeedView(): FeedCoverView? {
        val view = FeedCoverView(service)
        return runCatching {
            windowManager.addView(view, baseParams(touchable = false))
            feedView = view
            view
        }.getOrNull()
    }

    private fun showTab(fullTab: Box, style: CoverStyle, feed: FeedCoverView) {
        // Leave the thin divider line above the bottom bar visible.
        val inset = maxOf(1, (service.resources.displayMetrics.density + 0.5f).toInt())
        val tab = fullTab.copy(top = fullTab.top + inset)
        val origin = feed.origin()
        val params = baseParams(touchable = true).apply {
            width = tab.width
            height = tab.height
            x = tab.left - origin[0]
            y = tab.top - origin[1]
        }
        val existing = tabView
        if (existing == null) {
            val view = TabCoverView(service)
            view.color = style.color
            runCatching {
                windowManager.addView(view, params)
                tabView = view
            }
        } else {
            existing.color = style.color
            if (tab != tabBox) runCatching { windowManager.updateViewLayout(existing, params) }
        }
        tabBox = tab
    }

    private fun removeTab() {
        tabView?.let { view -> runCatching { windowManager.removeView(view) } }
        tabView = null
        tabBox = null
    }
}

/** Paints the boxes (screen coordinates) inside the clip box; transparent everywhere else. */
private class FeedCoverView(context: Context) : View(context) {
    private var boxes: List<Box> = emptyList()
    private var clip: Box? = null
    private var label: String? = null
    private val location = IntArray(2)
    private val fill = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun origin(): IntArray {
        getLocationOnScreen(location)
        return location
    }

    fun update(newBoxes: List<Box>, newClip: Box?, style: CoverStyle?) {
        if (style != null) {
            fill.color = style.color
            text.color = style.labelColor
            label = style.label
        }
        if (newBoxes == boxes && newClip == clip && style == null) return
        boxes = newBoxes
        clip = newClip
        invalidate()
    }

    /**
     * Moves the boxes with the content. A box that reached the feed's edge (the shelf goes on beyond the screen)
     * keeps reaching it, so the part of the shelf that scrolls in stays covered until the next look at the screen.
     */
    fun shift(dy: Int) {
        if (boxes.isEmpty() || dy == 0) return
        boxes = shiftCovers(boxes, clip, dy)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (boxes.isEmpty()) return
        getLocationOnScreen(location)
        val ox = location[0]
        val oy = location[1]
        val c = clip
        for (b in boxes) {
            val v = (if (c != null) b.intersect(c) else b) ?: continue
            canvas.drawRect(
                (v.left - ox).toFloat(), (v.top - oy).toFloat(), (v.right - ox).toFloat(), (v.bottom - oy).toFloat(), fill,
            )
            val l = label
            if (l != null && v.height > text.textSize * 3) {
                val y = (v.top + v.bottom) / 2f - oy - (text.descent() + text.ascent()) / 2f
                canvas.drawText(l, (v.left + v.right) / 2f - ox, y, text)
            }
        }
    }
}

/** A plain block over the Shorts button that swallows taps. */
private class TabCoverView(context: Context) : View(context) {
    var color: Int = 0
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean = true

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(color)
    }
}
