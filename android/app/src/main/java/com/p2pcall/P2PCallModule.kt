package com.p2pcall

import android.view.WindowManager
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.LifecycleEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.UiThreadUtil
import com.facebook.react.modules.core.DeviceEventManagerModule
import com.p2pcall.p2p.CallManager

/**
 * JS <-> native bridge. Deliberately thin: every method just forwards to [CallManager], which owns
 * all state and threading. State is pushed to JS as full snapshots ("onStateChanged") plus a few
 * discrete events, so JS can never drift out of sync with native.
 *
 * Events: onStateChanged, onIncomingCall, onCallEnded, onCallRejected, onAudioInterruption, onError
 */
class P2PCallModule(private val reactContext: ReactApplicationContext) :
    ReactContextBaseJavaModule(reactContext), LifecycleEventListener, CallManager.EventSink {

    private var keepAwake = false

    init {
        CallManager.init(reactContext)
        CallManager.attach(this)
        reactContext.addLifecycleEventListener(this)
    }

    override fun getName() = "P2PCall"

    // ---- Host ---------------------------------------------------------------------------
    @ReactMethod fun startLocalServer(port: Int, promise: Promise) = CallManager.startLocalServer(port, result(promise))
    @ReactMethod fun stopLocalServer(promise: Promise) = CallManager.stopLocalServer(result(promise))

    // ---- Client -------------------------------------------------------------------------
    @ReactMethod fun startDiscovery(promise: Promise) = CallManager.startDiscovery(result(promise))
    @ReactMethod fun stopDiscovery(promise: Promise) = CallManager.stopDiscovery(result(promise))
    @ReactMethod fun connectToHost(ip: String, port: Int, roomId: String, promise: Promise) =
        CallManager.connectToHost(ip, port, roomId, result(promise))
    @ReactMethod fun reconnect(promise: Promise) = CallManager.reconnect(result(promise))
    @ReactMethod fun disconnect(promise: Promise) = CallManager.disconnect(result(promise))

    // ---- Call ---------------------------------------------------------------------------
    @ReactMethod fun startVideoCall(promise: Promise) = CallManager.startVideoCall(result(promise))
    @ReactMethod fun acceptCall(promise: Promise) = CallManager.acceptCall(result(promise))
    @ReactMethod fun rejectCall(promise: Promise) = CallManager.rejectCall(result(promise))
    @ReactMethod fun endCall(promise: Promise) = CallManager.endCall(result(promise))
    @ReactMethod fun switchCamera(promise: Promise) = CallManager.switchCamera(result(promise))
    @ReactMethod fun toggleMicrophone(promise: Promise) = CallManager.toggleMicrophone(result(promise))
    @ReactMethod fun toggleCamera(promise: Promise) = CallManager.toggleCamera(result(promise))
    @ReactMethod fun setSpeaker(on: Boolean, promise: Promise) = CallManager.setSpeaker(on, result(promise))

    // ---- State --------------------------------------------------------------------------
    @ReactMethod fun getState(promise: Promise) = CallManager.getState(result(promise))
    @ReactMethod fun hasPermissions(promise: Promise) = promise.resolve(CallManager.hasPermissions())

    // NativeEventEmitter contract (no-ops; events are always emitted)
    @ReactMethod fun addListener(eventName: String) {}
    @ReactMethod fun removeListeners(count: Int) {}

    // ---- EventSink ----------------------------------------------------------------------
    override fun emit(event: String, data: Map<String, Any?>) {
        if (!reactContext.hasActiveReactInstance()) return
        reactContext
            .getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java)
            .emit(event, Arguments.makeNativeMap(data))
        if (event == "onStateChanged") setKeepScreenOn(data["call"] != "idle")
    }

    private fun setKeepScreenOn(on: Boolean) {
        if (on == keepAwake) return
        keepAwake = on
        UiThreadUtil.runOnUiThread {
            val window = reactContext.currentActivity?.window ?: return@runOnUiThread
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ---- Activity lifecycle -------------------------------------------------------------
    override fun onHostResume() = CallManager.onAppForeground(true)
    override fun onHostPause() = CallManager.onAppForeground(false)
    override fun onHostDestroy() {}

    /** JS reload / app teardown: end the call and release camera, mic, sockets and NSD. */
    override fun invalidate() {
        reactContext.removeLifecycleEventListener(this)
        CallManager.detach(this)
        CallManager.shutdown()
        super.invalidate()
    }

    private fun result(promise: Promise) = object : CallManager.Result {
        override fun ok(data: Map<String, Any?>?) {
            promise.resolve(data?.let { Arguments.makeNativeMap(it) })
        }
        override fun fail(code: String, message: String) {
            promise.reject(code, message)
        }
    }
}
