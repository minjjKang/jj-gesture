package io.github.minjj.oho

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import io.github.minjj.oho.gesture.Direction
import io.github.minjj.oho.gesture.Gesture
import io.github.minjj.oho.gesture.Side
import kotlin.math.abs
import kotlin.math.atan2

data class CurveFrame(
    val originY: Float, val deltaY: Float, val pullDp: Float, val gesture: Gesture?,
    val slideAction: SlideAction? = null
)

/** Renders inside a small, non-touchable window alongside the active handle. */
@SuppressLint("ViewConstructor")
class CurveView(context: Context, private val side: Side, private val style: WaveStyle) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val arrowPath = Path()
    private val labelBackground = context.getColor(R.color.gesture_label_background)
    private var depth = 0f
    private var peak = 0f
    private var tilt = 0f
    private var gesture: Gesture? = null
    private var label = ""
    private var labelWidth = 0f
    private var retract: ValueAnimator? = null

    init {
        paint.textSize = 13f * density
    }

    fun update(frame: CurveFrame, windowTop: Int, windowHeight: Int, actionLabel: String) {
        stopAnimation()
        gesture = frame.gesture
        // Follow the finger continuously; recognized action zones must not snap the wave.
        val angle = Math.toDegrees(atan2(frame.deltaY.toDouble(),
            (frame.pullDp * density).coerceAtLeast(density).toDouble())).toFloat()
        tilt = (angle / 45f).coerceIn(-1f, 1f)
        val maxDepth = 44f - 6f * abs(tilt)
        depth = (6f + frame.pullDp * .48f).coerceAtMost(maxDepth) * density
        val drift = (frame.deltaY * .35f).coerceIn(-36f * density, 36f * density)
        peak = (frame.originY - windowTop + drift).coerceIn(0f, windowHeight.toFloat())
        if (label != actionLabel) {
            label = actionLabel
            labelWidth = paint.measureText(label)
        }
        invalidate()
    }

    fun release(onEnd: () -> Unit) {
        if (retract != null) return
        gesture = null
        label = ""
        val animation = ValueAnimator.ofFloat(depth, 0f)
        retract = animation
        animation.duration = 160
        animation.addUpdateListener {
            depth = it.animatedValue as Float
            invalidate()
        }
        animation.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animator: android.animation.Animator) {
                if (retract !== animator) return
                retract = null
                onEnd()
            }
        })
        animation.start()
    }

    fun stopAnimation() {
        val animation = retract
        retract = null
        animation?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        if (depth <= 0f) return
        val halfSpan = 78f * density + depth * .75f
        val topWeight = .5f + .25f * tilt
        val span = minOf(halfSpan * 2f, height.toFloat())
        val above = span * topWeight
        val below = span - above
        val top = (peak - above).coerceIn(0f, height - span)
        val center = top + above
        val bottom = top + span
        val right = side == Side.RIGHT
        canvas.save()
        if (right) {
            canvas.translate(width.toFloat(), 0f)
            canvas.scale(-1f, 1f)
        }
        path.rewind()
        path.moveTo(0f, top)
        val roundTop = (-tilt).coerceAtLeast(0f)
        val roundBottom = tilt.coerceAtLeast(0f)
        path.cubicTo(
            depth * .55f * roundTop, top + above * .68f * (1f - roundTop),
            depth, center - above * (.3f + .42f * roundTop),
            depth, center,
        )
        path.cubicTo(
            depth, center + below * (.3f + .42f * roundBottom),
            depth * .55f * roundBottom, bottom - below * .68f * (1f - roundBottom),
            0f, bottom,
        )
        paint.color = style.fillColor
        canvas.drawPath(path, paint)
        if (style.borderWidthDp > 0) {
            paint.style = Paint.Style.STROKE
            paint.color = style.borderColor
            paint.strokeWidth = minOf(style.borderWidthDp * density, depth)
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }
        gesture?.let { drawArrow(canvas, center, it) }
        canvas.restore()

        if (label.isEmpty()) return
        paint.textAlign = Paint.Align.CENTER
        val padding = 8f * density
        val edge = (depth + 4f * density).coerceAtMost((width - labelWidth - padding * 2).coerceAtLeast(0f))
        val start = if (right) width - edge - labelWidth - padding * 2 else edge
        paint.color = labelBackground
        canvas.drawRoundRect(start, center - 14f * density, start + labelWidth + padding * 2,
            center + 14f * density, 12f * density, 12f * density, paint)
        paint.color = Color.WHITE
        canvas.drawText(label, start + padding + labelWidth / 2f, center + 4.5f * density, paint)
    }

    private fun drawArrow(canvas: Canvas, center: Float, current: Gesture) {
        val unit = minOf(density, depth / 20f)
        val tip = 7f * unit
        val wing = 5f * unit
        val rotation = when (current.direction) {
            Direction.UP -> -45f
            Direction.DOWN -> 45f
            Direction.STRAIGHT -> 0f
        }
        canvas.save()
        canvas.translate(depth * .43f, center)
        canvas.rotate(rotation)
        arrowPath.rewind()
        arrowPath.moveTo(-tip, 0f)
        arrowPath.lineTo(tip, 0f)
        arrowPath.moveTo(tip - wing, -wing)
        arrowPath.lineTo(tip, 0f)
        arrowPath.lineTo(tip - wing, wing)
        paint.color = style.arrowColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (current.long) 2.7f else 2.2f) * unit
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(arrowPath, paint)
        paint.style = Paint.Style.FILL
        paint.strokeCap = Paint.Cap.BUTT
        canvas.restore()
    }
}
