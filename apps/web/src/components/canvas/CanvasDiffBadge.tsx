import type { DiffVisualState } from '../../api/types';

const LABELS: Record<DiffVisualState, string> = {
  created: '新增',
  updated: '修改',
  deleted: '删除',
  unchanged: ''
};

export function CanvasDiffBadge({ state }: { state?: DiffVisualState }) {
  if (!state || state === 'unchanged') return null;
  return <span className={`canvas-diff-badge ${state}`}>{LABELS[state]}</span>;
}
