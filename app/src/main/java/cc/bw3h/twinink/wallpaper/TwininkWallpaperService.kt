package cc.bw3h.twinink.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import cc.bw3h.twinink.data.snapshot.SnapshotStore
import cc.bw3h.twinink.data.snapshot.StrokeRenderer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * Live wallpaper that draws the same canvas snapshot used by the widget.
 * On typical Android devices the lock screen shows the current wallpaper,
 * so this is how the doodle can appear there — as a snapshot, not live ink.
 */
class TwininkWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = TwininkEngine()

    inner class TwininkEngine : Engine() {
        private val store = SnapshotStore(this@TwininkWallpaperService)
        private val handler = Handler(Looper.getMainLooper())
        private var snapshot: Bitmap? = null
        private var visible = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = StrokeRenderer.InkWarm
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = StrokeRenderer.Caption
            textAlign = Paint.Align.CENTER
        }
        private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = StrokeRenderer.Dim
            textAlign = Paint.Align.CENTER
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!visible) return
                drawFrame()
                handler.postDelayed(this, CLOCK_PERIOD_MS)
            }
        }

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                loadSnapshot()
                if (visible) drawFrame()
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            val filter = IntentFilter(SnapshotStore.ACTION_UPDATED)
            ContextCompat.registerReceiver(
                this@TwininkWallpaperService,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            loadSnapshot()
        }

        override fun onDestroy() {
            handler.removeCallbacks(tick)
            runCatching { this@TwininkWallpaperService.unregisterReceiver(receiver) }
            snapshot?.recycle()
            snapshot = null
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                loadSnapshot()
                drawFrame()
                handler.removeCallbacks(tick)
                handler.post(tick)
            } else {
                handler.removeCallbacks(tick)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            if (visible) drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(tick)
            super.onSurfaceDestroyed(holder)
        }

        private fun loadSnapshot() {
            val file = store.imageFile
            val decoded = if (file.isFile && file.length() > 0L) {
                runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            } else {
                null
            }
            snapshot?.recycle()
            snapshot = decoded
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            val canvas = holder.lockCanvas() ?: return
            try {
                val w = if (surfaceWidth > 0) surfaceWidth else canvas.width
                val h = if (surfaceHeight > 0) surfaceHeight else canvas.height
                canvas.drawColor(StrokeRenderer.Background)
                val image = snapshot
                if (image != null && !image.isRecycled) {
                    drawCover(canvas, image, w, h)
                } else {
                    StrokeRenderer.drawBackground(canvas, w, h, showDiptych = true)
                    hintPaint.textSize = h * 0.028f
                    canvas.drawText(
                        "打开双墨，加入房间后这里会显示画布快照",
                        w / 2f,
                        h * 0.62f,
                        hintPaint,
                    )
                }
                drawClock(canvas, w, h)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }

        private fun drawCover(canvas: Canvas, bitmap: Bitmap, width: Int, height: Int) {
            val bw = bitmap.width.coerceAtLeast(1)
            val bh = bitmap.height.coerceAtLeast(1)
            val scale = max(width.toFloat() / bw, height.toFloat() / bh)
            val dw = bw * scale
            val dh = bh * scale
            val left = (width - dw) / 2f
            val top = (height - dh) / 2f
            val src = Rect(0, 0, bw, bh)
            val dst = RectF(left, top, left + dw, top + dh)
            canvas.drawBitmap(bitmap, src, dst, null)
        }

        private fun drawClock(canvas: Canvas, width: Int, height: Int) {
            val now = LocalDateTime.now()
            timePaint.textSize = height * 0.11f
            datePaint.textSize = height * 0.028f
            val timeY = height * 0.22f
            canvas.drawText(now.format(TIME_FMT), width / 2f, timeY, timePaint)
            canvas.drawText(now.format(DATE_FMT), width / 2f, timeY + height * 0.05f, datePaint)
        }
    }

    companion object {
        private const val CLOCK_PERIOD_MS = 30_000L
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val DATE_FMT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)
    }
}
