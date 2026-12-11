package com.breno2840.voxal.core.peerjs

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PeerJsServerMessageTest {
    @Test
    fun decodesOfferWithSourceAndPayload() {
        val message = PeerJsServerMessage.decode(
            """{"type":"OFFER","src":"host-123","payload":{"type":"data","connectionId":"dc_abc","label":"room","reliable":true,"serialization":"json"}}"""
        )

        assertNotNull(message)
        assertEquals("OFFER", message?.type)
        assertEquals("host-123", message?.sourcePeerId)
        assertEquals("data", message?.payload?.get("type")?.jsonPrimitive?.content)
        assertEquals("dc_abc", message?.payload?.get("connectionId")?.jsonPrimitive?.content)
        assertEquals("json", message?.payload?.get("serialization")?.jsonPrimitive?.content)
    }

    @Test
    fun decodesAnswerAndCandidateWithoutChangingNestedObjects() {
        val answer = PeerJsServerMessage.decode(
            """{"type":"ANSWER","src":"peer-a","payload":{"type":"data","connectionId":"dc_1","sdp":{"type":"answer","sdp":"v=0"}}}"""
        )
        val candidate = PeerJsServerMessage.decode(
            """{"type":"CANDIDATE","src":"peer-a","payload":{"type":"data","connectionId":"dc_1","candidate":{"candidate":"candidate:1","sdpMid":"0","sdpMLineIndex":0}}}"""
        )

        assertEquals("answer", answer?.payload?.get("sdp")?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals("candidate:1", candidate?.payload?.get("candidate")?.jsonObject?.get("candidate")?.jsonPrimitive?.content)
    }

    @Test
    fun rejectsMalformedOrUnidentifiedMessages() {
        assertNull(PeerJsServerMessage.decode("not-json"))
        assertNull(PeerJsServerMessage.decode("""{"src":"peer-a","payload":{}}"""))
        assertNull(PeerJsServerMessage.decode("""{"type":"","payload":{}}"""))
    }

    @Test
    fun clientFrameUsesPeerJsEnvelope() {
        val payload = buildJsonObject {
            put("type", "data")
            put("connectionId", "dc_42")
        }
        val frame = PeerJsClientMessage.frame("OFFER", "host-123", payload)

        assertEquals("OFFER", frame["type"]?.jsonPrimitive?.content)
        assertEquals("host-123", frame["dst"]?.jsonPrimitive?.content)
        assertEquals("dc_42", frame["payload"]?.jsonObject?.get("connectionId")?.jsonPrimitive?.content)
    }
}
