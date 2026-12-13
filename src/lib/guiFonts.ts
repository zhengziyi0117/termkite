import { terminalFontFamily } from './terminalFonts';

// Native Markdown's CJK spans resolve this Expo alias on Android and iOS.
export const chatCjkFontFamily = 'WhipChatCJK';

export const guiFontFamilies = {
  regular: 'Inter-Regular',
  medium: 'Inter-Medium',
  semiBold: 'Inter-SemiBold',
  bold: 'Inter-Bold',
  extraBold: 'Inter-ExtraBold',
  black: 'Inter-Black',
  mono: terminalFontFamily,
} as const;

export function guiFontFamilyForClasses(className: string): string | undefined {
  // Leave family selection and weights to the system except for code.
  return /\bfont-mono\b/.test(className) ? guiFontFamilies.mono : undefined;
}
