import { Platform, PlatformColor } from 'react-native';
import { materialPalette } from '../src/lib/materialPalette';

jest.mock('react-native', () => ({
  Platform: { OS: 'android', Version: 30 },
  PlatformColor: jest.fn((token: string) => token),
}));

test('older Android uses the light and dark fallback colors', () => {
  expect(materialPalette(false).primary).toBe('#5746C4');
  expect(materialPalette(true).primary).toBe('#C2B9FF');
  expect(PlatformColor).not.toHaveBeenCalled();
});

test('Monet uses opposite tones for dark and light surfaces and keeps a fallback', () => {
  Object.assign(Platform, { Version: 31 });
  try {
    expect(materialPalette(false).container).toBe('@android:color/system_accent1_100');
    expect(materialPalette(true).container).toBe('@android:color/system_accent1_800');
    expect(PlatformColor).toHaveBeenCalledWith('@android:color/system_accent1_600', { fallback: '#5746C4' });
  } finally {
    Object.assign(Platform, { Version: 30 });
  }
});
