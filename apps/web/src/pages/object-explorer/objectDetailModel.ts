import type { ObjectPropertyLineageSummary } from '../../api/types';

export interface PropertyLineageRow {
  propertyCode: string;
  value: unknown;
  sources: ObjectPropertyLineageSummary[];
  winner?: ObjectPropertyLineageSummary;
}

/** 以对象属性为主序,左连接 lineage(按 propertyCode);每行 sources 按胜出在前、优先级降序排列。 */
export function buildPropertyLineageRows(
  properties: Record<string, unknown>,
  lineage: ObjectPropertyLineageSummary[]
): PropertyLineageRow[] {
  const byProperty = new Map<string, ObjectPropertyLineageSummary[]>();
  lineage.forEach((item) => {
    const list = byProperty.get(item.propertyCode) ?? [];
    list.push(item);
    byProperty.set(item.propertyCode, list);
  });
  byProperty.forEach((list) => {
    list.sort((left, right) => Number(right.winner) - Number(left.winner) || right.sourcePriority - left.sourcePriority);
  });
  return Object.entries(properties).map(([propertyCode, value]) => {
    const sources = byProperty.get(propertyCode) ?? [];
    return { propertyCode, value, sources, winner: sources.find((item) => item.winner) };
  });
}

export interface PropertySummary {
  shown: Array<{ key: string; value: string }>;
  hiddenCount: number;
}

function previewValue(value: unknown): string {
  if (value === null || value === undefined) return '-';
  if (typeof value === 'string') return value;
  return JSON.stringify(value);
}

/** 属性摘要:前 limit 个键值对 + 剩余数量,用于表格单元格的紧凑展示(hover 浮层看全部)。 */
export function summarizeProperties(properties: Record<string, unknown>, limit = 3): PropertySummary {
  const entries = Object.entries(properties ?? {});
  const shown = entries.slice(0, limit).map(([key, value]) => ({ key, value: previewValue(value) }));
  return { shown, hiddenCount: Math.max(0, entries.length - shown.length) };
}
