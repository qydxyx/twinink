package cc.bw3h.twinink.data.session

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Remembers the active room so a restarted foreground service can reconnect.
 * Deleted when the user leaves the room.
 */
@Serializable
data class SessionHold(
    val roomCode: String,
    val relayUrl: String,
) {
    fun toJson(): String = format.encodeToString(this)

    companion object {
        private const val FILE_NAME = "session_hold.json"
        private val format = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

        fun read(context: Context): SessionHold? {
            val file = file(context)
            if (!file.isFile) return null
            return runCatching { format.decodeFromString<SessionHold>(file.readText()) }
                .getOrNull()
                ?.takeIf { it.roomCode.isNotBlank() }
        }

        fun write(context: Context, hold: SessionHold) {
            file(context).writeText(hold.toJson())
        }

        fun clear(context: Context) {
            file(context).delete()
        }
    }
}
