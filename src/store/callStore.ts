import {useSyncExternalStore} from 'react';
import {EmitterSubscription, NativeEventEmitter} from 'react-native';
import {
  AudioInterruptionEvent,
  CallEndedEvent,
  INITIAL_STATE,
  NATIVE_MODULE,
  NativeErrorEvent,
  P2PCall,
  P2PState,
} from '../native/P2PCall';
import {describeCallEnd, describeReject, Notice} from '../utils/messages';

/**
 * Tiny external store fed by native events.
 *
 * - Native pushes a full snapshot on every change, so JS state can never drift.
 * - Native listeners are registered exactly once (guarded by `started`) and removed on stop(),
 *   which prevents duplicate listeners across re-renders / fast refresh.
 */
let state: P2PState = INITIAL_STATE;
let notice: Notice | null = null;
let noticeSeq = 0;
let subscriptions: EmitterSubscription[] = [];
let started = false;
const listeners = new Set<() => void>();

function notify() {
  listeners.forEach(l => l());
}

function setNotice(kind: Notice['kind'], text: string) {
  notice = {id: ++noticeSeq, kind, text};
  notify();
}

export function startStore() {
  if (started) {
    return;
  }
  started = true;
  const emitter = new NativeEventEmitter(NATIVE_MODULE);
  subscriptions = [
    emitter.addListener('onStateChanged', (s: P2PState) => {
      state = s;
      notify();
    }),
    emitter.addListener('onCallEnded', (e: CallEndedEvent) => {
      const d = describeCallEnd(e.reason);
      if (d) {
        setNotice(d.kind, d.text);
      }
    }),
    emitter.addListener('onCallRejected', (e: CallEndedEvent) => {
      setNotice('info', describeReject(e.reason));
    }),
    emitter.addListener('onAudioInterruption', (e: AudioInterruptionEvent) => {
      setNotice(
        'info',
        e.active
          ? 'Audio interrupted by another app or call. Your microphone is paused.'
          : 'Audio restored. Your microphone is live again.',
      );
    }),
    emitter.addListener('onError', (e: NativeErrorEvent) => {
      setNotice('error', e.message);
    }),
  ];
  P2PCall.getState()
    .then(s => {
      state = s;
      notify();
    })
    .catch(() => {});
}

export function stopStore() {
  subscriptions.forEach(s => s.remove());
  subscriptions = [];
  started = false;
}

export function dismissNotice() {
  notice = null;
  notify();
}

export function postNotice(kind: Notice['kind'], text: string) {
  setNotice(kind, text);
}

function subscribe(cb: () => void) {
  listeners.add(cb);
  return () => {
    listeners.delete(cb);
  };
}

export const useP2PState = (): P2PState => useSyncExternalStore(subscribe, () => state);
export const useNotice = (): Notice | null => useSyncExternalStore(subscribe, () => notice);
