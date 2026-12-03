package cc.bw3h.twinink.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import cc.bw3h.twinink.data.protocol.Point
import cc.bw3h.twinink.data.protocol.Stroke
import cc.bw3h.twinink.data.protocol.Tool

@Composable
fun DrawingSurface(
    strokes: List<Stroke>,
    onStart: (x: Float, y: Float, pressure: Float?, timeMs: Long) -> Unit,
    onMove: (x: Float, y: Float, pressure: Float?, timeMs: Long) -> Unit,
    onEnd: (timeMs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val start = down.position.normalized(size)
                onStart(start.x, start.y, down.pressure.normalizedPressure(), System.currentTimeMillis())
                drag(down.id) { change ->
                    change.consume()
                    val next = change.position.normalized(size)
                    onMove(next.x, next.y, change.pressure.normalizedPressure(), System.currentTimeMillis())
                }
                onEnd(System.currentTimeMillis())
            }
        },
    ) {
        if (strokes.isEmpty()) return@Canvas
        val minSide = size.minDimension.coerceAtLeast(1f)
        drawIntoCanvas { canvas ->
            val layerPaint = Paint()
            canvas.saveLayer(Rect(0f, 0f, size.width, size.height), layerPaint)
            strokes.forEach { stroke ->
                val strokePaint = Paint().apply {
                    isAntiAlias = true
                    style = PaintingStyle.Stroke
                    strokeCap = StrokeCap.Round
                    strokeJoin = StrokeJoin.Round
                    strokeWidth = (stroke.width * minSide).coerceAtLeast(1.5f)
                    color = stroke.color.toComposeColor()
                    if (stroke.tool == Tool.Eraser) {
                        blendMode = BlendMode.Clear
                        color = Color.Transparent
                    }
                }
                val mapped = stroke.points.map {
                    Offset(it.x * size.width, it.y * size.height)
                }
                when {
                    mapped.isEmpty() -> Unit
                    mapped.size == 1 -> {
                        val dot = Paint().apply {
                            isAntiAlias = true
                            style = PaintingStyle.Fill
                            color = strokePaint.color
                            if (stroke.tool == Tool.Eraser) {
                                blendMode = BlendMode.Clear
                                color = Color.Transparent
                            }
                        }
                        canvas.drawCircle(mapped.first(), strokePaint.strokeWidth / 2f, dot)
                    }
                    else -> canvas.drawPath(smoothPath(mapped), strokePaint)
                }
            }
            canvas.restore()
        }
    }
}

internal fun smoothPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return path
    for (i in 1 until points.size) {
        val previous = points[i - 1]
        val current = points[i]
        val mid = Offset((previous.x + current.x) / 2f, (previous.y + current.y) / 2f)
        path.quadraticBezierTo(previous.x, previous.y, mid.x, mid.y)
    }
    path.lineTo(points.last().x, points.last().y)
    return path
}

private fun Offset.normalized(size: IntSize): Point {
    val w = size.width.coerceAtLeast(1).toFloat()
    val h = size.height.coerceAtLeast(1).toFloat()
    return Point(
        x = x.div(w).coerceIn(0f, 1f),
        y = y.div(h).coerceIn(0f, 1f),
    )
}

private fun Float.normalizedPressure(): Float? {
    if (!isFinite()) return null
    return coerceIn(0f, 1f)
}

internal fun String.toComposeColor(): Color {
    val raw = trim().removePrefix("#")
    val argb = when (raw.length) {
        6 -> (0xFF000000L or raw.toLong(16)).toInt()
        8 -> raw.toLong(16).toInt()
        else -> 0xFFF2EDE6.toInt()
    }
    return Color(argb)
}
