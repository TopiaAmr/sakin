package app.sakin.launcher.ui

import kotlin.math.hypot

/**
 * Pairs two quick taps into a double-tap. Pure, so it is unit-tested.
 *
 * It never delays anything: a first tap only records itself, so a single tap on empty Home space has no side effect
 * and nothing waits for a second one (unlike `detectTapGestures(onDoubleTap = ...)`, which holds back `onTap`).
 * Times are in ms, positions in px; the gap is measured from the first tap's release to the second tap's press.
 */
class DoubleTapTracker(
    private val timeoutMs: Long,
    private val minGapMs: Long,
    private val slopPx: Float,
) {
    private var lastUpTime = -1L
    private var lastX = 0f
    private var lastY = 0f

    /** Records a finished tap; true when it completes a double-tap (and then forgets both). */
    fun onTap(downTime: Long, upTime: Long, x: Float, y: Float): Boolean {
        val gap = downTime - lastUpTime
        if (lastUpTime >= 0 && gap in minGapMs..timeoutMs && hypot(x - lastX, y - lastY) <= slopPx) {
            reset()
            return true
        }
        lastUpTime = upTime; lastX = x; lastY = y
        return false
    }

    fun reset() { lastUpTime = -1L }
}
