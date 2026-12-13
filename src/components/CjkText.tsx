import type { ReactNode } from 'react';

/** Prefer the platform's system fonts for all UI and CJK text. */
export function renderCjkText(children: ReactNode): ReactNode {
  return children;
}
