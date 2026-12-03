package cc.bw3h.twinink.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cc.bw3h.twinink.MainActivity
import cc.bw3h.twinink.data.snapshot.SnapshotMeta
import cc.bw3h.twinink.data.snapshot.SnapshotStore
import cc.bw3h.twinink.data.snapshot.StrokeRenderer

/**
 * Home-screen widget that shows a snapshot of the shared canvas.
 * Tapping opens the app; drawing happens only inside the app.
 */
class TwininkWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = SnapshotStore(context)
        val meta = store.readMeta()
        val bitmap = if (store.hasImage()) {
            runCatching { BitmapFactory.decodeFile(store.imageFile.absolutePath) }.getOrNull()
        } else {
            null
        }
        provideContent {
            GlanceTheme {
                WidgetContent(context = context, bitmap = bitmap, meta = meta)
            }
        }
    }
}

@Composable
private fun WidgetContent(context: Context, bitmap: Bitmap?, meta: SnapshotMeta?) {
    val open = actionStartActivity(MainActivity.openIntent(context, fromWidget = true))
    val caption = widgetCaption(meta, hasImage = bitmap != null)
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(16.dp)
            .background(ColorProvider(Color(StrokeRenderer.Background)))
            .clickable(open),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = "双墨画布快照",
                modifier = GlanceModifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(ColorProvider(Color(0xCC07080C)))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = caption,
                style = TextStyle(
                    color = ColorProvider(Color(StrokeRenderer.Caption)),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

private fun widgetCaption(meta: SnapshotMeta?, hasImage: Boolean): String {
    val code = meta?.roomCode.orEmpty()
    return when {
        !hasImage -> "打开双墨，创建或加入房间后，这里会显示画布快照"
        meta?.inSession == true && code.isNotBlank() -> "房间 $code · 快照（非实时落笔）"
        code.isNotBlank() -> "上次快照 · 房间 $code"
        else -> "上次快照 · 点此打开应用继续画"
    }
}

class TwininkWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TwininkWidget()
}
