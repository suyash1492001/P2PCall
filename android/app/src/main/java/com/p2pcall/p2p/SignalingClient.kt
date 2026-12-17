package com.p2pcall.p2p

import android.util.Log
import org.java_websocket.client.WebSocketClient
import org.java_websocket.drafts.Draft_6455
import org.java_websocket.handshake.ServerHandshake
import java.net.URI

class SignalingClient(
    uri: URI,
    private val cb: Callback
) : WebSocketClient(
    uri,
    Draft_6455(),
    emptyMap<String, String>(),
    5000
) {

    interface Callback {
        fun onOpen()
        fun onMessage(text: String)
        fun onClosed(reason: String)
    }

    init {
        connectionLostTimeout = 6
        isTcpNoDelay = true
    }

    override fun onOpen(handshakedata: ServerHandshake?) {
        cb.onOpen()
    }

    override fun onMessage(message: String?) {
        if (message != null) {
            cb.onMessage(message)
        }
    }

    override fun onClose(
        code: Int,
        reason: String?,
        remote: Boolean
    ) {
        cb.onClosed("code=$code reason=${reason ?: ""} remote=$remote")
    }

    override fun onError(ex: Exception?) {
        Log.w(TAG, "client error: ${ex?.message}")
    }

    companion object {
        private const val TAG = "P2PCall/Client"
    }
}
