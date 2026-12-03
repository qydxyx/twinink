package cc.bw3h.twinink.util

object RelayUrls {
    /**
     * Default public relay. After `wrangler deploy`, replace the hostname
     * with the workers.dev URL printed by Wrangler (https → wss).
     */
    const val CLOUD_DEFAULT = "wss://twinink-relay.bw3h.workers.dev"

    /** Local Node relay, used from an Android emulator to reach the host machine. */
    const val LOCAL_DEFAULT = "ws://10.0.2.2:8787"

    const val DEFAULT = CLOUD_DEFAULT

    fun normalizeBase(raw: String): String =
        raw.trim().trimEnd('/').removeSuffix("/room").trimEnd('/')

    fun isCloudDefault(raw: String): Boolean {
        val left = normalizeBase(raw)
        val right = normalizeBase(CLOUD_DEFAULT)
        return left.equals(right, ignoreCase = true) ||
            left.equals(right.replace("wss://", "https://"), ignoreCase = true)
    }

    fun isLegacyLocalDefault(raw: String): Boolean {
        val n = normalizeBase(raw).lowercase()
        return n == normalizeBase(LOCAL_DEFAULT).lowercase() ||
            n == "ws://127.0.0.1:8787" ||
            n == "ws://localhost:8787"
    }

    /**
     * Treat a blank or first-milestone emulator default as "use the cloud relay"
     * so existing installs do not keep asking for a LAN IP.
     */
    fun coercePreferred(raw: String?): String {
        if (raw.isNullOrBlank() || isLegacyLocalDefault(raw)) return CLOUD_DEFAULT
        return raw.trim()
    }

    /**
     * Accepts `host:port`, `http(s)://…`, or `ws(s)://…` and returns a
     * WebSocket URL ending in `/room/{CODE}`.
     */
    fun buildSocketUrl(raw: String, roomCode: String): String {
        var url = raw.trim()
        url = when {
            url.startsWith("ws://", ignoreCase = true) ||
                url.startsWith("wss://", ignoreCase = true) -> url
            url.startsWith("http://", ignoreCase = true) ->
                "ws://" + url.substring("http://".length)
            url.startsWith("https://", ignoreCase = true) ->
                "wss://" + url.substring("https://".length)
            else -> "ws://$url"
        }
        url = url.trimEnd('/')
        val code = RoomCodes.normalize(roomCode)
        val roomSuffix = Regex("/room/[^/]+$", RegexOption.IGNORE_CASE)
        url = if (roomSuffix.containsMatchIn(url)) {
            url.replace(roomSuffix, "/room/$code")
        } else {
            "$url/room/$code"
        }
        return url
    }
}
