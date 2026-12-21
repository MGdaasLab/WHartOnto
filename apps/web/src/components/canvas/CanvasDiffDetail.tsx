import type { FieldDiff } from '../../api/types';

export function CanvasDiffDetail({ title, fields }: { title: string; fields: FieldDiff[] }) {
  return (
    <section className="canvas-diff-detail" aria-label="变更详情">
      <strong>{title}</strong>
      {fields.length ? (
        <div className="canvas-diff-field-list">
          {fields.map((field) => (
            <div className="canvas-diff-field" key={field.field}>
              <span className="field-name">{field.field}</span>
              <span className="field-before">{String(field.before ?? '')}</span>
              <span className="field-after">{String(field.after ?? '')}</span>
            </div>
          ))}
        </div>
      ) : (
        <p className="muted">无字段级差异</p>
      )}
    </section>
  );
}
