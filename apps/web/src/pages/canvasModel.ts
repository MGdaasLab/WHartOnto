import type { Edge, Node } from '@xyflow/react';
import type { DiffVisualState, FieldDiff, OntologyDiffChange, OntologyLinkType, OntologyObjectType, OntologyProperty } from '../api/types';

export type CanvasPropertyData = OntologyProperty & { diffState: DiffVisualState };

export type CanvasNodeData = {
  label: string;
  code: string;
  status?: string;
  description?: string;
  primaryKeyProperty?: string;
  objectFieldDiffs?: FieldDiff[];
  properties: CanvasPropertyData[];
  diffState: DiffVisualState;
};

export type CanvasLinkData = {
  code: string;
  name: string;
  description?: string;
  cardinality: string;
  ruleJson?: string;
  diffState: DiffVisualState;
};

type LayoutNode = {
  id: string;
  x?: number;
  y?: number;
  position?: { x?: number; y?: number };
};

const NODE_DRAG_HANDLE = '.node-card';

type DiffPresentation = {
  objects: Map<string, DiffVisualState>;
  properties: Map<string, DiffVisualState>;
  links: Map<string, DiffVisualState>;
  fieldChanges: Map<string, FieldDiff[]>;
};

export function indexPropertiesByObject(properties: OntologyProperty[]) {
  const indexed = new Map<string, OntologyProperty[]>();
  properties.forEach((property) => {
    const list = indexed.get(property.objectTypeId) ?? [];
    list.push(property);
    indexed.set(property.objectTypeId, list);
  });
  indexed.forEach((list) => list.sort((left, right) => left.sortOrder - right.sortOrder || left.name.localeCompare(right.name, 'zh-Hans-CN')));
  return indexed;
}

export function buildCanvasNodes(
  objectTypes: OntologyObjectType[],
  propertiesByObject: Map<string, OntologyProperty[]>,
  savedPositions: Map<string, { x: number; y: number }>,
  changes: OntologyDiffChange[],
  presentation: DiffPresentation
): Array<Node<CanvasNodeData>> {
  const objects = applyObjectChanges(objectTypes, changes);
  const properties = applyPropertyChanges(propertiesByObject, changes);
  const workingPositions = readWorkingLayoutPositions(changes);
  const objectFieldDiffs = indexObjectFieldDiffs(changes, presentation.fieldChanges);

  return objects.map((item, index): Node<CanvasNodeData> => ({
    id: item.id,
    type: 'ontology',
    dragHandle: NODE_DRAG_HANDLE,
    position: workingPositions.get(item.id) ?? savedPositions.get(item.id) ?? { x: 80 + (index % 4) * 320, y: 80 + Math.floor(index / 4) * 290 },
    data: {
      label: item.name,
      code: item.code,
      status: item.status,
      description: item.description,
      primaryKeyProperty: item.primaryKeyProperty,
      objectFieldDiffs: objectFieldDiffs.get(item.id) ?? [],
      properties: (properties.get(item.id) ?? []).map((property) => ({
        ...property,
        diffState: presentation.properties.get(property.id) ?? 'unchanged'
      })),
      diffState: presentation.objects.get(item.id) ?? 'unchanged'
    },
    className: diffClass('node', presentation.objects.get(item.id))
  }));
}

export function buildCanvasEdges(
  linkTypes: OntologyLinkType[],
  changes: OntologyDiffChange[],
  presentation: DiffPresentation
): Array<Edge<CanvasLinkData>> {
  return applyLinkChanges(linkTypes, changes).map((item): Edge<CanvasLinkData> => ({
    id: item.id,
    type: 'ontology',
    source: item.sourceObjectTypeId,
    target: item.targetObjectTypeId,
    label: item.name,
    className: diffClass('edge', presentation.links.get(item.id)),
    // 未选中态的 SVG 标签样式；用 CSS 变量让它跟随明暗主题
    labelStyle: { fill: 'var(--fg)', fontSize: 11, fontWeight: 600 },
    labelBgStyle: { fill: 'var(--surface)', fillOpacity: 0.94, stroke: 'var(--border)', strokeWidth: 1 },
    labelBgPadding: [8, 4] as [number, number],
    labelBgBorderRadius: 999,
    data: {
      code: item.code,
      name: item.name,
      description: item.description,
      cardinality: item.cardinality,
      ruleJson: item.ruleJson,
      diffState: presentation.links.get(item.id) ?? 'unchanged'
    }
  }));
}

function indexObjectFieldDiffs(changes: OntologyDiffChange[], fieldChanges: Map<string, FieldDiff[]>) {
  const byObject = new Map<string, FieldDiff[]>();
  changes
    .filter((change) => change.type === 'object.update')
    .forEach((change) => byObject.set(change.entityId, fieldChanges.get(change.id) ?? []));
  return byObject;
}

function applyObjectChanges(objectTypes: OntologyObjectType[], changes: OntologyDiffChange[]) {
  const byId = new Map(objectTypes.map((item) => [item.id, item]));
  changes.filter((change) => change.type.startsWith('object.')).forEach((change) => {
    if (change.type === 'object.delete') return;
    const after = change.after as OntologyObjectType;
    byId.set(change.entityId, { ...byId.get(change.entityId), ...after, id: change.entityId } as OntologyObjectType);
  });
  return Array.from(byId.values());
}

function applyPropertyChanges(propertiesByObject: Map<string, OntologyProperty[]>, changes: OntologyDiffChange[]) {
  const byObject = new Map<string, OntologyProperty[]>();
  propertiesByObject.forEach((list, objectTypeId) => byObject.set(objectTypeId, [...list]));
  changes.filter((change) => change.type.startsWith('property.')).forEach((change) => {
    const before = change.before as OntologyProperty | null;
    const after = change.after as OntologyProperty | null;
    const objectTypeId = after?.objectTypeId ?? before?.objectTypeId;
    if (!objectTypeId) return;
    const current = byObject.get(objectTypeId) ?? [];
    if (change.type === 'property.delete') {
      byObject.set(objectTypeId, current);
      return;
    }
    const next = after!;
    byObject.set(
      objectTypeId,
      current
        .filter((property) => property.id !== next.id)
        .concat(next)
        .sort((left, right) => left.sortOrder - right.sortOrder || left.name.localeCompare(right.name, 'zh-Hans-CN'))
    );
  });
  return byObject;
}

function applyLinkChanges(linkTypes: OntologyLinkType[], changes: OntologyDiffChange[]) {
  const byId = new Map(linkTypes.map((item) => [item.id, item]));
  changes.filter((change) => change.type.startsWith('link.')).forEach((change) => {
    if (change.type === 'link.delete') return;
    const after = change.after as OntologyLinkType;
    byId.set(change.entityId, { ...byId.get(change.entityId), ...after, id: change.entityId } as OntologyLinkType);
  });
  return Array.from(byId.values());
}

function diffClass(prefix: 'node' | 'edge', state?: DiffVisualState) {
  return state && state !== 'unchanged' ? `${prefix}-diff-${state}` : undefined;
}

function readWorkingLayoutPositions(changes: OntologyDiffChange[]) {
  const positions = new Map<string, { x: number; y: number }>();
  const layoutChange = [...changes].reverse().find((change) => change.type === 'layout.update');
  const layoutJson = layoutChange?.after && typeof layoutChange.after === 'object'
    ? (layoutChange.after as { layoutJson?: unknown }).layoutJson
    : undefined;
  if (typeof layoutJson !== 'string') return positions;

  try {
    const parsed = JSON.parse(layoutJson) as { nodes?: LayoutNode[] };
    parsed.nodes?.forEach((node) => {
      const x = node.position?.x ?? node.x;
      const y = node.position?.y ?? node.y;
      if (typeof x === 'number' && typeof y === 'number') {
        positions.set(node.id, { x, y });
      }
    });
  } catch {
    return positions;
  }

  return positions;
}

