package app.sakin.launcher.search

import app.sakin.launcher.search.DirectionLock.Lock
import org.junit.Assert.assertEquals
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Test

class DirectionLockTest {
    private val slop = 8f

    /** A drag of [len] px, [deg] degrees away from straight down. */
    private fun decide(deg: Double, len: Float, current: Lock = Lock.UNDECIDED): Lock {
        val r = Math.toRadians(deg)
        return DirectionLock.decide(current, (len * sin(r)).toFloat(), (len * cos(r)).toFloat(), slop)
    }

    @Test fun diagonal20DegreesFromVertical_isVertical() = assertEquals(Lock.VERTICAL, decide(20.0, 30f))
    @Test fun diagonal60DegreesFromVertical_isHorizontal() = assertEquals(Lock.HORIZONTAL, decide(60.0, 30f))
    @Test fun justInsideAndOutside55Degrees() {
        assertEquals(Lock.VERTICAL, decide(54.0, 30f))
        assertEquals(Lock.HORIZONTAL, decide(56.0, 30f))
    }
    @Test fun jitterUnderSlop_decidesNothing() = assertEquals(Lock.UNDECIDED, decide(90.0, 6f))

    @Test fun horizontalStart_thenVertical_staysHorizontal() {
        val first = DirectionLock.decide(Lock.UNDECIDED, 20f, 2f, slop)
        assertEquals(Lock.HORIZONTAL, first)
        assertEquals(Lock.HORIZONTAL, DirectionLock.decide(first, 20f, 200f, slop))
    }

    @Test fun verticalStart_thenHorizontal_staysVertical() {
        val first = DirectionLock.decide(Lock.UNDECIDED, 2f, 20f, slop)
        assertEquals(Lock.VERTICAL, first)
        assertEquals(Lock.VERTICAL, DirectionLock.decide(first, 300f, 20f, slop))
    }

    @Test fun lockedThresholds() {
        val d = 2f
        fun r(dyDp: Float, vyDpS: Float = 0f) = SwipeGesture.classifyLocked(dyDp * d, vyDpS * d, d)
        assertEquals(SwipeGesture.Result.NONE, r(47f))
        assertEquals(SwipeGesture.Result.DOWN, r(48f))
        assertEquals(SwipeGesture.Result.UP, r(-60f))
        assertEquals(SwipeGesture.Result.DOWN, r(20f, 900f))
        assertEquals(SwipeGesture.Result.NONE, r(20f, 700f))
        assertEquals(SwipeGesture.Result.NONE, r(10f, 3000f))
        assertEquals(SwipeGesture.Result.NONE, r(20f, -900f))
    }
}
