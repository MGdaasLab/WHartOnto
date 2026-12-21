import type { HTMLAttributes, ReactNode } from 'react';

export function Table({ children, ...props }: HTMLAttributes<HTMLTableElement> & { children: ReactNode }) {
  return (
    <div className="table-wrap">
      <table className="table" {...props}>
        {children}
      </table>
    </div>
  );
}
