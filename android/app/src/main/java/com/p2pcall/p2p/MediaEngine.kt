package com.p2pcall.p2p

import android.content.Context
import android.util.Log
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * Everything WebRTC for exactly one call: factory, audio/video tracks, Camera2 capturer and the
 * PeerConnection. Created when a call is accepted and fully disposed by [stop] when it ends, so
 * camera, microphone and native memory are never held outside a call.
 *
 * No STUN/TURN servers are configured (empty ICE server list): only host candidates are gathered,
 * which is exactly what a same-LAN / same-hotspot call needs.
 */
class MediaEngine(
    private val context: Context,
    private val egl: EglBase,
    private val listener: Listener
) {
    interface Listener {
        fun onLocalIceCandidate(c: IceCandidate)
        fun onPeerConnectionState(state: PeerConnection.PeerConnectionState)
        fun onError(message: String)
    }

    private var factory: PeerConnectionFactory? = null
    private var adm: JavaAudioDeviceModule? = null
    private var pc: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var capturing = false
    private var stopped = false

    @Volatile
    var isFrontCamera = true
        private set

    // ---------------------------------------------------------------------------------------

    @Synchronized
    fun start() {
        ensureGlobalInit(context)

        adm = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        // disableNetworkMonitor: libwebrtc's Android network monitor only knows networks registered
        // with ConnectivityManager and would skip Wi-Fi hotspot ("ap0"/"swlan0") interfaces.
        // For a LAN-only call we want every interface enumerated.
        val options = PeerConnectionFactory.Options().apply { disableNetworkMonitor = true }

        val f = PeerConnectionFactory.builder()
            .setOptions(options)
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
        factory = f

        val rtc = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val p = f.createPeerConnection(rtc, observer) ?: throw IllegalStateException("createPeerConnection returned null")
        pc = p

        // ---- audio
        audioSource = f.createAudioSource(MediaConstraints())
        audioTrack = f.createAudioTrack(AUDIO_ID, audioSource)

        // ---- video (Camera2 via WebRTC's capturer)
        textureHelper = SurfaceTextureHelper.create("p2p-capture", egl.eglBaseContext)
        videoSource = f.createVideoSource(false)
        val cap = createCapturer(front = true) ?: throw IllegalStateException("No camera available on this device")
        capturer = cap
        cap.initialize(textureHelper, context, videoSource!!.capturerObserver)
        cap.startCapture(WIDTH, HEIGHT, FPS)
        capturing = true
        videoTrack = f.createVideoTrack(VIDEO_ID, videoSource).also {
            it.setEnabled(true)
            it.addSink(VideoSinks.local)
        }

        p.addTrack(audioTrack, listOf(STREAM_ID))
        p.addTrack(videoTrack, listOf(STREAM_ID))
    }

    // ---- negotiation ----------------------------------------------------------------------

    fun createOffer(iceRestart: Boolean, onOffer: (String) -> Unit, onError: (String) -> Unit) {
        val p = pc ?: return onError("no peer connection")
        if (iceRestart) p.restartIce()
        p.createOffer(object : SdpAdapter() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return onError("empty offer")
                p.setLocalDescription(object : SdpAdapter() {
                    override fun onSetSuccess() = onOffer(desc.description)
                    override fun onSetFailure(error: String?) = onError("setLocalDescription: $error")
                }, desc)
            }
            override fun onCreateFailure(error: String?) = onError("createOffer: $error")
        }, MediaConstraints())
    }

    fun handleOffer(sdp: String, onRemoteSet: () -> Unit, onAnswer: (String) -> Unit, onError: (String) -> Unit) {
        val p = pc ?: return onError("no peer connection")
        p.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() {
                onRemoteSet()
                p.createAnswer(object : SdpAdapter() {
                    override fun onCreateSuccess(desc: SessionDescription?) {
                        if (desc == null) return onError("empty answer")
                        p.setLocalDescription(object : SdpAdapter() {
                            override fun onSetSuccess() = onAnswer(desc.description)
                            override fun onSetFailure(error: String?) = onError("setLocalDescription: $error")
                        }, desc)
                    }
                    override fun onCreateFailure(error: String?) = onError("createAnswer: $error")
                }, MediaConstraints())
            }
            override fun onSetFailure(error: String?) = onError("setRemoteDescription(offer): $error")
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    fun handleAnswer(sdp: String, onRemoteSet: () -> Unit, onError: (String) -> Unit) {
        val p = pc ?: return onError("no peer connection")
        p.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() = onRemoteSet()
            override fun onSetFailure(error: String?) = onError("setRemoteDescription(answer): $error")
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    fun addRemoteCandidate(c: IceCandidate) {
        val ok = pc?.addIceCandidate(c) ?: false
        if (!ok) Log.d(TAG, "addIceCandidate rejected (stale or malformed): ${c.sdp}")
    }

    // ---- media controls -------------------------------------------------------------------

    fun setMicEnabled(enabled: Boolean) {
        audioTrack?.setEnabled(enabled)
    }

    /** Fully stops the camera (LED off, no frames) when disabled, instead of sending black frames. */
    @Synchronized
    fun setCameraEnabled(enabled: Boolean) {
        val c = capturer ?: return
        if (stopped) return
        try {
            if (enabled && !capturing) {
                c.startCapture(WIDTH, HEIGHT, FPS)
                capturing = true
            } else if (!enabled && capturing) {
                c.stopCapture()
                capturing = false
            }
        } catch (e: Exception) {
            listener.onError("Camera error: ${e.message}")
        }
        videoTrack?.setEnabled(enabled)
    }

    fun switchCamera(onDone: (isFront: Boolean) -> Unit, onError: (String) -> Unit) {
        val c = capturer ?: return onError("no camera")
        if (!capturing) return onError("camera is off")
        c.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                this@MediaEngine.isFrontCamera = isFrontCamera
                onDone(isFrontCamera)
            }
            override fun onCameraSwitchError(errorDescription: String?) = onError(errorDescription ?: "switch failed")
        })
    }

    // ---- teardown -------------------------------------------------------------------------

    /** Releases camera, microphone, codecs, PeerConnection and the factory. Idempotent. */
    @Synchronized
    fun stop() {
        if (stopped) return
        stopped = true
        runQuietly { videoTrack?.removeSink(VideoSinks.local) }
        runQuietly { remoteVideoTrack?.removeSink(VideoSinks.remote) }
        remoteVideoTrack = null
        runQuietly { pc?.close() }
        runQuietly { pc?.dispose() }
        pc = null
        runQuietly { videoTrack?.dispose() }
        videoTrack = null
        runQuietly { audioTrack?.dispose() }
        audioTrack = null
        runQuietly { if (capturing) capturer?.stopCapture() }
        capturing = false
        runQuietly { capturer?.dispose() }
        capturer = null
        runQuietly { videoSource?.dispose() }
        videoSource = null
        runQuietly { audioSource?.dispose() }
        audioSource = null
        runQuietly { textureHelper?.dispose() }
        textureHelper = null
        runQuietly { factory?.dispose() }
        factory = null
        runQuietly { adm?.release() }
        adm = null
    }

    // ---- helpers --------------------------------------------------------------------------

    private fun createCapturer(front: Boolean): CameraVideoCapturer? {
        val enumerator: CameraEnumerator =
            if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context) else Camera1Enumerator(true)
        val names = enumerator.deviceNames
        val preferred = names.firstOrNull { if (front) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it) }
        val fallback = names.firstOrNull { if (front) enumerator.isBackFacing(it) else enumerator.isFrontFacing(it) }
            ?: names.firstOrNull()
        val name = preferred ?: fallback ?: return null
        isFrontCamera = enumerator.isFrontFacing(name)
        return enumerator.createCapturer(name, cameraEvents)
    }

    private val cameraEvents = object : CameraVideoCapturer.CameraEventsHandler {
        override fun onCameraError(errorDescription: String?) = listener.onError("Camera error: $errorDescription")
        override fun onCameraDisconnected() = listener.onError("Camera disconnected")
        override fun onCameraFreezed(errorDescription: String?) = listener.onError("Camera froze: $errorDescription")
        override fun onCameraOpening(cameraName: String?) {}
        override fun onFirstFrameAvailable() {}
        override fun onCameraClosed() {}
    }

    private val observer = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate?) {
            if (candidate != null) listener.onLocalIceCandidate(candidate)
        }
        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            Log.d(TAG, "pc state: $newState")
            if (newState != null) listener.onPeerConnectionState(newState)
        }
        override fun onTrack(transceiver: RtpTransceiver?) {
            val track = transceiver?.receiver?.track()
            if (track is VideoTrack) {
                remoteVideoTrack = track
                track.setEnabled(true)
                track.addSink(VideoSinks.remote)
            }
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) { Log.d(TAG, "ice state: $state") }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {}
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(channel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
    }

    private inline fun runQuietly(block: () -> Unit) {
        try { block() } catch (e: Throwable) { Log.w(TAG, "release step failed: ${e.message}") }
    }

    open class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }

    companion object {
        private const val TAG = "P2PCall/Media"
        private const val AUDIO_ID = "p2p-audio"
        private const val VIDEO_ID = "p2p-video"
        private const val STREAM_ID = "p2p-stream"
        private const val WIDTH = 1280
        private const val HEIGHT = 720
        private const val FPS = 30

        @Volatile private var globalInitDone = false

        @Synchronized
        fun ensureGlobalInit(context: Context) {
            if (globalInitDone) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .createInitializationOptions()
            )
            globalInitDone = true
        }
    }
}
