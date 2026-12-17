# Architecture

```mermaid
flowchart LR
  subgraph HostPhone[Device A - Host]
    HUI[React Native UI] <--> HM[P2PCallModule] <--> HCM[CallManager]
    HCM --> HS[SignalingServer :8765]
    HCM --> HN[NsdHelper register]
    HCM --> HME[MediaEngine / WebRTC]
  end
  subgraph ClientPhone[Device B - Client]
    CUI[React Native UI] <--> CM[P2PCallModule] <--> CCM[CallManager]
    CCM --> CS[SignalingClient]
    CCM --> CN[NsdHelper discover]
    CCM --> CME[MediaEngine / WebRTC]
  end
  CN -. mDNS _p2pcall._tcp .-> HN
  CS <-- WebSocket JSON signaling --> HS
  HME <-->|"Direct SRTP media over local ICE candidates"| CME
```

## Signaling protocol (JSON text frames, field `t`)
| Type | Direction | Purpose |
|---|---|---|
| `join {room,cid,name}` | C->H | enter the room; same `cid` on reconnect = resume |
| `joined {room,resumed,hostName,callActive}` / `reject-join {reason: bad-room\|busy}` | H->C | |
| `call-request` | C->H | ring the host |
| `call-accept` / `call-reject {reason}` | H->C | |
| `offer {sdp,restart}` | C->H | initial offer and ICE-restart offers |
| `answer {sdp}` | H->C | |
| `ice {mid,idx,cand}` | both | trickle ICE |
| `media {mic,cam}` | both | mute / camera state shown on the peer's UI |
| `hangup {reason}` | both | end call |

## Call flow
```mermaid
sequenceDiagram
  participant C as Client
  participant H as Host
  H->>H: start server, roomId, NSD register
  C->>H: (NSD or IP) WebSocket connect
  C->>H: join(room, cid)
  H-->>C: joined
  C->>H: call-request
  H->>H: incoming call screen
  H-->>C: call-accept (after permissions + media start)
  C->>H: offer (SDP)
  H-->>C: answer (SDP)
  C-->>H: ice...
  H-->>C: ice...
  Note over C,H: Direct WebRTC media over the LAN
  C->>H: hangup (or H->>C)
```

## Network loss / recovery
```mermaid
sequenceDiagram
  participant C as Client
  participant H as Host
  Note over C,H: Active call, Wi-Fi drops on client
  C->>C: socket closed -> RECONNECTING (backoff) / PC disconnected -> call RECONNECTING, 30 s grace
  H->>H: client closed, grace timer if media is down
  Note over C: Wi-Fi back (NetworkCallback) -> reconnect now
  C->>H: join(same cid)
  H-->>C: joined(resumed=true, callActive=true)
  C->>H: offer(iceRestart)
  H-->>C: answer
  Note over C,H: PC CONNECTED -> call ACTIVE, grace cancelled
```

## State machines
Connection: `idle -> starting -> listening -> connected` (host) / `idle -> connecting -> connected <-> reconnecting -> failed` (client).
Call: `idle -> outgoing|incoming -> connecting -> active <-> reconnecting -> idle`.

## Threading
All state mutation happens on `HandlerThread("p2p-call")`. WebSocket/WebRTC/NSD/connectivity callbacks only `post` to it, guarded by generation (`serverGen`, `clientGen`) and `mediaToken` counters so late callbacks from disposed sockets/engines are ignored.
