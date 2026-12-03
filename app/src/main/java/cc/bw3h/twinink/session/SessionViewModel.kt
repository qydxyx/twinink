package cc.bw3h.twinink.session

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import cc.bw3h.twinink.TwininkApp
import cc.bw3h.twinink.data.protocol.Stroke
import cc.bw3h.twinink.data.protocol.Tool
import cc.bw3h.twinink.util.RelayUrls
import kotlinx.coroutines.flow.StateFlow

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

/** UI facade over the process-wide [RoomSession]. Does not close the socket on clear. */
class SessionViewModel(application: Application) : AndroidViewModel(application) {
    private val session = TwininkApp.from(application).session

    val state: StateFlow<SessionUiState> = session.state

    fun setRelayUrl(url: String) = session.setRelayUrl(url)
    fun useCloudRelay() = session.useCloudRelay()
    fun setJoinCode(code: String) = session.setJoinCode(code)
    fun regenerateCode() = session.regenerateCode()
    fun hostRoom() = session.hostRoom()
    fun joinRoom() = session.joinRoom()
    fun updateTool(tool: Tool) = session.updateTool(tool)
    fun updateColor(hex: String) = session.updateColor(hex)
    fun updateWidth(width: Float) = session.updateWidth(width)
    fun togglePalette() = session.togglePalette()
    fun requestClear() = session.requestClear()
    fun dismissClear() = session.dismissClear()
    fun requestLeave() = session.requestLeave()
    fun dismissLeave() = session.dismissLeave()
    fun confirmLeave() = session.confirmLeave()
    fun setDiptych(enabled: Boolean) = session.setDiptych(enabled)
    fun startStroke(x: Float, y: Float, pressure: Float?, eventTimeMs: Long) =
        session.startStroke(x, y, pressure, eventTimeMs)
    fun appendStroke(x: Float, y: Float, pressure: Float?, eventTimeMs: Long) =
        session.appendStroke(x, y, pressure, eventTimeMs)
    fun endStroke(eventTimeMs: Long) = session.endStroke(eventTimeMs)
    fun undo() = session.undo()
    fun redo() = session.redo()
    fun confirmClear() = session.confirmClear()
}
