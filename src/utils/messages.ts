export interface Notice {
  id: number;
  kind: 'info' | 'error';
  text: string;
}

/** Human-readable text for why a call ended. Returns null when no message is needed. */
export function describeCallEnd(reason: string): {kind: Notice['kind']; text: string} | null {
  switch (reason) {
    case 'local':
      return null; // the user did it themselves
    case 'remote':
      return {kind: 'info', text: 'The other device ended the call.'};
    case 'caller-cancelled':
      return {kind: 'info', text: 'The caller hung up before you answered.'};
    case 'caller-disconnected':
      return {kind: 'info', text: 'The caller disconnected.'};
    case 'timeout':
      return {kind: 'info', text: 'No answer.'};
    case 'network-lost':
      return {kind: 'error', text: 'Call ended: the network connection was lost.'};
    case 'signaling-lost':
      return {kind: 'error', text: 'Lost the connection to the host while calling.'};
    case 'peer-changed':
      return {kind: 'info', text: 'Call ended: a different device connected.'};
    case 'media-error':
      return {kind: 'error', text: 'Could not start the camera or microphone.'};
    case 'connection-failed':
      return {
        kind: 'error',
        text: 'Could not set up a direct video connection. Make sure both phones are on the same Wi-Fi / hotspot and that the router has client (AP) isolation turned off.',
      };
    default:
      return {kind: 'info', text: `Call ended (${reason}).`};
  }
}

export function describeReject(reason: string): string {
  switch (reason) {
    case 'busy':
      return 'The host is already in a call.';
    case 'timeout':
      return 'The host did not answer.';
    case 'media-error':
      return 'The host could not start its camera or microphone.';
    default:
      return 'The host declined the call.';
  }
}

export function formatDuration(totalSeconds: number): string {
  const m = Math.floor(totalSeconds / 60);
  const s = totalSeconds % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}
