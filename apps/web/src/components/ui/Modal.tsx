import { AlertTriangle, CheckCircle2, Info, OctagonAlert, Trash2, X } from 'lucide-react';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Button } from './Button';

export type ModalTone = 'default' | 'info' | 'success' | 'warning' | 'danger';
export type ModalSize = 'sm' | 'md' | 'lg' | 'xl';

function defaultToneIcon(tone: Exclude<ModalTone, 'default'>): ReactNode {
  switch (tone) {
    case 'danger':
      return <Trash2 size={17} />;
    case 'warning':
      return <AlertTriangle size={17} />;
    case 'success':
      return <CheckCircle2 size={17} />;
    case 'info':
    default:
      return <Info size={17} />;
  }
}

export function Modal({
  open,
  title,
  subtitle,
  eyebrow,
  icon,
  tone = 'default',
  children,
  footer,
  placement = 'center',
  size,
  onClose
}: {
  open: boolean;
  title: string;
  subtitle?: string;
  eyebrow?: string;
  icon?: ReactNode;
  tone?: ModalTone;
  children: ReactNode;
  footer?: ReactNode;
  placement?: 'center' | 'right';
  size?: ModalSize;
  onClose: () => void;
}) {
  // 进入动画：首帧先渲染初始态，下一帧再切到进入态；关闭仍然立即卸载，不改变调用方的时序
  const [entered, setEntered] = useState(false);
  const overlayRef = useRef<HTMLDivElement | null>(null);
  const frame = useRef<number | undefined>(undefined);

  useEffect(() => {
    if (!open) {
      setEntered(false);
      return;
    }
    frame.current = window.requestAnimationFrame(() => {
      // 强制一次样式计算，确保初始态先落地，浏览器才会跑 transition
      if (overlayRef.current) void overlayRef.current.offsetWidth;
      setEntered(true);
    });
    return () => {
      if (frame.current) window.cancelAnimationFrame(frame.current);
    };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open, onClose]);

  if (!open) return null;

  const isRight = placement === 'right';
  const overlayClass = [
    'modal-overlay',
    isRight ? 'modal-overlay-right' : '',
    entered ? 'open' : ''
  ].filter(Boolean).join(' ');
  const sizeClass = size ? `modal-${size}` : '';
  const toneClass = tone !== 'default' ? `modal-tone-${tone}` : '';
  const modalClass = ['modal', isRight ? 'modal-right' : '', sizeClass, toneClass].filter(Boolean).join(' ');
  const resolvedIcon = icon ?? (tone !== 'default' ? defaultToneIcon(tone) : undefined);
  const hasRichHeader = Boolean(resolvedIcon || eyebrow || subtitle);

  return (
    <div className={overlayClass} ref={overlayRef} role="presentation">
      <section className={modalClass} role="dialog" aria-modal="true" aria-label={title}>
        <header className={`modal-header${hasRichHeader ? ' is-rich' : ''}`}>
          <div className="modal-header-main">
            {resolvedIcon && <span className="modal-header-icon" aria-hidden="true">{resolvedIcon}</span>}
            <div className="modal-header-copy">
              <div className="modal-title-row">
                <h2>{title}</h2>
                {eyebrow && <span className="modal-eyebrow">{eyebrow}</span>}
              </div>
              {subtitle && <p className="modal-subtitle">{subtitle}</p>}
            </div>
          </div>
          <Button variant="ghost" size="sm" className="modal-close-btn" aria-label="关闭" onClick={onClose}>
            <X aria-hidden="true" size={16} />
          </Button>
        </header>
        <div className="modal-body">{children}</div>
        {footer && <footer className="modal-footer">{footer}</footer>}
      </section>
    </div>
  );
}

export function ModalNotice({
  tone = 'info',
  title,
  badge,
  children
}: {
  tone?: Exclude<ModalTone, 'default'>;
  title?: string;
  badge?: ReactNode;
  children: ReactNode;
}) {
  const icon = tone === 'danger'
    ? <OctagonAlert size={15} />
    : tone === 'warning'
      ? <AlertTriangle size={15} />
      : tone === 'success'
        ? <CheckCircle2 size={15} />
        : <Info size={15} />;

  return (
    <div className={`modal-notice is-${tone}`}>
      <span className="modal-notice-icon" aria-hidden="true">{icon}</span>
      <div className="modal-notice-body">
        {title && <strong className="modal-notice-title">{title}</strong>}
        <div className="modal-notice-text">{children}</div>
      </div>
      {badge && <span className="modal-notice-badge">{badge}</span>}
    </div>
  );
}

export function ConfirmModal({
  open,
  tone = 'danger',
  eyebrow = 'DANGER ACTION · 移除确认',
  icon,
  title,
  subtitle,
  description,
  warning,
  children,
  confirmLabel = '确认删除',
  cancelLabel = '取消',
  confirmVariant,
  isPending = false,
  confirmDisabled = false,
  onConfirm,
  onClose
}: {
  open: boolean;
  tone?: Exclude<ModalTone, 'default'>;
  eyebrow?: string;
  icon?: ReactNode;
  title: string;
  subtitle?: string;
  description?: ReactNode;
  warning?: ReactNode;
  children?: ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  confirmVariant?: 'primary' | 'danger' | 'secondary';
  isPending?: boolean;
  confirmDisabled?: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  const resolvedVariant = confirmVariant ?? (tone === 'danger' ? 'danger' : 'primary');

  return (
    <Modal
      open={open}
      size="sm"
      tone={tone}
      icon={icon ?? defaultToneIcon(tone)}
      eyebrow={eyebrow}
      title={title}
      subtitle={subtitle}
      onClose={() => {
        if (!isPending) onClose();
      }}
      footer={
        <>
          <Button type="button" variant="secondary" onClick={onClose} disabled={isPending}>
            {cancelLabel}
          </Button>
          <Button
            type="button"
            variant={resolvedVariant}
            onClick={onConfirm}
            disabled={isPending || confirmDisabled}
          >
            {confirmLabel}
          </Button>
        </>
      }
    >
      <div className="confirm-modal-stack">
        {description && <ModalNotice tone={tone}>{description}</ModalNotice>}
        {warning && <ModalNotice tone="warning">{warning}</ModalNotice>}
        {children}
      </div>
    </Modal>
  );
}
