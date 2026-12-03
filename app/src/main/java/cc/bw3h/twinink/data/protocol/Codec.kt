package cc.bw3h.twinink.data.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID

val ProtocolJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

object Codec {
    fun newMsgId(): String = UUID.randomUUID().toString()

    fun encode(message: WireMessage): String {
        val obj = buildJsonObject {
            put("v", message.v)
            put("type", message.type)
            put("msgId", message.msgId)
            message.ts?.let { put("ts", it) }
            when (message) {
                is Hello -> {
                    put("authorId", message.authorId)
                    put("roomCode", message.roomCode)
                    message.clientLabel?.let { put("clientLabel", it) }
                }
                is StrokeBegin -> put("stroke", strokeElement(message.stroke))
                is StrokePoints -> {
                    put("strokeId", message.strokeId)
                    message.authorId?.let { put("authorId", it) }
                    put("points", pointsElement(message.points))
                }
                is StrokeEnd -> {
                    put("strokeId", message.strokeId)
                    message.authorId?.let { put("authorId", it) }
                    message.endedAt?.let { put("endedAt", it) }
                }
                is Undo -> {
                    put("authorId", message.authorId)
                    message.strokeId?.let { put("strokeId", it) }
                }
                is Redo -> {
                    put("authorId", message.authorId)
                    message.strokeId?.let { put("strokeId", it) }
                }
                is Clear -> {
                    message.authorId?.let { put("authorId", it) }
                }
                is Resync -> put("authorId", message.authorId)
                is Ping -> Unit
                is Pong, is Welcome, is PeerJoin, is PeerLeave,
                is SnapshotMessage, is Ack, is ErrorMessage, is UnknownMessage,
                -> Unit
            }
        }
        return ProtocolJson.encodeToString(JsonObject.serializer(), obj)
    }

    fun decode(text: String): WireMessage {
        val root = ProtocolJson.parseToJsonElement(text).jsonObject
        val type = root.str("type") ?: "unknown"
        val msgId = root.str("msgId") ?: newMsgId()
        val ts = root.long("ts")
        val v = root.int("v") ?: PROTOCOL_VERSION
        return when (type) {
            "welcome" -> Welcome(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
                roomCode = root.str("roomCode").orEmpty(),
                peerCount = root.int("peerCount") ?: 0,
                peerIds = root.stringList("peerIds"),
                snapshot = root.obj("snapshot")?.let(::snapshotFrom) ?: Snapshot(),
                ackOf = root.str("ackOf"),
            )
            "peer_join" -> PeerJoin(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
                peerCount = root.int("peerCount") ?: 0,
                peerIds = root.stringList("peerIds"),
            )
            "peer_leave" -> PeerLeave(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
                peerCount = root.int("peerCount") ?: 0,
                peerIds = root.stringList("peerIds"),
            )
            "stroke_begin" -> StrokeBegin(
                msgId = msgId,
                ts = ts,
                v = v,
                stroke = strokeFrom(root.obj("stroke") ?: JsonObject(emptyMap())),
            )
            "stroke_points" -> StrokePoints(
                msgId = msgId,
                ts = ts,
                v = v,
                strokeId = root.str("strokeId").orEmpty(),
                authorId = root.str("authorId"),
                points = root.arr("points")?.let(::pointsFrom) ?: emptyList(),
            )
            "stroke_end" -> StrokeEnd(
                msgId = msgId,
                ts = ts,
                v = v,
                strokeId = root.str("strokeId").orEmpty(),
                authorId = root.str("authorId"),
                endedAt = root.long("endedAt"),
            )
            "undo" -> Undo(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
                strokeId = root.str("strokeId"),
            )
            "redo" -> Redo(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
                strokeId = root.str("strokeId"),
                stroke = root.obj("stroke")?.let(::strokeFrom),
            )
            "clear" -> Clear(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId"),
            )
            "snapshot" -> SnapshotMessage(
                msgId = msgId,
                ts = ts,
                v = v,
                snapshot = root.obj("snapshot")?.let(::snapshotFrom) ?: Snapshot(),
                ackOf = root.str("ackOf"),
            )
            "ack" -> Ack(
                msgId = msgId,
                ts = ts,
                v = v,
                ackOf = root.str("ackOf"),
                ofType = root.str("ofType"),
                strokeId = root.str("strokeId"),
            )
            "error" -> ErrorMessage(
                msgId = msgId,
                ts = ts,
                v = v,
                code = root.str("code") ?: "error",
                message = root.str("message"),
                ackOf = root.str("ackOf"),
            )
            "ping" -> Ping(msgId = msgId, ts = ts, v = v)
            "pong" -> Pong(msgId = msgId, ts = ts, v = v, ackOf = root.str("ackOf"))
            "hello" -> Hello(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
                roomCode = root.str("roomCode").orEmpty(),
                clientLabel = root.str("clientLabel"),
            )
            "resync" -> Resync(
                msgId = msgId,
                ts = ts,
                v = v,
                authorId = root.str("authorId").orEmpty(),
            )
            else -> UnknownMessage(msgId = msgId, ts = ts, v = v, type = type)
        }
    }

    private fun strokeElement(stroke: Stroke): JsonObject = buildJsonObject {
        put("strokeId", stroke.strokeId)
        put("authorId", stroke.authorId)
        put("color", stroke.color)
        put("width", stroke.width.toDouble())
        put("tool", stroke.tool.wire())
        put("startedAt", stroke.startedAt)
        stroke.endedAt?.let { put("endedAt", it) }
        put("points", pointsElement(stroke.points))
    }

    private fun pointsElement(points: List<Point>): JsonArray = JsonArray(
        points.map { point ->
            buildJsonObject {
                put("x", point.x.toDouble())
                put("y", point.y.toDouble())
                point.p?.let { put("p", it.toDouble()) }
                point.t?.let { put("t", it) }
            }
        },
    )

    private fun snapshotFrom(obj: JsonObject): Snapshot = Snapshot(
        strokes = obj.arr("strokes")?.mapNotNull { it as? JsonObject }?.map(::strokeFrom) ?: emptyList(),
        undone = obj.arr("undone")?.mapNotNull { it as? JsonObject }?.map(::strokeFrom) ?: emptyList(),
    )

    private fun strokeFrom(obj: JsonObject): Stroke = Stroke(
        strokeId = obj.str("strokeId") ?: newMsgId(),
        authorId = obj.str("authorId").orEmpty(),
        color = obj.str("color") ?: "#FFF2EDE6",
        width = obj.float("width") ?: 0.012f,
        tool = Tool.fromWire(obj.str("tool")),
        startedAt = obj.long("startedAt") ?: 0L,
        endedAt = obj.long("endedAt"),
        points = obj.arr("points")?.let(::pointsFrom) ?: emptyList(),
    )

    private fun pointsFrom(arr: JsonArray): List<Point> = arr.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val x = obj.float("x") ?: return@mapNotNull null
        val y = obj.float("y") ?: return@mapNotNull null
        Point(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f), p = obj.float("p"), t = obj.int("t"))
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.intOrNull ?: p.longOrNull?.toInt() ?: p.doubleOrNull?.toInt()
    }

    private fun JsonObject.long(key: String): Long? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.longOrNull ?: p.doubleOrNull?.toLong()
    }

    private fun JsonObject.float(key: String): Float? {
        val p = this[key] as? JsonPrimitive ?: return null
        return p.doubleOrNull?.toFloat()
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.stringList(key: String): List<String> =
        arr(key)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
}
