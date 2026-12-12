package com.osutouch.usbcontroller

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * The full-screen controller surface.
 *
 * Translates Android MotionEvents into [PointerSlotTracker] calls. Position is
 * ignored on purpose — only pointer identity and down/up transitions matter.
 * MOVE events are not acted on or even redrawn for: with position-independent
 * slots there is nothing to do, and skipping the work keeps dispatch cheap.
 *
 * The view draws only its static background. Slot indicators live in overlay
 * TextViews in activity_main.xml, so pressing/releasing never triggers a
 * full-surface redraw.
 */
class TouchSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    /** Wired by MainActivity. Receives (type, pointerId, slot, timestampNs) to send. */
    var eventSink: ((type: Byte, pointerId: Int, slot: Int, timestampNs: Long) -> Unit)? = null

    private val trackerListener = object : PointerSlotTracker.Listener {
        override fun onSlotDown(slot: Int, pointerId: Int, timestampNs: Long) {
            eventSink?.invoke(Protocol.TYPE_DOWN, pointerId, slot, timestampNs)
        }

        override fun onSlotUp(slot: Int, pointerId: Int, timestampNs: Long) {
            eventSink?.invoke(Protocol.TYPE_UP, pointerId, slot, timestampNs)
        }
    }

    val tracker = PointerSlotTracker(trackerListener)

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x10, 0x12, 0x16)
    }

    init {
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Ask the input system not to batch/coalesce our events with the next
        // vsync: down/up transitions should reach us as they happen.
        requestUnbufferedDispatch(event)
        // Capture the timestamp once per event, at dispatch time, on the same
        // clock the PING/PONG latency measurement uses (System.nanoTime).
        val nowNs = System.nanoTime()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                val pointerId = event.getPointerId(index)
                tracker.onPointerDown(pointerId, nowNs)
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val pointerId = event.getPointerId(index)
                tracker.onPointerUp(pointerId, nowNs)
            }
            MotionEvent.ACTION_CANCEL -> {
                tracker.onAllPointersUp(nowNs)
            }
            // ACTION_MOVE: deliberately ignored (see class doc).
            else -> Unit
        }
        // Keep accessibility/perf happy without overriding the semantics:
        // performClick() is intentionally NOT called per touch — this surface
        // is a raw input device, not a button.
        return true
    }

    /** Releases all slots (used on exit / pause / disconnect). */
    fun releaseAllSlots() {
        tracker.onAllPointersUp(System.nanoTime())
    }
}
