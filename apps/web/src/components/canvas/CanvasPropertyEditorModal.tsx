import { useEffect, useState } from 'react';
import type { OntologyProperty } from '../../api/types';
import { Button, SelectField, Switch, TextAreaField, TextField } from '../ui';

export type PropertyDraft = Omit<OntologyProperty, 'projectId'> & { projectId?: string };

export function CanvasPropertyEditorPanel({
  value,
  canEdit,
  onCancel,
  onSave
}: {
  value: PropertyDraft;
  canEdit: boolean;
  onCancel: () => void;
  onSave: (value: PropertyDraft) => void;
}) {
  const [draft, setDraft] = useState(value);

  useEffect(() => setDraft(value), [value]);

  function save() {
    if (!draft.name.trim() || !draft.code.trim()) return;
    onSave({
      ...draft,
      name: draft.name.trim(),
      code: draft.code.trim(),
      dataType: draft.dataType || 'string',
      ruleJson: draft.ruleJson?.trim() || '{}'
    });
  }

  return (
    <div className="property-editor-panel">
      <header className="property-editor-subhead">
        <Button variant="ghost" size="sm" onClick={onCancel}>返回对象类型</Button>
        <h4>编辑属性</h4>
      </header>
      <div className="stack-form">
        <TextField label="属性名称" disabled={!canEdit} value={draft.name} onChange={(event) => setDraft({ ...draft, name: event.target.value })} />
        <TextField label="属性标识符" disabled={!canEdit} value={draft.code} onChange={(event) => setDraft({ ...draft, code: event.target.value })} />
        <SelectField label="数据类型" disabled={!canEdit} value={draft.dataType} onChange={(event) => setDraft({ ...draft, dataType: event.target.value })}>
          <option value="string">字符串</option>
          <option value="number">数字</option>
          <option value="boolean">布尔</option>
          <option value="date">日期</option>
          <option value="datetime">时间</option>
          <option value="enum">枚举</option>
          <option value="reference">引用</option>
          <option value="json">JSON</option>
        </SelectField>
        <div className="form-inline">
          <span>必填</span>
          <Switch ariaLabel="属性必填" checked={draft.required} disabled={!canEdit} onCheckedChange={(checked) => setDraft({ ...draft, required: checked })} />
        </div>
        <TextField label="来源引用" disabled={!canEdit} value={draft.sourceRef ?? ''} onChange={(event) => setDraft({ ...draft, sourceRef: event.target.value })} />
        <TextField label="排序" disabled={!canEdit} type="number" value={draft.sortOrder} onChange={(event) => setDraft({ ...draft, sortOrder: Number(event.target.value) || 0 })} />
        <TextAreaField label="规则 JSON" disabled={!canEdit} value={draft.ruleJson ?? '{}'} onChange={(event) => setDraft({ ...draft, ruleJson: event.target.value })} />
      </div>
      <div className="canvas-editor-actions">
        <Button variant="ghost" onClick={onCancel}>取消</Button>
        <Button variant="primary" disabled={!canEdit || !draft.name.trim() || !draft.code.trim()} onClick={save}>保存属性</Button>
      </div>
    </div>
  );
}
