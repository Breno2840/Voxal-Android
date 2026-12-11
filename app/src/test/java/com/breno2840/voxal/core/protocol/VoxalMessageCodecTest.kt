package com.breno2840.voxal.core.protocol

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxalMessageCodecTest {
    private val codec = VoxalMessageCodec()

    @Test
    fun helloUsesOriginalProtocolVersionAndRequiredFields() {
        val hello = codec.decode(codec.encodeHello("Breno"))!!.payload

        assertEquals("hello", hello["type"]!!.jsonPrimitive.content)
        assertEquals("Breno", hello["pseudo"]!!.jsonPrimitive.content)
        assertEquals(5, hello["protocolVersion"]!!.jsonPrimitive.content.toInt())
        assertEquals("0.1.0", hello["appVersion"]!!.jsonPrimitive.content)
        assertTrue(hello["caps"]!!.jsonArray.isEmpty())
        assertEquals("null", hello["keyedOffer"].toString())
    }

    @Test
    fun decoderAcceptsUnknownFieldsForForwardCompatibility() {
        val decoded = codec.decode(
            """{"type":"heartbeat","at":1234,"futureField":{"enabled":true}}"""
        )

        assertNotNull(decoded)
        assertEquals("heartbeat", decoded!!.type)
        assertTrue(decoded.payload.containsKey("futureField"))
    }

    @Test
    fun peerListPreservesAuthoritativeSuccessorOrder() {
        val message = codec.decode(
            """{
              "type":"peer-list",
              "hostId":"host-id",
              "hostPseudo":"Host",
              "selfPseudo":"Guest",
              "protocolVersion":5,
              "deputyId":"peer-b",
              "successorIds":["peer-b","peer-a"],
              "peers":[
                {"id":"peer-a","pseudo":"Alice","pseudoColor":"#123456","protocolVersion":5},
                {"id":"peer-b","pseudo":"Bob"}
              ],
              "newHostFeature":{"value":true}
            }"""
        )!!

        val peerList = codec.decodePeerList(message)!!
        assertEquals("host-id", peerList.hostId)
        assertEquals("Guest", peerList.selfPseudo)
        assertEquals(listOf("peer-b", "peer-a"), peerList.successorIds)
        assertEquals("Alice", peerList.peers.first().pseudo)
        assertEquals("#123456", peerList.peers.first().pseudoColor)
        assertEquals(5, peerList.protocolVersion)
    }


    @Test
    fun incrementalRosterMessagesJoinRenameAndRemovePeers() {
        val initial = codec.decodePeerList(codec.decode(
            """{"type":"peer-list","hostId":"host","peers":[{"id":"p1","pseudo":"Alice"}],"successorIds":["p1"]}"""
        )!!)!!

        val joined = codec.applyRosterUpdate(initial, codec.decode(
            """{"type":"peer-joined","peerId":"p2","pseudo":"Bob","pseudoColor":"#123456"}"""
        )!!)
        assertEquals(listOf("p1", "p2"), joined.peers.map { it.id })
        assertEquals("Bob", joined.peers.last().pseudo)
        assertEquals(listOf("p1"), joined.successorIds)

        val renamed = codec.applyRosterUpdate(joined, codec.decode(
            """{"type":"peer-renamed","peerId":"p2","pseudo":"Robert"}"""
        )!!)
        assertEquals("Robert", renamed.peers.last().pseudo)
        assertEquals("#123456", renamed.peers.last().pseudoColor)

        val removed = codec.applyRosterUpdate(renamed, codec.decode(
            """{"type":"peer-left","peerId":"p1"}"""
        )!!)
        assertEquals(listOf("p2"), removed.peers.map { it.id })
        assertEquals(listOf("p1"), removed.successorIds)
    }

    @Test
    fun rosterUpdatesIgnoreUnknownPeersAndMalformedPeerIds() {
        val initial = codec.decodePeerList(codec.decode(
            """{"type":"peer-list","peers":[{"id":"p1","pseudo":"Alice"}]}"""
        )!!)!!
        val unknown = codec.applyRosterUpdate(initial, codec.decode(
            """{"type":"peer-renamed","peerId":"missing","pseudo":"Nobody"}"""
        )!!)
        val malformed = codec.applyRosterUpdate(initial, codec.decode(
            """{"type":"peer-left","peerId":""}"""
        )!!)
        assertEquals(initial, unknown)
        assertEquals(initial, malformed)
    }

    @Test
    fun malformedOrUntypedMessagesAreIgnored() {
        assertNull(codec.decode("not-json"))
        assertNull(codec.decode("""{"at":123}"""))
        assertNull(codec.decodePeerList(codec.decode("""{"type":"heartbeat"}""")!!))
    }

    @Test
    fun heartbeatAndTalkingHaveExpectedWireShape() {
        val heartbeat = codec.decode(codec.encodeHeartbeat(9876))!!.payload
        val talking = codec.decode(codec.encodeTalking(true))!!.payload

        assertEquals("heartbeat", heartbeat["type"]!!.jsonPrimitive.content)
        assertEquals("9876", heartbeat["at"]!!.jsonPrimitive.content)
        assertEquals("talking", talking["type"]!!.jsonPrimitive.content)
        assertTrue(talking["active"]!!.jsonPrimitive.content.toBoolean())
    }
}
