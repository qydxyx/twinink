package cc.bw3h.twinink.session

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import cc.bw3h.twinink.util.RelayUrls
import cc.bw3h.twinink.util.RoomCodes
import cc.bw3h.twinink.util.newId
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Dest { Pairing, Canvas }

enum class ConnStatus { Disconnected, Connecting, Alone, Paired, Reconnecting, Error }

data class PaletteColor(val hex: String, val label: String)

object InkPalette {
    val colors = listOf(
        PaletteColor("#FFF2EDE6", "宣纸白"),
        PaletteColor("#FFFFE066", "藤黄"),
        PaletteColor("#FFE85D4C", "朱砂"),
        PaletteColor("#FFF4A261", "赭石"),
        PaletteColor("#FF2A9D8F", "石青"),
        PaletteColor("#FF4C9BE8", "花青"),
        PaletteColor("#FF7B6CF6", "紫"),
        PaletteColor("#FFE85DA8", "胭脂"),
        PaletteColor("#FF111111", "墨黑"),
    )
    val default = colors.first()
    val widths = listOf(0.006f, 0.012f, 0.022f)
}

data class SessionUiState(
    val dest: Dest = Dest.Pairing,
    val ready: Boolean = false,
    val authorId: String = "",
    val relayUrl: String = RelayUrls.DEFAULT,
    val hostedCode: String = "",
    val joinCode: String = "",
    val formError: String? = null,
    val roomCode: String = "",
    val status: ConnStatus = ConnStatus.Disconnected,
    val statusDetail: String? = null,
    val peerCount: Int = 0,
    val strokes: List<Stroke> = emptyList(),
    val tool: Tool = Tool.Pen,
    val colorHex: String = InkPalette.default.hex,
    val width: Float = InkPalette.widths[1],
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val paletteOpen: Boolean = false,
    val confirmClear: Boolean = false,
    val confirmLeave: Boolean = false,
    val showDiptych: Boolean = true,
)

class SessionViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = Prefs(application)
    private val store = CanvasStore()
    private val pendingPoints = mutableListOf<Point>()
    private var flushJob: Job? = null
    private var activeStrokeId: String? = null
    private var activeStartedAt: Long = 0L

    private val _state = MutableStateFlow(SessionUiState())
    val state: StateFlow<SessionUiState> = _state.asStateFlow()

    private val relay = RelayClient(
        onMessage = { handleMessage(it) },
        onPhase = { phase, reason -> handlePhase(phase, reason) },
    )

    init {
        viewModelScope.launch {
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
        }
    }

    fun setRelayUrl(url: String) {
        _state.update { it.copy(relayUrl = url, formError = null) }
    }

    fun useCloudRelay() {
        _state.update { it.copy(relayUrl = RelayUrls.CLOUD_DEFAULT, formError = null) }
        viewModelScope.launch { prefs.setRelayUrl(RelayUrls.CLOUD_DEFAULT) }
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
        publishCanvas()
    }

    fun appendStroke(x: Float, y: Float, pressure: Float?, eventTimeMs: Long) {
        val strokeId = activeStrokeId ?: return
        val t = (eventTimeMs - activeStartedAt).toInt().coerceAtLeast(0)
        val point = Point(x = x, y = y, p = pressure, t = t)
        store.append(strokeId, listOf(point))
        pendingPoints += point
        publishCanvas()
        if (flushJob == null) {
            flushJob = viewModelScope.launch {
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
        publishCanvas()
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
        publishCanvas()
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
                // The peer applies redo from its own undone stack; stroke is included
                // so a late subscriber can still restore it.
            ),
        )
        // Include the stroke body by sending a fresh begin+end? The protocol redo
        // already carries an optional stroke on the broadcast from the server.
        // Local redo only needs the id; the server looks up the undone stroke.
        publishCanvas()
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
        publishCanvas()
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
        publishCanvas()
        viewModelScope.launch {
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

    private fun leaveRoom() {
        finishOpenStroke()
        relay.close()
        store.clear()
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
                // Welcome / peer events set Alone or Paired once the room is known.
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
                publishCanvas()
            }
            is SnapshotMessage -> {
                store.mergeSnapshot(message.snapshot)
                publishCanvas()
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
                publishCanvas()
            }
            is StrokePoints -> {
                if (message.authorId == _state.value.authorId) return
                store.append(message.strokeId, message.points)
                publishCanvas()
            }
            is StrokeEnd -> {
                if (message.authorId == _state.value.authorId) return
                store.end(message.strokeId, message.endedAt ?: System.currentTimeMillis())
                publishCanvas()
            }
            is Undo -> {
                if (message.authorId == _state.value.authorId) return
                store.undo(message.authorId, message.strokeId)
                publishCanvas()
            }
            is Redo -> {
                if (message.authorId == _state.value.authorId) return
                store.redo(message.authorId, message.strokeId, message.stroke)
                publishCanvas()
            }
            is Clear -> {
                if (message.authorId == _state.value.authorId) return
                store.clear()
                activeStrokeId = null
                pendingPoints.clear()
                publishCanvas()
            }
            is ErrorMessage -> {
                val status = if (message.code == "room_full") ConnStatus.Error else ConnStatus.Error
                val text = when (message.code) {
                    "room_full" -> "房间已有两人，请换一个房间码"
                    "bad_code" -> "房间码无效"
                    "invalid_hello" -> "加入房间失败，请重试"
                    "unknown_stroke" -> "同步出错，请退出房间再加入"
                    else -> message.message?.takeIf { it.isNotBlank() } ?: "连接出错（${message.code}）"
                }
                _state.update { it.copy(status = status, statusDetail = text) }
            }
            is Ack, is Pong, is UnknownMessage -> Unit
            else -> Unit
        }
    }

    private fun publishCanvas() {
        val authorId = _state.value.authorId
        _state.update {
            it.copy(
                strokes = store.visibleStrokes(),
                canUndo = store.canUndo(authorId),
                canRedo = store.canRedo(authorId),
            )
        }
    }

    override fun onCleared() {
        relay.close()
        super.onCleared()
    }

    companion object {
        private const val FLUSH_MS = 24L
    }
}
