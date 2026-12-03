package com.getquickness.quickness

import org.json.JSONObject
import java.util.Base64

/**
 * QUICKNESS postcard wire format, matching main.go and worker.js:
 * text WebSocket frame with SNI, connect_port, and standard-Base64 packet fields.
 */
internal object PostcardProtocol {
    fun encode(sni: String, connectPort: Int, payload: ByteArray): String =
        JSONObject()
            .put("SNI", sni)
            .put("connect_port", connectPort)
            .put("packet", Base64.getEncoder().encodeToString(payload))
            .toString()
}
