import type { DatasetSummary, MappingSummary } from '../api/types';

export function mappingsForObject(rows: MappingSummary[], objectTypeId: string): MappingSummary[] {
  return rows.filter((row) => row.objectTypeId === objectTypeId && row.status !== 'ARCHIVED');
}

export function preferredMappingForObject(
  rows: MappingSummary[],
  objectTypeId: string
): MappingSummary | undefined {
  const candidates = mappingsForObject(rows, objectTypeId);
  return candidates.find((row) => row.status === 'ACTIVE')
    ?? candidates.find((row) => row.status === 'DRAFT')
    ?? candidates[0];
}

export function mappingHasSchemaDrift(
  mapping: MappingSummary | undefined,
  dataset: DatasetSummary | undefined
): boolean {
  return Boolean(
    mapping
    && dataset
    && mapping.schemaSnapshotId !== dataset.schemaSnapshotId
  );
}

/**
 * WHONTO-94: 绑定始终按映射自身快照的字段解析(MappingPage 用映射快照加载字段),
 * 即使数据集快照已前进也保留展示;漂移状态由横幅明示,不再静默清空成"不映射"。
 */
export function safeMappingFieldBindings(
  mapping: MappingSummary | undefined,
  _dataset?: DatasetSummary
): Record<string, string> {
  if (!mapping?.fields?.length) return {};
  return mapping.fields.reduce<Record<string, string>>((bindings, field) => {
    if (field.targetPropertyId && field.sourceFieldId) {
      bindings[field.targetPropertyId] = field.sourceFieldId;
    }
    return bindings;
  }, {});
}

export function safeMappingLinkBindings<T>(
  mapping: MappingSummary | undefined,
  _dataset?: DatasetSummary,
  project: (link: NonNullable<MappingSummary['linkMappings']>[number]) => T = (link) => link as T
): Record<string, T> {
  if (!mapping?.linkMappings?.length) return {};
  return mapping.linkMappings.reduce<Record<string, T>>((bindings, link) => {
    bindings[link.linkTypeId] = project(link);
    return bindings;
  }, {});
}

const NUMERIC_SOURCE_TYPES = new Set([
  'number', 'numeric', 'integer', 'int', 'bigint', 'smallint',
  'decimal', 'double', 'real', 'long', 'float'
]);
const BOOLEAN_SOURCE_TYPES = new Set(['boolean', 'bool']);
const TEMPORAL_SOURCE_TYPES = new Set(['date', 'datetime', 'timestamp']);
const ENUM_SOURCE_TYPES = new Set(['string', 'varchar', 'char', 'text', 'enum']);

function normalizedType(dataType: string | null | undefined): string {
  return (dataType ?? '').trim().toLowerCase();
}

/**
 * 与后端 `MappingValidationService.isCompatible` 保持一致的兼容性判据(sourceType 为源字段类型,
 * targetType 为本体属性类型)。后端按目标类型放行: string/json 接受任意源类型, enum 接受 string 族,
 * number/boolean/日期时间各接受自己的类型族, 其余要求完全相等。
 *
 * 控制台的"类型匹配"列只是展示; 激活与草稿应用时后端才是权威判据, 两边必须一致,
 * 否则会出现"标红却能激活"或"显示匹配却被拒"。改这里时请同步后端。
 */
export function isMappingTypeCompatible(
  sourceType: string | null | undefined,
  targetType: string | null | undefined
): boolean {
  const source = normalizedType(sourceType);
  const target = normalizedType(targetType);
  switch (target) {
    case 'string':
    case 'json':
      return true;
    case 'number':
      return NUMERIC_SOURCE_TYPES.has(source);
    case 'boolean':
      return BOOLEAN_SOURCE_TYPES.has(source);
    case 'date':
    case 'datetime':
      return TEMPORAL_SOURCE_TYPES.has(source);
    case 'enum':
      return ENUM_SOURCE_TYPES.has(source);
    default:
      return source === target;
  }
}
