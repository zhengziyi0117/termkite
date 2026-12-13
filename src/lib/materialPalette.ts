import { Platform, PlatformColor, type ColorValue } from 'react-native';
import { useTheme } from '../theme';

// Keep native color references intact. The terminal renderer and alpha helpers
// elsewhere in the app require literal CSS colors.
export function materialPalette(dark: boolean) {
  function tone(group: 'accent1' | 'neutral1' | 'neutral2', shade: number, fallback: string): ColorValue {
    return Platform.OS === 'android' && Platform.Version >= 31
      ? PlatformColor(`@android:color/system_${group}_${shade}`, { fallback })
      : fallback;
  }
  return {
    canvas: dark ? tone('neutral1', 900, '#13131B') : tone('neutral1', 10, '#F9F8FF'),
    surface: dark ? tone('neutral1', 800, '#22222F') : '#FFFFFF',
    bar: dark ? tone('neutral2', 800, '#1D1D29') : tone('neutral2', 50, '#F0EFFA'),
    text: dark ? tone('neutral1', 50, '#F4F2FF') : tone('neutral1', 900, '#1C1C2C'),
    secondary: dark ? tone('neutral2', 200, '#C7C5D6') : tone('neutral2', 600, '#606075'),
    line: dark ? tone('neutral2', 700, '#38384A') : tone('neutral2', 100, '#E9E7F2'),
    primary: dark ? tone('accent1', 200, '#C2B9FF') : tone('accent1', 600, '#5746C4'),
    onPrimary: dark ? tone('accent1', 800, '#25156A') : '#FFFFFF',
    container: dark ? tone('accent1', 800, '#322B60') : tone('accent1', 100, '#E6E2FF'),
    onContainer: dark ? tone('accent1', 100, '#EBE6FF') : tone('accent1', 900, '#261B60'),
    middle: tone('accent1', 400, '#9183F5'),
    deep: tone('accent1', 700, '#4536A5'),
    light: tone('accent1', 200, '#BDB4FF'),
    online: dark ? '#64DDB1' : '#148361',
  };
}

const light = materialPalette(false);
const night = materialPalette(true);

export function useMaterialPalette() {
  return useTheme().isDark ? night : light;
}
