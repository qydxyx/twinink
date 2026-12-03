package cc.bw3h.twinink.data.protocol

import kotlinx.serialization.Serializable

const val PROTOCOL_VERSION = 1

enum class Tool {
    Pen,
    Eraser,
    ;

    fun wire(): String = if (this == Eraser) "eraser" else "pen"

    companion object {
        fun fromWire(value: String?): Tool =
            if (value.equals("eraser", ignoreCase = true)) Eraser else Pen
    }
}

/**
 * A single sample on a stroke.
 *
 * [x] and [y] are normalized to the canvas, in `0f..1f`.
 * [p] is optional stylus pressure (`0f..1f`).
 * [t] is milliseconds after [Stroke.startedAt].
 */
@Serializable
data class Point(
    val x: Float,
    val y: Float,
    val p: Float? = null,
    val t: Int? = null,
)

@Serializable
data class Stroke(
    val strokeId: String,
    val authorId: String,
    val color: String,
    val width: Float,
    val tool: Tool,
    val startedAt: Long,
    val endedAt: Long? = null,
    val points: List<Point> = emptyList(),
) {
    val inProgress: Boolean get() = endedAt == null

    fun withPoints(extra: List<Point>): Stroke = copy(points = points + extra)

    fun ended(at: Long): Stroke = copy(endedAt = at)
}

@Serializable
data class Snapshot(
    val strokes: List<Stroke> = emptyList(),
    val undone: List<Stroke> = emptyList(),
)

sealed interface WireMessage {
    val v: Int
    val type: String
    val msgId: String
    val ts: Long?
}

data class Hello(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    val roomCode: String,
    val clientLabel: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "hello",
) : WireMessage

data class Welcome(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    val roomCode: String,
    val peerCount: Int,
    val peerIds: List<String> = emptyList(),
    val snapshot: Snapshot = Snapshot(),
    val ackOf: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "welcome",
) : WireMessage

data class PeerJoin(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    val peerCount: Int,
    val peerIds: List<String> = emptyList(),
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "peer_join",
) : WireMessage

data class PeerLeave(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    val peerCount: Int,
    val peerIds: List<String> = emptyList(),
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "peer_leave",
) : WireMessage

data class StrokeBegin(
    override val msgId: String,
    override val ts: Long? = null,
    val stroke: Stroke,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "stroke_begin",
) : WireMessage

data class StrokePoints(
    override val msgId: String,
    override val ts: Long? = null,
    val strokeId: String,
    val authorId: String? = null,
    val points: List<Point> = emptyList(),
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "stroke_points",
) : WireMessage

data class StrokeEnd(
    override val msgId: String,
    override val ts: Long? = null,
    val strokeId: String,
    val authorId: String? = null,
    val endedAt: Long? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "stroke_end",
) : WireMessage

data class Undo(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    val strokeId: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "undo",
) : WireMessage

data class Redo(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    val strokeId: String? = null,
    val stroke: Stroke? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "redo",
) : WireMessage

data class Clear(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "clear",
) : WireMessage

data class SnapshotMessage(
    override val msgId: String,
    override val ts: Long? = null,
    val snapshot: Snapshot = Snapshot(),
    val ackOf: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "snapshot",
) : WireMessage

data class Resync(
    override val msgId: String,
    override val ts: Long? = null,
    val authorId: String,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "resync",
) : WireMessage

data class Ack(
    override val msgId: String,
    override val ts: Long? = null,
    val ackOf: String? = null,
    val ofType: String? = null,
    val strokeId: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "ack",
) : WireMessage

data class ErrorMessage(
    override val msgId: String,
    override val ts: Long? = null,
    val code: String,
    val message: String? = null,
    val ackOf: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "error",
) : WireMessage

data class Ping(
    override val msgId: String,
    override val ts: Long? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "ping",
) : WireMessage

data class Pong(
    override val msgId: String,
    override val ts: Long? = null,
    val ackOf: String? = null,
    override val v: Int = PROTOCOL_VERSION,
    override val type: String = "pong",
) : WireMessage

data class UnknownMessage(
    override val msgId: String,
    override val ts: Long? = null,
    override val type: String,
    override val v: Int = PROTOCOL_VERSION,
) : WireMessage
