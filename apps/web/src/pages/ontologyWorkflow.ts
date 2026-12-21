import type { Edge, Node } from '@xyflow/react';
import type {
  DiffVisualState,
  FieldDiff,
  OntologyBranch,
  OntologyDiffChange,
  OntologyDiffType,
  OntologyLinkType,
  OntologyObjectType,
  OntologyProperty
} from '../api/types';

export type ObjectTypeDiffPayload = Omit<Partial<OntologyObjectType>, 'primaryKeyProperty'> & {
  primaryKeyProperty?: string | null;
};

type ObjectCreateInput = {
  id: string;
  code: string;
  name: string;
  description?: string;
  primaryKeyProperty?: string | null;
};

const CHANGE_LABELS: Record<OntologyDiffType, string> = {
  'object.create': '新增节点',
  'object.update': '修改节点',
  'object.delete': '删除节点',
  'property.create': '新增属性',
  'property.update': '修改属性',
  'property.delete': '删除属性',
  'link.create': '新增链接',
  'link.update': '修改链接',
  'link.delete': '删除链接',
  'layout.update': '布局变更'
};

const VISUAL_STATE_BY_TYPE: Partial<Record<OntologyDiffType, Exclude<DiffVisualState, 'unchanged'>>> = {
  'object.create': 'created',
  'object.update': 'updated',
  'object.delete': 'deleted',
  'property.create': 'created',
  'property.update': 'updated',
  'property.delete': 'deleted',
  'link.create': 'created',
  'link.update': 'updated',
  'link.delete': 'deleted'
};

const AUTO_LAYOUT_START_X = 80;
const AUTO_LAYOUT_START_Y = 80;
const AUTO_LAYOUT_COLUMN_GAP = 80;
const AUTO_LAYOUT_ROW_GAP = 40;
const AUTO_LAYOUT_DEFAULT_NODE_WIDTH = 220;
const AUTO_LAYOUT_DEFAULT_NODE_HEIGHT = 200;

export function autoLayoutNodes<T extends Record<string, unknown>>(nodes: Array<Node<T>>, edges: Edge[]) {
  const nodeIds = new Set(nodes.map((node) => node.id));
  const connectedIds = new Set<string>();
  const outgoing = new Map<string, string[]>();
  const incomingCounts = new Map<string, number>();
  const ranks = new Map<string, number>();
  const nodeById = new Map(nodes.map((node) => [node.id, node]));

  nodes.forEach((node) => {
    outgoing.set(node.id, []);
    incomingCounts.set(node.id, 0);
    ranks.set(node.id, 0);
  });

  edges.forEach((edge) => {
    if (!nodeIds.has(edge.source) || !nodeIds.has(edge.target) || edge.source === edge.target) return;
    connectedIds.add(edge.source);
    connectedIds.add(edge.target);
    outgoing.get(edge.source)!.push(edge.target);
    incomingCounts.set(edge.target, (incomingCounts.get(edge.target) ?? 0) + 1);
  });

  const sortedIds = [...nodes].sort(compareNodesForLayout).map((node) => node.id);
  const queue = sortedIds.filter((id) => connectedIds.has(id) && incomingCounts.get(id) === 0);

  while (queue.length) {
    const sourceId = queue.shift()!;
    outgoing.get(sourceId)!.forEach((targetId) => {
      ranks.set(targetId, Math.max(ranks.get(targetId) ?? 0, (ranks.get(sourceId) ?? 0) + 1));
      incomingCounts.set(targetId, (incomingCounts.get(targetId) ?? 0) - 1);
      if (incomingCounts.get(targetId) === 0) {
        queue.push(targetId);
        queue.sort((left, right) => compareNodesForLayout(nodeById.get(left)!, nodeById.get(right)!));
      }
    });
  }

  const maxConnectedRank = Math.max(...Array.from(connectedIds, (id) => ranks.get(id) ?? 0), -1);
  const columns = new Map<number, Array<Node<T>>>();
  nodes.forEach((node) => {
    const rank = connectedIds.has(node.id) ? ranks.get(node.id) ?? 0 : maxConnectedRank + 1;
    const column = columns.get(rank) ?? [];
    column.push(node);
    columns.set(rank, column);
  });

  const positions = new Map<string, { x: number; y: number }>();
  let nextColumnX = AUTO_LAYOUT_START_X;
  [...columns.entries()]
    .sort(([leftRank], [rightRank]) => leftRank - rightRank)
    .forEach(([, columnNodes]) => {
      let nextNodeY = AUTO_LAYOUT_START_Y;
      let columnWidth = 0;
      [...columnNodes].sort(compareNodesForLayout).forEach((node) => {
        const { width, height } = readLayoutDimensions(node);
        positions.set(node.id, {
          x: nextColumnX,
          y: nextNodeY
        });
        columnWidth = Math.max(columnWidth, width);
        nextNodeY += height + AUTO_LAYOUT_ROW_GAP;
      });
      nextColumnX += columnWidth + AUTO_LAYOUT_COLUMN_GAP;
    });

  return nodes.map((node) => ({
    ...node,
    position: positions.get(node.id) ?? node.position
  }));
}

function compareNodesForLayout(left: Node, right: Node) {
  return left.position.y - right.position.y
    || left.position.x - right.position.x
    || readLayoutLabel(left).localeCompare(readLayoutLabel(right), 'zh-Hans-CN')
    || left.id.localeCompare(right.id);
}

function readLayoutLabel(node: Node) {
  return typeof node.data.label === 'string' ? node.data.label : node.id;
}

function readLayoutDimensions(node: Node) {
  return {
    width: readPositiveDimension(node.measured?.width)
      ?? readPositiveDimension(node.width)
      ?? AUTO_LAYOUT_DEFAULT_NODE_WIDTH,
    height: readPositiveDimension(node.measured?.height)
      ?? readPositiveDimension(node.height)
      ?? AUTO_LAYOUT_DEFAULT_NODE_HEIGHT
  };
}

function readPositiveDimension(value: number | undefined) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : undefined;
}

export function buildObjectCreateChange(input: ObjectCreateInput): OntologyDiffChange {
  return {
    id: `change-${input.id}`,
    type: 'object.create',
    entityId: input.id,
    entityName: input.name,
    before: null,
    after: input,
    summary: `新增对象：${input.name}`
  };
}

export function buildObjectUpdateChange(before: ObjectTypeDiffPayload, after: ObjectTypeDiffPayload): OntologyDiffChange {
  const entityId = String(after.id ?? before.id);
  const entityName = String(after.name ?? before.name ?? entityId);
  return {
    id: `change-object-update-${entityId}`,
    type: 'object.update',
    entityId,
    entityName,
    before,
    after,
    summary: `修改对象：${entityName}`
  };
}

export function buildPropertyCreateChange(input: OntologyProperty): OntologyDiffChange {
  return {
    id: `change-property-${input.id}`,
    type: 'property.create',
    entityId: input.id,
    entityName: input.name,
    before: null,
    after: input,
    summary: `新增属性：${input.name}`
  };
}

export function buildPropertyUpdateChange(before: OntologyProperty, after: OntologyProperty): OntologyDiffChange {
  return {
    id: `change-property-update-${after.id}`,
    type: 'property.update',
    entityId: after.id,
    entityName: after.name,
    before,
    after,
    summary: `修改属性：${after.name}`
  };
}

export function buildPropertyDeleteChange(input: OntologyProperty): OntologyDiffChange {
  return {
    id: `change-property-delete-${input.id}`,
    type: 'property.delete',
    entityId: input.id,
    entityName: input.name,
    before: input,
    after: null,
    summary: `删除属性：${input.name}`
  };
}

export function buildLinkCreateChange(input: {
  id: string;
  code: string;
  name: string;
  sourceObjectTypeId: string;
  targetObjectTypeId: string;
  cardinality: string;
  description?: string;
  ruleJson?: string;
}): OntologyDiffChange {
  return {
    id: `change-${input.id}`,
    type: 'link.create',
    entityId: input.id,
    entityName: input.name,
    before: null,
    after: input,
    summary: `新增链接：${input.name}`
  };
}

export function buildLinkUpdateChange(before: Partial<OntologyLinkType>, after: Partial<OntologyLinkType>): OntologyDiffChange {
  const entityId = String(after.id ?? before.id);
  const entityName = String(after.name ?? before.name ?? entityId);
  return {
    id: `change-link-update-${entityId}`,
    type: 'link.update',
    entityId,
    entityName,
    before,
    after,
    summary: `修改链接：${entityName}`
  };
}

export function buildLayoutChange(layoutJson: string): OntologyDiffChange {
  return {
    id: `change-layout-${Date.now()}`,
    type: 'layout.update',
    entityId: 'canvas',
    entityName: '画布',
    before: null,
    after: { layoutJson },
    summary: '更新画布布局'
  };
}

export function serializeLayout(nodes: Node[], edges: Edge[]) {
  return JSON.stringify({
    nodes: nodes.map((node) => ({
      id: node.id,
      label: typeof node.data.label === 'string' ? node.data.label : '',
      x: node.position.x,
      y: node.position.y
    })),
    edges: edges.map((edge) => ({
      id: edge.id,
      source: edge.source,
      target: edge.target,
      label: edge.label
    })),
    viewport: { x: 0, y: 0, zoom: 1 }
  });
}

export function groupChangesByKind(changes: OntologyDiffChange[]) {
  return Object.entries(CHANGE_LABELS)
    .map(([key, label]) => ({
      key,
      label,
      changes: changes.filter((change) => change.type === key)
    }))
    .filter((group) => group.changes.length > 0);
}

export function buildDiffJson(changes: OntologyDiffChange[]) {
  return JSON.stringify({ changes });
}

export function mergeWorkingChange(changes: OntologyDiffChange[], next: OntologyDiffChange) {
  if (next.type === 'layout.update') {
    return changes.filter((change) => change.type !== 'layout.update').concat(next);
  }

  const existing = changes.find((change) => change.entityId === next.entityId && entityKind(change.type) === entityKind(next.type));
  if (!existing) return changes.concat(next);

  const rest = changes.filter((change) => change !== existing);
  if (isCreate(existing.type) && isDelete(next.type)) return rest;
  if (isCreate(existing.type) && isUpdate(next.type)) {
    return rest.concat({
      ...existing,
      entityName: next.entityName,
      after: next.after,
      summary: existing.summary.replace(existing.entityName, next.entityName)
    });
  }
  if (isUpdate(existing.type) && isUpdate(next.type)) {
    return rest.concat({ ...next, before: existing.before });
  }
  if (isUpdate(existing.type) && isDelete(next.type)) {
    return rest.concat({ ...next, before: existing.before });
  }
  return rest.concat(next);
}

export function deriveDiffPresentation(changes: OntologyDiffChange[]) {
  const objects = new Map<string, DiffVisualState>();
  const properties = new Map<string, DiffVisualState>();
  const links = new Map<string, DiffVisualState>();
  const fieldChanges = new Map<string, FieldDiff[]>();

  changes.forEach((change) => {
    const state = VISUAL_STATE_BY_TYPE[change.type];
    if (!state) return;
    if (change.type.startsWith('object.')) objects.set(change.entityId, state);
    if (change.type.startsWith('property.')) properties.set(change.entityId, state);
    if (change.type.startsWith('link.')) links.set(change.entityId, state);
    fieldChanges.set(change.id, buildFieldChanges(change));
  });

  return { objects, properties, links, fieldChanges };
}

export function buildFieldChanges(change: OntologyDiffChange): FieldDiff[] {
  const before = recordOrEmpty(change.before);
  const after = recordOrEmpty(change.after);
  const fields = fieldListForType(change.type);
  return fields
    .map((field) => ({ field, before: before[field], after: after[field] }))
    .filter((item) => item.before !== item.after);
}

export function summarizeBranchStatus(branch: Pick<OntologyBranch, 'name' | 'status'> | undefined, versionNo: number, changeCount: number, proposalStatus?: string) {
  if (!branch) return `main @ v${versionNo}`;
  if (branch.status === 'SUBMITTED') return `${branch.name} · proposal ${proposalStatus ?? 'SUBMITTED'}`;
  return `${branch.name} · ${changeCount} 个未提交变更 · ${branch.status}`;
}

export function slugifyCode(value: string) {
  return value
    .trim()
    .toLowerCase()
    .replace(/\s+/g, '_')
    .replace(/[^\p{L}\p{N}_]/gu, '')
    .replace(/_+/g, '_')
    .replace(/^_|_$/g, '');
}

function entityKind(type: OntologyDiffType) {
  return type.split('.')[0];
}

function isCreate(type: OntologyDiffType) {
  return type.endsWith('.create');
}

function isUpdate(type: OntologyDiffType) {
  return type.endsWith('.update');
}

function isDelete(type: OntologyDiffType) {
  return type.endsWith('.delete');
}

function recordOrEmpty(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' ? value as Record<string, unknown> : {};
}

function fieldListForType(type: OntologyDiffType) {
  if (type.startsWith('object.')) return ['code', 'name', 'description', 'primaryKeyProperty'];
  if (type.startsWith('property.')) return ['code', 'name', 'dataType', 'required', 'ruleJson', 'sourceRef', 'sortOrder'];
  if (type.startsWith('link.')) return ['code', 'name', 'description', 'sourceObjectTypeId', 'targetObjectTypeId', 'cardinality', 'ruleJson'];
  return ['layoutJson'];
}
