package cc.bw3h.twinink.data.net

import android.os.Handler
import android.os.Looper
import android.util.Log
import cc.bw3h.twinink.data.protocol.Codec
import cc.bw3h.twinink.data.protocol.Hello
import cc.bw3h.twinink.data.protocol.Ping
import cc.bw3h.twinink.data.protocol.WireMessage
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

enum class SocketPhase {
    Idle,
    Connecting,
    Open,
    Reconnecting,
    Closed,
}

class RelayClient(
    private val client: OkHttpClient = defaultClient(),
    private val onMessage: (WireMessage) -> Unit,
    private val onPhase: (SocketPhase, String?) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val started = AtomicBoolean(false)
    private var socket: WebSocket? = null
    private var url: String? = null
    private var authorId: String? = null
    private var roomCode: String? = null
    private var clientLabel: String? = null
    private var attempt = 0
    private val pingRunnable = object : Runnable {
        override fun run() {
            if (!started.get()) return
            send(Ping(msgId = Codec.newMsgId(), ts = System.currentTimeMillis()))
            main.postDelayed(this, PING_INTERVAL_MS)
        }
    }
    private val reconnectRunnable = Runnable { openSocket() }

    fun connect(url: String, authorId: String, roomCode: String, clientLabel: String? = null) {
        this.url = url
        this.authorId = authorId
        this.roomCode = roomCode
        this.clientLabel = clientLabel
        attempt = 0
        started.set(true)
        emit(SocketPhase.Connecting, null)
        openSocket()
    }

    fun send(message: WireMessage): Boolean {
        val ws = socket ?: return false
        return ws.send(Codec.encode(message))
    }

    fun close() {
        started.set(false)
        main.removeCallbacks(pingRunnable)
        main.removeCallbacks(reconnectRunnable)
        socket?.close(1000, "client close")
        socket = null
        emit(SocketPhase.Closed, null)
    }

    private fun openSocket() {
        if (!started.get()) return
        val target = url ?: return
        socket?.cancel()
        val request = Request.Builder().url(target).build()
        socket = client.newWebSocket(request, listener)
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (webSocket != socket) return
            attempt = 0
            val id = authorId ?: return
            val code = roomCode ?: return
            webSocket.send(
                Codec.encode(
                    Hello(
                        msgId = Codec.newMsgId(),
                        ts = System.currentTimeMillis(),
                        authorId = id,
                        roomCode = code,
                        clientLabel = clientLabel,
                    ),
                ),
            )
            main.post {
                if (!started.get()) return@post
                emit(SocketPhase.Open, null)
                main.removeCallbacks(pingRunnable)
                main.postDelayed(pingRunnable, PING_INTERVAL_MS)
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (webSocket != socket) return
            val parsed = runCatching { Codec.decode(text) }.getOrElse {
                Log.w(TAG, "Failed to decode message: ${it.message}")
                return
            }
            main.post { onMessage(parsed) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (webSocket != socket) return
            scheduleReconnect("closed $code")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (webSocket != socket && socket != null) return
            Log.w(TAG, "WebSocket failure: ${t.message}")
            scheduleReconnect(t.message)
        }
    }

    private fun scheduleReconnect(reason: String?) {
        main.removeCallbacks(pingRunnable)
        if (!started.get()) {
            emit(SocketPhase.Closed, reason)
            return
        }
        attempt += 1
        val delay = min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L shl min(attempt - 1, 5)))
        emit(SocketPhase.Reconnecting, reason)
        main.removeCallbacks(reconnectRunnable)
        main.postDelayed(reconnectRunnable, delay)
    }

    private fun emit(phase: SocketPhase, reason: String?) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            onPhase(phase, reason)
        } else {
            main.post { onPhase(phase, reason) }
        }
    }

    companion object {
        private const val TAG = "TwininkRelay"
        private const val PING_INTERVAL_MS = 15_000L
        private const val BASE_BACKOFF_MS = 500L
        private const val MAX_BACKOFF_MS = 10_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
