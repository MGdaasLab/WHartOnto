import { useEffect, useState } from 'react';
import { Edit3, Plus, Trash2 } from 'lucide-react';
import { Button, TextAreaField, TextField } from '../ui';
import { createUuid } from '../../utils/id';
import { CanvasPropertyEditorPanel, type PropertyDraft } from './CanvasPropertyEditorModal';

export type NodeEditorValue = {
  id: string;
  code: string;
  name: string;
  description?: string;
  primaryKeyProperty?: string;
  properties: PropertyDraft[];
};

export function CanvasNodeEditor({
  value,
  canEdit,
  onSave,
  onDelete
}: {
  value: NodeEditorValue;
  canEdit: boolean;
  onSave: (value: NodeEditorValue) => void;
  onDelete: () => void;
}) {
  const [draft, setDraft] = useState(value);
  const [editingProperty, setEditingProperty] = useState<PropertyDraft>();
  const [selectedPrimaryPropertyId, setSelectedPrimaryPropertyId] = useState<string>();
  const valueSignature = JSON.stringify(value);

  useEffect(() => {
    setDraft(value);
    setSelectedPrimaryPropertyId(
      value.properties.find((property) => property.code === value.primaryKeyProperty)?.id
    );
  }, [valueSignature]);

  function saveProperty(property: PropertyDraft) {
    setDraft((current) => ({
      ...current,
      properties: current.properties
        .filter((item) => item.id !== property.id)
        .concat(property)
        .sort((left, right) => left.sortOrder - right.sortOrder)
    }));
    setEditingProperty(undefined);
  }

  function addProperty() {
    setEditingProperty({
      id: createUuid(),
      objectTypeId: draft.id,
      code: '',
      name: '',
      dataType: 'string',
      required: false,
      ruleJson: '{}',
      sourceRef: '',
      sortOrder: (draft.properties.length + 1) * 10
    });
  }

  if (editingProperty) {
    return (
      <div className="canvas-editor">
        <CanvasPropertyEditorPanel
          value={editingProperty}
          canEdit={canEdit}
          onCancel={() => setEditingProperty(undefined)}
          onSave={saveProperty}
        />
      </div>
    );
  }

  return (
    <div className="canvas-editor">
      <div className="stack-form">
        <TextField label="对象类型名称" disabled={!canEdit} value={draft.name} onChange={(event) => setDraft({ ...draft, name: event.target.value })} />
        <TextField label="标识符" disabled={!canEdit} value={draft.code} onChange={(event) => setDraft({ ...draft, code: event.target.value })} />
        <TextAreaField label="描述" disabled={!canEdit} value={draft.description ?? ''} onChange={(event) => setDraft({ ...draft, description: event.target.value })} />
      </div>

      <section className="property-editor-list">
        <div className="property-editor-head">
          <strong>属性({draft.properties.length})</strong>
          <Button variant="secondary" size="sm" disabled={!canEdit} onClick={addProperty}>
            <Plus aria-hidden="true" size={13} /> 添加属性
          </Button>
        </div>
        {draft.properties.length ? draft.properties.map((property) => (
          <div className="property-editor-row" key={property.id}>
            <span>
              <strong className="property-editor-title">
                {property.name || '未命名属性'}
                {selectedPrimaryPropertyId === property.id ? <span className="property-primary-badge">主键</span> : null}
              </strong>
              <small>{property.code} · {property.dataType}{property.required ? ' · 必填' : ''}</small>
            </span>
            <label className="property-primary-control">
              <input
                type="radio"
                name={`primary-key-${draft.id}`}
                aria-label={`设为主键 ${property.name || '未命名属性'} (${property.code})`}
                checked={selectedPrimaryPropertyId === property.id}
                disabled={!canEdit}
                onChange={() => setSelectedPrimaryPropertyId(property.id)}
              />
              <span>设为主键</span>
            </label>
            <Button variant="ghost" size="sm" disabled={!canEdit} aria-label={`编辑 ${property.name || property.code}`} onClick={() => setEditingProperty(property)}>
              <Edit3 aria-hidden="true" size={13} />
            </Button>
            <Button variant="ghost" size="sm" disabled={!canEdit} aria-label={`删除 ${property.name || property.code}`} onClick={() => setDraft({ ...draft, properties: draft.properties.filter((item) => item.id !== property.id) })}>
              <Trash2 aria-hidden="true" size={13} />
            </Button>
          </div>
        )) : <p className="muted">暂无属性</p>}
      </section>

      <div className="canvas-editor-actions">
        <Button variant="danger" disabled={!canEdit} onClick={onDelete}>删除对象类型</Button>
        <Button
          variant="primary"
          disabled={!canEdit || !draft.name.trim() || !draft.code.trim()}
          onClick={() => {
            const selectedPrimaryProperty = draft.properties.find((property) => property.id === selectedPrimaryPropertyId);
            onSave({ ...draft, primaryKeyProperty: selectedPrimaryProperty?.code.trim() || undefined });
          }}
        >
          保存对象类型
        </Button>
      </div>

    </div>
  );
}
