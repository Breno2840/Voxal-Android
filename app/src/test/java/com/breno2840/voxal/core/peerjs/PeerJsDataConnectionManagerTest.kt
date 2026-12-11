package com.breno2840.voxal.core.peerjs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.webrtc.IceCandidate

class PeerJsDataConnectionManagerTest {
    @Test
    fun outgoingOfferAdvertisesJsonSerializationAndReliableDataChannel() {
        val payload = PeerJsDataConnectionWire.offerPayload(
            connectionId = "dc_test123",
            label = "dc_test123",
            sdpType = "offer",
            sdp = "v=0\\r\\n"
        )

        assertEquals("data", payload["type"]?.toString()?.trim('"'))
        assertEquals("dc_test123", payload["connectionId"]?.toString()?.trim('"'))
        assertEquals("dc_test123", payload["label"]?.toString()?.trim('"'))
        assertEquals("true", payload["reliable"]?.toString())
        assertEquals("json", payload["serialization"]?.toString()?.trim('"'))
        assertEquals("offer", payload["sdp"]?.let { (it as kotlinx.serialization.json.JsonObject)["type"] }?.toString()?.trim('"'))
    }

    @Test
    fun answerPayloadContainsOnlyPeerJsRequiredFields() {
        val payload = PeerJsDataConnectionWire.answerPayload(
            connectionId = "dc_answer",
            sdpType = "answer",
            sdp = "v=0\\r\\n"
        )

        assertEquals(setOf("type", "connectionId", "sdp"), payload.keys)
        assertEquals("answer", (payload["sdp"] as kotlinx.serialization.json.JsonObject)["type"]?.toString()?.trim('"'))
    }

    @Test
    fun candidatePayloadUsesPeerJsCandidateEnvelope() {
        val payload = PeerJsDataConnectionWire.candidatePayload(
            connectionId = "dc_candidate",
            candidate = IceCandidate("0", 0, "candidate:1 1 UDP 1 127.0.0.1 9 typ host")
        )
        val candidate = payload["candidate"] as kotlinx.serialization.json.JsonObject

        assertEquals("data", payload["type"]?.toString()?.trim('"'))
        assertEquals("dc_candidate", payload["connectionId"]?.toString()?.trim('"'))
        assertTrue(candidate["candidate"].toString().contains("candidate:1"))
        assertEquals("0", candidate["sdpMid"]?.toString()?.trim('"'))
        assertEquals("0", candidate["sdpMLineIndex"]?.toString())
    }
}
