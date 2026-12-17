package com.p2pcall.p2p

import android.util.Log
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress

/** Thin wrapper around an embedded WebSocket server. All callbacks fire on library threads. */
class SignalingServer(port: Int, private val cb: Callback) : WebSocketServer(InetSocketAddress(port)) {

    interface Callback {
        fun onStarted()
        fun onStartFailed(e: Exception)
        fun onMessage(ws: WebSocket, text: String)
        fun onClosed(ws: WebSocket)
    }

    init {
        isReuseAddr = true
        // Built-in ping/pong: a silently dead peer (Wi-Fi switched off) is detected in ~6-12s.
        connectionLostTimeout = 6
    }

    override fun onStart() = cb.onStarted()

    override fun onOpen(conn: WebSocket?, handshake: ClientHandshake?) {
        Log.d(TAG, "socket opened from ${conn?.remoteSocketAddress}")
    }

    override fun onClose(conn: WebSocket?, code: Int, reason: String?, remote: Boolean) {
        if (conn != null) cb.onClosed(conn)
    }

    override fun onMessage(conn: WebSocket?, message: String?) {
        if (conn != null && message != null) cb.onMessage(conn, message)
    }

    override fun onError(conn: WebSocket?, ex: Exception?) {
        Log.w(TAG, "server error: ${ex?.message}")
        // conn == null means a fatal server-level error (e.g. port already in use).
        if (conn == null) cb.onStartFailed(ex ?: Exception("unknown server error"))
    }

    companion object {
        private const val TAG = "P2PCall/Server"
    }
}
