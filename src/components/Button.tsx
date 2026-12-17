import React from 'react';
import {ActivityIndicator, Pressable, StyleSheet, Text, ViewStyle} from 'react-native';
import {useColors, Palette} from '../theme';

interface Props {
  title: string;
  onPress: () => void;
  variant?: 'primary' | 'secondary' | 'danger' | 'success';
  disabled?: boolean;
  loading?: boolean;
  style?: ViewStyle;
}

export function Button({title, onPress, variant = 'primary', disabled, loading, style}: Props) {
  const colors = useColors();
  const styles = makeStyles(colors);
  const bg =
    variant === 'secondary'
      ? colors.onAccent
      : variant === 'danger'
      ? colors.danger
      : colors.accent;
  const foreground = variant === 'secondary' ? colors.pillText : colors.onAccent;
  return (
    <Pressable
      accessibilityRole="button"
      onPress={onPress}
      disabled={disabled || loading}
      style={({pressed}) => [
        styles.base,
        {backgroundColor: bg, opacity: disabled ? 0.45 : pressed ? 0.8 : 1},
        variant === 'secondary' && styles.secondary,
        style,
      ]}>
      {loading ? (
        <ActivityIndicator color={foreground} />
      ) : (
        <Text style={[styles.text, {color: foreground}]}>{title}</Text>
      )}
    </Pressable>
  );
}

const makeStyles = (colors: Palette) =>
  StyleSheet.create({
    base: {
      minHeight: 50,
      borderRadius: 999,
      paddingVertical: 12,
      alignItems: 'center',
      justifyContent: 'center',
      paddingHorizontal: 18,
    },
    secondary: {borderWidth: 1, borderColor: colors.cardBorder},
    text: {color: '#fff', fontSize: 16, fontWeight: '800'},
  });
