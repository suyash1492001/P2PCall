# Two-device test plan (record this as the screen recording)

Record both phone models, Android versions, network type and the tested Git revision. Enter actual results and recording timestamps only after each check.

Setup: both phones on the same Wi-Fi (or A's hotspot with B joined). Install the APK on both.

| # | Scenario | Steps | Expected | Result / time |
|---|---|---|---|---|
| 1 | Host starts server | A: Host a room → Create room | Status "Waiting", Room ID + `ip:port` shown | Untested |
| 2 | Discovery + connect | B: Join a room | A appears in list; tap -> "Connected"; A shows B | Untested |
| 2b | Manual connect / wrong room | B: type IP + wrong room | "Wrong room ID" error | Untested |
| 3 | Client calls | B: Start video call | A shows incoming-call screen, B shows "Calling..." | Untested |
| 4a | Reject | A: Decline | B notified "declined", back to connected | Untested |
| 4b | Accept | A: Accept | Both show remote video + local PiP, timer runs | Untested |
| 5 | Audio/video both ways | talk / wave | live on both | Untested |
| 6 | Switch camera | tap Flip | front/back changes on both | Untested |
| 7 | Mic mute | tap Mute | peer shows "Microphone muted", audio silent | Untested |
| 8 | Camera off/on | tap Camera | peer shows "camera is off", LED off; on restores | Untested |
| 9 | End from either side | End on A, repeat on B | other side returns with a notice | Untested |
| 10 | Network drop in call | B: Wi-Fi off 10 s, then on | both "Reconnecting...", call resumes (ICE restart) | Untested |
| 10b | Long drop | Wi-Fi off > 30 s | call ends with "network connection was lost" | Untested |
| 11 | Reconnect signaling (idle) | B connected, Wi-Fi off/on | "Reconnecting n/10" -> Connected automatically | Untested |
| 12 | Background/foreground | Home during call, return | audio continues, video pauses then resumes; notification shown | Untested |
| 13 | Permissions | Deny camera, then grant (or "Don't ask again" -> Open settings) | explanation dialog, call works after granting | Untested |
| 14 | Audio interruption | Receive a normal phone call/alarm | banner, mic paused, restored after | Untested |
| 15 | Resource release | End call, check `adb shell dumpsys media.camera` / notification | camera closed, no service notification, audio mode normal | Untested |
| 16 | No duplicate listeners | Fast refresh/reload in dev, repeat call | one incoming-call / one notice per event | Untested |

Useful logs: `adb logcat -s P2PCall/Manager P2PCall/Media P2PCall/Server P2PCall/Client P2PCall/Nsd`.
