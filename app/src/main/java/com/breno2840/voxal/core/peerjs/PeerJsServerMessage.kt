package com.breno2840.voxal.core.peerjs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A message delivered by the PeerJS broker.
 *
 * PeerJS uses the top-level "src" field for the sender and keeps the
 * connection-specific signaling data inside "payload".
 */
data class PeerJsServerMessage(
    val type: String,
    val sourcePeerId: String?,
    val payload: JsonObject
) {
    companion object {
        fun decode(raw: String): PeerJsServerMessage? = runCatching {
            val root = Json.parseToJsonElement(raw).jsonObject
            val type = root["type"]?.jsonPrimitive?.contentOrNull
                ?.takeIf(String::isNotBlank) ?: return null
            val payload = root["payload"]?.let {
                runCatching { it.jsonObject }.getOrNull()
            } ?: JsonObject(emptyMap())

            PeerJsServerMessage(
                type = type,
                sourcePeerId = root["src"]?.jsonPrimitive?.contentOrNull,
                payload = payload
            )
        }.getOrNull()
    }
}

/**
 * Helpers for the client-to-broker envelope used by PeerJS 1.5.4.
 *
 * The SDP/candidate objects are deliberately passed through unchanged:
 * PeerJS expects them under "payload", with the destination in "dst".
 */
internal object PeerJsClientMessage {
    fun frame(type: String, destinationPeerId: String, payload: JsonObject): JsonObject {
        require(type.isNotBlank()) { "PeerJS message type cannot be blank." }
        require(destinationPeerId.isNotBlank()) { "PeerJS destination cannot be blank." }
        return buildJsonObject {
            put("type", type)
            put("dst", destinationPeerId)
            put("payload", payload)
        }
    }
}
