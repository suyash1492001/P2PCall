import React, {useEffect, useRef} from 'react';
import {Animated, Pressable, ScrollView, Text, View} from 'react-native';
import {Icon} from '../components/Icon';
import {useColors} from '../theme';

type Mode = 'host' | 'client';
function Choice({mode, select}: {mode: Mode; select: (m: Mode) => void}) {
  const c = useColors(),
    host = mode === 'host';
  const progress = useRef(new Animated.Value(0)).current;
  useEffect(() => {
    const animation = Animated.timing(progress, {
      toValue: 1,
      duration: 350,
      delay: host ? 0 : 85,
      useNativeDriver: true,
    });
    animation.start();
    return () => animation.stop();
  }, [progress, host]);
  return (
    <Animated.View
      style={{
        opacity: progress,
        transform: [{translateY: progress.interpolate({inputRange: [0, 1], outputRange: [16, 0]})}],
      }}>
      <Pressable
        accessibilityRole="button"
        onPress={() => select(mode)}
        style={({pressed}) => ({
          backgroundColor: host ? c.accent : c.card,
          borderColor: host ? c.accent : c.cardBorder,
          borderWidth: 1,
          borderRadius: 24,
          padding: 19,
          flexDirection: 'row',
          alignItems: 'center',
          gap: 14,
          opacity: pressed ? 0.78 : 1,
        })}>
        <View
          style={{
            backgroundColor: host ? c.onAccent : c.bg,
            borderRadius: 26,
            width: 52,
            height: 52,
            alignItems: 'center',
            justifyContent: 'center',
          }}>
          <Icon name={host ? 'plus' : 'join'} color={host ? c.accent : c.text} />
        </View>
        <View style={{flex: 1, gap: 4}}>
          <Text
            style={{
              fontSize: 21,
              fontWeight: '900',
              letterSpacing: -0.6,
              color: host ? c.onAccent : c.text,
            }}>
            {host ? 'Host a room' : 'Join a room'}
          </Text>
          <Text style={{fontSize: 14, lineHeight: 20, color: host ? c.onAccent : c.muted}}>
            {host
              ? 'Create a room and wait for a call.'
              : 'Find a nearby host or enter an IP address.'}
          </Text>
        </View>
        <View style={{transform: [{rotate: '135deg'}]}}>
          <Icon name="back" color={host ? c.onAccent : c.text} size={21} />
        </View>
      </Pressable>
    </Animated.View>
  );
}
export function HomeScreen({onSelect}: {onSelect: (mode: Mode) => void}) {
  const c = useColors();
  return (
    <ScrollView
      showsVerticalScrollIndicator={false}
      showsHorizontalScrollIndicator={false}
      contentContainerStyle={{
        padding: 22,
        width: '100%',
        alignSelf: 'center',
        maxWidth: 560,
        flexGrow: 1,
        gap: 14,
      }}>
      <View style={{flexDirection: 'row', alignItems: 'center', gap: 9}}>
        <View style={{backgroundColor: c.accent, padding: 8, borderRadius: 14}}>
          <Icon name="link" color={c.onAccent} />
        </View>
        <Text style={{fontSize: 23, fontWeight: '900', color: c.text, letterSpacing: -1, flex: 1}}>
          P2PCall
        </Text>
        <Icon name="video" color={c.text} size={25} />
      </View>
      <View style={{flexGrow: 1, justifyContent: 'center', paddingVertical: 20, gap: 16}}>
        <Text
          accessibilityRole="header"
          style={{
            fontSize: 47,
            fontWeight: '900',
            letterSpacing: -2,
            lineHeight: 55,
            color: c.text,
          }}>
          Video calls.{'\n'}Stay{' '}
          <Text style={{backgroundColor: c.accent, color: c.onAccent}}> local. </Text>
        </Text>
        <Text style={{fontSize: 17, lineHeight: 25, color: c.muted}}>
          Connect both phones to the same Wi-Fi network or hotspot.
        </Text>
      </View>
      <View
        style={{
          height: 86,
          alignItems: 'center',
          justifyContent: 'center',
          flexDirection: 'row',
          marginBottom: 14,
        }}
        accessible={false}>
        {[-1, 1].map(side => (
          <React.Fragment key={side}>
            {side === 1 && (
              <View
                style={{
                  flex: 1,
                  flexDirection: 'row',
                  alignItems: 'center',
                  justifyContent: 'space-evenly',
                }}>
                {[4, 6, 10, 17, 28, 16, 38, 54, 21, 41, 26, 14, 8, 6, 4].map((h, i) => (
                  <View
                    key={i}
                    style={{
                      width: 4,
                      height: h,
                      borderRadius: 3,
                      backgroundColor: c.accent,
                      opacity: h < 10 ? 0.35 : 1,
                    }}
                  />
                ))}
              </View>
            )}
            <View
              style={{
                width: 55,
                height: 82,
                borderRadius: 16,
                borderWidth: 3,
                borderColor: c.accent,
                backgroundColor: side === 1 ? c.accent : c.card,
                transform: [{rotate: side === 1 ? '10deg' : '-10deg'}],
                alignItems: 'center',
                justifyContent: 'center',
                marginHorizontal: 9,
              }}>
              <View
                style={{
                  position: 'absolute',
                  top: 5,
                  height: 3,
                  width: 14,
                  borderRadius: 2,
                  backgroundColor: side === 1 ? c.onAccent : c.text,
                }}
              />
              <Icon
                name={side === 1 ? 'video' : 'wave'}
                color={side === 1 ? c.onAccent : c.text}
                size={28}
              />
            </View>
          </React.Fragment>
        ))}
      </View>
      <Choice mode="host" select={onSelect} />
      <Choice mode="client" select={onSelect} />
      <View
        style={{
          flexDirection: 'row',
          alignItems: 'center',
          justifyContent: 'center',
          gap: 8,
          paddingVertical: 10,
        }}>
        <Icon name="wifi" color={c.muted} size={18} />
        <Text style={{color: c.muted, fontSize: 13, flexShrink: 1}}>
          Direct connection · No account required
        </Text>
      </View>
    </ScrollView>
  );
}
