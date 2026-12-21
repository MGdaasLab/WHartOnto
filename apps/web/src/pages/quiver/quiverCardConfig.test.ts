import { describe, expect, it } from 'vitest';
import type { OntologyProperty, QuiverCard } from '../../api/types';
import {
  CARD_UNAVAILABLE_MESSAGE,
  isSavableCard,
  resolveQuiverCard,
  resolveQuiverCards
} from './quiverCardConfig';

function property(code: string, dataType: string, sortOrder = 1): OntologyProperty {
  return {
    id: `prop-${code}`, projectId: 'p1', objectTypeId: 'customer-type', code, name: code,
    dataType, required: false, sortOrder
  };
}

const breakdownCard: QuiverCard = { id: 'breakdown-1', type: 'BREAKDOWN', position: 2, dimension: 'status', metric: { agg: 'COUNT' } };
const trendCard: QuiverCard = { id: 'trend-1', type: 'TREND', position: 1, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' } };

describe('resolveQuiverCard', () => {
  it('keeps a dimension the object type declares', () => {
    const properties = [property('level', 'string', 1), property('status', 'string', 2)];

    const resolved = resolveQuiverCard(breakdownCard, properties);

    expect(resolved.unavailable).toBeUndefined();
    expect(resolved.card).toEqual(breakdownCard);
  });

  it('derives the first string property when the default status is not declared', () => {
    const properties = [property('amount', 'number', 1), property('level', 'string', 2)];

    const resolved = resolveQuiverCard(breakdownCard, properties);

    // 写死 status 的实现在这里会带着未声明的属性下发请求,被后端 ANALYSIS_GROUP_PROPERTY_INVALID 拒绝
    expect(resolved.card).toEqual({ ...breakdownCard, dimension: 'level' });
    expect(resolved.unavailable).toBeUndefined();
  });

  it('reports a breakdown card the object type cannot support', () => {
    const resolved = resolveQuiverCard(breakdownCard, [property('amount', 'number', 1)]);

    expect(resolved.unavailable).toBe('NO_DIMENSION_PROPERTY');
    expect(CARD_UNAVAILABLE_MESSAGE.NO_DIMENSION_PROPERTY).toBe('该对象类型没有可拆分的维度属性');
  });

  it('reports a breakdown card while the object type properties are unknown', () => {
    // 属性还没加载完时不能证明维度合法,宁可先不发请求(但保存时不能因此丢掉用户配置)
    const resolved = resolveQuiverCard(breakdownCard, undefined);

    expect(resolved.unavailable).toBe('PROPERTIES_UNKNOWN');
    expect(CARD_UNAVAILABLE_MESSAGE.PROPERTIES_UNKNOWN).toBe('正在读取对象类型属性…');
    expect(isSavableCard(resolved)).toBe(true);
  });

  it('drops a card from the save payload only when the type is known to be unusable', () => {
    // 已知不可用:保存会让后端整单拒绝,必须剔除
    expect(isSavableCard(resolveQuiverCard(breakdownCard, [property('amount', 'number', 1)]))).toBe(false);
    // 可用:原样保存
    expect(isSavableCard(resolveQuiverCard(breakdownCard, [property('status', 'string', 1)]))).toBe(true);
  });

  it('accepts enum, boolean and text dimensions the backend accepts', () => {
    for (const dataType of ['enum', 'boolean', 'text']) {
      const card = { ...breakdownCard, dimension: 'kind' } as QuiverCard;
      expect(resolveQuiverCard(card, [property('kind', dataType)]).unavailable).toBeUndefined();
    }
  });

  it('keeps a system timestamp date property on any object type', () => {
    expect(resolveQuiverCard(trendCard, []).card).toEqual(trendCard);
    expect(resolveQuiverCard(trendCard, undefined).card).toEqual(trendCard);
  });

  it('re-derives a stale date property from the object type', () => {
    const stale = { ...trendCard, dateProperty: 'closed_at' } as QuiverCard;

    const resolved = resolveQuiverCard(stale, [property('amount', 'number', 1), property('opened_at', 'datetime', 2)]);

    expect(resolved.card).toEqual({ ...trendCard, dateProperty: 'opened_at' });
    expect(resolved.unavailable).toBeUndefined();
  });

  it('reports a trend card whose date property is gone and the type has no date property', () => {
    const stale = { ...trendCard, dateProperty: 'closed_at' } as QuiverCard;

    const resolved = resolveQuiverCard(stale, [property('name', 'string', 1)]);

    expect(resolved.unavailable).toBe('NO_DATE_PROPERTY');
    expect(CARD_UNAVAILABLE_MESSAGE.NO_DATE_PROPERTY).toBe('该对象类型没有可做时间分桶的日期属性');
  });

  it('leaves property-independent cards untouched', () => {
    const kpi: QuiverCard = { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] };
    const matrix: QuiverCard = { id: 'matrix-1', type: 'SOURCE_MATRIX', position: 3 };

    expect(resolveQuiverCards([kpi, matrix], [])).toEqual([{ card: kpi }, { card: matrix }]);
  });

  it('resolves cards in place so identity and order stay stable', () => {
    const properties = [property('level', 'string', 1)];
    const cards: QuiverCard[] = [
      { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] },
      trendCard,
      breakdownCard,
      { id: 'matrix-1', type: 'SOURCE_MATRIX', position: 3 }
    ];

    const resolved = resolveQuiverCards(cards, properties);

    expect(resolved.map((entry) => entry.card.id)).toEqual(['kpi-1', 'trend-1', 'breakdown-1', 'matrix-1']);
    expect(resolved.map((entry) => entry.card.position)).toEqual([0, 1, 2, 3]);
    expect(resolved[2].card).toEqual({ ...breakdownCard, dimension: 'level' });
  });
});
