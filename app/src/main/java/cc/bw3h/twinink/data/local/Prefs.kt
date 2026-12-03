package cc.bw3h.twinink.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cc.bw3h.twinink.util.RelayUrls
import cc.bw3h.twinink.util.newId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.twininkDataStore: DataStore<Preferences> by preferencesDataStore(name = "twinink")

data class UserPrefs(
    val authorId: String,
    val relayUrl: String,
    val lastRoomCode: String,
)

class Prefs(context: Context) {
    private val store = context.applicationContext.twininkDataStore

    val updates: Flow<UserPrefs> = store.data.map { it.toPrefs() }

    suspend fun current(): UserPrefs {
        val existing = store.data.first()
        val author = existing[Keys.AUTHOR_ID]
        if (author.isNullOrBlank()) {
            val created = newId()
            store.edit { prefs ->
                if (prefs[Keys.AUTHOR_ID].isNullOrBlank()) {
                    prefs[Keys.AUTHOR_ID] = created
                }
            }
            return store.data.first().toPrefs()
        }
        return existing.toPrefs()
    }

    suspend fun setRelayUrl(url: String) {
        store.edit { it[Keys.RELAY_URL] = url.trim() }
    }

    suspend fun setLastRoomCode(code: String) {
        store.edit { it[Keys.LAST_ROOM_CODE] = code.trim().uppercase() }
    }

    private fun Preferences.toPrefs(): UserPrefs = UserPrefs(
        authorId = this[Keys.AUTHOR_ID].orEmpty(),
        relayUrl = RelayUrls.coercePreferred(this[Keys.RELAY_URL]),
        lastRoomCode = this[Keys.LAST_ROOM_CODE].orEmpty(),
    )

    private object Keys {
        val AUTHOR_ID = stringPreferencesKey("author_id")
        val RELAY_URL = stringPreferencesKey("relay_url")
        val LAST_ROOM_CODE = stringPreferencesKey("last_room_code")
    }
}
