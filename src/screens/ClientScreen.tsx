import {Heading} from '../components/Heading';
import React, {useEffect, useState} from 'react';
import {Pressable, ScrollView, StyleSheet, Text, TextInput, View} from 'react-native';
import {Button} from '../components/Button';
import {Card} from '../components/Card';
import {StatusPill} from '../components/StatusPill';
import {HostInfo, P2PCall} from '../native/P2PCall';
import {useP2PState} from '../store/callStore';
import {useColors, Palette} from '../theme';
import {withCallPermissions} from '../utils/permissions';
import {run} from '../utils/run';

export function ClientScreen({onBack}: {onBack: () => void}) {
  const colors = useColors();
  const styles = makeStyles(colors);
  const s = useP2PState();
  const [ip, setIp] = useState('');
  const [port, setPort] = useState('8765');
  const [room, setRoom] = useState('');
  const [busy, setBusy] = useState(false);

  const active = s.role === 'client';
  const idle = !active;

  // Discover hosts only while we are not connected (saves battery, avoids stale lists).
  useEffect(() => {
    if (!idle) {
      return;
    }
    run(() => P2PCall.startDiscovery(), 'Discovery failed');
    return () => {
      P2PCall.stopDiscovery().catch(() => {});
    };
  }, [idle]);

  const connect = async (target?: HostInfo) => {
    setBusy(true);
    await run(
      () =>
        P2PCall.connectToHost(
          target?.host ?? ip,
          target?.port ?? (parseInt(port, 10) || 8765),
          target?.roomId ?? room,
        ),
      'Could not connect',
    );
    setBusy(false);
  };

  const pick = (h: HostInfo) => {
    setIp(h.host);
    setPort(String(h.port));
    setRoom(h.roomId);
    connect(h);
  };

  const call = () =>
    withCallPermissions(
      () => run(() => P2PCall.startVideoCall(), 'Could not start the call') as Promise<void>,
    );
  const disconnect = () => run(() => P2PCall.disconnect());
  const back = async () => {
    if (active) {
      await run(() => P2PCall.disconnect());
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
        action="Join a"
        detail={
          active
            ? 'Check the connection below.'
            : 'Tap a nearby host or enter the details shown on the host phone.'
        }
      />
      <StatusPill state={active ? s.connection : 'idle'} />

      {!active && (
        <>
          <Card style={styles.card}>
            <Text style={styles.label}>Nearby hosts</Text>
            {s.hosts.length === 0 ? (
              <Text style={styles.hint}>
                {s.discovering ? 'Searching for rooms…' : 'No rooms found.'}
              </Text>
            ) : (
              s.hosts.map(h => (
                <Pressable
                  key={h.host + h.roomId}
                  onPress={() => pick(h)}
                  accessibilityRole="button"
                  disabled={busy}
                  style={({pressed}) => [styles.host, {opacity: pressed ? 0.6 : 1}]}>
                  <Text style={styles.hostName}>{h.name}</Text>
                  <Text style={styles.hostSub}>
                    {h.host}:{h.port} · room {h.roomId}
                  </Text>
                </Pressable>
              ))
            )}
          </Card>

          <Card style={styles.card}>
            <Text style={styles.label}>Connect manually</Text>
            <TextInput
              accessibilityLabel="Host IP address"
              value={ip}
              onChangeText={setIp}
              placeholder="Host IP, e.g. 192.168.1.23"
              placeholderTextColor={colors.muted}
              keyboardType="numbers-and-punctuation"
              autoCapitalize="none"
              style={styles.input}
            />
            <View style={styles.inline}>
              <TextInput
                accessibilityLabel="Port"
                value={port}
                onChangeText={setPort}
                placeholder="Port"
                placeholderTextColor={colors.muted}
                keyboardType="number-pad"
                style={[styles.input, {flex: 1}]}
              />
              <TextInput
                accessibilityLabel="Room ID"
                value={room}
                onChangeText={t => setRoom(t.toUpperCase())}
                placeholder="Room ID"
                placeholderTextColor={colors.muted}
                autoCapitalize="characters"
                autoCorrect={false}
                style={[styles.input, {flex: 1.4}]}
              />
            </View>
            <Button
              title="Connect"
              onPress={() => connect()}
              loading={busy}
              disabled={!ip || !room}
            />
          </Card>
        </>
      )}

      {active && s.connection === 'connecting' && (
        <Card style={styles.card}>
          <Text style={styles.value}>Connecting to {s.remoteAddress ?? ip}…</Text>
          <Button title="Cancel" variant="secondary" onPress={disconnect} />
        </Card>
      )}

      {active && s.connection === 'connected' && (
        <>
          <Card style={styles.card}>
            <Text style={styles.label}>Connected to</Text>
            <Text style={styles.value}>
              {s.remoteName ?? 'Host'} ({s.remoteAddress})
            </Text>
            <Text style={styles.hint}>Room {s.roomId}</Text>
          </Card>
          <Button title="Start video call" variant="success" onPress={call} />
          <Button title="Disconnect" variant="secondary" onPress={disconnect} />
        </>
      )}

      {active && s.connection === 'reconnecting' && (
        <Card style={styles.card}>
          <Text style={styles.warn}>
            Connection lost{!s.networkAvailable ? ' (no Wi-Fi)' : ''}. Reconnecting, attempt{' '}
            {s.reconnectAttempt}/{s.maxReconnectAttempts}…
          </Text>
          <Button title="Reconnect now" onPress={() => run(() => P2PCall.reconnect())} />
          <Button title="Disconnect" variant="secondary" onPress={disconnect} />
        </Card>
      )}

      {active && s.connection === 'failed' && (
        <Card style={styles.card}>
          <Text style={styles.error}>{s.error ?? 'Connection failed.'}</Text>
          <Button title="Retry" onPress={() => run(() => P2PCall.reconnect())} />
          <Button title="Change host" variant="secondary" onPress={disconnect} />
        </Card>
      )}
    </ScrollView>
  );
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    root: {padding: 20, gap: 16, maxWidth: 560, width: '100%', alignSelf: 'center'},
    title: {color: colors.text, fontSize: 28, fontWeight: '800'},
    card: {gap: 10},
    label: {
      color: colors.muted,
      fontSize: 12,
      fontWeight: '700',
      textTransform: 'uppercase',
      letterSpacing: 1,
    },
    hint: {color: colors.muted, fontSize: 15, lineHeight: 22},
    value: {color: colors.text, fontSize: 16},
    warn: {color: colors.amber, fontSize: 14, lineHeight: 20},
    error: {color: colors.red, fontSize: 14, lineHeight: 20},
    inline: {flexDirection: 'row', gap: 10},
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
    host: {
      backgroundColor: colors.bg,
      borderRadius: 16,
      borderWidth: 1,
      borderColor: colors.accent,
      padding: 12,
    },
    hostName: {color: colors.text, fontSize: 16, fontWeight: '700'},
    hostSub: {color: colors.muted, fontSize: 13, marginTop: 2},
  });
