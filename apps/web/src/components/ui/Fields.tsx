import type { InputHTMLAttributes, ReactNode, SelectHTMLAttributes, TextareaHTMLAttributes } from 'react';

export function TextField({ label, hint, ...props }: InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string }) {
  return (
    <label className="form-group">
      <span>{label}</span>
      <input className="input" aria-label={label} {...props} />
      {hint && <small className="hint">{hint}</small>}
    </label>
  );
}

export function TextAreaField({ label, hint, ...props }: TextareaHTMLAttributes<HTMLTextAreaElement> & { label: string; hint?: string }) {
  return (
    <label className="form-group">
      <span>{label}</span>
      <textarea className="input" aria-label={label} {...props} />
      {hint && <small className="hint">{hint}</small>}
    </label>
  );
}

export function SelectField({ label, children, ...props }: SelectHTMLAttributes<HTMLSelectElement> & { label: string; children: ReactNode }) {
  return (
    <label className="form-group">
      <span>{label}</span>
      <select className="select" aria-label={label} {...props}>
        {children}
      </select>
    </label>
  );
}
