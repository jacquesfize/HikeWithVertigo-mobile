package io.github.jacquesfize.hikewithvertigo.render

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.cos

/** Movement before a press becomes a gesture, dp. */
private const val SLOP = 8.0
private const val DOUBLE_TAP_ZOOM = 2.0

/**
 * One finger moves the ground, two zoom and turn it, or tilt the view when they slide together up or down.
 * Works in dp, like the camera.
 */
internal class Gestures(
    context: Context, private val density: Float, private val orbit: Orbit, private val canTilt: () -> Boolean,
    private val onTap: (x: Double, y: Double) -> Unit, private val onMove: () -> Unit,
) {
    private enum class Mode { IDLE, PRESS, PAN, PAIR, PINCH, TILT }
    private class Finger(val x: Double, val y: Double)

    private var mode = Mode.IDLE
    private var start = emptyList<Finger>()
    private var before = emptyList<Finger>()
    private var speed: VelocityTracker? = null

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        // Confirmed only: selecting moves the camera, which would spoil a double tap
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onTap((e.x / density).toDouble(), (e.y / density).toDouble())
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            orbit.zoomTo((e.x / density).toDouble(), (e.y / density).toDouble(), DOUBLE_TAP_ZOOM)
            onMove()
            return true
        }
    }).apply { setIsLongpressEnabled(false) }

    fun onTouch(e: MotionEvent): Boolean {
        taps.onTouchEvent(e)
        speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                orbit.stop()
                speed?.recycle()
                speed = VelocityTracker.obtain().also { it.addMovement(e) }
                begin(Mode.PRESS, fingers(e))
            }
            MotionEvent.ACTION_POINTER_DOWN -> begin(if (e.pointerCount == 2) Mode.PAIR else Mode.IDLE, fingers(e))
            MotionEvent.ACTION_POINTER_UP -> {
                val left = fingers(e, except = e.actionIndex)
                speed?.clear()
                // The finger that stays goes on from where it is, without a jump
                begin(if (left.size == 1) Mode.PRESS else if (left.size == 2) Mode.PAIR else Mode.IDLE, left)
            }
            MotionEvent.ACTION_MOVE -> move(fingers(e))
            MotionEvent.ACTION_UP -> {
                if (mode == Mode.PAN) speed?.let {
                    it.computeCurrentVelocity(1000)
                    val at = fingers(e)[0]
                    orbit.fling(at.x, at.y, (it.xVelocity / density).toDouble(), (it.yVelocity / density).toDouble())
                    onMove()
                }
                end()
            }
            MotionEvent.ACTION_CANCEL -> end()
        }
        return true
    }

    private fun begin(next: Mode, now: List<Finger>) {
        mode = next
        start = now
        before = now
    }

    private fun end() {
        mode = Mode.IDLE
        speed?.recycle()
        speed = null
    }

    private fun move(now: List<Finger>) {
        if (now.size != before.size) return
        if (mode == Mode.PRESS && hypot(now[0].x - start[0].x, now[0].y - start[0].y) > SLOP) {
            mode = Mode.PAN
            orbit.grab(now[0].x, now[0].y)
            before = now
        }
        if (mode == Mode.PAIR) decide(now)
        when (mode) {
            Mode.PAN -> orbit.drag(before[0].x, before[0].y, now[0].x, now[0].y)
            Mode.TILT -> orbit.tilt((middle(before).y - middle(now).y) * PI / orbit.camera.height)
            Mode.PINCH -> {
                val a = middle(before)
                val b = middle(now)
                val turn = angle(now) - angle(before)
                orbit.drag(a.x, a.y, b.x, b.y, max(spread(now), 1.0) / max(spread(before), 1.0), atan2(sin(turn), cos(turn)))
            }
            else -> return
        }
        before = now
        onMove()
    }

    /** Two fingers sliding together up or down tilt the view; anything else holds the ground. */
    private fun decide(now: List<Finger>) {
        val moves = now.zip(start) { a, b -> Finger(a.x - b.x, a.y - b.y) }
        val sizes = moves.map { hypot(it.x, it.y) }
        if (sizes.max() < SLOP) return
        val together = canTilt() && moves.all { abs(it.y) > 2 * abs(it.x) } && moves[0].y * moves[1].y > 0
        // One finger often starts a little before the other: wait a moment for it
        if (sizes.min() < SLOP / 3 && sizes.max() < SLOP * 2) return
        val a = middle(now)
        mode = if (together) Mode.TILT else Mode.PINCH
        orbit.grab(a.x, a.y)
        before = now
    }

    private fun fingers(e: MotionEvent, except: Int = -1) =
        (0 until e.pointerCount).filter { it != except }.map { Finger((e.getX(it) / density).toDouble(), (e.getY(it) / density).toDouble()) }
    private fun middle(f: List<Finger>) = Finger((f[0].x + f[1].x) / 2, (f[0].y + f[1].y) / 2)
    private fun spread(f: List<Finger>) = hypot(f[1].x - f[0].x, f[1].y - f[0].y)
    private fun angle(f: List<Finger>) = atan2(f[1].y - f[0].y, f[1].x - f[0].x)
}
