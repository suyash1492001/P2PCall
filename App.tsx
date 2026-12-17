import React, {useEffect, useState} from 'react';
import {Alert, BackHandler, StatusBar, StyleSheet, View} from 'react-native';
import {NoticeBanner} from './src/components/NoticeBanner';
import {P2PCall} from './src/native/P2PCall';
import {CallScreen} from './src/screens/CallScreen';
import {ClientScreen} from './src/screens/ClientScreen';
import {HomeScreen} from './src/screens/HomeScreen';
import {HostScreen} from './src/screens/HostScreen';
import {IncomingCallScreen} from './src/screens/IncomingCallScreen';
import {startStore, stopStore, useP2PState} from './src/store/callStore';
import {useColors, Palette} from './src/theme';
import {requestNotificationPermission} from './src/utils/permissions';

type Mode = 'home' | 'host' | 'client';

export default function App() {
  const colors = useColors();
  const styles = makeStyles(colors);
  const s = useP2PState();
  const [mode, setMode] = useState<Mode>('home');

  // One native subscription for the whole app lifetime.
  useEffect(() => {
    startStore();
    requestNotificationPermission();
    return stopStore;
  }, []);

  // After a JS reload the native side may still be hosting / connected: follow it.
  useEffect(() => {
    if (mode === 'home' && s.role !== 'none') {
      setMode(s.role);
    }
  }, [mode, s.role]);

  // Hardware back button.
  useEffect(() => {
    const sub = BackHandler.addEventListener('hardwareBackPress', () => {
      if (s.call !== 'idle') {
        Alert.alert('End call?', undefined, [
          {text: 'Stay', style: 'cancel'},
          {
            text: 'End call',
            style: 'destructive',
            onPress: () => P2PCall.endCall().catch(() => {}),
          },
        ]);
        return true;
      }
      if (mode !== 'home') {
        const cleanup =
          s.role === 'host'
            ? P2PCall.stopLocalServer()
            : s.role === 'client'
            ? P2PCall.disconnect()
            : Promise.resolve();
        cleanup.catch(() => {}).finally(() => setMode('home'));
        return true;
      }
      return false;
    });
    return () => sub.remove();
  }, [s.call, s.role, mode]);

  let screen: React.ReactNode;
  if (s.call === 'incoming') {
    screen = <IncomingCallScreen />;
  } else if (s.call !== 'idle') {
    screen = <CallScreen />;
  } else if (mode === 'host') {
    screen = <HostScreen onBack={() => setMode('home')} />;
  } else if (mode === 'client') {
    screen = <ClientScreen onBack={() => setMode('home')} />;
  } else {
    screen = <HomeScreen onSelect={setMode} />;
  }

  return (
    <View style={styles.root}>
      <StatusBar
        barStyle={
          colors.bg === colors.ink || (s.call !== 'idle' && s.call !== 'incoming')
            ? 'light-content'
            : 'dark-content'
        }
        backgroundColor={s.call === 'idle' || s.call === 'incoming' ? colors.bg : colors.ink}
      />
      {screen}
      <NoticeBanner />
    </View>
  );
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    root: {flex: 1, backgroundColor: colors.bg},
  });
