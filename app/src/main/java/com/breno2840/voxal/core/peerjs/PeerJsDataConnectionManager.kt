package com.breno2840.voxal.core.peerjs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.MediaStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PeerJS 1.5.4 DataConnection negotiation over native WebRTC.
 *
 * Outgoing connections deliberately advertise JSON serialization. The original
 * Voxal client accepts this PeerJS mode and sends its room protocol as UTF-8 JSON.
 * Incoming PeerJS connections default to BinaryPack, which is decoded by the
 * bundled protocol-compatible codec.
 */
class PeerJsDataConnectionManager(
    private val signaling: PeerJsSignalingClient,
    private val peerConnectionFactory: PeerConnectionFactoryProvider,
    private val listener: Listener,
    private val iceServers: List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
    )
) : AutoCloseable {

    interface PeerConnectionFactoryProvider {
        fun createPeerConnection(
            configuration: PeerConnection.RTCConfiguration,
            observer: PeerConnection.Observer
        ): PeerConnection?
    }

    interface Listener {
        fun onIncomingConnection(connection: DataConnection) {}
        fun onConnectionOpened(connection: DataConnection) {}
        fun onMessage(connection: DataConnection, json: String) {}
        fun onConnectionClosed(connection: DataConnection) {}
        fun onError(peerId: String?, message: String, cause: Throwable? = null) {}
        fun onUnsupportedSerialization(peerId: String, serialization: String) {}
    }

    inner class DataConnection internal constructor(
        val peerId: String,
        val connectionId: String,
        val label: String,
        private val peerConnection: PeerConnection,
        internal val serialization: String,
        private val outgoing: Boolean
    ) : AutoCloseable {
        @Volatile
        private var dataChannel: DataChannel? = null
        @Volatile
        private var remoteDescriptionSet = false
        @Volatile
        private var localDescriptionSent = false
        private val closed = AtomicBoolean(false)
        private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
        private val pendingLocalCandidates = mutableListOf<IceCandidate>()

        val isOpen: Boolean
            get() = dataChannel?.state() == DataChannel.State.OPEN

        internal fun attachDataChannel(channel: DataChannel) {
            if (closed.get()) {
                channel.dispose()
                return
            }
            dataChannel = channel
            channel.registerObserver(object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) = Unit

                override fun onStateChange() {
                    when (channel.state()) {
                        DataChannel.State.OPEN -> listener.onConnectionOpened(this@DataConnection)
                        DataChannel.State.CLOSED -> close()
                        else -> Unit
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    val bytes = ByteArray(buffer.data.remaining())
                    buffer.data.get(bytes)
                    val message = runCatching {
                        if (serialization == "binary" || serialization == "binary-utf8") {
                            PeerJsBinaryPack.decodeJson(bytes)
                        } else {
                            bytes.toString(Charsets.UTF_8)
                        }
                    }.getOrElse {
                        listener.onError(peerId, "Could not decode PeerJS $serialization message.", it)
                        return
                    }
                    val peerControl = runCatching {
                        Json.parseToJsonElement(message).jsonObject["__peerData"]
                            ?.jsonObject?.get("type")?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    if (peerControl == "close") {
                        close()
                        return
                    }
                    listener.onMessage(this@DataConnection, message)
                }
            })
        }

        internal fun createLocalDataChannel(): DataChannel? {
            val init = DataChannel.Init().apply { ordered = true }
            return peerConnection.createDataChannel(label, init)
        }

        fun sendJson(json: String): Boolean {
            val channel = dataChannel ?: return false
            if (channel.state() != DataChannel.State.OPEN) return false
            val bytes = if (serialization == "binary" || serialization == "binary-utf8") {
                PeerJsBinaryPack.encodeJson(json)
            } else {
                json.toByteArray(Charsets.UTF_8)
            }
            return channel.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), true))
        }

        internal fun startOffer() {
            peerConnection.createOffer(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    peerConnection.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            val payload = PeerJsDataConnectionWire.offerPayload(
                                connectionId = connectionId,
                                label = label,
                                sdpType = description.type.canonicalForm(),
                                sdp = description.description
                            )
                            if (!signaling.send("OFFER", peerId, payload)) {
                                fail("PeerJS broker is not ready to send OFFER.")
                                return
                            }
                            localDescriptionSent = true
                            flushLocalCandidates()
                        }

                        override fun onSetFailure(error: String) = fail("Could not set local offer: $error")
                        override fun onCreateSuccess(description: SessionDescription) = Unit
                        override fun onCreateFailure(error: String) = fail(error)
                    }, description)
                }

                override fun onSetSuccess() = Unit
                override fun onCreateFailure(error: String) = fail("Could not create offer: $error")
                override fun onSetFailure(error: String) = fail(error)
            }, MediaConstraints())
        }

        internal fun acceptOffer(sdpType: String, sdp: String) {
            val description = runCatching {
                SessionDescription(SessionDescription.Type.fromCanonicalForm(sdpType), sdp)
            }.getOrElse {
                fail("PeerJS sent an invalid SDP offer.", it)
                return
            }
            peerConnection.setRemoteDescription(object : SdpObserver {
                override fun onSetSuccess() {
                    remoteDescriptionSet = true
                    flushRemoteCandidates()
                    createAnswer()
                }

                override fun onSetFailure(error: String) = fail("Could not set remote offer: $error")
                override fun onCreateSuccess(description: SessionDescription) = Unit
                override fun onCreateFailure(error: String) = fail(error)
            }, description)
        }

        internal fun acceptAnswer(sdpType: String, sdp: String) {
            val description = runCatching {
                SessionDescription(SessionDescription.Type.fromCanonicalForm(sdpType), sdp)
            }.getOrElse {
                fail("PeerJS sent an invalid SDP answer.", it)
                return
            }
            peerConnection.setRemoteDescription(object : SdpObserver {
                override fun onSetSuccess() {
                    remoteDescriptionSet = true
                    flushRemoteCandidates()
                }

                override fun onSetFailure(error: String) = fail("Could not set remote answer: $error")
                override fun onCreateSuccess(description: SessionDescription) = Unit
                override fun onCreateFailure(error: String) = fail(error)
            }, description)
        }

        internal fun addRemoteCandidate(candidate: IceCandidate) {
            synchronized(pendingRemoteCandidates) {
                if (!remoteDescriptionSet) {
                    pendingRemoteCandidates += candidate
                    return
                }
            }
            peerConnection.addIceCandidate(candidate)
        }

        private fun createAnswer() {
            peerConnection.createAnswer(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    peerConnection.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            val payload = PeerJsDataConnectionWire.answerPayload(
                                connectionId = connectionId,
                                sdpType = description.type.canonicalForm(),
                                sdp = description.description
                            )
                            if (!signaling.send("ANSWER", peerId, payload)) {
                                fail("PeerJS broker is not ready to send ANSWER.")
                                return
                            }
                            localDescriptionSent = true
                            flushLocalCandidates()
                        }

                        override fun onSetFailure(error: String) = fail("Could not set local answer: $error")
                        override fun onCreateSuccess(description: SessionDescription) = Unit
                        override fun onCreateFailure(error: String) = fail(error)
                    }, description)
                }

                override fun onSetSuccess() = Unit
                override fun onCreateFailure(error: String) = fail("Could not create answer: $error")
                override fun onSetFailure(error: String) = fail(error)
            }, MediaConstraints())
        }

        internal fun onLocalCandidate(candidate: IceCandidate) {
            synchronized(pendingLocalCandidates) {
                if (!localDescriptionSent) {
                    pendingLocalCandidates += candidate
                    return
                }
            }
            sendCandidate(candidate)
        }

        private fun flushLocalCandidates() {
            val candidates = synchronized(pendingLocalCandidates) {
                pendingLocalCandidates.toList().also { pendingLocalCandidates.clear() }
            }
            candidates.forEach(::sendCandidate)
        }

        private fun flushRemoteCandidates() {
            val candidates = synchronized(pendingRemoteCandidates) {
                pendingRemoteCandidates.toList().also { pendingRemoteCandidates.clear() }
            }
            candidates.forEach(peerConnection::addIceCandidate)
        }

        private fun sendCandidate(candidate: IceCandidate) {
            val payload = PeerJsDataConnectionWire.candidatePayload(connectionId, candidate)
            if (!signaling.send("CANDIDATE", peerId, payload)) {
                listener.onError(peerId, "Could not send ICE candidate through PeerJS.")
            }
        }

        private fun fail(message: String, cause: Throwable? = null) {
            listener.onError(peerId, message, cause)
            close()
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            connections.remove(key(peerId, connectionId))
            dataChannel?.let {
                it.unregisterObserver()
                it.close()
                it.dispose()
            }
            dataChannel = null
            peerConnection.close()
            peerConnection.dispose()
            listener.onConnectionClosed(this)
        }
    }

    private val connections = ConcurrentHashMap<String, DataConnection>()
    private val pendingSignalingMessages = ConcurrentHashMap<String, MutableList<PeerJsServerMessage>>()
    private val closed = AtomicBoolean(false)

    /** Starts an outgoing PeerJS DataConnection using JSON serialization. */
    fun connect(peerId: String): DataConnection {
        check(!closed.get()) { "DataConnection manager is closed." }
        require(peerId.isNotBlank()) { "Peer ID cannot be blank." }
        val connectionId = "dc_" + randomToken()
        val connection = createConnection(
            peerId, connectionId, connectionId, serialization = "json", outgoing = true
        )
        connections[key(peerId, connectionId)] = connection
        val channel = connection.createLocalDataChannel()
            ?: run {
                connection.close()
                error("WebRTC could not create a DataChannel.")
            }
        connection.attachDataChannel(channel)
        connection.startOffer()
        return connection
    }

    /** Pass every decoded PeerServer message here from PeerJsSignalingClient.Listener. */
    fun handleBrokerMessage(message: PeerJsServerMessage) {
        if (closed.get()) return
        val peerId = message.sourcePeerId ?: return
        if (message.type == "LEAVE") {
            connections.values.filter { it.peerId == peerId }.forEach(DataConnection::close)
            pendingSignalingMessages.keys.removeAll { it.startsWith("$peerId::") }
            return
        }
        val payload = message.payload
        val type = payload["type"]?.jsonPrimitive?.contentOrNull
        if (type != "data") return
        val connectionId = payload["connectionId"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return
        val connection = connections[key(peerId, connectionId)]

        when (message.type) {
            "OFFER" -> {
                if (connection != null) connection.close()
                val serialization = payload["serialization"]?.jsonPrimitive?.contentOrNull ?: "binary"
                if (serialization !in setOf("json", "binary", "binary-utf8")) {
                    listener.onUnsupportedSerialization(peerId, serialization)
                    return
                }
                val sdp = payload["sdp"]?.jsonObject ?: return
                val sdpType = sdp["type"]?.jsonPrimitive?.contentOrNull ?: return
                val sdpText = sdp["sdp"]?.jsonPrimitive?.contentOrNull ?: return
                val label = payload["label"]?.jsonPrimitive?.contentOrNull ?: connectionId
                val incoming = createConnection(
                    peerId, connectionId, label, serialization = serialization, outgoing = false
                )
                connections[key(peerId, connectionId)] = incoming
                listener.onIncomingConnection(incoming)
                incoming.acceptOffer(sdpType, sdpText)
                val queued = pendingSignalingMessages.remove(key(peerId, connectionId)).orEmpty()
                queued.forEach(::handleBrokerMessage)
            }

            "ANSWER" -> {
                if (connection == null) {
                    queueSignalingMessage(peerId, connectionId, message)
                    return
                }
                val sdp = payload["sdp"]?.jsonObject ?: return
                val sdpType = sdp["type"]?.jsonPrimitive?.contentOrNull ?: return
                val sdpText = sdp["sdp"]?.jsonPrimitive?.contentOrNull ?: return
                connection?.acceptAnswer(sdpType, sdpText)
            }

            "CANDIDATE" -> {
                if (connection == null) {
                    queueSignalingMessage(peerId, connectionId, message)
                    return
                }
                val candidateJson = payload["candidate"]?.jsonObject ?: return
                val candidateText = candidateJson["candidate"]?.jsonPrimitive?.contentOrNull ?: return
                val mid = candidateJson["sdpMid"]?.jsonPrimitive?.contentOrNull
                val line = candidateJson["sdpMLineIndex"]?.jsonPrimitive?.intOrNull ?: return
                val candidate = IceCandidate(mid, line, candidateText)
                connection?.addRemoteCandidate(candidate)
            }

        }
    }

    private fun queueSignalingMessage(peerId: String, connectionId: String, message: PeerJsServerMessage) {
        val queue = pendingSignalingMessages.computeIfAbsent(key(peerId, connectionId)) {
            java.util.Collections.synchronizedList(mutableListOf())
        }
        queue += message
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        connections.values.toList().forEach(DataConnection::close)
        connections.clear()
        pendingSignalingMessages.clear()
    }

    private fun createConnection(
        peerId: String,
        connectionId: String,
        label: String,
        serialization: String,
        outgoing: Boolean
    ): DataConnection {
        val configuration = PeerConnection.RTCConfiguration(iceServers)
        val observer = object : PeerConnection.Observer {
            private var connection: DataConnection? = null

            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidate(candidate: IceCandidate) {
                connection?.onLocalCandidate(candidate)
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(dataChannel: DataChannel) {
                connection?.attachDataChannel(dataChannel)
            }
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) = Unit
            override fun onTrack(transceiver: RtpTransceiver) = Unit
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                if (newState == PeerConnection.PeerConnectionState.FAILED) {
                    connection?.let { listener.onError(peerId, "WebRTC connection failed.") }
                }
            }

            fun bind(value: DataConnection) {
                connection = value
            }
        }
        val peerConnection = peerConnectionFactory.createPeerConnection(configuration, observer)
            ?: error("WebRTC could not create a PeerConnection.")
        val connection = DataConnection(
            peerId, connectionId, label, peerConnection, serialization, outgoing
        )
        observer.bind(connection)
        return connection
    }

    private fun key(peerId: String, connectionId: String) = "$peerId::$connectionId"

    private fun randomToken(): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(16) { repeat(16) { append(alphabet.random()) } }
    }

    // Kept internal so tests can validate the wire shape without instantiating WebRTC.
    internal fun activeConnectionCount(): Int = connections.size
}

/** Exact PeerJS 1.5.4 DataConnection payload shapes. */
internal object PeerJsDataConnectionWire {
    fun offerPayload(
        connectionId: String,
        label: String,
        sdpType: String,
        sdp: String
    ) = buildJsonObject {
        put("type", "data")
        put("connectionId", connectionId)
        put("sdp", buildJsonObject {
            put("type", sdpType)
            put("sdp", sdp)
        })
        put("label", label)
        put("reliable", true)
        put("serialization", "json")
    }

    fun answerPayload(connectionId: String, sdpType: String, sdp: String) = buildJsonObject {
        put("type", "data")
        put("connectionId", connectionId)
        put("sdp", buildJsonObject {
            put("type", sdpType)
            put("sdp", sdp)
        })
    }

    fun candidatePayload(connectionId: String, candidate: IceCandidate) = buildJsonObject {
        put("type", "data")
        put("connectionId", connectionId)
        put("candidate", buildJsonObject {
            put("candidate", candidate.sdp)
            if (candidate.sdpMid == null) put("sdpMid", JsonNull)
            else put("sdpMid", candidate.sdpMid)
            put("sdpMLineIndex", candidate.sdpMLineIndex)
        })
    }
}
