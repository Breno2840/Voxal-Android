package com.breno2840.voxal.core.peerjs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PeerJsBinaryPackTest {
    @Test
    fun encodesJsonObjectUsingPeerJsFixMapAndFixStringMarkers() {
        val encoded = PeerJsBinaryPack.encodeJson("""{"type":"hello","active":true}""")

        assertEquals(0x82, encoded[0].toInt() and 0xff)
        assertEquals(0xb4, encoded[1].toInt() and 0xff)
        assertEquals(0xb5, encoded[6].toInt() and 0xff)
        assertEquals(0xc3, encoded.last().toInt() and 0xff)
    }

    @Test
    fun roundTripsVoxalLikeNestedRoomMessage() {
        val source = """{"type":"peer-list","hostId":"peer_123","peers":[{"id":"peer_123","pseudo":"Breno","protocolVersion":5}],"successorIds":[],"ready":true,"at":1700000000000}"""

        val decoded = PeerJsBinaryPack.decodeJson(PeerJsBinaryPack.encodeJson(source))

        assertEquals(
            kotlinx.serialization.json.Json.parseToJsonElement(source),
            kotlinx.serialization.json.Json.parseToJsonElement(decoded)
        )
    }

    @Test
    fun decodesPeerJsNilBooleanAndSignedIntegerMarkers() {
        val encoded = byteArrayOf(
            0x94.toByte(), 0xc0.toByte(), 0xc2.toByte(), 0xc3.toByte(),
            0xd0.toByte(), 0xff.toByte()
        )
        val decoded = PeerJsBinaryPack.decodeJson(encoded)

        assertEquals("[null,false,true,-1]", decoded)
    }

    @Test
    fun rejectsTrailingBytes() {
        val encoded = PeerJsBinaryPack.encodeJson("1") + byteArrayOf(0xc0.toByte())
        try {
            PeerJsBinaryPack.decodeJson(encoded)
            throw AssertionError("Expected trailing bytes to be rejected.")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Trailing bytes after PeerJS BinaryPack value.", expected.message)
        }
    }
}
