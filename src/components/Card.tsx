import React, {PropsWithChildren} from 'react';
import {StyleSheet, View, ViewStyle} from 'react-native';
import {useColors, Palette} from '../theme';

export function Card({children, style}: PropsWithChildren<{style?: ViewStyle}>) {
  const colors = useColors();
  const styles = makeStyles(colors);
  return <View style={[styles.card, style]}>{children}</View>;
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    card: {
      backgroundColor: colors.card,
      borderColor: colors.cardBorder,
      borderWidth: 1,
      borderRadius: 22,
      padding: 18,
    },
  });
