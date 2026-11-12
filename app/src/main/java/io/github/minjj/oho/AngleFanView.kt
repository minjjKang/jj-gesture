package io.github.minjj.oho

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import io.github.minjj.oho.gesture.AngleZones
import io.github.minjj.oho.gesture.Side
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

@SuppressLint("ViewConstructor")
class AngleFanView(context: Context, private val change: (AngleZones) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = RectF()
    private val fillColor = context.getColor(R.color.angle_fill)
    private val outlineColor = context.getColor(R.color.angle_outline)
    private val boundaryColor = context.getColor(R.color.angle_boundary)
    private val handleColor = context.getColor(R.color.angle_handle)
    private val labelColor = context.getColor(R.color.angle_label)
    private val fontSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
    private var side = Side.LEFT
    private var zones = AngleZones()
    private var labels = emptyList<String>()
    private var dragged = -1
    private val centerX get() = if (side == Side.LEFT) 0f else width.toFloat()
    private val centerY get() = height / 2f
    private val spacing get() = minOf(density, height / 260f)
    private val radius get() = minOf(width * .425f, centerY - 62f * spacing)

    fun show(side: Side, zones: AngleZones) {
        if (this.side != side) dragged = -1
        this.side = side
        this.zones = zones
        labels = listOf(
            context.getString(R.string.angle_upper_inactive, 90 - zones.upOuter),
            context.getString(R.string.angle_diagonal_up, zones.upOuter - zones.upInner),
            context.getString(
                if (side == Side.LEFT) R.string.angle_straight_left else R.string.angle_straight_right,
                zones.upInner + zones.downInner
            ),
            context.getString(R.string.angle_diagonal_down, zones.downOuter - zones.downInner),
            context.getString(R.string.angle_lower_inactive, 90 - zones.downOuter)
        )
        contentDescription = labels.joinToString("\n", postfix = "\n" + context.getString(R.string.angle_fan_description))
        invalidate()
    }

    private fun xAt(angle: Int): Float {
        val dx = radius * cos(Math.toRadians(angle.toDouble())).toFloat()
        return centerX + if (side == Side.LEFT) dx else -dx
    }

    private fun yAt(angle: Int) = centerY + radius * sin(Math.toRadians(angle.toDouble())).toFloat()

    override fun onDraw(canvas: Canvas) {
        val r = radius
        if (r <= 0f) return
        arc.set(centerX - r, centerY - r, centerX + r, centerY + r)
        val start = if (side == Side.LEFT) -90f else 90f
        paint.color = fillColor
        canvas.drawArc(arc, start, 180f, true, paint)
        paint.color = outlineColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        canvas.drawArc(arc, start, 180f, false, paint)
        paint.style = Paint.Style.FILL

        val boundaries = zones.boundaries
        paint.color = boundaryColor
        paint.strokeWidth = 5f * spacing
        for (index in 1..4) {
            canvas.drawLine(centerX, centerY, xAt(boundaries[index]), yAt(boundaries[index]), paint)
        }
        paint.color = handleColor
        for (index in 1..4) {
            val handleRadius = (if (index == dragged) 19f else 17f) * spacing
            canvas.drawCircle(xAt(boundaries[index]), yAt(boundaries[index]), handleRadius, paint)
        }

        if (labels.isEmpty()) return
        paint.color = labelColor
        paint.textAlign = if (side == Side.LEFT) Paint.Align.LEFT else Paint.Align.RIGHT
        val outerLabelY = r + 44f * spacing
        val diagonalLabelY = r + 12f * spacing
        drawLabel(canvas, labels[0], 12f * density, centerY - outerLabelY, false)
        drawLabel(canvas, labels[1], r * .52f, centerY - diagonalLabelY, true)
        drawLabel(canvas, labels[2], r + 12f * density, centerY, true)
        drawLabel(canvas, labels[3], r * .52f, centerY + diagonalLabelY, true)
        drawLabel(canvas, labels[4], 12f * density, centerY + outerLabelY, false)
    }

    private fun drawLabel(canvas: Canvas, label: String, inset: Float, y: Float, bold: Boolean) {
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.textSize = minOf(fontSize, 22f * spacing)
        val maxWidth = (width - inset - 12f * density).coerceAtLeast(0f)
        val labelWidth = paint.measureText(label)
        if (labelWidth > maxWidth) paint.textSize *= maxWidth / labelWidth
        val x = if (side == Side.LEFT) inset else width - inset
        canvas.drawText(label, x, y - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (radius <= 0f) return false
                val boundaries = zones.boundaries
                val nearest = (1..4).minBy { hypot(event.x - xAt(boundaries[it]), event.y - yAt(boundaries[it])) }
                val distance = hypot(event.x - xAt(boundaries[nearest]), event.y - yAt(boundaries[nearest]))
                if (distance > 28f * density) return false
                dragged = nearest
                parent.requestDisallowInterceptTouchEvent(true)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragged < 0) return false
                val inward = if (side == Side.LEFT) event.x - centerX else centerX - event.x
                val angle = Math.toDegrees(atan2((event.y - centerY).toDouble(), inward.toDouble())).roundToInt()
                val updated = zones.moveBoundary(dragged, angle)
                if (updated != zones) {
                    show(side, updated)
                    change(updated)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragged = -1
                parent.requestDisallowInterceptTouchEvent(false)
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
