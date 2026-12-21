import { describe, expect, it } from 'vitest';
import {
  buildAggregateWhere,
  buildCardRequest,
  bucketToPredicate,
  buildDrillQuery,
  formatAmount,
  isAggregateCard,
  timeWindowPredicate,
  trendPoints,
  truncationNotice
} from './quiverModel';
import type { ObjectQueryExpression, ObjectQueryRequest, QuiverCard, QuiverParams } from '../../api/types';

const params: QuiverParams = {
  objectTypeId: 'customer-type',
  timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' },
  filters: [{ property: 'region', operator: 'EQ', value: '华东' }],
  threshold: { property: 'riskScore', operator: 'GTE', value: 0.6 }
};

/** 钻取固定基准时间:窗口谓词的取值由 "loads the drill universe…" 单独断言。 */
const drillNow = new Date(2026, 8, 15, 12, 0, 0);

describe('quiverModel', () => {
  it('builds an AND where group from filters and threshold', () => {
    const where = buildAggregateWhere(params);
    expect(where?.objectTypeId).toBe('customer-type');
    expect(where?.where?.kind).toBe('GROUP');
    expect(where?.where?.operator).toBe('AND');
    expect(where?.where?.children).toHaveLength(2);
    expect(where?.where?.children?.[0]).toMatchObject({ kind: 'PREDICATE', property: 'region', operator: 'EQ' });
    expect(where?.where?.children?.[1]).toMatchObject({ kind: 'PREDICATE', property: 'riskScore', operator: 'GTE' });
  });

  it('returns undefined where when no filters or threshold', () => {
    const bare: QuiverParams = { objectTypeId: 't', filters: [] };
    expect(buildAggregateWhere(bare)?.where).toBeUndefined();
  });

  it('merges a handoff query into the where base', () => {
    const where = buildAggregateWhere({ ...params, filters: [] }, {
      objectTypeId: 'customer-type',
      where: { kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' },
      page: 0, size: 50, sort: []
    });
    expect(where?.where?.children).toHaveLength(2);
  });

  it('builds a KPI card request without groupBy', () => {
    const request = buildCardRequest(
      { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }, { agg: 'SUM', property: 'amount' }] },
      params,
      undefined
    );
    expect(request.groupBy).toBeUndefined();
    expect(request.aggregations).toEqual([
      { type: 'COUNT' },
      { type: 'SUM', property: 'amount' }
    ]);
  });

  it('builds a TREND card request with DATE_BUCKET groupBy', () => {
    const request = buildCardRequest(
      { id: 'trend-1', type: 'TREND', position: 1, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' } },
      params,
      undefined
    );
    expect(request.groupBy).toEqual({ type: 'DATE_BUCKET', property: 'updatedAt', interval: 'DAY' });
    expect(request.aggregations).toEqual([{ type: 'COUNT' }]);
  });

  it('transmits the time window on the card request so the executor can filter candidates', () => {
    const kpi = buildCardRequest(
      { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] },
      params,
      undefined
    );
    expect(kpi.timeWindow).toEqual({ property: 'updatedAt', interval: 'DAY', range: '30d' });

    const trend = buildCardRequest(
      { id: 'trend-1', type: 'TREND', position: 1, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' } },
      { ...params, timeWindow: { property: 'updatedAt', interval: 'WEEK', range: 'qtd' } },
      undefined
    );
    expect(trend.timeWindow).toEqual({ property: 'updatedAt', interval: 'WEEK', range: 'qtd' });
  });

  it('omits the time window when the parameters do not define one', () => {
    const request = buildCardRequest(
      { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] },
      { objectTypeId: 'customer-type', filters: [] },
      undefined
    );
    expect(request.timeWindow).toBeUndefined();
  });

  it('only treats cards that really aggregate as aggregate cards', () => {
    // SOURCE_MATRIX 只展示映射/数据集派生,不产生聚合请求,所以它被排除在 AggregateCard 之外
    const cards: QuiverCard[] = [
      { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] },
      { id: 'trend-1', type: 'TREND', position: 1, dateProperty: 'updatedAt', interval: 'DAY', metric: { agg: 'COUNT' } },
      { id: 'breakdown-1', type: 'BREAKDOWN', position: 2, dimension: 'status', metric: { agg: 'COUNT' } },
      { id: 'matrix-1', type: 'SOURCE_MATRIX', position: 3 }
    ];

    expect(cards.map(isAggregateCard)).toEqual([true, true, true, false]);
  });

  it('converts a property bucket key into an EQ drill predicate', () => {
    const predicate = bucketToPredicate(
      { type: 'PROPERTY', property: 'status' },
      'ACTIVE'
    );
    expect(predicate).toEqual({ kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' });
    expect(bucketToPredicate({ type: 'PROPERTY', property: 'status' }, '(missing)')).toBeNull();
  });

  it('brackets a DAY date bucket with an inclusive lower and an exclusive upper bound', () => {
    const predicate = bucketToPredicate({ type: 'DATE_BUCKET', property: 'updatedAt', interval: 'DAY' }, '2026-09-01');
    expect(predicate).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-09-01' },
        { kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2026-09-02' }
      ]
    });
  });

  it('brackets a WEEK date bucket with a seven day window from the week start', () => {
    // 后端 WEEK 桶起点取周一(ObjectAggregationService.truncateInterval)
    const predicate = bucketToPredicate({ type: 'DATE_BUCKET', property: 'updatedAt', interval: 'WEEK' }, '2026-09-07');
    expect(predicate?.kind).toBe('GROUP');
    expect(predicate?.children?.[0]).toEqual({ kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-09-07' });
    expect(predicate?.children?.[1]).toEqual({ kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2026-09-14' });
  });

  it('brackets a MONTH date bucket with the first day of the next month', () => {
    const predicate = bucketToPredicate({ type: 'DATE_BUCKET', property: 'updatedAt', interval: 'MONTH' }, '2026-01-01');
    expect(predicate?.children?.[1]).toEqual({ kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2026-02-01' });
  });

  it('rolls date bucket bounds across month, year and leap day boundaries', () => {
    const upper = (interval: 'DAY' | 'WEEK' | 'MONTH', key: string) =>
      bucketToPredicate({ type: 'DATE_BUCKET', property: 'updatedAt', interval }, key)?.children?.[1];
    expect(upper('DAY', '2026-01-31')).toEqual({ kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2026-02-01' });
    expect(upper('DAY', '2024-02-28')).toEqual({ kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2024-02-29' });
    expect(upper('WEEK', '2026-12-28')).toEqual({ kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2027-01-04' });
    expect(upper('MONTH', '2026-12-01')).toEqual({ kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2027-01-01' });
  });

  it('builds a paginated drill query combining params and bucket predicate', () => {
    const query = buildDrillQuery(params, { type: 'PROPERTY', property: 'status' }, 'ACTIVE', 2, 50, { now: drillNow });
    expect(query.page).toBe(2);
    expect(query.size).toBe(50);
    expect(query.where?.kind).toBe('GROUP');
    expect(query.where?.children).toHaveLength(4); // region + riskScore + 时间窗口 + status
  });

  it('drills a (missing) bucket as "property absent" instead of widening to the whole result set', () => {
    // EXISTS 在本代码库的含义是“存在”(PostgresObjectQueryExecutor / OpenSearch 都是 field exists),
    // 所以 (missing) 必须用 NOT(EXISTS) 取反,不能丢掉谓词退化成“只有参数”的全量查询。
    const query = buildDrillQuery(params, { type: 'PROPERTY', property: 'status' }, '(missing)', 0, 50, { now: drillNow });
    expect(query.where).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'EQ', property: 'region', value: '华东' },
        { kind: 'PREDICATE', operator: 'GTE', property: 'riskScore', value: 0.6 },
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-08-16T12:00:00' },
        {
          kind: 'GROUP',
          operator: 'NOT',
          children: [{ kind: 'PREDICATE', operator: 'EXISTS', property: 'status' }]
        }
      ]
    });
  });

  it('keeps a concrete property bucket on a plain EQ drill predicate', () => {
    const query = buildDrillQuery(params, { type: 'PROPERTY', property: 'status' }, 'ACTIVE', 0, 50, { now: drillNow });
    expect(query.where?.children?.[3]).toEqual({ kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' });
  });

  it('drills a KPI (no groupBy) with the parameter predicates only', () => {
    // KPI 只有单桶:没有桶谓词可加,钻取必须落在参数化全集上,不能凭空造一个属性条件
    const query = buildDrillQuery(params, null, '全部对象', 0, 50, { now: drillNow });
    expect(query.where).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'EQ', property: 'region', value: '华东' },
        { kind: 'PREDICATE', operator: 'GTE', property: 'riskScore', value: 0.6 },
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-08-16T12:00:00' }
      ]
    });
  });

  it('ANDs a date bucket window with the parameter predicates in a drill query', () => {
    const query = buildDrillQuery(params, { type: 'DATE_BUCKET', property: 'updatedAt', interval: 'MONTH' }, '2026-01-01', 0, 50, { now: drillNow });
    expect(query.where?.kind).toBe('GROUP');
    expect(query.where?.operator).toBe('AND');
    expect(query.where?.children).toHaveLength(4); // region + riskScore + 时间窗口 + 桶区间
    expect(query.where?.children?.[0]).toMatchObject({ kind: 'PREDICATE', property: 'region' });
    expect(query.where?.children?.[1]).toMatchObject({ kind: 'PREDICATE', property: 'riskScore' });
    expect(query.where?.children?.[3]).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-01-01' },
        { kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2026-02-01' }
      ]
    });
  });

  it('loads the drill universe with the same time window the chart counted in', () => {
    // 30d 的桶只统计窗口内的对象;钻取若不带窗口,点 ACTIVE 会钻出全时段的对象
    const query = buildDrillQuery(params, { type: 'PROPERTY', property: 'status' }, 'ACTIVE', 0, 50, { now: drillNow });

    expect(query.where?.children).toEqual([
      { kind: 'PREDICATE', operator: 'EQ', property: 'region', value: '华东' },
      { kind: 'PREDICATE', operator: 'GTE', property: 'riskScore', value: 0.6 },
      { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-08-16T12:00:00' },
      { kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' }
    ]);
  });

  it('anchors a qtd drill window at the first day of the quarter', () => {
    // 零点窗口写成纯日期:datetime 属性可能只存到日,补成 T00:00:00 会把当天整日误排除
    expect(timeWindowPredicate({ property: 'updatedAt', interval: 'DAY', range: 'qtd' }, drillNow))
      .toEqual({ kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-07-01' });
    expect(timeWindowPredicate({ property: 'signed_on', interval: 'DAY', range: '7d' }, drillNow))
      .toEqual({ kind: 'PREDICATE', operator: 'GTE', property: 'signed_on', value: '2026-09-08T12:00:00' });
    expect(timeWindowPredicate(undefined, drillNow)).toBeNull();
  });

  it('drills the same universe the chart counted after a handoff', () => {
    const handoffWhere: ObjectQueryExpression = { kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' };
    const handoff: ObjectQueryRequest = {
      objectTypeId: 'customer-type',
      text: '华东客户',
      where: handoffWhere,
      sort: [],
      page: 0,
      size: 50
    };

    const query = buildDrillQuery(
      params, { type: 'PROPERTY', property: 'level' }, 'GOLD', 0, 50,
      { handoff, now: drillNow }
    );

    // handoff 条件 + 参数条件 + 时间窗口 + 桶谓词:图表被 handoff 收窄,钻取必须收窄成同一批对象
    expect(query.text).toBe('华东客户');
    expect(query.where?.children?.[0]).toEqual(handoffWhere);
    expect(query.where?.children).toHaveLength(5);
  });

  it('formats amounts compactly', () => {
    expect(formatAmount(950)).toBe('950');
    expect(formatAmount(1250)).toBe('1.3K');
    expect(formatAmount(2500000)).toBe('2.50M');
  });

  it('maps bucket values to svg points scaled to the viewport', () => {
    const buckets = [
      { key: '2026-09-01', values: { COUNT: 0 } },
      { key: '2026-09-02', values: { COUNT: 10 } }
    ];
    const points = trendPoints(buckets, 'COUNT', 640, 178);
    expect(points).toHaveLength(2);
    expect(points[0][1]).toBeGreaterThan(points[1][1]); // higher value → lower y
  });

  it('words the truncation notice by the end the backend kept', () => {
    const buckets = [
      { key: '2026-08-17', values: { COUNT: 1 } },
      { key: '2026-08-18', values: { COUNT: 2 } }
    ];

    // 日期桶保留最近的一段:写“前 N 个”会让用户以为丢的是最新数据
    expect(truncationNotice({ buckets, objectCount: 3, truncated: true, truncatedEnd: 'LATEST', skippedValues: {} }, '数据点'))
      .toBe('已截断:仅展示最近 2 个数据点。');
    // 属性桶保留计数最高的前缀:原文案仍然准确
    expect(truncationNotice({ buckets, objectCount: 3, truncated: true, truncatedEnd: 'TOP', skippedValues: {} }, '分组'))
      .toBe('已截断:仅展示前 2 个分组。');
  });

  it('stays silent without truncation and keeps the legacy wording for a missing end', () => {
    expect(truncationNotice({ buckets: [], objectCount: 0, truncated: false, truncatedEnd: null, skippedValues: {} }, '数据点'))
      .toBeNull();
    expect(truncationNotice(undefined, '数据点')).toBeNull();
    // 后端只在截断时上报那一端;字段缺失(旧响应)时不能把截断提示整个吞掉
    expect(truncationNotice({ buckets: [], objectCount: 0, truncated: true, truncatedEnd: null, skippedValues: {} }, '数据点'))
      .toBe('已截断:仅展示前 0 个数据点。');
  });
});
