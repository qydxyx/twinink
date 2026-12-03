package cc.bw3h.twinink.data.snapshot

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SnapshotMeta(
    val roomCode: String = "",
    val updatedAt: Long = 0L,
    val strokeCount: Int = 0,
    val inSession: Boolean = false,
) {
    fun toJson(): String = format.encodeToString(this)

    companion object {
        private val format = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(text: String): SnapshotMeta = format.decodeFromString(text)
    }
}
