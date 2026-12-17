import {Alert, Linking, PermissionsAndroid, Platform} from 'react-native';

export type PermissionResult = 'granted' | 'denied' | 'blocked';

export async function requestCallPermissions(): Promise<PermissionResult> {
  const res = await PermissionsAndroid.requestMultiple([
    PermissionsAndroid.PERMISSIONS.CAMERA,
    PermissionsAndroid.PERMISSIONS.RECORD_AUDIO,
  ]);
  const values = Object.values(res);
  if (values.every(v => v === PermissionsAndroid.RESULTS.GRANTED)) {
    return 'granted';
  }
  if (values.some(v => v === PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN)) {
    return 'blocked';
  }
  return 'denied';
}

/** Android 13+: lets the "call in progress" foreground notification show. Optional, never blocks. */
export async function requestNotificationPermission() {
  if (Platform.OS === 'android' && Number(Platform.Version) >= 33) {
    try {
      await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
    } catch {
      /* ignore */
    }
  }
}

/**
 * Ensures camera + microphone are granted, then runs `action`.
 * Denied  -> explains why and offers to ask again.
 * Blocked -> ("Don't ask again") offers to open system settings.
 * Returns true when the action ran.
 */
export async function withCallPermissions(
  action: () => Promise<void>,
  onDeclined?: () => void,
): Promise<boolean> {
  const result = await requestCallPermissions();
  if (result === 'granted') {
    await action();
    return true;
  }
  const decline = {text: 'Not now', style: 'cancel' as const, onPress: onDeclined};
  if (result === 'blocked') {
    Alert.alert(
      'Camera & microphone blocked',
      'Video calls need camera and microphone access. Enable both for this app in system settings, then come back and try again.',
      [decline, {text: 'Open settings', onPress: () => Linking.openSettings()}],
    );
  } else {
    Alert.alert('Permission needed', 'Video calls need access to your camera and microphone.', [
      decline,
      {text: 'Try again', onPress: () => withCallPermissions(action, onDeclined)},
    ]);
  }
  return false;
}
