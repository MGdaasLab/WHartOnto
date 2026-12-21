import type { ReactNode } from 'react';
import { X } from 'lucide-react';

export function CanvasSidePanel({
  open,
  title,
  kindLabel,
  kindTone,
  onClose,
  children
}: {
  open: boolean;
  title: string;
  kindLabel?: string;
  kindTone?: 'object' | 'link';
  onClose?: () => void;
  children: ReactNode;
}) {
  return (
    <aside className={open ? 'canvas-prop-panel open' : 'canvas-prop-panel'}>
      <header className="canvas-prop-panel-header">
        <div className="canvas-prop-panel-title-group">
          {kindLabel && <span className={`canvas-prop-panel-kind mono ${kindTone ?? 'object'}`}>{kindLabel}</span>}
          <h3>{title}</h3>
        </div>
        {onClose && (
          <button type="button" className="canvas-prop-panel-close" aria-label="关闭属性面板" onClick={onClose}>
            <X aria-hidden="true" size={16} />
          </button>
        )}
      </header>
      <div className="canvas-prop-panel-body">{children}</div>
    </aside>
  );
}
