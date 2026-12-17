# P2PCall: Local Peer-to-Peer Video Calling (Android)

Two Android phones on the same Wi-Fi / hotspot make a direct two-way video + audio call.
**No cloud, no Firebase/Supabase, no STUN/TURN, no external server.** One phone is the **Host**
(runs an embedded WebSocket signaling server), the other is the **Client**.

| Layer | Tech |
|---|---|
| UI | React Native 0.74 + TypeScript (no navigation/state libraries) |
| Native | Kotlin: `CallManager` state machine, `MediaEngine` (WebRTC), `AudioRouter`, `NsdHelper`, foreground `CallService` |
| Media | WebRTC (`io.github.webrtc-sdk:android`), Camera2 capturer, hardware codecs |
| Signaling | Embedded WebSocket server/client (`Java-WebSocket`) on the Host phone |
| Discovery | Android NSD (mDNS `_p2pcall._tcp.`) + manual IP entry fallback |

## Setup

Prerequisites: Node >= 18, JDK 17, Android SDK (API 34 + build-tools 34.0.0, NDK 26.1.10909125), two physical Android devices (Android 6.0+), same Wi-Fi or one phone's hotspot.

```bash
npm ci
# Install on a connected device (debug build, needs Metro):
npm run android
# Or build a standalone APK (JS bundled, no Metro needed) for both phones:
npm run build:apk
#  -> android/app/build/outputs/apk/release/app-release.apk
adb -s <deviceA> install -r android/app/build/outputs/apk/release/app-release.apk
adb -s <deviceB> install -r android/app/build/outputs/apk/release/app-release.apk
```
(The release APK is signed with the debug keystore, which is fine for testing.)

For macOS, set `export ANDROID_HOME="$HOME/Library/Android/sdk"` if the SDK is in its default location. Run `npm run typecheck` and `npm test -- --runInBand` for the automated checks. Native calls are mocked in the screen tests.

With two authorized phones attached by USB, run `bash scripts/install-pair.sh` after building. It installs the same APK on both devices. Either phone can host.

## Using it
1. **Device A:** *Host a room* → *Create room*. It shows a **Room ID** and its `ip:port`.
2. **Device B:** *Join a room*. The host appears under "Nearby hosts" (tap it), or type IP + port + Room ID -> *Connect*.
3. Client taps *Start video call*; Host sees the incoming-call screen -> *Accept* / *Decline*.
4. In call: mute, camera on/off, flip camera, speaker/earpiece, end.

See [docs/TEST_PLAN.md](docs/TEST_PLAN.md) for the checklist covering every required test scenario.

## Native API exposed to React Native (`NativeModules.P2PCall`)
All methods return Promises (typed in `src/native/P2PCall.ts`).

`startLocalServer(port)`, `stopLocalServer()`, `startDiscovery()`, `stopDiscovery()`, `connectToHost(ip, port, roomId)`,
`reconnect()`, `disconnect()`, `startVideoCall()`, `acceptCall()`, `rejectCall()`, `endCall()`, `switchCamera()`,
`toggleMicrophone()`, `toggleCamera()`, `setSpeaker(on)`, `getState()`, `hasPermissions()`

Events (via `NativeEventEmitter`): `onStateChanged` (full snapshot), `onIncomingCall`, `onCallEnded`, `onCallRejected`, `onAudioInterruption`, `onError`.
Native view: `<P2PVideoView streamType="local|remote" mirror overlay scaling />` (a `SurfaceViewRenderer`).

## Project layout
```
App.tsx, src/                      React Native UI (screens, store, permissions, bridge types)
android/app/src/main/java/com/p2pcall/
  P2PCallModule.kt, P2PCallPackage.kt   JS bridge (thin; forwards to CallManager)
  P2PVideoView.kt, P2PVideoViewManager.kt  native video surface
  p2p/CallManager.kt     single-threaded state machine: signaling, call, reconnect, lifecycle
  p2p/MediaEngine.kt     WebRTC factory, tracks, Camera2 capturer, PeerConnection (+ full teardown)
  p2p/SignalingServer.kt / SignalingClient.kt   WebSocket transport
  p2p/NsdHelper.kt       mDNS register / discover
  p2p/AudioRouter.kt     audio mode, speaker, audio focus (interruptions)
  p2p/CallService.kt     foreground service while a call is active
  p2p/Protocol.kt, NetUtils.kt, VideoSinks.kt
docs/ARCHITECTURE.md, docs/TEST_PLAN.md
```

## Dependencies
**Android (Gradle):** `io.github.webrtc-sdk:android:125.6422.04` (libwebrtc), `org.java-websocket:Java-WebSocket:1.5.7`, plus RN/AndroidX (`androidx.core` via RN).
**JS:** `react 18.2`, `react-native 0.74.5` only. Dev: TypeScript, Jest, ESLint/Prettier (template defaults) + `@types/jest`.
**Android permissions:** `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `CAMERA`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `FOREGROUND_SERVICE(_CAMERA/_MICROPHONE)`, `POST_NOTIFICATIONS`.

## Architecture decisions
* **Native owns all state.** One `CallManager` on a dedicated `HandlerThread` serializes WebSocket, WebRTC, NSD, connectivity and UI events, and sends state snapshots to the UI.
* **Client is always the offerer.** This avoids offer/answer glare, and ICE restarts are always client-initiated.
* **Own native module instead of `react-native-webrtc`**, because the brief requires Kotlin integration. Video is a custom `ViewManager` over `SurfaceViewRenderer` fed by a fan-out sink, so views can mount/unmount without touching tracks.
* **Zero extra JS libraries.** Screen switching is derived from native state; nothing to install/link beyond RN.
* **Empty ICE server list**: only host candidates are gathered, as required. `disableNetworkMonitor=true` so hotspot interfaces (`ap0`/`swlan0`) that Android's ConnectivityManager does not list are still used.

## Connection handling and lifecycle
See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for diagrams. Summary:
* **Failure to connect:** 5 s connect timeout -> `failed` + message + *Retry*. Wrong room ID / host busy are rejected explicitly by the host.
* **Unexpected disconnection:** WebSocket ping/pong (6 s) detects dead peers. Client enters `reconnecting` with exponential backoff (1,2,4,8,8... s, 10 attempts), re-triggered immediately when Wi-Fi returns (`NetworkCallback`) or the app returns to foreground; then *Reconnect* button. Same `clientId` lets the host recognise a **resume**.
* **Network drop during a call:** PeerConnection goes `disconnected/failed` -> call state `reconnecting` (30 s grace). When signaling is back the client sends an **ICE-restart offer**; media resumes without a new call. If grace expires the call ends with a clear message on both sides.
* **Call termination from either side:** `hangup` message; both sides tear down identically. Calls also end on ring timeout, peer change or media failure.
* **Background/foreground:** a foreground service (camera|microphone) keeps the process and mic alive; video capture pauses in background (camera released) and the peer is told (`media` message); it resumes on return.
* **Permissions:** requested just-in-time (client before calling, host before accepting). *Denied* -> explanation + *Try again*; *Don't ask again* -> *Open settings*. Native also re-checks and rejects with `E_PERMISSION`.
* **Audio interruptions:** audio focus listener; on loss (phone call, other app) the mic is paused and the UI/peer informed, restored on focus gain / return to foreground.
* **Resource release:** `MediaEngine.stop()` removes sinks, closes+disposes PeerConnection, tracks, sources, capturer, `SurfaceTextureHelper`, factory and audio device module; audio mode/focus restored; foreground service stopped; renderers released on detach. The factory is per-call, so nothing stays allocated after a call. JS reload / task removal calls `CallManager.shutdown()`.
* **No duplicate listeners:** JS subscribes once (guarded `started` flag, removed on unmount); native sink is replaced, not stacked, and stale callbacks are discarded via generation/token counters.

## Known limitations and unresolved issues
* The current launcher and splash update still needs an Android build and two-phone verification. The APK and demo recording are separate deliverables.
* Networks with **AP/client isolation** (many guest/public Wi-Fi) block device-to-device traffic; use a phone hotspot or a home router. The app reports this case explicitly.
* NSD is IPv4-only, and some routers/hotspots block mDNS; manual entry bypasses discovery only if the phones can reach each other.
* `hangup` travels over signaling; if signaling is down the peer notices only after ICE consent expires (~30 s).
* While idle-hosting in the background, Android may suspend the process (foreground service only runs during a call). Keep the Host app open while waiting.
* Exactly one client per host (a second is rejected with *busy*). Signaling is unencrypted on the LAN (WebRTC media is DTLS-SRTP encrypted).
* Only host ICE candidates: no NAT traversal across networks by design.
