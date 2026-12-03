package cc.bw3h.twinink.session

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import cc.bw3h.twinink.data.canvas.CanvasStore
import cc.bw3h.twinink.data.local.Prefs
import cc.bw3h.twinink.data.net.RelayClient
import cc.bw3h.twinink.data.net.SocketPhase
import cc.bw3h.twinink.data.protocol.Ack
import cc.bw3h.twinink.data.protocol.Clear
import cc.bw3h.twinink.data.protocol.Codec
import cc.bw3h.twinink.data.protocol.ErrorMessage
import cc.bw3h.twinink.data.protocol.PeerJoin
import cc.bw3h.twinink.data.protocol.PeerLeave
import cc.bw3h.twinink.data.protocol.Pong
import cc.bw3h.twinink.data.protocol.Point
import cc.bw3h.twinink.data.protocol.Redo
import cc.bw3h.twinink.data.protocol.SnapshotMessage
import cc.bw3h.twinink.data.protocol.Stroke
import cc.bw3h.twinink.data.protocol.StrokeBegin
import cc.bw3h.twinink.data.protocol.StrokeEnd
import cc.bw3h.twinink.data.protocol.StrokePoints
import cc.bw3h.twinink.data.protocol.Tool
import cc.bw3h.twinink.data.protocol.Undo
import cc.bw3h.twinink.data.protocol.UnknownMessage
import cc.bw3h.twinink.data.protocol.Welcome
import cc.bw3h.twinink.data.protocol.WireMessage
import cc.bw3h.twinink.data.session.SessionHold
import cc.bw3h.twinink.data.snapshot.SnapshotPublisher
import cc.bw3h.twinink.data.snapshot.SnapshotStore
import cc.bw3h.twinink.sync.TwininkSyncService
import cc.bw3h.twinink.util.RelayUrls
import cc.bw3h.twinink.util.RoomCodes
import cc.bw3h.twinink.util.newId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Process-wide room session. Lives on [cc.bw3h.twinink.TwininkApp] so leaving
 * the activity does not close the WebSocket while a room is still active.
 */
class RoomSession(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = Prefs(app)
    private val store = CanvasStore()
    private val snapshotStore = SnapshotStore(app)
    private val pendingPoints = mutableListOf<Point>()
    private var flushJob: Job? = null
    private var snapshotJob: Job? = null
    private var activeStrokeId: String? = null
    private var activeStartedAt: Long = 0L
    private val readyGate = CompletableDeferred<Unit>()

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    val isInRoom: Boolean get() = _state.value.dest == Dest.Canvas

    private val relay = RelayClient(
        onMessage = { handleMessage(it) },
        onPhase = { phase, reason -> handlePhase(phase, reason) },
    )

    init {
        scope.launch {
            val current = prefs.current()
            val hosted = current.lastRoomCode.takeIf { RoomCodes.isValid(it) } ?: RoomCodes.generate()
            _state.update {
                it.copy(
                    ready = true,
                    authorId = current.authorId,
                    relayUrl = RelayUrls.coercePreferred(current.relayUrl),
                    hostedCode = hosted,
                )
            }
            readyGate.complete(Unit)
        }
    }

    fun setRelayUrl(url: String) {
        _state.update { it.copy(relayUrl = url, formError = null) }
    }

    fun useCloudRelay() {
        _state.update { it.copy(relayUrl = RelayUrls.CLOUD_DEFAULT, formError = null) }
        scope.launch { prefs.setRelayUrl(RelayUrls.CLOUD_DEFAULT) }
    }

    fun setJoinCode(code: String) {
        val cleaned = code.uppercase().filter { it in RoomCodes.ALPHABET }.take(8)
        _state.update { it.copy(joinCode = cleaned, formError = null) }
    }

    fun regenerateCode() {
        val code = RoomCodes.generate()
        _state.update { it.copy(hostedCode = code, formError = null) }
    }

    fun hostRoom() {
        val code = _state.value.hostedCode
        enterRoom(code)
    }

    fun joinRoom() {
        val code = RoomCodes.normalize(_state.value.joinCode)
        if (!RoomCodes.isValid(code)) {
            _state.update { it.copy(formError = "请输入 4–8 位房间码（不含 I、L、O）") }
            return
        }
        enterRoom(code)
    }

    fun updateTool(tool: Tool) {
        _state.update { it.copy(tool = tool, paletteOpen = false) }
    }

    fun updateColor(hex: String) {
        _state.update { it.copy(colorHex = hex, tool = Tool.Pen, paletteOpen = false) }
    }

    fun updateWidth(width: Float) {
        _state.update { it.copy(width = width) }
    }

    fun togglePalette() {
        _state.update { it.copy(paletteOpen = !it.paletteOpen, confirmClear = false) }
    }

    fun requestClear() {
        _state.update { it.copy(confirmClear = true, paletteOpen = false) }
    }

    fun dismissClear() {
        _state.update { it.copy(confirmClear = false) }
    }

    fun requestLeave() {
        _state.update { it.copy(confirmLeave = store.visibleStrokes().isNotEmpty(), paletteOpen = false) }
        if (store.visibleStrokes().isEmpty()) leaveRoom()
    }

    fun dismissLeave() {
        _state.update { it.copy(confirmLeave = false) }
    }

    fun confirmLeave() {
        _state.update { it.copy(confirmLeave = false) }
        leaveRoom()
    }

    fun setDiptych(enabled: Boolean) {
        _state.update { it.copy(showDiptych = enabled) }
        scheduleSnapshot(immediate = true)
    }

    fun startStroke(x: Float, y: Float, pressure: Float?, eventTimeMs: Long) {
        val s = _state.value
        if (s.dest != Dest.Canvas) return
        finishOpenStroke()
        val startedAt = eventTimeMs
        val stroke = Stroke(
            strokeId = newId(),
            authorId = s.authorId,
            color = s.colorHex,
            width = s.width,
            tool = s.tool,
            startedAt = startedAt,
            endedAt = null,
            points = listOf(Point(x = x, y = y, p = pressure, t = 0)),
        )
        store.begin(stroke)
        activeStrokeId = stroke.strokeId
        activeStartedAt = startedAt
        pendingPoints.clear()
        relay.send(
            StrokeBegin(
                msgId = Codec.newMsgId(),
                ts = System.currentTimeMillis(),
                stroke = stroke,
            ),
        )
        publishCanvas(immediate = false)
    }

    fun appendStroke(x: Float, y: Float, pressure: Float?, eventTimeMs: Long) {
        val strokeId = activeStrokeId ?: return
        val t = (eventTimeMs - activeStartedAt).toInt().coerceAtLeast(0)
        val point = Point(x = x, y = y, p = pressure, t = t)
        store.append(strokeId, listOf(point))
        pendingPoints += point
        publishCanvas(immediate = false)
        if (flushJob == null) {
            flushJob = scope.launch {
                delay(FLUSH_MS)
                flushPending()
            }
        }
    }

    fun endStroke(eventTimeMs: Long) {
        val strokeId = activeStrokeId ?: return
        flushPending()
        store.end(strokeId, eventTimeMs)
        relay.send(
            StrokeEnd(
                msgId = Codec.newMsgId(),
                ts = System.currentTimeMillis(),
                strokeId = strokeId,
                authorId = _state.value.authorId,
                endedAt = eventTimeMs,
            ),
        )
        activeStrokeId = null
        publishCanvas(immediate = true)
    }

    fun undo() {
        val authorId = _state.value.authorId
        val undone = store.undo(authorId) ?: return
        relay.send(
            Undo(
                msgId = Codec.newMsgId(),
                ts = System.currentTimeMillis(),
                authorId = authorId,
                strokeId = undone.strokeId,
            ),
        )
        publishCanvas(immediate = true)
    }

    fun redo() {
        val authorId = _state.value.authorId
        val restored = store.redo(authorId) ?: return
        relay.send(
            Redo(
                msgId = Codec.newMsgId(),
                ts = System.currentTimeMillis(),
                authorId = authorId,
                strokeId = restored.strokeId,
            ),
        )
        publishCanvas(immediate = true)
    }

    fun confirmClear() {
        store.clear()
        activeStrokeId = null
        pendingPoints.clear()
        relay.send(
            Clear(
                msgId = Codec.newMsgId(),
                ts = System.currentTimeMillis(),
                authorId = _state.value.authorId,
            ),
        )
        _state.update { it.copy(confirmClear = false) }
        publishCanvas(immediate = true)
    }

    /**
     * Reconnect after the foreground service is restarted with a saved hold.
     * Returns true if a room session is (or was already) active.
     */
    suspend fun resumeIfHeld(): Boolean {
        readyGate.await()
        if (_state.value.dest == Dest.Canvas) return true
        val hold = SessionHold.read(app) ?: return false
        if (hold.relayUrl.isNotBlank()) {
            _state.update { it.copy(relayUrl = RelayUrls.coercePreferred(hold.relayUrl)) }
        }
        enterRoom(hold.roomCode)
        return _state.value.dest == Dest.Canvas
    }

    fun leaveRoom() {
        if (_state.value.dest != Dest.Canvas) {
            SessionHold.clear(app)
            stopSyncService()
            return
        }
        finishOpenStroke()
        persistSnapshotNow(inSession = false)
        relay.close()
        store.clear()
        SessionHold.clear(app)
        _state.update {
            it.copy(
                dest = Dest.Pairing,
                status = ConnStatus.Disconnected,
                statusDetail = null,
                peerCount = 0,
                roomCode = "",
                strokes = emptyList(),
                canUndo = false,
                canRedo = false,
                confirmLeave = false,
                confirmClear = false,
                paletteOpen = false,
            )
        }
        stopSyncService()
    }

    private fun enterRoom(code: String) {
        val url = _state.value.relayUrl.trim()
        if (url.isBlank()) {
            _state.update { it.copy(formError = "请填写中继地址") }
            return
        }
        val authorId = _state.value.authorId
        if (authorId.isBlank()) {
            _state.update { it.copy(formError = "还在准备设备标识，请稍后再试") }
            return
        }
        val normalized = RoomCodes.normalize(code)
        if (!RoomCodes.isValid(normalized)) {
            _state.update { it.copy(formError = "房间码无效") }
            return
        }
        store.clear()
        activeStrokeId = null
        pendingPoints.clear()
        _state.update {
            it.copy(
                dest = Dest.Canvas,
                roomCode = normalized,
                formError = null,
                status = ConnStatus.Connecting,
                statusDetail = null,
                peerCount = 0,
                confirmClear = false,
                confirmLeave = false,
                paletteOpen = false,
            )
        }
        publishCanvas(immediate = true)
        SessionHold.write(app, SessionHold(roomCode = normalized, relayUrl = url))
        startSyncService()
        scope.launch {
            prefs.setRelayUrl(url)
            prefs.setLastRoomCode(normalized)
        }
        val socketUrl = RelayUrls.buildSocketUrl(url, normalized)
        relay.connect(
            url = socketUrl,
            authorId = authorId,
            roomCode = normalized,
            clientLabel = "${Build.MANUFACTURER} ${Build.MODEL}",
        )
    }

    private fun finishOpenStroke() {
        if (activeStrokeId != null) {
            endStroke(System.currentTimeMillis())
        }
    }

    private fun flushPending() {
        flushJob = null
        val strokeId = activeStrokeId ?: return
        if (pendingPoints.isEmpty()) return
        val batch = pendingPoints.toList()
        pendingPoints.clear()
        relay.send(
            StrokePoints(
                msgId = Codec.newMsgId(),
                ts = System.currentTimeMillis(),
                strokeId = strokeId,
                authorId = _state.value.authorId,
                points = batch,
            ),
        )
    }

    private fun handlePhase(phase: SocketPhase, reason: String?) {
        if (_state.value.dest != Dest.Canvas) return
        when (phase) {
            SocketPhase.Idle, SocketPhase.Closed ->
                _state.update { it.copy(status = ConnStatus.Disconnected, statusDetail = reason) }
            SocketPhase.Connecting ->
                _state.update { it.copy(status = ConnStatus.Connecting, statusDetail = null) }
            SocketPhase.Open ->
                _state.update { it.copy(statusDetail = null) }
            SocketPhase.Reconnecting ->
                _state.update {
                    it.copy(
                        status = ConnStatus.Reconnecting,
                        statusDetail = "无法连接到中继，正在重试…",
                    )
                }
        }
    }

    private fun handleMessage(message: WireMessage) {
        if (_state.value.dest != Dest.Canvas) return
        when (message) {
            is Welcome -> {
                store.mergeSnapshot(message.snapshot)
                val count = message.peerCount
                _state.update {
                    it.copy(
                        status = if (count >= 2) ConnStatus.Paired else ConnStatus.Alone,
                        peerCount = count,
                        statusDetail = null,
                    )
                }
                publishCanvas(immediate = true)
            }
            is SnapshotMessage -> {
                store.mergeSnapshot(message.snapshot)
                publishCanvas(immediate = true)
            }
            is PeerJoin -> {
                _state.update {
                    it.copy(
                        peerCount = message.peerCount,
                        status = if (message.peerCount >= 2) ConnStatus.Paired else ConnStatus.Alone,
                    )
                }
            }
            is PeerLeave -> {
                _state.update {
                    it.copy(
                        peerCount = message.peerCount,
                        status = if (message.peerCount >= 2) ConnStatus.Paired else ConnStatus.Alone,
                    )
                }
            }
            is StrokeBegin -> {
                if (message.stroke.authorId == _state.value.authorId) return
                store.begin(message.stroke)
                publishCanvas(immediate = false)
            }
            is StrokePoints -> {
                if (message.authorId == _state.value.authorId) return
                store.append(message.strokeId, message.points)
                publishCanvas(immediate = false)
            }
            is StrokeEnd -> {
                if (message.authorId == _state.value.authorId) return
                store.end(message.strokeId, message.endedAt ?: System.currentTimeMillis())
                publishCanvas(immediate = true)
            }
            is Undo -> {
                if (message.authorId == _state.value.authorId) return
                store.undo(message.authorId, message.strokeId)
                publishCanvas(immediate = true)
            }
            is Redo -> {
                if (message.authorId == _state.value.authorId) return
                store.redo(message.authorId, message.strokeId, message.stroke)
                publishCanvas(immediate = true)
            }
            is Clear -> {
                if (message.authorId == _state.value.authorId) return
                store.clear()
                activeStrokeId = null
                pendingPoints.clear()
                publishCanvas(immediate = true)
            }
            is ErrorMessage -> {
                val text = when (message.code) {
                    "room_full" -> "房间已有两人，请换一个房间码"
                    "bad_code" -> "房间码无效"
                    "invalid_hello" -> "加入房间失败，请重试"
                    "unknown_stroke" -> "同步出错，请退出房间再加入"
                    else -> message.message?.takeIf { it.isNotBlank() } ?: "连接出错（${message.code}）"
                }
                _state.update { it.copy(status = ConnStatus.Error, statusDetail = text) }
            }
            is Ack, is Pong, is UnknownMessage -> Unit
            else -> Unit
        }
    }

    private fun publishCanvas(immediate: Boolean) {
        val authorId = _state.value.authorId
        _state.update {
            it.copy(
                strokes = store.visibleStrokes(),
                canUndo = store.canUndo(authorId),
                canRedo = store.canRedo(authorId),
            )
        }
        scheduleSnapshot(immediate)
    }

    private fun scheduleSnapshot(immediate: Boolean) {
        snapshotJob?.cancel()
        val strokes = store.visibleStrokes()
        val s = _state.value
        snapshotJob = scope.launch(Dispatchers.Default) {
            if (!immediate) delay(SNAPSHOT_DEBOUNCE_MS)
            snapshotStore.write(
                strokes = strokes,
                roomCode = s.roomCode,
                inSession = s.dest == Dest.Canvas,
                showDiptych = s.showDiptych,
            )
            SnapshotPublisher.notifySurfaces(app)
        }
    }

    private fun persistSnapshotNow(inSession: Boolean) {
        snapshotJob?.cancel()
        val strokes = store.visibleStrokes()
        val s = _state.value
        snapshotStore.write(
            strokes = strokes,
            roomCode = s.roomCode,
            inSession = inSession,
            showDiptych = s.showDiptych,
        )
        SnapshotPublisher.notifySurfaces(app)
    }

    private fun startSyncService() {
        val intent = Intent(app, TwininkSyncService::class.java)
        ContextCompat.startForegroundService(app, intent)
    }

    private fun stopSyncService() {
        app.stopService(Intent(app, TwininkSyncService::class.java))
    }

    companion object {
        private const val FLUSH_MS = 24L
        private const val SNAPSHOT_DEBOUNCE_MS = 400L
    }
}
