package com.p2pcall.p2p

import org.webrtc.EglBase
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CopyOnWriteArraySet

/** Process-wide EGL context shared by the PeerConnectionFactory codecs and every SurfaceViewRenderer. */
object EglProvider {
    val egl: EglBase by lazy { EglBase.create() }
}

/**
 * Fan-out sink. The engine attaches a proxy to a track once; native views (P2PVideoView)
 * add/remove themselves at any time (mount, unmount, screen change) without touching the track.
 */
class VideoSinkProxy : VideoSink {
    val targets = CopyOnWriteArraySet<VideoSink>()

    override fun onFrame(frame: VideoFrame) {
        for (t in targets) t.onFrame(frame)
    }

    fun clear() {
        for (t in targets) (t as? SurfaceViewRenderer)?.clearImage()
    }
}

object VideoSinks {
    val local = VideoSinkProxy()
    val remote = VideoSinkProxy()
}
