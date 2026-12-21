import { ReactNode, useEffect, useRef, useState } from 'react';

type ToastItem = {
  id: string;
  message: string;
  tone: ToastTone;
};

type ToastTone = 'error' | 'success' | 'info';
type ToastListener = (message: string, tone: ToastTone) => void;

const toastListeners = new Set<ToastListener>();
let toastId = 0;

export function formatErrorMessage(error: unknown, fallback = '请求失败，请稍后重试') {
  if (error instanceof Error && error.message) return error.message;
  if (typeof error === 'string' && error) return error;
  return fallback;
}

export function showErrorToast(error: unknown) {
  const message = formatErrorMessage(error);
  toastListeners.forEach((listener) => listener(message, 'error'));
}

export function showSuccessToast(message: string) {
  toastListeners.forEach((listener) => listener(message, 'success'));
}

export function showInfoToast(message: string) {
  toastListeners.forEach((listener) => listener(message, 'info'));
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const timeouts = useRef<Array<ReturnType<typeof setTimeout>>>([]);

  useEffect(() => {
    const listener: ToastListener = (message, tone) => {
      const id = `toast-${toastId++}`;
      setToasts((current) => [...current, { id, message, tone }].slice(-3));
      const timeout = setTimeout(() => {
        setToasts((current) => current.filter((toast) => toast.id !== id));
      }, 5000);
      timeouts.current.push(timeout);
    };

    toastListeners.add(listener);
    return () => {
      toastListeners.delete(listener);
      timeouts.current.forEach(clearTimeout);
      timeouts.current = [];
    };
  }, []);

  return (
    <>
      {children}
      <div className="toast-stack" aria-live="polite" aria-atomic="true">
        {toasts.map((toast) => (
          <Toast key={toast.id} message={toast.message} tone={toast.tone} />
        ))}
      </div>
    </>
  );
}

export function Toast({ message, tone }: { message: string; tone: ToastTone }) {
  return (
    <div className={`toast ${tone}`} role="alert">
      <span className="toast-dot" aria-hidden="true" />
      <span className="toast-message">{message}</span>
    </div>
  );
}
