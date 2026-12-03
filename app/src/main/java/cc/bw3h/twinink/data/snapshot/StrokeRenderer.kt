package cc.bw3h.twinink.data.snapshot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import cc.bw3h.twinink.data.protocol.Stroke
import cc.bw3h.twinink.data.protocol.Tool
import kotlin.math.min

/**
 * Renders the shared canvas with the same dark, lock-screen-style look used
 * in-app, but with [android.graphics] so a widget and a live wallpaper can
 * read the result without Compose.
 */
object StrokeRenderer {
    val Background = 0xFF07080C.toInt()
    val InkWarm = 0xFFE8E4D9.toInt()
    val Caption = 0xB3E8E4D9.toInt()
    val Dim = 0x66E8E4D9.toInt()

    fun render(
        strokes: List<Stroke>,
        width: Int,
        height: Int,
        showDiptych: Boolean,
    ): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(canvas, w, h, showDiptych)
        val scale = min(w, h).toFloat()
        strokes.forEach { drawStroke(canvas, it, w, h, scale) }
        return bitmap
    }

    fun drawBackground(canvas: Canvas, width: Int, height: Int, showDiptych: Boolean) {
        canvas.drawColor(Background)
        if (!showDiptych) return
        val margin = min(width, height) * 0.06f
        val gap = min(width, height) * 0.03f
        val available = width - margin * 2 - gap
        if (available <= 0f) return
        val panelW = available / 2f
        val panelH = height - margin * 2
        val radius = min(width, height) * 0.035f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0x14000000
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x1AFFFFFF
            this.strokeWidth = 1.5f
        }
        val left = RectF(margin, margin, margin + panelW, margin + panelH)
        val right = RectF(margin + panelW + gap, margin, margin + panelW + gap + panelW, margin + panelH)
        canvas.drawRoundRect(left, radius, radius, paint)
        canvas.drawRoundRect(right, radius, radius, paint)
        canvas.drawRoundRect(left, radius, radius, stroke)
        canvas.drawRoundRect(right, radius, radius, stroke)
    }

    private fun drawStroke(
        canvas: Canvas,
        stroke: Stroke,
        width: Int,
        height: Int,
        scale: Float,
    ) {
        val points = stroke.points
        if (points.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = (stroke.width * scale).coerceAtLeast(1f)
            color = parseColorArgb(stroke.color)
            if (stroke.tool == Tool.Eraser) {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
        }
        if (points.size == 1) {
            val p = points[0]
            canvas.drawPoint(p.x * width, p.y * height, paint)
            return
        }
        val path = Path()
        val first = points[0]
        path.moveTo(first.x * width, first.y * height)
        if (points.size == 2) {
            val last = points[1]
            path.lineTo(last.x * width, last.y * height)
        } else {
            for (i in 1 until points.lastIndex) {
                val midX = (points[i].x + points[i + 1].x) / 2f * width
                val midY = (points[i].y + points[i + 1].y) / 2f * height
                path.quadTo(points[i].x * width, points[i].y * height, midX, midY)
            }
            val last = points.last()
            path.lineTo(last.x * width, last.y * height)
        }
        canvas.drawPath(path, paint)
    }
}
