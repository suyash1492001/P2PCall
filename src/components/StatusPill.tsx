import React from 'react';
import {StyleSheet, Text, View} from 'react-native';
import {ConnectionState} from '../native/P2PCall';
import {useColors, Palette} from '../theme';

const LABELS: Record<ConnectionState, string> = {
  idle: 'Not connected',
  starting: 'Starting server…',
  listening: 'Waiting for a client',
  connecting: 'Connecting…',
  connected: 'Connected',
  reconnecting: 'Reconnecting…',
  failed: 'Connection failed',
};

export function StatusPill({state}: {state: ConnectionState}) {
  const colors = useColors();
  const styles = makeStyles(colors);
  const fill = state === 'failed' ? colors.danger : colors.accent;
  return (
    <View style={[styles.pill, {backgroundColor: fill, borderColor: fill}]}>
      <View
        style={[
          styles.dot,
          {
            backgroundColor: state === 'idle' ? 'transparent' : colors.onAccent,
            borderWidth: 1,
            borderColor: colors.onAccent,
          },
        ]}
      />
      <Text style={[styles.text, {color: colors.onAccent}]}>{LABELS[state]}</Text>
    </View>
  );
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    pill: {
      backgroundColor: colors.card,
      flexDirection: 'row',
      alignItems: 'center',
      alignSelf: 'flex-start',
      borderWidth: 1,
      borderRadius: 999,
      paddingHorizontal: 12,
      paddingVertical: 6,
    },
    dot: {width: 8, height: 8, borderRadius: 4, marginRight: 8},
    text: {fontSize: 13, fontWeight: '600'},
  });
