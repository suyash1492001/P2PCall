import React, {useEffect} from 'react';
import {Pressable, StyleSheet, Text} from 'react-native';
import {dismissNotice, useNotice} from '../store/callStore';
import {useColors} from '../theme';

/** Transient message (call ended, audio interrupted, errors). Auto-dismisses after 6 s. */
export function NoticeBanner() {
  const colors = useColors();
  const notice = useNotice();
  useEffect(() => {
    if (!notice) {
      return;
    }
    const t = setTimeout(dismissNotice, 6000);
    return () => clearTimeout(t);
  }, [notice]);
  if (!notice) {
    return null;
  }
  return (
    <Pressable
      onPress={dismissNotice}
      style={[
        styles.banner,
        {backgroundColor: notice.kind === 'error' ? colors.danger : '#303138'},
      ]}>
      <Text style={styles.text}>{notice.text}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  banner: {
    position: 'absolute',
    left: 16,
    right: 16,
    top: 16,
    borderRadius: 14,
    padding: 14,
    elevation: 12,
    zIndex: 100,
  },
  text: {color: '#fff', fontSize: 14, lineHeight: 20},
});
