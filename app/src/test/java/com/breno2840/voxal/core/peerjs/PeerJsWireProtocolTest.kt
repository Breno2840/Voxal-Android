package com.breno2840.voxal.core.peerjs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PeerJsWireProtocolTest {
    @Test
    fun defaultPeerServerIdUrlMatchesPeerJsClientConvention() {
        val url = PeerJsWireProtocol.idUrl(PeerJsSignalingClient.Config(), 1_700_000_000_000L, 500_000)
        assertEquals("https", url.scheme)
        assertEquals("0.peerjs.com", url.host)
        assertEquals("/peerjs/id", url.encodedPath)
        assertEquals("1.5.4", url.queryParameter("version"))
        assertEquals("1700000000000.5", url.queryParameter("ts"))
    }

    @Test
    fun defaultWebSocketUrlUsesPeerJsBrokerPathAndQuery() {
        val url = PeerJsWireProtocol.webSocketUrl(PeerJsSignalingClient.Config(), "room-id", "token-123")
        // OkHttp accepts an HTTPS request URL and upgrades it to WSS in newWebSocket().
        assertEquals("https", url.scheme)
        assertEquals("0.peerjs.com", url.host)
        assertEquals("/peerjs", url.encodedPath)
        assertEquals("peerjs", url.queryParameter("key"))
        assertEquals("room-id", url.queryParameter("id"))
        assertEquals("token-123", url.queryParameter("token"))
        assertEquals("1.5.4", url.queryParameter("version"))
    }

    @Test
    fun customPeerServerPathIsNormalized() {
        val config = PeerJsSignalingClient.Config(
            host = "signal.example.org", port = 9000, path = "custom", secure = false
        )
        assertEquals(
            "http://signal.example.org:9000/custom/peerjs/id?ts=42&version=1.5.4",
            PeerJsWireProtocol.idUrl(config, 42, 0).toString()
        )
    }

    @Test
    fun decoderAcceptsBrokerControlMessageAndRejectsInvalidJson() {
        val message = PeerJsWireProtocol.decode("""{"type":"OPEN","payload":{"id":"abc"}}""")
        assertNotNull(message)
        assertEquals("\"OPEN\"", message?.get("type").toString())
        assertNull(PeerJsWireProtocol.decode("not-json"))
    }
}
