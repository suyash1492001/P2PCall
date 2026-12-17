import {Icon} from '../components/Icon';
import React from 'react';
import {ScrollView, StyleSheet, Text, View} from 'react-native';
import {Button} from '../components/Button';
import {P2PCall} from '../native/P2PCall';
import {useP2PState} from '../store/callStore';
import {useColors, Palette} from '../theme';
import {withCallPermissions} from '../utils/permissions';
import {run} from '../utils/run';

export function IncomingCallScreen() {
  const colors = useColors();
  const styles = makeStyles(colors);
  const s = useP2PState();
  const accept = () =>
    withCallPermissions(
      () => run(() => P2PCall.acceptCall(), 'Could not accept the call') as Promise<void>,
    );
  const reject = () => run(() => P2PCall.rejectCall());

  return (
    <ScrollView
      showsVerticalScrollIndicator={false}
      showsHorizontalScrollIndicator={false}
      contentContainerStyle={styles.root}>
      <View
        style={{
          borderRadius: 100,
          padding: 18,
          borderColor: colors.cardBorder,
          borderWidth: 1,
          marginBottom: 24,
        }}>
        <View style={{padding: 34, borderRadius: 70, backgroundColor: colors.accent}}>
          <Icon name="video" size={52} color={colors.onAccent} />
        </View>
      </View>
      <Text style={styles.label}>Incoming video call</Text>
      <Text style={styles.name}>{s.remoteName ?? 'Unknown device'}</Text>
      <Text style={styles.sub}>{s.remoteAddress ?? ''}</Text>
      <View style={styles.row}>
        <Button title="Decline" variant="danger" onPress={reject} style={styles.btn} />
        <Button title="Accept" variant="success" onPress={accept} style={styles.btn} />
      </View>
    </ScrollView>
  );
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    root: {flexGrow: 1, alignItems: 'center', justifyContent: 'center', padding: 22, gap: 8},
    label: {color: colors.muted, fontSize: 14, letterSpacing: 1, textTransform: 'uppercase'},
    name: {textAlign: 'center', color: colors.text, fontSize: 34, fontWeight: '800', marginTop: 8},
    sub: {color: colors.muted, fontSize: 15, marginBottom: 40},
    row: {flexDirection: 'row', gap: 14, alignSelf: 'stretch'},
    btn: {flex: 1, paddingHorizontal: 4},
  });
