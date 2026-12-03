package cc.bw3h.twinink.data.snapshot

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import cc.bw3h.twinink.data.protocol.Stroke
import java.io.File
import java.io.FileOutputStream

/**
 * Persists a render of the shared canvas so the home-screen widget and live
 * wallpaper can show it after the activity is gone. The last image remains
 * on disk until the next session overwrites it.
 */
class SnapshotStore(context: Context) {
    private val app = context.applicationContext
    private val dir: File = File(app.filesDir, DIR).apply { mkdirs() }

    val imageFile: File
        get() {
            val webp = File(dir, IMAGE_WEBP)
            val jpg = File(dir, IMAGE_JPEG)
            return when {
                webp.isFile && webp.length() > 0L -> webp
                jpg.isFile && jpg.length() > 0L -> jpg
                useWebp() -> webp
                else -> jpg
            }
        }
    val metaFile: File get() = File(dir, META_NAME)

    fun hasImage(): Boolean = imageFile.isFile && imageFile.length() > 0L

    fun readMeta(): SnapshotMeta? {
        val file = metaFile
        if (!file.isFile) return null
        return runCatching { SnapshotMeta.fromJson(file.readText()) }.getOrNull()
    }

    /**
     * Writes a JPEG/WebP of [strokes] plus a small JSON sidecar. Returns the
     * image file, or null if encoding failed.
     */
    fun write(
        strokes: List<Stroke>,
        roomCode: String,
        inSession: Boolean,
        showDiptych: Boolean,
        width: Int = defaultWidth(),
        height: Int = defaultHeight(),
    ): File? {
        dir.mkdirs()
        val bitmap = StrokeRenderer.render(strokes, width, height, showDiptych)
        val tmpImage = File(dir, "canvas.tmp")
        val useWebp = useWebp()
        val format = if (useWebp) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.JPEG
        }
        val dest = File(dir, if (useWebp) IMAGE_WEBP else IMAGE_JPEG)
        val ok = FileOutputStream(tmpImage).use { out ->
            bitmap.compress(format, QUALITY, out)
        }
        bitmap.recycle()
        if (!ok) {
            tmpImage.delete()
            return null
        }
        if (dest.exists()) dest.delete()
        if (!tmpImage.renameTo(dest)) {
            tmpImage.copyTo(dest, overwrite = true)
            tmpImage.delete()
        }
        File(dir, if (useWebp) IMAGE_JPEG else IMAGE_WEBP).delete()
        val meta = SnapshotMeta(
            roomCode = roomCode,
            updatedAt = System.currentTimeMillis(),
            strokeCount = strokes.size,
            inSession = inSession,
        )
        val tmpMeta = File(dir, "$META_NAME.tmp")
        tmpMeta.writeText(meta.toJson())
        val metaDest = metaFile
        if (metaDest.exists()) metaDest.delete()
        if (!tmpMeta.renameTo(metaDest)) {
            tmpMeta.copyTo(metaDest, overwrite = true)
            tmpMeta.delete()
        }
        return dest
    }

    private fun defaultWidth(): Int {
        val metrics = app.resources.displayMetrics
        return (metrics.widthPixels).coerceIn(480, MAX_EDGE)
    }

    private fun defaultHeight(): Int {
        val metrics = app.resources.displayMetrics
        val w = defaultWidth()
        val ratio = metrics.heightPixels.toFloat() / metrics.widthPixels.coerceAtLeast(1).toFloat()
        return (w * ratio).toInt().coerceIn(640, MAX_EDGE * 2)
    }

    companion object {
        const val DIR = "snapshot"
        const val IMAGE_WEBP = "canvas.webp"
        const val IMAGE_JPEG = "canvas.jpg"
        const val META_NAME = "snapshot-meta.json"
        const val ACTION_UPDATED = "cc.bw3h.twinink.SNAPSHOT_UPDATED"
        const val QUALITY = 85
        const val MAX_EDGE = 1080

        private fun useWebp(): Boolean = Build.VERSION.SDK_INT >= 30
    }
}
