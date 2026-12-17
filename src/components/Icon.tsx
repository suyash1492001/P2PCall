import React from 'react';
import {Image} from 'react-native';
const icons = {
  video: require('../icons/video.png'),
  mic: require('../icons/mic.png'),
  flip: require('../icons/flip.png'),
  speaker: require('../icons/speaker.png'),
  end: require('../icons/end.png'),
  link: require('../icons/link.png'),
  wave: require('../icons/wave.png'),
  back: require('../icons/back.png'),
  join: require('../icons/join.png'),
  wifi: require('../icons/wifi.png'),
  plus: require('../icons/plus.png'),
};
export type SymbolName = keyof typeof icons;
export function Icon({name, color, size = 24}: {name: SymbolName; color: string; size?: number}) {
  return (
    <Image
      accessible={false}
      source={icons[name]}
      style={{width: size, height: size, tintColor: color}}
    />
  );
}
