import {useColorScheme} from 'react-native';
const shared = {
  ink: '#0E0F13',
  accent: '#557A4D',
  onAccent: '#FFFFFF',
  pillText: '#294E30',
  danger: '#C73243',
  overlay: '#303138',
};
const light = {
  ...shared,
  bg: '#F6F3EC',
  card: '#FFFFFF',
  text: shared.ink,
  cardBorder: shared.accent,
  muted: '#63635F',
  green: shared.accent,
  red: '#B22537',
  amber: '#945400',
};
export const dark = {
  ...shared,
  bg: shared.ink,
  card: '#1A1C22',
  text: '#F6F3EC',
  cardBorder: shared.accent,
  muted: '#B1B3BC',
  green: '#B6D2BB',
  red: '#FF8992',
  amber: '#FFCB70',
};
export type Palette = typeof light;
export function useColors() {
  return useColorScheme() === 'dark' ? dark : light;
}
