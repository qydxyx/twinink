package cc.bw3h.twinink.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

object WallpaperLauncher {
    /** Opens the system live-wallpaper picker pointed at 双墨 when the OEM supports it. */
    fun openPicker(context: Context) {
        val component = ComponentName(context, TwininkWallpaperService::class.java)
        val targeted = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        val chooser = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
        val launch = when {
            targeted.resolveActivity(context.packageManager) != null -> targeted
            chooser.resolveActivity(context.packageManager) != null -> chooser
            else -> return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
    }
}
