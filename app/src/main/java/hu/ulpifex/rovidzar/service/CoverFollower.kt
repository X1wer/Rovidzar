package hu.ulpifex.rovidzar.service

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import hu.ulpifex.rovidzar.BuildConfig
import hu.ulpifex.rovidzar.detect.Box
import hu.ulpifex.rovidzar.detect.CoverTarget
import hu.ulpifex.rovidzar.detect.CoverTracker
import hu.ulpifex.rovidzar.detect.OneVideo
import hu.ulpifex.rovidzar.detect.ReelsPlayer

/**
 * Keeps the covers on the Shorts frame by frame. It has a thread of its own, which also owns the cover windows: a new
 * place is read at the start of a frame and drawn in that same frame, and a slow look through the YouTube window (on
 * the service's thread) never holds the covers up. While nothing moves it does nothing.
 *
 * It does the same for an open Reels player that is kept on one video ([OneVideo]).
 *
 * Every function may be called from any thread.
 */
class CoverFollower(
    service: AccessibilityService,
    private val onMoving: () -> Unit,
    private val onLost: () -> Unit,
    private val onLeave: () -> Unit,
) {
    private val thread = HandlerThread("covers", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val overlay = CoverOverlay(service, onTouch = { touched() })

    // Only touched on the covers thread:
    private var tracker: CoverTracker? = null
    private var video: OneVideo? = null
    private var followUntil = 0L
    private var frameScheduled = false
    private var frames = 0
    private var framesSince = 0L
    private val frame = Choreographer.FrameCallback { onFrame() }

    /** True while the cover windows are there (they may be empty). */
    @Volatile
    var isShowing = false
        private set

    fun show(target: CoverTarget?, screenHeight: Int, tab: Box?, style: CoverStyle) {
        isShowing = true
        handler.post {
            video = null
            tracker = target?.let { CoverTracker(it, screenHeight, tracker?.lead ?: 0) }
            // The look at the window took a while; the rows may have moved on since.
            val step = tracker?.step(SystemClock.uptimeMillis())
            overlay.show(step?.boxes.orEmpty(), step?.area, tab, style)
            if (step != null && step.moved != 0) follow(SETTLE_MS)
        }
    }

    /** Keeps this Reels player on the video that is open in it now. */
    fun holdVideo(player: ReelsPlayer, style: CoverStyle) {
        isShowing = true
        handler.post {
            tracker = null
            val now = SystemClock.uptimeMillis()
            val held = video?.takeIf { it.isFor(player) } ?: OneVideo(player, now).also { video = it }
            val step = held.step(now)
            overlay.show(step.boxes, step.area, null, style)
            react(step, now)
        }
    }

    private fun react(step: OneVideo.Step, now: Long) {
        if (step.leave) onLeave()
        if (step.lost) onLost()
        if (step.busy) {
            followUntil = maxOf(followUntil, now + SETTLE_MS)
            scheduleFrame()
        }
    }

    private fun touched() {
        video?.touched()
        follow(TOUCH_MS)
    }

    /** Something may be about to move: follow every frame for at least [ms]. */
    fun follow(ms: Long = SETTLE_MS) {
        handler.post {
            followUntil = maxOf(followUntil, SystemClock.uptimeMillis() + ms)
            scheduleFrame()
        }
    }

    /** Hides every cover but keeps the windows (cheap to show again while YouTube stays open). */
    fun hide() {
        handler.post {
            tracker = null
            video = null
            overlay.hideCovers()
        }
    }

    /** Removes the windows (YouTube is gone, or the app is switched off). */
    fun remove() {
        isShowing = false
        handler.post {
            tracker = null
            video = null
            followUntil = 0L
            overlay.remove()
        }
    }

    fun shutDown() {
        remove()
        thread.quitSafely()
    }

    private fun scheduleFrame() {
        if (frameScheduled || tracker == null && video == null) return
        frameScheduled = true
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun onFrame() {
        frameScheduled = false
        val now = SystemClock.uptimeMillis()
        val held = video
        if (held != null) {
            val step = held.step(now)
            overlay.move(step.boxes, step.area)
            react(step, now)
            if (BuildConfig.DEBUG) {
                val took = SystemClock.uptimeMillis() - now
                if (took > 20) Log.d("Rovidzar", "slow frame: $took ms")
                countFrame(now)
            }
            if (!step.lost && now < followUntil) scheduleFrame()
            return
        }
        val current = tracker ?: return
        val step = current.step(now)
        overlay.move(step.boxes, step.area)
        if (step.moved != 0) {
            followUntil = maxOf(followUntil, now + SETTLE_MS)
            onMoving()
        }
        if (step.lost) onLost()
        if (BuildConfig.DEBUG) countFrame(now)
        if (now < followUntil) scheduleFrame()
    }

    private fun countFrame(now: Long) {
        frames++
        if (now - framesSince < 1000) return
        Log.d("Rovidzar", "followed $frames frames in ${now - framesSince} ms, last read ${SystemClock.uptimeMillis() - now} ms")
        frames = 0
        framesSince = now
    }

    private companion object {
        const val SETTLE_MS = 350L
        const val TOUCH_MS = 900L
    }
}
