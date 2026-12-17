import React from 'react';
import {Pressable, Text, View} from 'react-native';
import {useColors} from '../theme';
import {Icon} from './Icon';

export function Heading({
  back,
  action,
  detail,
}: {
  back: () => void;
  action: string;
  detail: string;
}) {
  const c = useColors();
  return (
    <>
      <View style={{flexDirection: 'row', alignItems: 'center', gap: 14}}>
        <Pressable
          accessibilityLabel="Back"
          accessibilityRole="button"
          onPress={back}
          style={({pressed}) => ({
            width: 48,
            height: 48,
            alignItems: 'center',
            justifyContent: 'center',
            backgroundColor: pressed ? c.cardBorder : c.card,
            borderRadius: 24,
            borderWidth: 1,
            borderColor: c.cardBorder,
          })}>
          <Icon name="back" color={c.text} />
        </Pressable>
        <Text style={{fontSize: 19, fontWeight: '900', color: c.text}}>P2PCall</Text>
      </View>
      <View style={{marginTop: 14, gap: 10}}>
        <Text
          accessibilityRole="header"
          style={{fontSize: 36, letterSpacing: -1.3, fontWeight: '900', color: c.text}}>
          {action} <Text style={{backgroundColor: c.accent, color: c.onAccent}}> room. </Text>
        </Text>
        <Text style={{color: c.muted, fontSize: 16, lineHeight: 23}}>{detail}</Text>
      </View>
    </>
  );
}
