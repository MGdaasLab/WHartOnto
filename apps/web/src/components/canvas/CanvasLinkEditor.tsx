import { useEffect, useState } from 'react';
import { Button, SelectField, TextAreaField, TextField } from '../ui';

export type LinkEditorValue = {
  id: string;
  code: string;
  name: string;
  description?: string;
  sourceObjectTypeId: string;
  targetObjectTypeId: string;
  sourceName: string;
  targetName: string;
  cardinality: string;
  ruleJson?: string;
};

export function CanvasLinkEditor({
  value,
  canEdit,
  onSave,
  onDelete
}: {
  value: LinkEditorValue;
  canEdit: boolean;
  onSave: (value: LinkEditorValue) => void;
  onDelete: () => void;
}) {
  const [draft, setDraft] = useState(value);

  useEffect(() => setDraft(value), [value]);

  return (
    <div className="canvas-editor">
      <div className="stack-form">
        <TextField label="关系名称" disabled={!canEdit} value={draft.name} onChange={(event) => setDraft({ ...draft, name: event.target.value })} />
        <TextField label="标识符" disabled={!canEdit} value={draft.code} onChange={(event) => setDraft({ ...draft, code: event.target.value })} />
        <TextAreaField label="描述" disabled={!canEdit} value={draft.description ?? ''} onChange={(event) => setDraft({ ...draft, description: event.target.value })} />
        <SelectField label="基数" disabled={!canEdit} value={draft.cardinality} onChange={(event) => setDraft({ ...draft, cardinality: event.target.value })}>
          <option value="ONE_TO_ONE">一对一</option>
          <option value="ONE_TO_MANY">一对多</option>
          <option value="MANY_TO_ONE">多对一</option>
          <option value="MANY_TO_MANY">多对多</option>
        </SelectField>
        <TextField label="源节点" disabled value={draft.sourceName} onChange={() => undefined} />
        <TextField label="目标节点" disabled value={draft.targetName} onChange={() => undefined} />
        <TextAreaField label="规则 JSON" disabled={!canEdit} value={draft.ruleJson ?? '{}'} onChange={(event) => setDraft({ ...draft, ruleJson: event.target.value })} />
      </div>
      <div className="canvas-editor-actions">
        <Button variant="danger" disabled={!canEdit} onClick={onDelete}>删除关系</Button>
        <Button variant="primary" disabled={!canEdit || !draft.name.trim() || !draft.code.trim()} onClick={() => onSave({ ...draft, ruleJson: draft.ruleJson?.trim() || '{}' })}>保存关系</Button>
      </div>
    </div>
  );
}
