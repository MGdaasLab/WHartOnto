import { describe, expect, it } from 'vitest';
import type { DatasetSummary, MappingSummary } from '../api/types';
import {
  isMappingTypeCompatible,
  mappingHasSchemaDrift,
  mappingsForObject,
  preferredMappingForObject,
  safeMappingFieldBindings
} from './mappingWorkspace';

const dataset = { id: 'd1', schemaSnapshotId: 'snapshot-2' } as DatasetSummary;
const active = {
  id: 'active', objectTypeId: 'employee', status: 'ACTIVE', schemaSnapshotId: 'snapshot-1',
  fields: [{ targetPropertyId: 'employee-id', sourceFieldId: 'old-field-id' }]
} as MappingSummary;
const secondActive = {
  ...active, id: 'active-2', schemaSnapshotId: 'snapshot-2', fields: []
} as MappingSummary;
const draft = { ...active, id: 'draft', status: 'DRAFT' } as MappingSummary;
const archived = { ...active, id: 'archived', status: 'ARCHIVED' } as MappingSummary;

describe('mapping workspace helpers', () => {
  it('keeps multiple non-archived sources for one object and prefers ACTIVE', () => {
    const rows = [draft, archived, active, secondActive];
    expect(mappingsForObject(rows, 'employee').map((row) => row.id))
      .toEqual(['draft', 'active', 'active-2']);
    expect(preferredMappingForObject(rows, 'employee')?.id).toBe('active');
  });

  it('detects schema drift and keeps the stale-snapshot bindings visible for display', () => {
    // WHONTO-94: 字段改按映射自身快照解析,绑定保留展示;漂移由横幅明示。
    expect(mappingHasSchemaDrift(active, dataset)).toBe(true);
    expect(safeMappingFieldBindings(active, dataset)).toEqual({ 'employee-id': 'old-field-id' });
    expect(mappingHasSchemaDrift(secondActive, dataset)).toBe(false);
  });

  it('treats a missing persisted snapshot as drift against the current dataset snapshot', () => {
    const mappingWithoutSnapshot = { ...active, schemaSnapshotId: null } as MappingSummary;

    expect(mappingHasSchemaDrift(mappingWithoutSnapshot, dataset)).toBe(true);
    expect(safeMappingFieldBindings(mappingWithoutSnapshot, dataset)).toEqual({ 'employee-id': 'old-field-id' });
  });
});

describe('mapping type compatibility', () => {
  it('accepts a discovered string field for an enum property', () => {
    // QA 回归: enum 属性配 STRING 列曾被误标"不匹配",但后端允许且能激活。
    expect(isMappingTypeCompatible('STRING', 'enum')).toBe(true);
    expect(isMappingTypeCompatible('text', 'enum')).toBe(true);
  });

  it('accepts every discovered field type for a string or json target', () => {
    for (const source of ['STRING', 'INTEGER', 'LONG', 'DECIMAL', 'DATE', 'DATETIME', 'BOOLEAN', 'json']) {
      expect(isMappingTypeCompatible(source, 'string')).toBe(true);
      expect(isMappingTypeCompatible(source, 'json')).toBe(true);
    }
  });

  it('mirrors the backend whitelist for numeric, temporal and boolean targets', () => {
    expect(isMappingTypeCompatible('INTEGER', 'number')).toBe(true);
    expect(isMappingTypeCompatible('DECIMAL', 'number')).toBe(true);
    expect(isMappingTypeCompatible('STRING', 'number')).toBe(false);
    expect(isMappingTypeCompatible('DATE', 'number')).toBe(false);
    expect(isMappingTypeCompatible('DATETIME', 'date')).toBe(true);
    expect(isMappingTypeCompatible('DECIMAL', 'date')).toBe(false);
    expect(isMappingTypeCompatible('BOOLEAN', 'boolean')).toBe(true);
    expect(isMappingTypeCompatible('STRING', 'boolean')).toBe(false);
  });

  it('rejects non-string sources for an enum target and normalizes case and whitespace', () => {
    expect(isMappingTypeCompatible('DECIMAL', 'enum')).toBe(false);
    expect(isMappingTypeCompatible(' date ', 'ENUM')).toBe(false);
    expect(isMappingTypeCompatible(' string ', 'ENUM')).toBe(true);
  });

  it('falls back to exact type equality for targets outside the whitelist', () => {
    expect(isMappingTypeCompatible('reference', 'reference')).toBe(true);
    expect(isMappingTypeCompatible('STRING', 'reference')).toBe(false);
  });
});
