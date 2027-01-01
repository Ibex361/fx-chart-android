package io.github.ibex361.zigzag

import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.webkit.JavascriptInterface

/**
 * How many fingers Android really has on the chart. zigzag_shim.js uses it to drop touch points the WebView
 * still lists after the finger has left (which turns a swipe into a pinch).
 */
class TouchTruth(private val onStale: () -> Unit) {
    @Volatile private var now = 0
    @Volatile private var lately = 0
    @Volatile private var liftedAt = 0L

    /** Sees every touch before the page does; consumes nothing. */
    fun record(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> now = 1
            MotionEvent.ACTION_POINTER_DOWN -> now = maxOf(now, e.pointerCount)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lately = maxOf(now, recent())
                liftedAt = SystemClock.uptimeMillis()
                now = 0
            }
        }
    }

    // the page may handle a touch a little after the fingers have lifted (a busy chart), so remember briefly
    private fun recent(): Int = if (SystemClock.uptimeMillis() - liftedAt < 1000) lately else 0

    /** Most fingers in the current gesture, or one that ended within the last second. */
    @JavascriptInterface
    fun fingers(): Int = maxOf(now, recent())

    @JavascriptInterface
    fun stale() {
        Log.w("Zigzag", "dropped a stale touch point")
        onStale()
    }
}
