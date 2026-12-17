import {Alert} from 'react-native';

/** Runs a native call and surfaces failures as an alert instead of an unhandled rejection. */
export async function run<T>(
  fn: () => Promise<T>,
  title = 'Something went wrong',
): Promise<T | undefined> {
  try {
    return await fn();
  } catch (e) {
    const err = e as {message?: string};
    Alert.alert(title, err?.message ?? String(e));
    return undefined;
  }
}
