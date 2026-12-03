package com.getquickness.quickness

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

class PostcardProtocolTest {
    @Test
    fun encodePreservesWorkerWireContract() {
        val payload = byteArrayOf(0, 1, 2, 65, 66, 67, -1)
        val postcard = JSONObject(PostcardProtocol.encode("example.com", 443, payload))

        assertEquals(setOf("SNI", "connect_port", "packet"), postcard.keySet())
        assertEquals("example.com", postcard.getString("SNI"))
        assertEquals(443, postcard.getInt("connect_port"))
        assertEquals(Base64.getEncoder().encodeToString(payload), postcard.getString("packet"))
    }
}
