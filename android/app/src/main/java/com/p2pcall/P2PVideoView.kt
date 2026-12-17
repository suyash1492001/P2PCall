package com.p2pcall

import android.content.Context
import com.p2pcall.p2p.EglProvider
import com.p2pcall.p2p.VideoSinks
import org.webrtc.SurfaceViewRenderer

/**
 * Native video surface. Subscribes to the engine's local or remote video proxy while attached to
 * a window and releases its GL resources as soon as it is detached, so no renderer outlives its screen.
 */
class P2PVideoView(context: Context) : SurfaceViewRenderer(context) {
    private var streamType = "remote"
    private var rendererReady = false
    private var attached = false

    private fun proxy() = if (streamType == "local") VideoSinks.local else VideoSinks.remote

    fun bindStream(type: String) {
        if (type == streamType) return
        if (attached) proxy().targets.remove(this)
        streamType = type
        if (attached) proxy().targets.add(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (!rendererReady) {
            this.init(EglProvider.egl.eglBaseContext, null)
            rendererReady = true
        }
        proxy().targets.add(this)
    }

    override fun onDetachedFromWindow() {
        attached = false
        proxy().targets.remove(this)
        releaseRenderer()
        super.onDetachedFromWindow()
    }

    fun releaseRenderer() {
        if (rendererReady) {
            release()
            rendererReady = false
        }
    }

    // React Native does not re-layout native views on requestLayout(); without this the video
    // keeps its old aspect-ratio box after the first frame / rotation.
    override fun requestLayout() {
        super.requestLayout()
        post {
            measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
            layout(left, top, right, bottom)
        }
    }
}
