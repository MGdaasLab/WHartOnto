import type { ButtonHTMLAttributes, ReactNode } from 'react';

export function IconButton({ className = '', children, ...props }: ButtonHTMLAttributes<HTMLButtonElement> & { children: ReactNode }) {
  return (
    <button className={['icon-btn', className].filter(Boolean).join(' ')} {...props}>
      {children}
    </button>
  );
}
