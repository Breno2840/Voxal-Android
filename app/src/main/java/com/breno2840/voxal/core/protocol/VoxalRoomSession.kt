package com.breno2840.voxal.core.protocol

import com.breno2840.voxal.core.peerjs.PeerJsDataConnectionManager
import com.breno2840.voxal.core.peerjs.PeerJsServerMessage
import com.breno2840.voxal.core.peerjs.PeerJsSignalingClient
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates the first room-join handshake with a Voxal v5 host.
 *
 * This is intentionally a client-side session coordinator: audio MediaConnections,
 * host creation and host migration are separate follow-up layers.
 */
class VoxalRoomSession(
    private val signaling: PeerJsSignalingClient,
    private val peerConnectionFactory: PeerJsDataConnectionManager.PeerConnectionFactoryProvider,
    private val listener: Listener,
    private val codec: VoxalMessageCodec = VoxalMessageCodec(),
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(),
    private val now: () -> Long = System::currentTimeMillis
) : AutoCloseable {

    interface Listener {
        fun onConnecting(roomId: String) {}
        fun onLocalPeerId(peerId: String) {}
        fun onJoined(room: VoxalPeerList) {}
        fun onRosterChanged(room: VoxalPeerList) {}
        fun onMessage(message: VoxalInboundMessage) {}
        fun onPseudoAssigned(pseudo: String, pseudoColor: String?) {}
        fun onRedirect(roomId: String) {}
        fun onHostTimeout() {}
        fun onConnectionClosed() {}
        fun onIncomingConnection(connection: PeerJsDataConnectionManager.DataConnection) {}
        fun onError(message: String, cause: Throwable? = null) {}
    }

    private val closed = AtomicBoolean(false)
    private val heartbeatMonitorStarted = AtomicBoolean(false)
    @Volatile private var roomId: String? = null
    @Volatile private var localPeerId: String? = null
    @Volatile private var hostConnection: PeerJsDataConnectionManager.DataConnection? = null
    @Volatile private var dataConnections: PeerJsDataConnectionManager? = null
    @Volatile private var joined = false
    @Volatile private var currentPeerList: VoxalPeerList? = null
    @Volatile private var helloSent = false
    @Volatile private var lastHostMessageAt = 0L
    @Volatile private var pseudo = "Voxal user"
    @Volatile private var pseudoColor: String? = null

    fun join(roomId: String, pseudo: String, pseudoColor: String? = null) {
        check(!closed.get()) { "Room session is closed." }
        require(roomId.isNotBlank()) { "Room ID cannot be blank." }
        require(pseudo.isNotBlank()) { "Pseudo cannot be blank." }
        check(this.roomId == null) { "This session has already started." }

        this.roomId = roomId.trim()
        this.pseudo = pseudo.trim()
        this.pseudoColor = pseudoColor
        listener.onConnecting(this.roomId!!)
        signaling.connect(object : PeerJsSignalingClient.Listener {
            override fun onPeerIdAssigned(peerId: String) {
                if (closed.get()) return
                localPeerId = peerId
                listener.onLocalPeerId(peerId)
                createDataConnectionManager()
                connectToHost(this@VoxalRoomSession.roomId!!)
            }

            override fun onBrokerMessage(message: kotlinx.serialization.json.JsonObject) {
                if (closed.get()) return
                val decoded = PeerJsServerMessage.decode(message.toString()) ?: return
                dataConnections?.handleBrokerMessage(decoded)
            }

            override fun onDisconnected(cause: Throwable?) {
                if (closed.get()) return
                listener.onError("Conexão com o servidor de sinalização perdida.", cause)
                if (joined) listener.onConnectionClosed()
            }
        })
    }

    fun send(messageJson: String): Boolean {
        if (!joined || closed.get()) return false
        return hostConnection?.sendJson(messageJson) == true
    }

    fun sendTalking(active: Boolean): Boolean =
        send(codec.encodeTalking(active))

    fun leave() = close()

    private fun createDataConnectionManager() {
        dataConnections = PeerJsDataConnectionManager(
            signaling = signaling,
            peerConnectionFactory = peerConnectionFactory,
            listener = object : PeerJsDataConnectionManager.Listener {
                override fun onIncomingConnection(connection: PeerJsDataConnectionManager.DataConnection) {
                    listener.onIncomingConnection(connection)
                }

                override fun onConnectionOpened(connection: PeerJsDataConnectionManager.DataConnection) {
                    if (connection.peerId != roomId || closed.get()) return
                    hostConnection = connection
                    if (!helloSent) {
                        helloSent = connection.sendJson(codec.encodeHello(pseudo, pseudoColor))
                        if (!helloSent) listener.onError("Não foi possível enviar a mensagem hello ao anfitrião.")
                    }
                }

                override fun onMessage(
                    connection: PeerJsDataConnectionManager.DataConnection,
                    json: String
                ) {
                    if (connection !== hostConnection && connection.peerId != roomId) return
                    lastHostMessageAt = now()
                    val message = codec.decode(json) ?: return
                    when (message.type) {
                        VoxalProtocol.Message.REDIRECT -> {
                            val nextHost = message.payload["hostId"]?.jsonPrimitive?.contentOrNull
                                ?.takeIf { it.isNotBlank() } ?: return
                            if (nextHost == roomId) {
                                listener.onError("O anfitrião redirecionou a conexão para a própria sala.")
                                return
                            }
                            redirectTo(nextHost)
                        }

                        VoxalProtocol.Message.PSEUDO_ASSIGNED -> {
                            val assigned = message.payload["pseudo"]?.jsonPrimitive?.contentOrNull
                                ?: pseudo
                            val color = message.payload["pseudoColor"]?.jsonPrimitive?.contentOrNull
                            pseudo = assigned
                            pseudoColor = color
                            listener.onPseudoAssigned(assigned, color)
                        }

                        VoxalProtocol.Message.PEER_LIST -> {
                            val peerList = codec.decodePeerList(message) ?: return
                            currentPeerList = peerList
                            joined = true
                            lastHostMessageAt = now()
                            startHeartbeatMonitor()
                            listener.onJoined(peerList)
                        }

                        VoxalProtocol.Message.PEER_JOINED,
                        VoxalProtocol.Message.PEER_LEFT,
                        VoxalProtocol.Message.PEER_RENAMED -> {
                            val previous = currentPeerList
                            if (previous != null) {
                                val updated = codec.applyRosterUpdate(previous, message)
                                if (updated != previous) {
                                    currentPeerList = updated
                                    listener.onRosterChanged(updated)
                                }
                            }
                        }

                        else -> Unit
                    }
                    listener.onMessage(message)
                }

                override fun onConnectionClosed(connection: PeerJsDataConnectionManager.DataConnection) {
                    if (connection === hostConnection) {
                        hostConnection = null
                        if (joined && !closed.get()) listener.onConnectionClosed()
                    }
                }

                override fun onError(peerId: String?, message: String, cause: Throwable?) {
                    listener.onError(message, cause)
                }
            }
        )
    }

    private fun connectToHost(hostId: String) {
        if (closed.get()) return
        joined = false
        currentPeerList = null
        helloSent = false
        hostConnection?.close()
        hostConnection = null
        roomId = hostId
        runCatching {
            val connection = dataConnections?.connect(hostId)
                ?: error("PeerJS DataConnection manager is not ready.")
            hostConnection = connection
        }.onFailure { listener.onError("Não foi possível iniciar a conexão com a sala.", it) }
    }

    private fun redirectTo(hostId: String) {
        listener.onRedirect(hostId)
        connectToHost(hostId)
    }

    private fun startHeartbeatMonitor() {
        if (!heartbeatMonitorStarted.compareAndSet(false, true)) return
        lastHostMessageAt = now()
        send(codec.encodeHeartbeat(now()))
        scheduler.scheduleAtFixedRate({
            if (closed.get() || !joined) return@scheduleAtFixedRate
            if (now() - lastHostMessageAt > VoxalProtocol.HOST_HEARTBEAT_TIMEOUT_MS) {
                joined = false
                listener.onHostTimeout()
            } else {
                send(codec.encodeHeartbeat(now()))
            }
        }, VoxalProtocol.HOST_HEARTBEAT_INTERVAL_MS, VoxalProtocol.HOST_HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        joined = false
        scheduler.shutdownNow()
        hostConnection?.close()
        hostConnection = null
        dataConnections?.close()
        dataConnections = null
        signaling.close()
    }
}
