package app.sakin.launcher.search

import kotlin.math.abs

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
}
