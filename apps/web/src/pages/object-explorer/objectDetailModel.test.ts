import { describe, expect, it } from 'vitest';
import type { ObjectPropertyLineageSummary } from '../../api/types';
import { buildPropertyLineageRows, summarizeProperties } from './objectDetailModel';

const lineage = (propertyCode: string, mappingId: string, sourcePriority: number, winner: boolean): ObjectPropertyLineageSummary => ({
  propertyCode, value: `v-${mappingId}`, mappingId, sourceVersion: 's1', sourceRunId: 'r1',
  sourcePriority, conflictPolicy: 'PRIORITY', winner
});

describe('buildPropertyLineageRows', () => {
  it('merges properties with lineage by propertyCode, winner first', () => {
    const rows = buildPropertyLineageRows(
      { name: '华东能源集团', risk_level: 'LOW' },
      [lineage('name', 'mapping-erp', 10, false), lineage('name', 'mapping-crm', 25, true)]
    );
    expect(rows).toHaveLength(2);
    const nameRow = rows.find((row) => row.propertyCode === 'name')!;
    expect(nameRow.value).toBe('华东能源集团');
    expect(nameRow.sources).toHaveLength(2);
    expect(nameRow.sources[0].mappingId).toBe('mapping-crm');
    expect(nameRow.winner?.mappingId).toBe('mapping-crm');
  });

  it('keeps properties without lineage with empty sources', () => {
    const rows = buildPropertyLineageRows({ name: 'x' }, []);
    expect(rows).toHaveLength(1);
    expect(rows[0].sources).toEqual([]);
    expect(rows[0].winner).toBeUndefined();
  });

  it('sorts multiple winners by priority descending', () => {
    const rows = buildPropertyLineageRows(
      { amount: 100 },
      [lineage('amount', 'mapping-low', 5, true), lineage('amount', 'mapping-high', 30, true)]
    );
    expect(rows[0].sources[0].mappingId).toBe('mapping-high');
    expect(rows[0].sources[1].mappingId).toBe('mapping-low');
  });
});

describe('summarizeProperties', () => {
  it('shows up to the limit of key-value pairs and counts the rest', () => {
    const summary = summarizeProperties({ a: '1', b: '2', c: '3', d: '4', e: '5' }, 3);
    expect(summary.shown).toEqual([
      { key: 'a', value: '1' },
      { key: 'b', value: '2' },
      { key: 'c', value: '3' }
    ]);
    expect(summary.hiddenCount).toBe(2);
  });

  it('defaults to a limit of 3 and hides nothing when fewer properties exist', () => {
    const summary = summarizeProperties({ name: '华东能源集团' });
    expect(summary.shown).toEqual([{ key: 'name', value: '华东能源集团' }]);
    expect(summary.hiddenCount).toBe(0);
  });

  it('serializes non-string values like displayValue does', () => {
    const summary = summarizeProperties({ amount: 1200, active: true, tags: null });
    expect(summary.shown.map((item) => item.value)).toEqual(['1200', 'true', '-']);
    const objectSummary = summarizeProperties({ meta: { x: 1 } });
    expect(objectSummary.shown[0].value).toBe('{"x":1}');
  });

  it('returns empty summary for empty properties', () => {
    const summary = summarizeProperties({});
    expect(summary.shown).toEqual([]);
    expect(summary.hiddenCount).toBe(0);
  });
});
