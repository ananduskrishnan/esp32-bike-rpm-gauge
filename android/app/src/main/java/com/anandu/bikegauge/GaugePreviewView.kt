package com.anandu.bikegauge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Round-gauge preview for the layout editor, drawn with Canvas to mirror the
 * firmware layout: RPM arc on the edge, gear in the centre, split
 * temperature | battery half-arcs at the bottom, optional compass / lean at
 * the sides, and the nav arrow in the middle when navigation is shown.
 * Sample values only — clearly a preview, not live data.
 */
class GaugePreviewView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var arcColor: Int = Color.parseColor("#F2F4F5")
    var arrowColor: Int = Color.parseColor("#FFC400")
    var showCompass: Boolean = true
    var showLean: Boolean = true
    var showNav: Boolean = true
    var bottomLeft: String = "temp"
    var bottomRight: String = "battery"
    var shiftRpm: Int = 6500
    var dayTheme: Boolean = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = min(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec).takeIf { it > 0 } ?: Int.MAX_VALUE
        )
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f
        val r = min(w, h) / 2f - 4f
        val bg = if (dayTheme) Color.parseColor("#E8ECEE") else Color.parseColor("#05070A")
        val fg = if (dayTheme) Color.parseColor("#11161A") else Color.parseColor("#F2F4F5")
        val muted = if (dayTheme) Color.parseColor("#5A6771") else Color.parseColor("#9AA7B1")

        // Face
        paint.style = Paint.Style.FILL; paint.color = bg
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = r * 0.012f
        paint.color = muted
        canvas.drawCircle(cx, cy, r - paint.strokeWidth, paint)

        // RPM arc: 240 degrees, gap at the bottom. Sample 4200 rpm.
        val arcRect = RectF(cx - r * 0.88f, cy - r * 0.88f, cx + r * 0.88f, cy + r * 0.88f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = r * 0.055f
        paint.color = if (dayTheme) Color.parseColor("#C9D2D8") else Color.parseColor("#26313A")
        canvas.drawArc(arcRect, 150f, 240f, false, paint)
        val maxRpm = 9000f
        val sampleRpm = 4200f
        paint.color = arcColor
        canvas.drawArc(arcRect, 150f, 240f * (sampleRpm / maxRpm), false, paint)
        // Shift marker
        val shiftAngle = Math.toRadians((150f + 240f * (shiftRpm / maxRpm)).toDouble())
        paint.color = Color.parseColor("#FF5252"); paint.strokeWidth = r * 0.03f
        canvas.drawLine(
            cx + (r * 0.80f * cos(shiftAngle)).toFloat(),
            cy + (r * 0.80f * sin(shiftAngle)).toFloat(),
            cx + (r * 0.96f * cos(shiftAngle)).toFloat(),
            cy + (r * 0.96f * sin(shiftAngle)).toFloat(), paint
        )
        paint.strokeCap = Paint.Cap.BUTT

        // Split bottom half-arcs (left / right fields).
        val bottomRect = RectF(cx - r * 0.70f, cy - r * 0.70f, cx + r * 0.70f, cy + r * 0.70f)
        paint.strokeWidth = r * 0.045f; paint.strokeCap = Paint.Cap.ROUND
        if (bottomLeft != "off") {
            paint.color = Color.parseColor("#35D0BA")
            canvas.drawArc(bottomRect, 95f, 55f, false, paint)
        }
        if (bottomRight != "off") {
            paint.color = Color.parseColor("#4FC3F7")
            canvas.drawArc(bottomRect, 30f, 55f, false, paint)
        }
        paint.strokeCap = Paint.Cap.BUTT

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER

        if (showNav) {
            // Nav arrow (left turn sample) + distance in the middle.
            drawArrow(canvas, cx, cy - r * 0.28f, r * 0.30f, arrowColor)
            paint.color = fg; paint.textSize = r * 0.20f; paint.isFakeBoldText = true
            canvas.drawText("250 m", cx, cy + r * 0.10f, paint)
            paint.isFakeBoldText = false; paint.textSize = r * 0.11f; paint.color = muted
            canvas.drawText("MG Road", cx, cy + r * 0.26f, paint)
        } else {
            // Gear centre, RPM below.
            paint.color = fg; paint.textSize = r * 0.52f; paint.isFakeBoldText = true
            canvas.drawText("3", cx, cy + r * 0.16f, paint)
            paint.isFakeBoldText = false; paint.textSize = r * 0.16f
            canvas.drawText("4200", cx, cy + r * 0.44f, paint)
            paint.textSize = r * 0.09f; paint.color = muted
            canvas.drawText("rpm", cx, cy + r * 0.58f, paint)
        }

        // Bottom field labels.
        paint.textSize = r * 0.11f; paint.color = fg
        if (bottomLeft != "off")
            canvas.drawText(fieldSample(bottomLeft), cx - r * 0.42f, cy + r * 0.78f, paint)
        if (bottomRight != "off")
            canvas.drawText(fieldSample(bottomRight), cx + r * 0.42f, cy + r * 0.78f, paint)

        // Compass / lean at the sides.
        paint.textSize = r * 0.12f; paint.color = muted
        if (showCompass) canvas.drawText("NE", cx - r * 0.72f, cy + r * 0.04f, paint)
        if (showLean) canvas.drawText("32°", cx + r * 0.72f, cy + r * 0.04f, paint)
    }

    private fun fieldSample(field: String): String = when (field) {
        "temp" -> "92°"
        "battery" -> "13.8V"
        "volt" -> "13.8V"
        "clock" -> "14:30"
        else -> ""
    }

    private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        // Simple left-turn arrow.
        val p = Path().apply {
            moveTo(cx - size * 0.55f, cy - size * 0.1f)
            lineTo(cx - size * 0.1f, cy - size * 0.55f)
            lineTo(cx - size * 0.1f, cy - size * 0.22f)
            lineTo(cx + size * 0.45f, cy - size * 0.22f)
            lineTo(cx + size * 0.45f, cy + size * 0.55f)
            lineTo(cx + size * 0.05f, cy + size * 0.55f)
            lineTo(cx + size * 0.05f, cy + size * 0.18f)
            lineTo(cx - size * 0.1f, cy + size * 0.18f)
            lineTo(cx - size * 0.1f, cy + size * 0.35f)
            close()
        }
        paint.style = Paint.Style.FILL; paint.color = color
        canvas.drawPath(p, paint)
    }
}
