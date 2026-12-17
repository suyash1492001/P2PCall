package com.p2pcall.p2p

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.core.content.ContextCompat
import org.java_websocket.WebSocket
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import java.net.URI
import java.util.UUID

/**
 * Single source of truth for the app: signaling connection, call state machine, media engine,
 * audio session and lifecycle. Every mutation happens on ONE worker thread ("p2p-call"), so there
 * are no locks and no races between WebSocket threads, WebRTC threads, NSD threads and the UI.
 * Public methods may be called from any thread; they hop onto the worker.
 *
 * Roles: HOST runs the WebSocket signaling server, CLIENT connects to it. The CLIENT is always
 * the one that places the call and creates SDP offers (including ICE-restart offers).
 */
object CallManager {
    private const val TAG = "P2PCall/Manager"
    const val DEFAULT_PORT = 8765
    private const val MAX_RECONNECT_ATTEMPTS = 10
    private const val RING_TIMEOUT_OUT_MS = 45_000L
    private const val RING_TIMEOUT_IN_MS = 60_000L
    private const val NEGOTIATION_TIMEOUT_MS = 20_000L
    private const val MEDIA_GRACE_MS = 30_000L
    private const val BACKGROUND_DEBOUNCE_MS = 400L

    interface EventSink { fun emit(event: String, data: Map<String, Any?>) }
    interface Result {
        fun ok(data: Map<String, Any?>?)
        fun fail(code: String, message: String)
    }

    enum class Role { NONE, HOST, CLIENT }
    enum class ConnState { IDLE, STARTING, LISTENING, CONNECTING, CONNECTED, RECONNECTING, FAILED }
    enum class CallState { IDLE, OUTGOING, INCOMING, CONNECTING, ACTIVE, RECONNECTING }
    private data class Target(val ip: String, val port: Int, val room: String)

    // ---- infrastructure -------------------------------------------------------------------
    private lateinit var appCtx: Context
    private lateinit var handler: Handler
    private var initialized = false
    @Volatile private var sink: EventSink? = null

    // ---- state (worker thread only) -------------------------------------------------------
    private var role = Role.NONE
    private var conn = ConnState.IDLE
    private var call = CallState.IDLE
    private var roomId: String? = null
    private var port = DEFAULT_PORT
    private var remoteAddress: String? = null
    private var remoteName: String? = null
    private var lastError: String? = null
    private var reconnectAttempt = 0
    private var networkAvailable = true
    private var micMuted = false
    private var cameraOn = true
    private var frontCamera = true
    private var speakerOn = true
    private var remoteMicMuted = false
    private var remoteCameraOn = true
    private var interrupted = false
    private var inBackground = false
    private var discovering = false
    private var hosts: List<NsdHelper.HostInfo> = emptyList()

    // host
    private var server: SignalingServer? = null
    private var serverGen = 0
    private var activeSocket: WebSocket? = null
    private var clientId: String? = null
    private var pendingStart: Result? = null
    private var hostNsd: NsdHelper? = null

    // client
    private var client: SignalingClient? = null
    private var clientGen = 0
    private var target: Target? = null
    private var cid: String = ""
    private var everJoined = false
    private var pendingConnect: Result? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var discoveryNsd: NsdHelper? = null

    // media
    private var media: MediaEngine? = null
    private var mediaToken = 0
    private var audio: AudioRouter? = null
    private val pendingIce = ArrayList<IceCandidate>()
    private var remoteDescSet = false
    private var everConnected = false
    private var pcConnected = false

    // timers
    private var callTimer: Runnable? = null
    private val restartRunnable = Runnable { onRestartTimer() }
    private val reconnectRunnable = Runnable { if (role == Role.CLIENT && conn == ConnState.RECONNECTING) clientConnect() }
    private val backgroundRunnable = Runnable {
        if (!inBackground) {
            inBackground = true
            applyCameraState()
            sendMediaState()
            emitState()
        }
    }

    // =======================================================================================
    // Lifecycle of the singleton
    // =======================================================================================

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        appCtx = context.applicationContext
        val thread = HandlerThread("p2p-call").also { it.start() }
        handler = Handler(thread.looper)
        initialized = true
    }

    fun attach(s: EventSink) { sink = s }
    fun detach(s: EventSink) { if (sink === s) sink = null }

    /** Ends any call, stops server / client / discovery and releases every resource. */
    fun shutdown() {
        if (!initialized) return
        handler.post { fullReset() }
    }

    // =======================================================================================
    // Public API (called from the React Native module)
    // =======================================================================================

    fun getState(res: Result) { handler.post { res.ok(snapshot()) } }

    fun hasPermissions(): Boolean = perm(Manifest.permission.CAMERA) && perm(Manifest.permission.RECORD_AUDIO)

    // ---- Host -----------------------------------------------------------------------------

    fun startLocalServer(requestedPort: Int, res: Result) {
        handler.post {
            if (role != Role.NONE) { res.fail("E_STATE", "Already active as ${role.name.lowercase()}. Stop first."); return@post }
            val p = if (requestedPort in 1024..65535) requestedPort else DEFAULT_PORT
            role = Role.HOST
            conn = ConnState.STARTING
            port = p
            roomId = NetUtils.generateRoomId()
            lastError = null
            pendingStart = res
            val gen = ++serverGen
            val srv = SignalingServer(p, object : SignalingServer.Callback {
                override fun onStarted() { handler.post { if (gen == serverGen) onServerStarted() } }
                override fun onStartFailed(e: Exception) { handler.post { if (gen == serverGen) onServerFailed(e) } }
                override fun onMessage(ws: WebSocket, text: String) { handler.post { if (gen == serverGen) hostOnMessage(ws, text) } }
                override fun onClosed(ws: WebSocket) { handler.post { if (gen == serverGen) hostOnClosed(ws) } }
            })
            server = srv
            emitState()
            try { srv.start() } catch (e: Exception) { onServerFailed(e) }
        }
    }

    fun stopLocalServer(res: Result) {
        handler.post {
            if (role == Role.HOST) stopHost()
            res.ok(snapshot())
        }
    }

    // ---- Client ---------------------------------------------------------------------------

    fun startDiscovery(res: Result) {
        handler.post {
            if (discoveryNsd == null) {
                discoveryNsd = NsdHelper(appCtx) { list -> handler.post { hosts = list; emitState() } }
            }
            discovering = true
            discoveryNsd?.startDiscovery()
            emitState()
            res.ok(null)
        }
    }

    fun stopDiscovery(res: Result?) {
        handler.post {
            stopDiscoveryInternal()
            emitState()
            res?.ok(null)
        }
    }

    fun connectToHost(ip: String, requestedPort: Int, room: String, res: Result) {
        handler.post {
            if (role != Role.NONE) { res.fail("E_STATE", "Already active as ${role.name.lowercase()}. Disconnect first."); return@post }
            val cleanIp = ip.trim()
            val cleanRoom = room.trim().uppercase()
            if (cleanIp.isEmpty() || !cleanIp.matches(Regex("[A-Za-z0-9.\\-]+"))) { res.fail("E_BAD_ADDRESS", "Enter a valid host IP address"); return@post }
            if (cleanRoom.isEmpty()) { res.fail("E_BAD_ROOM", "Enter the room ID shown on the host"); return@post }
            val p = if (requestedPort in 1..65535) requestedPort else DEFAULT_PORT
            role = Role.CLIENT
            conn = ConnState.CONNECTING
            target = Target(cleanIp, p, cleanRoom)
            roomId = cleanRoom
            port = p
            cid = UUID.randomUUID().toString()
            everJoined = false
            reconnectAttempt = 0
            lastError = null
            pendingConnect = res
            registerNetworkCallback()
            emitState()
            clientConnect()
        }
    }

    /** Manual retry after FAILED (or to skip the backoff while RECONNECTING). */
    fun reconnect(res: Result) {
        handler.post {
            if (role != Role.CLIENT || target == null) { res.fail("E_STATE", "Not in client mode"); return@post }
            reconnectAttempt = 0
            lastError = null
            conn = if (everJoined) ConnState.RECONNECTING else ConnState.CONNECTING
            emitState()
            clientConnect()
            res.ok(null)
        }
    }

    fun disconnect(res: Result) {
        handler.post {
            if (role == Role.CLIENT) disconnectClient()
            res.ok(snapshot())
        }
    }

    // ---- Call control ---------------------------------------------------------------------

    fun startVideoCall(res: Result) {
        handler.post {
            if (role != Role.CLIENT || conn != ConnState.CONNECTED) { res.fail("E_STATE", "Connect to a host first"); return@post }
            if (call != CallState.IDLE) { res.fail("E_STATE", "A call is already in progress"); return@post }
            if (!hasPermissions()) { res.fail("E_PERMISSION", "Camera and microphone permissions are required"); return@post }
            call = CallState.OUTGOING
            send(Msg.build(Msg.CALL_REQUEST))
            armCallTimer(RING_TIMEOUT_OUT_MS) { endCallInternal("timeout", true) }
            emitState()
            res.ok(null)
        }
    }

    fun acceptCall(res: Result) {
        handler.post {
            if (role != Role.HOST || call != CallState.INCOMING) { res.fail("E_STATE", "No incoming call"); return@post }
            if (!hasPermissions()) { res.fail("E_PERMISSION", "Camera and microphone permissions are required"); return@post }
            cancelCallTimer()
            call = CallState.CONNECTING
            if (!startMedia()) {
                send(Msg.build(Msg.CALL_REJECT, "reason" to "media-error"))
                call = CallState.IDLE
                emitState()
                res.fail("E_MEDIA", lastError ?: "Could not start camera/microphone")
                return@post
            }
            send(Msg.build(Msg.CALL_ACCEPT))
            armCallTimer(NEGOTIATION_TIMEOUT_MS) { endCallInternal("connection-failed", true) }
            emitState()
            res.ok(null)
        }
    }

    fun rejectCall(res: Result) {
        handler.post {
            if (role != Role.HOST || call != CallState.INCOMING) { res.fail("E_STATE", "No incoming call"); return@post }
            cancelCallTimer()
            send(Msg.build(Msg.CALL_REJECT, "reason" to "declined"))
            call = CallState.IDLE
            emitState()
            res.ok(null)
        }
    }

    fun endCall(res: Result) {
        handler.post {
            if (call == CallState.IDLE) { res.ok(null); return@post }
            endCallInternal("local", true)
            res.ok(null)
        }
    }

    fun toggleMicrophone(res: Result) {
        handler.post {
            if (media == null) { res.fail("E_NO_CALL", "No active call"); return@post }
            micMuted = !micMuted
            applyMicState()
            sendMediaState()
            emitState()
            res.ok(mapOf("muted" to micMuted))
        }
    }

    fun toggleCamera(res: Result) {
        handler.post {
            if (media == null) { res.fail("E_NO_CALL", "No active call"); return@post }
            cameraOn = !cameraOn
            applyCameraState()
            sendMediaState()
            emitState()
            res.ok(mapOf("cameraOn" to cameraOn))
        }
    }

    fun switchCamera(res: Result) {
        handler.post {
            val m = media
            if (m == null) { res.fail("E_NO_CALL", "No active call"); return@post }
            if (!cameraOn || inBackground) { res.fail("E_CAMERA_OFF", "Turn the camera on first"); return@post }
            m.switchCamera(
                onDone = { front -> handler.post { frontCamera = front; emitState(); res.ok(mapOf("frontCamera" to front)) } },
                onError = { err -> handler.post { res.fail("E_SWITCH", err) } }
            )
        }
    }

    fun setSpeaker(on: Boolean, res: Result) {
        handler.post {
            if (audio == null) { res.fail("E_NO_CALL", "No active call"); return@post }
            speakerOn = on
            audio?.setSpeaker(on)
            emitState()
            res.ok(mapOf("speakerOn" to on))
        }
    }

    /** Called by the module on activity pause/resume. Video pauses in background; audio continues. */
    fun onAppForeground(foreground: Boolean) {
        if (!initialized) return
        handler.post {
            handler.removeCallbacks(backgroundRunnable)
            if (!foreground) {
                if (call != CallState.IDLE) handler.postDelayed(backgroundRunnable, BACKGROUND_DEBOUNCE_MS)
                return@post
            }
            if (inBackground) {
                inBackground = false
                applyCameraState()
                sendMediaState()
            }
            val a = audio
            if (a != null && a.requestFocus() && interrupted) onAudioInterruption(false, "regained")
            // The socket may have died while we were suspended in the background.
            if (role == Role.CLIENT && (conn == ConnState.FAILED || conn == ConnState.RECONNECTING) && everJoined) reconnectNow()
            emitState()
        }
    }

    // =======================================================================================
    // Host internals
    // =======================================================================================

    private fun onServerStarted() {
        conn = ConnState.LISTENING
        val room = roomId ?: return
        hostNsd = NsdHelper(appCtx) { }.also { it.register(room, port, Build.MODEL) }
        pendingStart?.ok(snapshot())
        pendingStart = null
        emitState()
    }

    private fun onServerFailed(e: Exception) {
        Log.w(TAG, "server failed: ${e.message}")
        val msg = "Could not start server on port $port: ${e.message ?: "unknown error"}"
        val pending = pendingStart
        pendingStart = null
        if (pending != null) {
            fullHostCleanup()
            lastError = msg
            pending.fail("E_SERVER", msg)
        } else {
            // The server died while running.
            endCallInternal("network-lost", false)
            fullHostCleanup()
            lastError = "Server stopped unexpectedly: ${e.message ?: ""}"
            sink?.emit("onError", mapOf("code" to "E_SERVER", "message" to (lastError ?: "")))
        }
        emitState()
    }

    private fun stopHost() {
        if (call != CallState.IDLE) endCallInternal("local", true)
        fullHostCleanup()
        emitState()
    }

    private fun fullHostCleanup() {
        serverGen++ // invalidates late callbacks
        val s = server
        server = null
        val ws = activeSocket
        activeSocket = null
        try { ws?.close() } catch (_: Exception) {}
        try { hostNsd?.release() } catch (_: Exception) {}
        hostNsd = null
        try { s?.stop(500) } catch (_: Exception) {}
        clientId = null
        role = Role.NONE
        conn = ConnState.IDLE
        remoteAddress = null
        remoteName = null
        roomId = null
    }

    private fun hostOnMessage(ws: WebSocket, raw: String) {
        val m = Msg.parse(raw) ?: return
        val type = m.optString("t")
        if (type == Msg.JOIN) { hostHandleJoin(ws, m); return }
        if (ws !== activeSocket) return // ignore anything from sockets that never joined
        handlePeerMessage(type, m)
    }

    private fun hostHandleJoin(ws: WebSocket, m: JSONObject) {
        val room = m.optString("room").uppercase()
        val newCid = m.optString("cid")
        if (room != roomId) {
            ws.send(Msg.build(Msg.REJECT_JOIN, "reason" to "bad-room"))
            ws.close()
            return
        }
        val existing = activeSocket
        if (existing != null && existing !== ws && existing.isOpen && clientId != newCid) {
            ws.send(Msg.build(Msg.REJECT_JOIN, "reason" to "busy"))
            ws.close()
            return
        }
        val resumed = clientId != null && clientId == newCid
        if (!resumed && call != CallState.IDLE) endCallInternal("peer-changed", false)
        if (existing != null && existing !== ws) {
            activeSocket = null
            try { existing.close() } catch (_: Exception) {}
        }
        activeSocket = ws
        clientId = newCid
        remoteName = m.optString("name").ifEmpty { null }
        remoteAddress = ws.remoteSocketAddress?.address?.hostAddress
        conn = ConnState.CONNECTED
        ws.send(
            Msg.build(
                Msg.JOINED,
                "room" to roomId, "resumed" to resumed,
                "hostName" to Build.MODEL, "callActive" to (call != CallState.IDLE)
            )
        )
        emitState()
    }

    private fun hostOnClosed(ws: WebSocket) {
        if (ws !== activeSocket) return // a replaced/rejected socket, not our peer
        activeSocket = null
        if (conn == ConnState.CONNECTED) conn = ConnState.LISTENING
        when (call) {
            CallState.INCOMING -> {
                cancelCallTimer()
                call = CallState.IDLE
                sink?.emit("onCallEnded", mapOf("reason" to "caller-disconnected"))
            }
            CallState.CONNECTING, CallState.ACTIVE, CallState.RECONNECTING -> {
                // Keep the call: media may survive, and the client will try to rejoin (ICE restart).
                if (!pcConnected) {
                    call = CallState.RECONNECTING
                    armCallTimer(MEDIA_GRACE_MS) { endCallInternal("network-lost", false) }
                }
            }
            else -> Unit
        }
        emitState()
    }

    // =======================================================================================
    // Client internals
    // =======================================================================================

    private fun clientConnect() {
        val t = target ?: return
        handler.removeCallbacks(reconnectRunnable)
        closeClientSocket()
        val gen = ++clientGen
        val uri = try { URI("ws://${t.ip}:${t.port}") } catch (e: Exception) { failClient("Invalid host address"); return }
        val c = SignalingClient(uri, object : SignalingClient.Callback {
            override fun onOpen() {
                handler.post {
                    if (gen != clientGen) return@post
                    send(Msg.build(Msg.JOIN, "room" to t.room, "cid" to cid, "name" to Build.MODEL))
                }
            }
            override fun onMessage(text: String) { handler.post { if (gen == clientGen) clientOnMessage(text) } }
            override fun onClosed(reason: String) { handler.post { if (gen == clientGen) clientLost(reason) } }
        })
        client = c
        try { c.connect() } catch (e: Exception) { clientLost("connect threw: ${e.message}") }
    }

    private fun closeClientSocket() {
        clientGen++ // ignore callbacks from the socket we're dropping
        val c = client
        client = null
        try { c?.close() } catch (_: Exception) {}
    }

    private fun clientOnMessage(raw: String) {
        val m = Msg.parse(raw) ?: return
        when (val type = m.optString("t")) {
            Msg.JOINED -> clientHandleJoined(m)
            Msg.REJECT_JOIN -> {
                val text = when (m.optString("reason")) {
                    "bad-room" -> "Wrong room ID"
                    "busy" -> "The host already has another device connected"
                    else -> "The host refused the connection"
                }
                closeClientSocket()
                failClient(text)
            }
            else -> handlePeerMessage(type, m)
        }
    }

    private fun clientHandleJoined(m: JSONObject) {
        everJoined = true
        reconnectAttempt = 0
        lastError = null
        conn = ConnState.CONNECTED
        remoteName = m.optString("hostName").ifEmpty { null }
        remoteAddress = target?.ip
        pendingConnect?.ok(snapshot())
        pendingConnect = null
        if (media != null) {
            if (!m.optBoolean("callActive")) endCallInternal("remote", false)
            else if (!pcConnected) iceRestart()
        }
        emitState()
    }

    private fun clientLost(reason: String) {
        Log.d(TAG, "client socket closed: $reason")
        when (conn) {
            ConnState.CONNECTING -> {
                val t = target
                failClient("Could not reach the host at ${t?.ip}:${t?.port}. Check that both devices are on the same Wi-Fi/hotspot.")
            }
            ConnState.CONNECTED -> {
                conn = ConnState.RECONNECTING
                reconnectAttempt = 0
                if (call == CallState.OUTGOING) {
                    cancelCallTimer()
                    call = CallState.IDLE
                    sink?.emit("onCallEnded", mapOf("reason" to "signaling-lost"))
                }
                scheduleReconnect()
            }
            ConnState.RECONNECTING -> scheduleReconnect()
            else -> Unit
        }
        emitState()
    }

    private fun scheduleReconnect() {
        reconnectAttempt++
        if (reconnectAttempt > MAX_RECONNECT_ATTEMPTS) {
            conn = ConnState.FAILED
            lastError = "Lost the connection to the host. Tap Reconnect to try again."
            return
        }
        val delay = minOf(8_000L, 1_000L shl minOf(reconnectAttempt - 1, 3))
        handler.removeCallbacks(reconnectRunnable)
        handler.postDelayed(reconnectRunnable, delay)
    }

    private fun reconnectNow() {
        if (role != Role.CLIENT || target == null) return
        handler.removeCallbacks(reconnectRunnable)
        if (conn == ConnState.FAILED) { conn = ConnState.RECONNECTING; reconnectAttempt = 0 }
        if (conn == ConnState.RECONNECTING) clientConnect()
    }

    private fun failClient(message: String) {
        conn = ConnState.FAILED
        lastError = message
        pendingConnect?.fail("E_CONNECT", message)
        pendingConnect = null
        emitState()
    }

    private fun disconnectClient() {
        if (call != CallState.IDLE) endCallInternal("local", true)
        handler.removeCallbacks(reconnectRunnable)
        closeClientSocket()
        unregisterNetworkCallback()
        pendingConnect?.fail("E_CANCELLED", "Disconnected")
        pendingConnect = null
        target = null
        role = Role.NONE
        conn = ConnState.IDLE
        everJoined = false
        reconnectAttempt = 0
        remoteAddress = null
        remoteName = null
        roomId = null
        lastError = null
        emitState()
    }

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        try {
            val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handler.post {
                        networkAvailable = true
                        // Wi-Fi is back: don't wait for the backoff timer.
                        if (role == Role.CLIENT && everJoined && (conn == ConnState.RECONNECTING || conn == ConnState.FAILED)) reconnectNow()
                        emitState()
                    }
                }
                override fun onLost(network: Network) { handler.post { networkAvailable = false; emitState() } }
            }
            val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            cm.registerNetworkCallback(req, cb)
            netCallback = cb
        } catch (e: Exception) {
            Log.w(TAG, "network callback failed: ${e.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = netCallback ?: return
        netCallback = null
        try { (appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb) } catch (_: Exception) {}
        networkAvailable = true
    }

    private fun stopDiscoveryInternal() {
        discovering = false
        try { discoveryNsd?.release() } catch (_: Exception) {}
        discoveryNsd = null
        hosts = emptyList()
    }

    // =======================================================================================
    // Messages common to both roles
    // =======================================================================================

    private fun handlePeerMessage(type: String, m: JSONObject) {
        when (type) {
            Msg.CALL_REQUEST -> onCallRequest()
            Msg.CALL_ACCEPT -> onCallAccepted()
            Msg.CALL_REJECT -> onCallRejected(m.optString("reason", "declined"))
            Msg.OFFER -> onOffer(m.optString("sdp"))
            Msg.ANSWER -> onAnswer(m.optString("sdp"))
            Msg.ICE -> onRemoteIce(m)
            Msg.HANGUP -> onHangup()
            Msg.MEDIA -> onRemoteMedia(m)
        }
    }

    private fun onCallRequest() {
        if (role != Role.HOST) return
        if (call != CallState.IDLE) { send(Msg.build(Msg.CALL_REJECT, "reason" to "busy")); return }
        call = CallState.INCOMING
        armCallTimer(RING_TIMEOUT_IN_MS) {
            send(Msg.build(Msg.CALL_REJECT, "reason" to "timeout"))
            call = CallState.IDLE
            sink?.emit("onCallEnded", mapOf("reason" to "timeout"))
            emitState()
        }
        emitState()
        sink?.emit("onIncomingCall", mapOf("from" to (remoteName ?: remoteAddress ?: "Unknown device"), "address" to remoteAddress))
    }

    private fun onCallAccepted() {
        if (role != Role.CLIENT || call != CallState.OUTGOING) return
        cancelCallTimer()
        call = CallState.CONNECTING
        if (!startMedia()) {
            send(Msg.build(Msg.HANGUP, "reason" to "media-error"))
            call = CallState.IDLE
            sink?.emit("onCallEnded", mapOf("reason" to "media-error"))
            emitState()
            return
        }
        armCallTimer(NEGOTIATION_TIMEOUT_MS) { endCallInternal("connection-failed", true) }
        emitState()
        sendOffer(iceRestart = false)
    }

    private fun onCallRejected(reason: String) {
        if (role != Role.CLIENT || call != CallState.OUTGOING) return
        cancelCallTimer()
        call = CallState.IDLE
        sink?.emit("onCallRejected", mapOf("reason" to reason))
        emitState()
    }

    private fun onOffer(sdp: String) {
        val m = media ?: return
        val token = mediaToken
        remoteDescSet = false
        m.handleOffer(
            sdp,
            onRemoteSet = { handler.post { if (token == mediaToken) { remoteDescSet = true; flushIce() } } },
            onAnswer = { answer -> handler.post { if (token == mediaToken) send(Msg.build(Msg.ANSWER, "sdp" to answer)) } },
            onError = { e -> handler.post { if (token == mediaToken) negotiationFailed(e) } }
        )
    }

    private fun onAnswer(sdp: String) {
        val m = media ?: return
        val token = mediaToken
        m.handleAnswer(
            sdp,
            onRemoteSet = { handler.post { if (token == mediaToken) { remoteDescSet = true; flushIce() } } },
            onError = { e -> handler.post { if (token == mediaToken) negotiationFailed(e) } }
        )
    }

    private fun onRemoteIce(m: JSONObject) {
        val engine = media ?: return
        val c = IceCandidate(m.optString("mid"), m.optInt("idx"), m.optString("cand"))
        if (remoteDescSet) engine.addRemoteCandidate(c) else pendingIce.add(c)
    }

    private fun flushIce() {
        val engine = media ?: return
        for (c in pendingIce) engine.addRemoteCandidate(c)
        pendingIce.clear()
    }

    private fun onHangup() {
        if (call == CallState.IDLE) return
        val reason = if (call == CallState.INCOMING) "caller-cancelled" else "remote"
        endCallInternal(reason, false)
    }

    private fun onRemoteMedia(m: JSONObject) {
        remoteMicMuted = !m.optBoolean("mic", true)
        remoteCameraOn = m.optBoolean("cam", true)
        emitState()
    }

    private fun negotiationFailed(detail: String) {
        Log.w(TAG, "negotiation failed: $detail")
        sink?.emit("onError", mapOf("code" to "E_NEGOTIATION", "message" to detail))
        endCallInternal("connection-failed", true)
    }

    // =======================================================================================
    // Media / call lifecycle
    // =======================================================================================

    private fun startMedia(): Boolean {
        if (media != null) return true
        micMuted = false; cameraOn = true; frontCamera = true; speakerOn = true
        remoteMicMuted = false; remoteCameraOn = true; interrupted = false
        pendingIce.clear(); remoteDescSet = false; everConnected = false; pcConnected = false
        val token = ++mediaToken

        startForegroundService()
        val router = AudioRouter(appCtx) { active, reason -> handler.post { if (token == mediaToken) onAudioInterruption(active, reason) } }
        router.start()
        audio = router

        val engine = MediaEngine(appCtx, EglProvider.egl, object : MediaEngine.Listener {
            override fun onLocalIceCandidate(c: IceCandidate) {
                handler.post {
                    if (token != mediaToken) return@post
                    send(Msg.build(Msg.ICE, "mid" to c.sdpMid, "idx" to c.sdpMLineIndex, "cand" to c.sdp))
                }
            }
            override fun onPeerConnectionState(state: PeerConnection.PeerConnectionState) {
                handler.post { if (token == mediaToken) onPcState(state) }
            }
            override fun onError(message: String) {
                handler.post {
                    if (token == mediaToken) sink?.emit("onError", mapOf("code" to "E_MEDIA", "message" to message))
                }
            }
        })
        try {
            engine.start()
        } catch (e: Throwable) {
            Log.e(TAG, "media start failed", e)
            lastError = e.message ?: "Could not start camera/microphone"
            engine.stop()
            router.stop()
            audio = null
            stopForegroundService()
            mediaToken++
            sink?.emit("onError", mapOf("code" to "E_MEDIA", "message" to (lastError ?: "")))
            return false
        }
        media = engine
        return true
    }

    private fun sendOffer(iceRestart: Boolean) {
        val m = media ?: return
        val token = mediaToken
        if (iceRestart) remoteDescSet = false
        m.createOffer(
            iceRestart,
            onOffer = { sdp -> handler.post { if (token == mediaToken) send(Msg.build(Msg.OFFER, "sdp" to sdp, "restart" to iceRestart)) } },
            onError = { e -> handler.post { if (token == mediaToken) negotiationFailed(e) } }
        )
    }

    private fun onPcState(state: PeerConnection.PeerConnectionState) {
        when (state) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                pcConnected = true
                everConnected = true
                cancelCallTimer()
                handler.removeCallbacks(restartRunnable)
                if (call != CallState.ACTIVE) {
                    call = CallState.ACTIVE
                    sendMediaState()
                }
                emitState()
            }
            PeerConnection.PeerConnectionState.DISCONNECTED -> {
                pcConnected = false
                if (everConnected) {
                    call = CallState.RECONNECTING
                    armCallTimer(MEDIA_GRACE_MS) { endCallInternal("network-lost", true) }
                    scheduleIceRestart(3_000) // DISCONNECTED often self-heals; give it a moment
                    emitState()
                }
            }
            PeerConnection.PeerConnectionState.FAILED -> {
                pcConnected = false
                if (!everConnected) {
                    // Never got media flowing: typically AP/client isolation or a firewall.
                    endCallInternal("connection-failed", true)
                } else {
                    call = CallState.RECONNECTING
                    armCallTimer(MEDIA_GRACE_MS) { endCallInternal("network-lost", true) }
                    scheduleIceRestart(500)
                    emitState()
                }
            }
            else -> Unit
        }
    }

    private fun scheduleIceRestart(delayMs: Long) {
        if (role != Role.CLIENT) return // the client is the offerer; the host just answers
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, delayMs)
    }

    private fun onRestartTimer() {
        if (media == null || pcConnected || call != CallState.RECONNECTING) return
        if (conn == ConnState.CONNECTED) iceRestart()
        // Keep trying every few seconds until the media grace period ends the call.
        handler.postDelayed(restartRunnable, 6_000)
    }

    private fun iceRestart() {
        if (role != Role.CLIENT || media == null) return
        Log.d(TAG, "ICE restart")
        sendOffer(iceRestart = true)
    }

    private fun onAudioInterruption(active: Boolean, reason: String) {
        if (media == null || interrupted == active) return
        interrupted = active
        applyMicState()
        sendMediaState()
        sink?.emit("onAudioInterruption", mapOf("active" to active, "reason" to reason))
        emitState()
    }

    private fun applyMicState() { media?.setMicEnabled(!micMuted && !interrupted) }
    private fun applyCameraState() { media?.setCameraEnabled(cameraOn && !inBackground) }

    private fun sendMediaState() {
        if (media == null) return
        send(Msg.build(Msg.MEDIA, "mic" to (!micMuted && !interrupted), "cam" to (cameraOn && !inBackground)))
    }

    /** Ends the call from any state, releases ALL media resources, optionally tells the peer. */
    private fun endCallInternal(reason: String, notifyPeer: Boolean) {
        if (call == CallState.IDLE && media == null) return
        if (notifyPeer) send(Msg.build(Msg.HANGUP, "reason" to reason))
        teardownMedia()
        call = CallState.IDLE
        sink?.emit("onCallEnded", mapOf("reason" to reason))
        emitState()
    }

    private fun teardownMedia() {
        cancelCallTimer()
        handler.removeCallbacks(restartRunnable)
        mediaToken++ // invalidates every in-flight WebRTC callback
        val m = media
        media = null
        m?.stop()
        audio?.stop()
        audio = null
        stopForegroundService()
        VideoSinks.local.clear()
        VideoSinks.remote.clear()
        pendingIce.clear()
        remoteDescSet = false
        everConnected = false
        pcConnected = false
        interrupted = false
        micMuted = false; cameraOn = true; frontCamera = true
        remoteMicMuted = false; remoteCameraOn = true
    }

    private fun fullReset() {
        if (call != CallState.IDLE || media != null) endCallInternal("local", true)
        if (role == Role.HOST) fullHostCleanup()
        if (role == Role.CLIENT) disconnectClient()
        stopDiscoveryInternal()
        handler.removeCallbacksAndMessages(null)
        pendingStart = null
        pendingConnect = null
        role = Role.NONE
        conn = ConnState.IDLE
        call = CallState.IDLE
        inBackground = false
    }

    // =======================================================================================
    // Helpers
    // =======================================================================================

    private fun armCallTimer(ms: Long, action: () -> Unit) {
        cancelCallTimer()
        val r = Runnable { callTimer = null; action() }
        callTimer = r
        handler.postDelayed(r, ms)
    }

    private fun cancelCallTimer() {
        callTimer?.let { handler.removeCallbacks(it) }
        callTimer = null
    }

    private fun send(text: String): Boolean = try {
        when (role) {
            Role.HOST -> activeSocket?.takeIf { it.isOpen }?.let { it.send(text); true } ?: false
            Role.CLIENT -> client?.takeIf { it.isOpen }?.let { it.send(text); true } ?: false
            Role.NONE -> false
        }
    } catch (e: Exception) {
        Log.w(TAG, "send failed: ${e.message}")
        false
    }

    private fun perm(p: String) = ContextCompat.checkSelfPermission(appCtx, p) == PackageManager.PERMISSION_GRANTED

    private fun startForegroundService() {
        try {
            ContextCompat.startForegroundService(appCtx, Intent(appCtx, CallService::class.java))
        } catch (e: Exception) {
            Log.w(TAG, "foreground service not started: ${e.message}")
        }
    }

    private fun stopForegroundService() {
        try { appCtx.stopService(Intent(appCtx, CallService::class.java)) } catch (_: Exception) {}
    }

    private fun emitState() { sink?.emit("onStateChanged", snapshot()) }

    private fun snapshot(): Map<String, Any?> = mapOf(
        "role" to role.name.lowercase(),
        "connection" to conn.name.lowercase(),
        "call" to call.name.lowercase(),
        "roomId" to roomId,
        "port" to port,
        "addresses" to (if (role == Role.HOST) NetUtils.localIpv4().map { mapOf("iface" to it.iface, "ip" to it.ip) } else emptyList<Any>()),
        "remoteAddress" to remoteAddress,
        "remoteName" to remoteName,
        "reconnectAttempt" to reconnectAttempt,
        "maxReconnectAttempts" to MAX_RECONNECT_ATTEMPTS,
        "networkAvailable" to networkAvailable,
        "error" to lastError,
        "micMuted" to micMuted,
        "cameraOn" to cameraOn,
        "frontCamera" to frontCamera,
        "speakerOn" to speakerOn,
        "remoteMicMuted" to remoteMicMuted,
        "remoteCameraOn" to remoteCameraOn,
        "interrupted" to interrupted,
        "inBackground" to inBackground,
        "discovering" to discovering,
        "hosts" to hosts.map { mapOf("name" to it.name, "host" to it.host, "port" to it.port, "roomId" to it.roomId) },
        "permissions" to mapOf(
            "camera" to perm(Manifest.permission.CAMERA),
            "microphone" to perm(Manifest.permission.RECORD_AUDIO)
        )
    )
}
