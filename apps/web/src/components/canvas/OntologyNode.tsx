import { Handle, Position } from '@xyflow/react';
import { GripVertical } from 'lucide-react';
import type { CanvasNodeData } from '../../pages/canvasModel';
import { CanvasDiffBadge } from './CanvasDiffBadge';

type OntologyNodeData = Partial<CanvasNodeData> & {
  label?: string;
  code?: string;
};

const DEFAULT_ROW_CAP = 5;

/**
 * Property rows layout:
 * - unchanged properties keep their natural order and fill up to the row cap;
 *   the rest collapse into one "⋯ N 项未变" row (expandable on hover)
 * - every changed property (created / updated / deleted) is ALWAYS rendered,
 *   in its natural position when it fits the flow below, otherwise appended
 *   right after the collapse row — no change can be hidden by the cap
 */
function layoutPropertyRows(all: CanvasNodeData['properties']) {
  const rows: Array<
    | { kind: 'prop'; property: NonNullable<CanvasNodeData['properties']>[number]; hidden: boolean }
    | { kind: 'collapsed'; count: number }
  > = [];
  let collapsedCount = 0;
  let rendered = 0;

  for (const property of all ?? []) {
    const changed = property.diffState !== 'unchanged';
    if (changed) {
      // changed rows are always visible and never count toward the cap
      rows.push({ kind: 'prop', property, hidden: false });
      rendered += 1;
      continue;
    }
    if (rendered < DEFAULT_ROW_CAP) {
      rows.push({ kind: 'prop', property, hidden: false });
      rendered += 1;
    } else {
      // collapsed but still rendered — revealed on card hover
      rows.push({ kind: 'prop', property, hidden: true });
      collapsedCount += 1;
    }
  }

  if (collapsedCount > 0) {
    // insert the collapse marker before the first hidden row
    const firstHidden = rows.findIndex((row) => row.kind === 'prop' && row.hidden);
    rows.splice(firstHidden, 0, { kind: 'collapsed', count: collapsedCount });
  }
  return rows;
}

export function OntologyNode({ data, selected }: { data: OntologyNodeData; selected?: boolean }) {
  const diffState = data.diffState ?? 'unchanged';
  const allProperties = data.properties ?? [];
  const rows = layoutPropertyRows(allProperties);
  const changedCounts = allProperties.reduce(
    (acc, property) => {
      if (property.diffState === 'created') acc.created += 1;
      else if (property.diffState === 'updated') acc.updated += 1;
      else if (property.diffState === 'deleted') acc.deleted += 1;
      return acc;
    },
    { created: 0, updated: 0, deleted: 0 }
  );
  const changedObjectFields = new Set((data.objectFieldDiffs ?? []).map((field) => field.field));
  const cardDiffClass = diffState !== 'unchanged' && diffState !== 'updated' ? `node-card-${diffState}` : '';
  const hasPropertyChanges = changedCounts.created + changedCounts.updated + changedCounts.deleted > 0;

  return (
    <div className={['node-card', selected ? 'selected' : '', cardDiffClass].filter(Boolean).join(' ')}>
      <Handle type="target" position={Position.Left} className="port left" />
      <div className="node-card-header">
        <span className="node-card-drag-handle" title="拖动节点">
          <GripVertical aria-hidden="true" size={14} />
        </span>
        <span className="node-card-semantic-dot" aria-hidden="true" />
        <div className="node-card-heading">
          <span className={['node-card-title', changedObjectFields.has('name') ? 'object-field-updated' : ''].filter(Boolean).join(' ')}>{data.label ?? ''}</span>
          {data.code && <span className="node-card-code mono">{data.code}</span>}
        </div>
        <CanvasDiffBadge state={diffState} />
        {hasPropertyChanges && (
          <span className="prop-change-summary" title={`新增 ${changedCounts.created} · 修改 ${changedCounts.updated} · 删除 ${changedCounts.deleted}`}>
            {changedCounts.created > 0 && <span className="prop-change-chip created">+{changedCounts.created}</span>}
            {changedCounts.updated > 0 && <span className="prop-change-chip updated">~{changedCounts.updated}</span>}
            {changedCounts.deleted > 0 && <span className="prop-change-chip deleted">✕{changedCounts.deleted}</span>}
          </span>
        )}
      </div>
      <div className="node-card-body">
        {allProperties.length ? (
          <div className="node-card-props">
            {rows.map((row) =>
              row.kind === 'collapsed' ? (
                <div className="node-card-prop muted node-card-collapse" key="collapsed">
                  ⋯ {row.count} 项未变（悬停展开）
                </div>
              ) : (
                <div
                  className={`node-card-prop property-${row.property.diffState}${row.hidden ? ' hover-hidden' : ''}`}
                  key={row.property.id}
                >
                  <span className="node-card-prop-label">
                    {data.primaryKeyProperty && row.property.code === data.primaryKeyProperty && (
                      <span className="node-card-pk mono" title="主键">PK</span>
                    )}
                    <span className="node-card-prop-name">{row.property.name}</span>
                  </span>
                  <span className="node-card-prop-type">{row.property.dataType}</span>
                </div>
              )
            )}
          </div>
        ) : (
          <div className="node-card-prop muted">无属性</div>
        )}
      </div>
      <Handle type="source" position={Position.Right} className="port right" />
    </div>
  );
}
