import type { HTMLAttributes, ReactNode } from 'react';

export function Card({ className = '', children, ...props }: HTMLAttributes<HTMLElement> & { children: ReactNode }) {
  return (
    <article className={['surface-card', className].filter(Boolean).join(' ')} {...props}>
      {children}
    </article>
  );
}
