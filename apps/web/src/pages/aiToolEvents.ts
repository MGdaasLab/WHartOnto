import type { AiToolEvent, OntologyDiffChange, OntologyDiffType } from '../api/types';
import { mergeWorkingChange } from './ontologyWorkflow';

const SUPPORTED_DIFF_TYPES: ReadonlySet<OntologyDiffType> = new Set([
  'object.create',
  'object.update',
  'object.delete',
  'property.create',
  'property.update',
  'property.delete',
  'link.create',
  'link.update',
  'link.delete',
  'layout.update'
]);

export function applyAiToolEvents(current: OntologyDiffChange[], events: AiToolEvent[]) {
  const appliedKeys = new Set<string>();
  let changes = current;

  events.forEach((event) => {
    if (event.status !== 'APPLIED') return;
    const change = normalizeChange(event.change);
    if (!change) return;

    appliedKeys.add(changeKey(change));
    changes = mergeWorkingChange(changes, change);
  });

  const appliedChangeIds = changes
    .filter((change) => appliedKeys.has(changeKey(change)))
    .map((change) => change.id);

  return { changes, appliedChangeIds };
}

// 后端全局 Jackson 配置为 non_null，change 里为 null 的 before/after 键会被序列化丢弃，
// 因此缺失的键按 null 处理；仅当 before 与 after 同时缺失才视为非法。
function normalizeChange(value: unknown): OntologyDiffChange | null {
  if (!value || typeof value !== 'object') return null;
  const change = value as Partial<OntologyDiffChange>;

  const valid = typeof change.id === 'string'
    && isOntologyDiffType(change.type)
    && typeof change.entityId === 'string'
    && typeof change.entityName === 'string'
    && typeof change.summary === 'string'
    && (Object.prototype.hasOwnProperty.call(value, 'before')
      || Object.prototype.hasOwnProperty.call(value, 'after'));
  if (!valid) return null;

  return {
    ...(change as OntologyDiffChange),
    before: change.before ?? null,
    after: change.after ?? null
  };
}

function isOntologyDiffType(value: unknown): value is OntologyDiffType {
  return typeof value === 'string' && SUPPORTED_DIFF_TYPES.has(value as OntologyDiffType);
}

function changeKey(change: OntologyDiffChange) {
  if (change.type === 'layout.update') {
    return 'layout:canvas';
  }
  return `${entityKind(change.type)}:${change.entityId}`;
}

function entityKind(type: OntologyDiffType) {
  return type.split('.')[0];
}
