package cc.bw3h.twinink.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import cc.bw3h.twinink.MainActivity
import cc.bw3h.twinink.R
import cc.bw3h.twinink.TwininkApp
import cc.bw3h.twinink.session.ConnStatus
import cc.bw3h.twinink.session.Dest
import cc.bw3h.twinink.session.SessionUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * User-visible foreground service that keeps the room WebSocket alive while
 * the activity is in the background, so canvas snapshots can refresh.
 */
class TwininkSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var leaving = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_LEAVE) {
            leaving = true
            TwininkApp.from(this).session.leaveRoom()
            stopSync()
            return START_NOT_STICKY
        }
        val session = TwininkApp.from(this).session
        startAsForeground(session.state.value)
        collectJob?.cancel()
        collectJob = scope.launch {
            var inRoom = session.isInRoom
            if (!inRoom) {
                inRoom = session.resumeIfHeld()
            }
            if (!inRoom) {
                stopSync()
                return@launch
            }
            session.state.collect { state ->
                if (state.dest != Dest.Canvas) {
                    stopSync()
                } else {
                    startAsForeground(state)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        collectJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun startAsForeground(state: SessionUiState) {
        val notification = buildNotification(state)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun stopSync() {
        collectJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(state: SessionUiState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            action = "cc.bw3h.twinink.OPEN_FROM_NOTIFICATION"
        }
        val openPending = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val leaveIntent = Intent(this, TwininkSyncService::class.java).apply {
            action = ACTION_LEAVE
        }
        val leavePending = PendingIntent.getService(
            this,
            2,
            leaveIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val (title, text) = copyFor(state)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_twinink)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.sync_leave), leavePending)
            .build()
    }

    private fun copyFor(state: SessionUiState): Pair<String, String> {
        val title = getString(R.string.sync_notification_title)
        val text = when {
            state.dest != Dest.Canvas -> getString(R.string.sync_notification_idle)
            state.status == ConnStatus.Paired ->
                getString(R.string.sync_notification_paired, state.roomCode)
            state.status == ConnStatus.Reconnecting ->
                getString(R.string.sync_notification_retry, state.roomCode)
            state.status == ConnStatus.Error ->
                state.statusDetail ?: getString(R.string.sync_notification_error, state.roomCode)
            else -> getString(R.string.sync_notification_alone, state.roomCode)
        }
        return title to text
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.sync_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.sync_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_LEAVE = "cc.bw3h.twinink.action.LEAVE_ROOM"
        const val CHANNEL_ID = "canvas_sync"
        const val NOTIFICATION_ID = 31
    }
}
