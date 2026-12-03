package cc.bw3h.twinink.data.snapshot

import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import cc.bw3h.twinink.widget.TwininkWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * After a snapshot file is rewritten, asks the widget and wallpaper to redraw.
 * The OS may still throttle how often those surfaces actually refresh.
 */
object SnapshotPublisher {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun notifySurfaces(context: Context) {
        val app = context.applicationContext
        app.sendBroadcast(
            Intent(SnapshotStore.ACTION_UPDATED).setPackage(app.packageName),
        )
        scope.launch {
            runCatching {
                val manager = GlanceAppWidgetManager(app)
                val widget = TwininkWidget()
                manager.getGlanceIds(TwininkWidget::class.java).forEach { id ->
                    widget.update(app, id)
                }
            }
        }
    }
}
