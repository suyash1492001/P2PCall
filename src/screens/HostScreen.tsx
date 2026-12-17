import {Heading} from '../components/Heading';
import React, {useState} from 'react';
import {
  Clipboard,
  Pressable,
  ToastAndroid,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import {Button} from '../components/Button';
import {Card} from '../components/Card';
import {StatusPill} from '../components/StatusPill';
import {P2PCall} from '../native/P2PCall';
import {useP2PState} from '../store/callStore';
import {useColors, Palette} from '../theme';
import {run} from '../utils/run';

export function HostScreen({onBack}: {onBack: () => void}) {
  const colors = useColors();
  const styles = makeStyles(colors);
  const s = useP2PState();
  const [port, setPort] = useState('8765');
  const [busy, setBusy] = useState(false);
  const running = s.role === 'host' && s.connection !== 'idle';

  const start = async () => {
    setBusy(true);
    await run(() => P2PCall.startLocalServer(parseInt(port, 10) || 8765), 'Could not start server');
    setBusy(false);
  };
  const stop = () => run(() => P2PCall.stopLocalServer());
  const back = async () => {
    if (running) {
      await run(() => P2PCall.stopLocalServer());
    }
    onBack();
  };

  return (
    <ScrollView
      showsVerticalScrollIndicator={false}
      showsHorizontalScrollIndicator={false}
      contentContainerStyle={styles.root}
      keyboardShouldPersistTaps="handled">
      <Heading
        back={back}
        action="Host a"
        detail={
          running
            ? 'Keep this room open while the other phone joins.'
            : 'Use the default port unless you need a different one.'
        }
      />
      <StatusPill state={s.role === 'host' ? s.connection : 'idle'} />

      {!running ? (
        <Card style={styles.card}>
          <Text style={styles.label}>Port</Text>
          <TextInput
            accessibilityLabel="Port"
            value={port}
            onChangeText={setPort}
            keyboardType="number-pad"
            style={styles.input}
            placeholderTextColor={colors.muted}
          />
          <Button title="Create room" onPress={start} loading={busy} />
          {s.error && s.role === 'none' ? <Text style={styles.error}>{s.error}</Text> : null}
        </Card>
      ) : (
        <>
          <Card style={styles.card}>
            <Text style={styles.label}>Room ID</Text>
            <View
              style={{
                flexDirection: 'row',
                alignItems: 'center',
                backgroundColor: colors.accent,
                borderRadius: 16,
                padding: 10,
              }}>
              <Text selectable adjustsFontSizeToFit numberOfLines={1} style={styles.room}>
                {s.roomId ?? '------'}
              </Text>
              {s.roomId && (
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="Copy room ID"
                  onPress={() => {
                    if (s.roomId) {
                      Clipboard.setString(s.roomId);
                      ToastAndroid.show('Room ID copied', ToastAndroid.SHORT);
                    }
                  }}
                  style={{
                    backgroundColor: colors.onAccent,
                    paddingHorizontal: 16,
                    paddingVertical: 12,
                    borderRadius: 99,
                  }}>
                  <Text style={{color: colors.pillText, fontWeight: '800'}}>Copy</Text>
                </Pressable>
              )}
            </View>
            <Text style={styles.hint}>The other phone only needs this ID for manual setup.</Text>
          </Card>

          <Card style={styles.card}>
            <Text style={styles.label}>Connect to this device at</Text>
            {s.addresses.length === 0 ? (
              <Text style={styles.warn}>
                No local network address found. Connect to Wi-Fi or turn on the hotspot.
              </Text>
            ) : (
              s.addresses.map(a => (
                <View key={a.iface + a.ip} style={styles.row}>
                  <Text style={styles.mono}>
                    {a.ip}:{s.port}
                  </Text>
                  <Text style={styles.iface}>{a.iface}</Text>
                </View>
              ))
            )}
          </Card>

          <Card style={styles.card}>
            <Text style={styles.label}>Client</Text>
            {s.connection === 'connected' ? (
              <Text style={styles.value}>
                {s.remoteName ?? 'Unknown device'} ({s.remoteAddress ?? '?'})
              </Text>
            ) : (
              <Text style={styles.hint}>Waiting for a client to join…</Text>
            )}
          </Card>

          <Button title="Close room" variant="danger" onPress={stop} />
        </>
      )}
    </ScrollView>
  );
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    root: {padding: 20, gap: 16, maxWidth: 560, width: '100%', alignSelf: 'center'},
    title: {color: colors.text, fontSize: 28, fontWeight: '800'},
    card: {gap: 12},
    label: {
      color: colors.muted,
      fontSize: 12,
      fontWeight: '700',
      textTransform: 'uppercase',
      letterSpacing: 1,
    },
    room: {
      flex: 1,
      color: colors.onAccent,
      fontSize: 36,
      fontWeight: '900',
      letterSpacing: 4,
      backgroundColor: colors.accent,
      textAlign: 'center',
      padding: 10,
      borderRadius: 12,
    },
    hint: {color: colors.muted, fontSize: 15, lineHeight: 22},
    value: {color: colors.text, fontSize: 16},
    mono: {flexShrink: 1, color: colors.text, fontSize: 18, fontFamily: 'monospace'},
    iface: {color: colors.muted, fontSize: 12},
    row: {flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center'},
    input: {
      color: colors.text,
      backgroundColor: colors.bg,
      borderRadius: 16,
      borderWidth: 1,
      borderColor: colors.cardBorder,
      paddingHorizontal: 14,
      minHeight: 52,
      fontSize: 16,
    },
    error: {color: colors.red, fontSize: 14},
    warn: {color: colors.amber, fontSize: 14},
  });
