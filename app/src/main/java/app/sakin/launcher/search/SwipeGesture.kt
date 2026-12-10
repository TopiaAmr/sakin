package app.sakin.launcher.search

import kotlin.math.abs
import kotlin.math.hypot

/** Decides whether a finished touch on Home is a deliberate vertical swipe. Pure, so the thresholds are tested. */
object SwipeGesture {
    enum class Result { NONE, UP, DOWN }

    const val DISTANCE_DP = 72f
    /** A quick flick may be shorter than [DISTANCE_DP], but not shorter than this. */
    const val FLICK_MIN_TRAVEL_DP = 24f
    const val FLICK_SPEED_DP_PER_S = 1000f
    /** Vertical travel (or speed) must be at least this many times the horizontal. */
    const val VERTICAL_RATIO = 2f

    /**
     * [dx], [dy] are the travel and [vx], [vy] the release velocity, all in px (and px/s); [density] converts dp.
     * [heldFirst] is true when the finger rested past the long-press time before moving: that is a long-press drag
     * (the clock's long-press, a drag-and-drop), never this gesture.
     */
    fun classify(dx: Float, dy: Float, vx: Float, vy: Float, density: Float, heldFirst: Boolean): Result {
        if (heldFirst) return Result.NONE
        val far = abs(dy) >= DISTANCE_DP * density && abs(dy) >= VERTICAL_RATIO * abs(dx)
        val flick = abs(vy) >= FLICK_SPEED_DP_PER_S * density && abs(vy) >= VERTICAL_RATIO * abs(vx) &&
            abs(dy) >= FLICK_MIN_TRAVEL_DP * density && abs(dy) >= VERTICAL_RATIO * abs(dx) && (vy > 0) == (dy > 0)
        if (!far && !flick) return Result.NONE
        return if (dy > 0) Result.DOWN else Result.UP
    }

    /** Once a gesture is [DirectionLock] vertical the direction is settled, so only the length (or speed) matters. */
    const val LOCKED_DISTANCE_DP = 48f
    const val LOCKED_FLICK_SPEED_DP_PER_S = 800f
    /** A locked flick still has to travel this far, so a touch jitter is not a swipe. */
    const val LOCKED_FLICK_MIN_TRAVEL_DP = 16f

    /** For a gesture already locked vertical: [dy] is the total vertical travel, [vy] the release velocity (px, px/s). */
    fun classifyLocked(dy: Float, vy: Float, density: Float): Result {
        val far = abs(dy) >= LOCKED_DISTANCE_DP * density
        val flick = abs(vy) >= LOCKED_FLICK_SPEED_DP_PER_S * density &&
            abs(dy) >= LOCKED_FLICK_MIN_TRAVEL_DP * density && (vy > 0) == (dy > 0)
        if (!far && !flick) return Result.NONE
        return if (dy > 0) Result.DOWN else Result.UP
    }
}

/**
 * Decides once per gesture whether a drag on Home is vertical (Search / drawer) or horizontal (the pager). Pure.
 * The first time the travel passes touch slop it looks at the angle: within about 55 degrees of vertical
 * (|dy| >= 0.7 |dx|) is vertical, otherwise horizontal. The answer never changes afterwards, so a horizontal start that
 * turns vertical stays horizontal, and the other way round.
 */
object DirectionLock {
    enum class Lock { UNDECIDED, VERTICAL, HORIZONTAL }

    const val VERTICAL_RATIO = 0.7f

    fun decide(current: Lock, dx: Float, dy: Float, slopPx: Float): Lock {
        if (current != Lock.UNDECIDED) return current
        if (hypot(dx, dy) <= slopPx) return Lock.UNDECIDED
        return if (abs(dy) >= VERTICAL_RATIO * abs(dx)) Lock.VERTICAL else Lock.HORIZONTAL
    }
}
