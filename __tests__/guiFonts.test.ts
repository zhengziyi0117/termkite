import { guiFontFamilies, guiFontFamilyForClasses } from '../src/lib/guiFonts';

describe('GUI font family', () => {
  it.each(['text-base', 'font-medium', 'font-semibold', 'font-bold', 'font-extrabold', 'font-black'])(
    'leaves %s to the system font', className => {
      expect(guiFontFamilyForClasses(className)).toBeUndefined();
    },
  );

  it('maps deliberate monospace text to the bundled JetBrains Mono face', () => {
    expect(guiFontFamilyForClasses('font-mono font-black')).toBe(guiFontFamilies.mono);
    expect(guiFontFamilies.mono).toBe('HerdrTerminalMono');
  });
});
