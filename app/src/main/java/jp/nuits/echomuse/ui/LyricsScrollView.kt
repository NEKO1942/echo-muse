package jp.nuits.echomuse.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Follows the active line with a critically damped spring. */
internal class LyricsScrollView(context: Context) : ScrollView(context) {
    private var target = 0f
    private var position = 0f
    private var velocity = 0f
    private var lastFrame = 0L
    private var running = false
    private val step = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1e9f).coerceIn(0.001f, 0.032f)
            lastFrame = now
            val acceleration = 190f * (target - position) - 27.6f * velocity
            velocity += acceleration * dt
            position += velocity * dt
            scrollTo(0, position.roundToInt())
            if (abs(target - position) < 0.5f && abs(velocity) < 5f) {
                scrollTo(0, target.roundToInt())
                stopFollowing()
            } else postOnAnimation(this)
        }
    }

    fun focusLine(line: View) {
        post {
            if (!isAttachedToWindow || !line.isAttachedToWindow) return@post
            target = (line.top - height / 3).coerceAtLeast(0).toFloat()
            if (!running) {
                position = scrollY.toFloat()
                velocity = 0f
                lastFrame = 0L
                running = true
                postOnAnimation(step)
            }
        }
    }

    fun stopFollowing() {
        running = false
        lastFrame = 0L
        removeCallbacks(step)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) stopFollowing()
        return super.dispatchTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        stopFollowing()
        super.onDetachedFromWindow()
    }
}
