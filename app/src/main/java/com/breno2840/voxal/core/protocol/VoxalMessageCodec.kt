package com.breno2840.voxal.core.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Small, tolerant codec for the JSON messages exchanged over Voxal's
 * PeerJS DataConnections. Unknown fields are deliberately retained in payload.
 *
 * This is the application protocol layer only; it does not implement PeerJS
 * signalling or WebRTC transport.
 */
class VoxalMessageCodec(
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }
) {
    fun encodeHello(
        pseudo: String,
        pseudoColor: String? = null
    ): String = buildJsonObject {
        put("type", VoxalProtocol.Message.HELLO)
        put("pseudo", pseudo)
        put("pseudoColor", pseudoColor?.let(::JsonPrimitive) ?: JsonNull)
        put("protocolVersion", VoxalProtocol.VERSION)
        put("appVersion", VoxalProtocol.APP_VERSION)
        put("caps", buildJsonArray { })
        put("keyedOffer", JsonNull)
    }.toString()

    fun encodeHeartbeat(atEpochMillis: Long): String = buildJsonObject {
        put("type", VoxalProtocol.Message.HEARTBEAT)
        put("at", atEpochMillis)
    }.toString()

    fun encodeTalking(active: Boolean): String = buildJsonObject {
        put("type", VoxalProtocol.Message.TALKING)
        put("active", active)
    }.toString()

    fun decode(raw: String): VoxalInboundMessage? {
        val payload = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return null
        val type = payload["type"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return null
        return VoxalInboundMessage(type = type, payload = payload)
    }

    fun decodePeerList(message: VoxalInboundMessage): VoxalPeerList? {
        if (message.type != VoxalProtocol.Message.PEER_LIST) return null
        val payload = message.payload
        val peers = payload["peers"]?.let { element ->
            runCatching { element.jsonArray.mapNotNull(::decodePeer) }.getOrNull()
        } ?: emptyList()
        val successors = payload["successorIds"]?.let { element ->
            runCatching {
                element.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }
            }.getOrNull()
        } ?: payload["deputyId"]?.jsonPrimitive?.contentOrNull
            ?.let(::listOf) ?: emptyList()

        return VoxalPeerList(
            hostId = payload.string("hostId"),
            hostPseudo = payload.string("hostPseudo"),
            selfPseudo = payload.string("selfPseudo"),
            peers = peers,
            deputyId = payload.string("deputyId"),
            successorIds = successors,
            protocolVersion = payload.int("protocolVersion")
        )
    }


    /**
     * Applies incremental roster messages from the room host. Full peer-list
     * messages remain authoritative for deputy/successor election metadata.
     */
    fun applyRosterUpdate(current: VoxalPeerList, message: VoxalInboundMessage): VoxalPeerList {
        val peerId = message.payload.string("peerId")?.takeIf { it.isNotBlank() }
            ?: return current
        val peers = current.peers.toMutableList()
        when (message.type) {
            VoxalProtocol.Message.PEER_JOINED -> {
                val peer = VoxalPeer(
                    id = peerId,
                    pseudo = message.payload.string("pseudo") ?: peerId,
                    pseudoColor = message.payload.string("pseudoColor"),
                    protocolVersion = message.payload.int("protocolVersion")
                )
                val index = peers.indexOfFirst { it.id == peerId }
                if (index >= 0) peers[index] = peer else peers.add(peer)
            }
            VoxalProtocol.Message.PEER_LEFT -> peers.removeAll { it.id == peerId }
            VoxalProtocol.Message.PEER_RENAMED -> {
                val index = peers.indexOfFirst { it.id == peerId }
                if (index >= 0) {
                    val previous = peers[index]
                    peers[index] = previous.copy(
                        pseudo = message.payload.string("pseudo") ?: previous.pseudo,
                        pseudoColor = message.payload.string("pseudoColor") ?: previous.pseudoColor
                    )
                }
            }
        }
        return current.copy(peers = peers)
    }

    private fun decodePeer(element: JsonElement): VoxalPeer? {
        val value = runCatching { element.jsonObject }.getOrNull() ?: return null
        val id = value.string("id")?.takeIf { it.isNotBlank() } ?: return null
        return VoxalPeer(
            id = id,
            pseudo = value.string("pseudo") ?: id,
            pseudoColor = value.string("pseudoColor"),
            protocolVersion = value.int("protocolVersion")
        )
    }

    private fun JsonObject.string(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun JsonObject.int(key: String): Int? =
        this[key]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
}

data class VoxalInboundMessage(
    val type: String,
    val payload: JsonObject
)

data class VoxalPeer(
    val id: String,
    val pseudo: String,
    val pseudoColor: String?,
    val protocolVersion: Int?
)

data class VoxalPeerList(
    val hostId: String?,
    val hostPseudo: String?,
    val selfPseudo: String?,
    val peers: List<VoxalPeer>,
    val deputyId: String?,
    val successorIds: List<String>,
    val protocolVersion: Int?
)
