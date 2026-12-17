import React, {useEffect, useState} from 'react';
import {Pressable, StyleSheet, Text, View} from 'react-native';
import {P2PVideoView} from '../native/P2PVideoView';
import {P2PCall} from '../native/P2PCall';
import {useP2PState} from '../store/callStore';
import {Icon, SymbolName} from '../components/Icon';
import {dark as colors} from '../theme';
import {formatDuration} from '../utils/messages';
import {run} from '../utils/run';

function useCallSeconds(active: boolean) {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    if (!active) {
      return;
    }
    const t = setInterval(() => setSeconds(x => x + 1), 1000);
    return () => clearInterval(t);
  }, [active]);
  return seconds;
}

export function CallScreen() {
  const s = useP2PState();
  const everActive = s.call === 'active' || s.call === 'reconnecting';
  const seconds = useCallSeconds(s.call === 'active');
  const mediaRunning = s.call === 'connecting' || s.call === 'active' || s.call === 'reconnecting';

  let status = '';
  if (s.call === 'outgoing') {
    status = 'Calling…';
  } else if (s.call === 'connecting') {
    status = 'Connecting…';
  } else if (s.call === 'reconnecting') {
    status =
      s.connection === 'reconnecting'
        ? `Reconnecting… (${s.reconnectAttempt}/${s.maxReconnectAttempts})`
        : 'Reconnecting…';
  } else {
    status = formatDuration(seconds);
  }

  const localVisible = s.cameraOn && !s.inBackground;

  return (
    <View style={styles.root}>
      {/* Remote video fills the screen */}
      <P2PVideoView streamType="remote" scaling="fill" style={StyleSheet.absoluteFill} />
      {(!mediaRunning || !s.remoteCameraOn) && (
        <View style={[StyleSheet.absoluteFill, styles.placeholder]} pointerEvents="none">
          <Text style={styles.placeholderText}>
            {!mediaRunning
              ? 'Waiting for an answer…'
              : `${s.remoteName ?? 'Remote'}'s camera is off`}
          </Text>
        </View>
      )}

      {/* Header */}
      <View style={styles.header} pointerEvents="none">
        <Text style={styles.name}>{s.remoteName ?? 'Video call'}</Text>
        <Text style={[styles.status, s.call === 'reconnecting' && {color: colors.amber}]}>
          {status}
        </Text>
        {s.remoteMicMuted && mediaRunning ? (
          <Text style={styles.flag}>Microphone muted on the other device</Text>
        ) : null}
        {s.interrupted ? (
          <Text style={styles.flag}>Audio interrupted. Your mic is paused.</Text>
        ) : null}
      </View>

      {/* Local preview (picture-in-picture) */}
      {mediaRunning && (
        <View style={styles.pip}>
          {localVisible ? (
            <P2PVideoView
              streamType="local"
              overlay
              mirror={s.frontCamera}
              scaling="fill"
              style={StyleSheet.absoluteFill}
            />
          ) : (
            <View style={[StyleSheet.absoluteFill, styles.pipOff]}>
              <Text style={styles.pipOffText}>Camera off</Text>
            </View>
          )}
        </View>
      )}

      {/* Controls */}
      <View style={styles.controls}>
        {mediaRunning && (
          <>
            <Round
              label={s.micMuted ? 'Unmute' : 'Mute'}
              icon="mic"
              active={s.micMuted}
              onPress={() => run(() => P2PCall.toggleMicrophone())}
            />
            <Round
              label={s.cameraOn ? 'Camera' : 'Cam off'}
              icon="video"
              active={!s.cameraOn}
              onPress={() => run(() => P2PCall.toggleCamera())}
            />
            <Round
              label="Flip"
              icon="flip"
              disabled={!s.cameraOn}
              onPress={() => run(() => P2PCall.switchCamera())}
            />
            <Round
              label={s.speakerOn ? 'Speaker' : 'Earpiece'}
              icon="speaker"
              active={s.speakerOn}
              onPress={() => run(() => P2PCall.setSpeaker(!s.speakerOn))}
            />
          </>
        )}
        <Round
          label={everActive || mediaRunning ? 'End' : 'Cancel'}
          icon="end"
          danger
          onPress={() => run(() => P2PCall.endCall())}
        />
      </View>
    </View>
  );
}

function Round({
  label,
  icon,
  onPress,
  active,
  danger,
  disabled,
}: {
  label: string;
  icon: SymbolName;
  onPress: () => void;
  active?: boolean;
  danger?: boolean;
  disabled?: boolean;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      onPress={onPress}
      disabled={disabled}
      style={({pressed}) => [styles.roundWrap, {opacity: pressed ? 0.65 : 1}]}>
      <View
        style={[
          styles.round,
          active && styles.roundActive,
          danger && styles.roundDanger,
          disabled && {opacity: 0.4},
        ]}>
        <Icon name={icon} color={active ? colors.onAccent : '#fff'} />
        {active && icon !== 'speaker' && (
          <View
            style={{
              position: 'absolute',
              width: 30,
              height: 3,
              backgroundColor: colors.onAccent,
              transform: [{rotate: '45deg'}],
            }}
          />
        )}
      </View>
      <Text style={styles.roundLabel}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  root: {flex: 1, backgroundColor: '#000'},
  placeholder: {alignItems: 'center', justifyContent: 'center', backgroundColor: colors.bg},
  placeholderText: {
    color: colors.text,
    fontSize: 22,
    fontWeight: '600',
    textAlign: 'center',
    paddingHorizontal: 24,
  },
  header: {
    position: 'absolute',
    top: 28,
    left: 20,
    right: 134,
    backgroundColor: '#101116BF',
    borderRadius: 18,
    padding: 12,
  },
  name: {
    color: '#fff',
    fontSize: 20,
    fontWeight: '700',
    textShadowColor: '#000',
    textShadowRadius: 6,
  },
  status: {
    color: colors.green,
    fontSize: 15,
    marginTop: 2,
    textShadowColor: '#000',
    textShadowRadius: 6,
  },
  flag: {
    color: colors.amber,
    fontSize: 13,
    marginTop: 6,
    textShadowColor: '#000',
    textShadowRadius: 6,
  },
  pip: {
    position: 'absolute',
    top: 24,
    right: 16,
    width: 108,
    height: 152,
    borderRadius: 12,
    borderWidth: 2,
    borderColor: colors.accent,
    overflow: 'hidden',
    backgroundColor: '#111',
  },
  pipOff: {alignItems: 'center', justifyContent: 'center', backgroundColor: colors.card},
  pipOffText: {color: colors.muted, fontSize: 12},
  controls: {
    position: 'absolute',
    bottom: 16,
    backgroundColor: '#101116ED',
    borderRadius: 30,
    paddingVertical: 14,
    alignSelf: 'center',
    maxWidth: 470,
    width: '96%',

    flexDirection: 'row',
    justifyContent: 'space-evenly',
    alignItems: 'flex-start',
    paddingHorizontal: 8,
  },
  roundWrap: {alignItems: 'center', flex: 1},
  round: {
    width: 48,
    height: 48,
    borderRadius: 28,
    backgroundColor: colors.overlay,
    alignItems: 'center',
    justifyContent: 'center',
  },
  roundActive: {backgroundColor: colors.accent},
  roundDanger: {backgroundColor: colors.danger},
  roundIcon: {fontSize: 24},
  roundLabel: {
    color: '#fff',
    fontSize: 11,
    marginTop: 4,
    textShadowColor: '#000',
    textShadowRadius: 4,
  },
});
