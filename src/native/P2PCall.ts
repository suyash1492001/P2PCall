import {NativeModules} from 'react-native';

export type Role = 'none' | 'host' | 'client';
export type ConnectionState =
  | 'idle'
  | 'starting'
  | 'listening'
  | 'connecting'
  | 'connected'
  | 'reconnecting'
  | 'failed';
export type CallPhase = 'idle' | 'outgoing' | 'incoming' | 'connecting' | 'active' | 'reconnecting';

export interface HostInfo {
  name: string;
  host: string;
  port: number;
  roomId: string;
}

export interface LocalAddress {
  iface: string;
  ip: string;
}

/** Full snapshot pushed by native on every change ("onStateChanged"). */
export interface P2PState {
  role: Role;
  connection: ConnectionState;
  call: CallPhase;
  roomId: string | null;
  port: number;
  addresses: LocalAddress[];
  remoteAddress: string | null;
  remoteName: string | null;
  reconnectAttempt: number;
  maxReconnectAttempts: number;
  networkAvailable: boolean;
  error: string | null;
  micMuted: boolean;
  cameraOn: boolean;
  frontCamera: boolean;
  speakerOn: boolean;
  remoteMicMuted: boolean;
  remoteCameraOn: boolean;
  interrupted: boolean;
  inBackground: boolean;
  discovering: boolean;
  hosts: HostInfo[];
  permissions: {camera: boolean; microphone: boolean};
}

export const INITIAL_STATE: P2PState = {
  role: 'none',
  connection: 'idle',
  call: 'idle',
  roomId: null,
  port: 8765,
  addresses: [],
  remoteAddress: null,
  remoteName: null,
  reconnectAttempt: 0,
  maxReconnectAttempts: 10,
  networkAvailable: true,
  error: null,
  micMuted: false,
  cameraOn: true,
  frontCamera: true,
  speakerOn: true,
  remoteMicMuted: false,
  remoteCameraOn: true,
  interrupted: false,
  inBackground: false,
  discovering: false,
  hosts: [],
  permissions: {camera: false, microphone: false},
};

export type NativeEventName =
  | 'onStateChanged'
  | 'onIncomingCall'
  | 'onCallEnded'
  | 'onCallRejected'
  | 'onAudioInterruption'
  | 'onError';

export interface IncomingCallEvent {
  from: string;
  address: string | null;
}
export interface CallEndedEvent {
  reason: string;
}
export interface AudioInterruptionEvent {
  active: boolean;
  reason: string;
}
export interface NativeErrorEvent {
  code: string;
  message: string;
}

/** The Kotlin module (android/.../P2PCallModule.kt). Every method returns a Promise. */
interface P2PCallNative {
  // Host
  startLocalServer(port: number): Promise<P2PState>;
  stopLocalServer(): Promise<P2PState>;
  // Client
  startDiscovery(): Promise<void>;
  stopDiscovery(): Promise<void>;
  connectToHost(ip: string, port: number, roomId: string): Promise<P2PState>;
  reconnect(): Promise<void>;
  disconnect(): Promise<P2PState>;
  // Call
  startVideoCall(): Promise<void>;
  acceptCall(): Promise<void>;
  rejectCall(): Promise<void>;
  endCall(): Promise<void>;
  switchCamera(): Promise<{frontCamera: boolean}>;
  toggleMicrophone(): Promise<{muted: boolean}>;
  toggleCamera(): Promise<{cameraOn: boolean}>;
  setSpeaker(on: boolean): Promise<{speakerOn: boolean}>;
  // State
  getState(): Promise<P2PState>;
  hasPermissions(): Promise<boolean>;
}

const native = NativeModules.P2PCall as P2PCallNative | undefined;

if (!native) {
  throw new Error(
    'Native module "P2PCall" not found. This app only runs on Android with the Kotlin module compiled in.',
  );
}

export const P2PCall: P2PCallNative = native;
export const NATIVE_MODULE = NativeModules.P2PCall;
