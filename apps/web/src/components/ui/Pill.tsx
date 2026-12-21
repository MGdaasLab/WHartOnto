import type { ReactNode } from 'react';

export function Pill({ tone = 'neutral', children }: { tone?: 'success' | 'warn' | 'danger' | 'info' | 'neutral'; children: ReactNode }) {
  return <span className={`pill pill-${tone}`}>{children}</span>;
}
