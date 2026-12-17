package com.p2pcall.p2p

import org.json.JSONObject

/**
 * Signaling protocol. Every frame is a JSON text message with a "t" (type) field.
 *
 *  client -> host : join, call-request, offer, ice, hangup, media
 *  host -> client : joined, reject-join, call-accept, call-reject, answer, ice, hangup, media
 */
object Msg {
    const val JOIN = "join"
    const val JOINED = "joined"
    const val REJECT_JOIN = "reject-join"
    const val CALL_REQUEST = "call-request"
    const val CALL_ACCEPT = "call-accept"
    const val CALL_REJECT = "call-reject"
    const val OFFER = "offer"
    const val ANSWER = "answer"
    const val ICE = "ice"
    const val HANGUP = "hangup"
    const val MEDIA = "media"

    fun build(type: String, vararg fields: Pair<String, Any?>): String {
        val o = JSONObject().put("t", type)
        for ((k, v) in fields) if (v != null) o.put(k, v)
        return o.toString()
    }

    fun parse(raw: String): JSONObject? = try { JSONObject(raw) } catch (e: Exception) { null }
}
