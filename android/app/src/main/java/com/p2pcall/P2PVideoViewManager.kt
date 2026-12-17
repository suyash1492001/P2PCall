package com.p2pcall

import com.facebook.react.uimanager.SimpleViewManager
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.annotations.ReactProp
import org.webrtc.RendererCommon

class P2PVideoViewManager : SimpleViewManager<P2PVideoView>() {
    override fun getName() = "P2PVideoView"

    override fun createViewInstance(reactContext: ThemedReactContext) = P2PVideoView(reactContext)

    /** "local" | "remote" */
    @ReactProp(name = "streamType")
    fun setStreamType(view: P2PVideoView, type: String?) = view.bindStream(type ?: "remote")

    @ReactProp(name = "mirror")
    fun setMirror(view: P2PVideoView, mirror: Boolean) = view.setMirror(mirror)

    /** "fill" (crop to cover) | "fit" (letterbox) */
    @ReactProp(name = "scaling")
    fun setScaling(view: P2PVideoView, scaling: String?) = view.setScalingType(
        if (scaling == "fit") RendererCommon.ScalingType.SCALE_ASPECT_FIT else RendererCommon.ScalingType.SCALE_ASPECT_FILL
    )

    /** Draw above other SurfaceViews (used by the picture-in-picture preview). */
    @ReactProp(name = "overlay")
    fun setOverlay(view: P2PVideoView, overlay: Boolean) = view.setZOrderMediaOverlay(overlay)

    override fun onDropViewInstance(view: P2PVideoView) {
        view.releaseRenderer()
        super.onDropViewInstance(view)
    }
}
