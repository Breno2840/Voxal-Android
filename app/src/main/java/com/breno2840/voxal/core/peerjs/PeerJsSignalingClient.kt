package com.breno2840.voxal.core.peerjs

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.math.BigDecimal
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native PeerJS 1.5.4 broker connection used by the Voxal client.
 * This implements identity allocation and broker WebSocket transport only;
 * DataConnection and WebRTC negotiation are separate layers.
 */
class PeerJsSignalingClient(
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val config: Config = Config()
) {
    data class Config(
        val host: String = "0.peerjs.com",
        val port: Int = 443,
        val path: String = "/",
        val apiKey: String = "peerjs",
        val secure: Boolean = true,
        val peerJsVersion: String = PeerJsWireProtocol.VERSION,
        val heartbeatIntervalMs: Long = 5_000L
    )

    interface Listener {
        fun onPeerIdAssigned(peerId: String)
        fun onBrokerMessage(message: JsonObject)
        fun onDisconnected(cause: Throwable?)
    }

    private val closed = AtomicBoolean(false)
    private val random = SecureRandom()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()
    private val ioExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var listener: Listener? = null
    @Volatile private var peerId: String? = null

    /** Listener callbacks run on OkHttp/executor threads. */
    fun connect(listener: Listener) {
        check(this.listener == null) { "This signaling client has already been used." }
        this.listener = listener
        ioExecutor.execute {
            try {
                val id = requestPeerId()
                if (closed.get()) return@execute
                peerId = id
                val request = Request.Builder()
                    .url(PeerJsWireProtocol.webSocketUrl(config, id, randomToken()))
                    .build()
                socket = httpClient.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        if (closed.get()) {
                            webSocket.close(1000, "Client closed")
                            return
                        }
                        scheduler.scheduleAtFixedRate(
                            { sendHeartbeat() },
                            config.heartbeatIntervalMs,
                            config.heartbeatIntervalMs,
                            TimeUnit.MILLISECONDS
                        )
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val message = PeerJsWireProtocol.decode(text) ?: return
                        if (message["type"]?.toString()?.trim('"') == "OPEN") {
                            this@PeerJsSignalingClient.listener?.onPeerIdAssigned(id)
                        }
                        this@PeerJsSignalingClient.listener?.onBrokerMessage(message)
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) = Unit

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (!closed.get()) this@PeerJsSignalingClient.listener?.onDisconnected(t)
                        scheduler.shutdownNow()
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        if (!closed.get()) this@PeerJsSignalingClient.listener?.onDisconnected(null)
                        scheduler.shutdownNow()
                    }
                })
            } catch (error: Throwable) {
                if (!closed.get()) listener.onDisconnected(error)
            }
        }
    }

    /** Sends PeerJS broker signaling frames such as OFFER, ANSWER and CANDIDATE. */
    fun send(type: String, destinationPeerId: String, payload: JsonObject): Boolean {
        require(type.isNotBlank())
        require(destinationPeerId.isNotBlank())
        val message = buildJsonObject {
            put("type", type)
            put("dst", destinationPeerId)
            put("payload", payload)
        }
        return socket?.send(message.toString()) == true
    }

    fun peerId(): String? = peerId

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        scheduler.shutdownNow()
        ioExecutor.shutdownNow()
        socket?.close(1000, "Client closed")
        socket = null
    }

    private fun sendHeartbeat() {
        if (!closed.get()) socket?.send("""{"type":"HEARTBEAT"}""")
    }

    private fun requestPeerId(): String {
        val request = Request.Builder()
            .url(PeerJsWireProtocol.idUrl(config, System.currentTimeMillis(), random.nextInt(1_000_000)))
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("PeerServer ID request failed: HTTP ${response.code}")
            return response.body?.string()?.trim()?.takeIf { it.isNotEmpty() }
                ?: throw IOException("PeerServer returned an empty peer ID.")
        }
    }

    private fun randomToken(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(12) { repeat(12) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }
}

internal object PeerJsWireProtocol {
    const val VERSION = "1.5.4"

    fun idUrl(config: PeerJsSignalingClient.Config, timestamp: Long, nonce: Int): HttpUrl {
        val scheme = if (config.secure) "https" else "http"
        val basePath = normalizedPath(config.path)
        return HttpUrl.Builder()
            .scheme(scheme)
            .host(config.host)
            .port(config.port)
            .encodedPath("${basePath}${config.apiKey}/id")
            .addQueryParameter("ts", BigDecimal.valueOf(timestamp).add(BigDecimal.valueOf(nonce.toLong(), 6)).stripTrailingZeros().toPlainString())
            .addQueryParameter("version", config.peerJsVersion)
            .build()
    }

    /**
     * HttpUrl accepts only HTTP(S) schemes. OkHttp's newWebSocket converts
     * the resulting https/http request URL to wss/ws internally.
     */
    fun webSocketUrl(config: PeerJsSignalingClient.Config, peerId: String, token: String): HttpUrl {
        val scheme = if (config.secure) "https" else "http"
        return HttpUrl.Builder()
            .scheme(scheme)
            .host(config.host)
            .port(config.port)
            .encodedPath("${normalizedPath(config.path)}peerjs")
            .addQueryParameter("key", config.apiKey)
            .addQueryParameter("id", peerId)
            .addQueryParameter("token", token)
            .addQueryParameter("version", config.peerJsVersion)
            .build()
    }

    fun decode(raw: String): JsonObject? =
        runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()

    private fun normalizedPath(path: String): String {
        val leading = if (path.startsWith('/')) path else "/$path"
        return if (leading.endsWith('/')) leading else "$leading/"
    }
}
