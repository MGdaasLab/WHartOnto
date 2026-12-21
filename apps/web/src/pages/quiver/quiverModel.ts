import type {
  AggregationGroupByRequest,
  AggregationMetricRequest,
  AggregationRequest,
  AggregationBucket,
  AggregationResult,
  AggregationTimeWindow,
  ObjectQueryExpression,
  ObjectQueryRequest,
  QuiverCard,
  QuiverParams
} from '../../api/types';

/** 聚合服务给“属性缺失”分组的合成桶 key(ObjectAggregationService.MISSING_KEY)。 */
const MISSING_BUCKET_KEY = '(missing)';

/** 参数(filters + threshold)→ Query DSL where 底座;可选合并 handoff 查询条件。 */
export function buildAggregateWhere(params: QuiverParams, handoff?: ObjectQueryRequest): ObjectQueryRequest | undefined {
  const predicates: ObjectQueryExpression[] = [];
  if (handoff?.where) {
    predicates.push(handoff.where);
  }
  params.filters
    .filter((filter) => filter.property && filter.value !== '' && filter.value !== undefined && filter.value !== null)
    .forEach((filter) => predicates.push({ kind: 'PREDICATE', operator: filter.operator, property: filter.property, value: filter.value }));
  if (params.threshold && params.threshold.property) {
    predicates.push({ kind: 'PREDICATE', operator: params.threshold.operator, property: params.threshold.property, value: params.threshold.value });
  }
  return {
    objectTypeId: params.objectTypeId,
    text: handoff?.text,
    where: predicates.length ? { kind: 'GROUP', operator: 'AND', children: predicates } : undefined,
    sort: handoff?.sort ?? [{ field: 'primaryKey', direction: 'ASC' }],
    page: 0,
    size: 1
  };
}

/** 会产生聚合请求的卡片:多数据源矩阵只展示映射/数据集派生,不参与聚合。 */
export type AggregateCard = Exclude<QuiverCard, { type: 'SOURCE_MATRIX' }>;

/** 卡片是否会产生聚合请求。 */
export function isAggregateCard(card: QuiverCard): card is AggregateCard {
  return card.type !== 'SOURCE_MATRIX';
}

/** 卡片配置 → 聚合请求(仅对会聚合的卡片类型有意义)。 */
export function buildCardRequest(card: AggregateCard, params: QuiverParams, where?: ObjectQueryRequest): AggregationRequest {
  const base = where ?? buildAggregateWhere(params);
  let aggregations: AggregationMetricRequest[];
  let groupBy: AggregationGroupByRequest | undefined;
  switch (card.type) {
    case 'KPI':
      aggregations = card.metrics.map(toMetricRequest);
      break;
    case 'TREND':
      aggregations = [toMetricRequest(card.metric)];
      groupBy = { type: 'DATE_BUCKET', property: card.dateProperty, interval: card.interval };
      break;
    case 'BREAKDOWN':
      aggregations = [toMetricRequest(card.metric)];
      groupBy = { type: 'PROPERTY', property: card.dimension };
      break;
  }
  return {
    objectTypeId: params.objectTypeId,
    where: base,
    aggregations,
    groupBy,
    maxBuckets: 60,
    // 时间窗口是执行器层的候选集过滤,DSL 不支持它,所以随请求单独下发
    timeWindow: params.timeWindow
  };
}

function toMetricRequest(metric: { agg: string; property?: string; operator?: string; value?: unknown }): AggregationMetricRequest {
  return {
    type: metric.agg as AggregationMetricRequest['type'],
    property: metric.property,
    operator: metric.operator as AggregationMetricRequest['operator'],
    value: metric.value
  };
}

/** DATE_BUCKET 桶 key(后端 ISO_LOCAL_DATE 桶起点)按桶宽推进到下一个桶起点;无法解析返回 null。 */
function nextBucketStart(bucketKey: string, interval: AggregationGroupByRequest['interval']): string | null {
  const parts = /^(\d{4})-(\d{2})-(\d{2})/.exec(bucketKey);
  if (!parts) {
    return null;
  }
  // 桶 key 是无时区的本地日期,统一按 UTC 做日历运算,避免本机时区把日期挪走
  const date = new Date(Date.UTC(Number(parts[1]), Number(parts[2]) - 1, Number(parts[3])));
  if (interval === 'MONTH') {
    date.setUTCMonth(date.getUTCMonth() + 1);
  } else {
    date.setUTCDate(date.getUTCDate() + (interval === 'WEEK' ? 7 : 1));
  }
  return date.toISOString().slice(0, 10);
}

/** 聚合桶 key → 钻取谓词;(missing) 桶无法反解为 EQ,由 buildDrillQuery 用 NOT EXISTS 表达。 */
export function bucketToPredicate(groupBy: AggregationGroupByRequest, bucketKey: string): ObjectQueryExpression | null {
  if (groupBy.type === 'PROPERTY') {
    if (bucketKey === MISSING_BUCKET_KEY) {
      return null;
    }
    return { kind: 'PREDICATE', operator: 'EQ', property: groupBy.property, value: bucketKey };
  }
  // DATE_BUCKET:key 是左闭右开区间 [bucketKey, nextBucket) 的起点,只取单边下界会钻出整个尾段
  const lower: ObjectQueryExpression = { kind: 'PREDICATE', operator: 'GTE', property: groupBy.property, value: bucketKey };
  const upperKey = nextBucketStart(bucketKey, groupBy.interval);
  if (!upperKey) {
    return lower;
  }
  return {
    kind: 'GROUP',
    operator: 'AND',
    children: [lower, { kind: 'PREDICATE', operator: 'LT', property: groupBy.property, value: upperKey }]
  };
}

/**
 * (missing) 桶表示“属性缺失”。EXISTS 在本代码库表示“存在”
 * (PostgresObjectQueryExecutor: {@code actual != null && !actual.isNull()};OpenSearch: {@code exists} 查询),
 * 因此缺失必须写成单子节点的 NOT 组;否则谓词会被丢掉,钻取退化成整份结果集。
 */
function missingBucketPredicate(groupBy: AggregationGroupByRequest, bucketKey: string): ObjectQueryExpression | null {
  if (groupBy.type !== 'PROPERTY' || bucketKey !== MISSING_BUCKET_KEY) {
    return null;
  }
  return {
    kind: 'GROUP',
    operator: 'NOT',
    children: [{ kind: 'PREDICATE', operator: 'EXISTS', property: groupBy.property }]
  };
}

/** 钻取查询的可选输入:handoff 上下文(图表的统计口径)与时间窗口基准(仅测试注入)。 */
export interface DrillQueryOptions {
  handoff?: ObjectQueryRequest;
  now?: Date;
}

/**
 * 钻取明细分页查询:参数谓词 + 时间窗口 + 桶谓词 AND 合并。
 *
 * <p>{@code groupBy} 为 null 表示没有分桶的卡片(KPI):它只有一个桶,钻取的就是整份参数化全集,
 * 因此不附加任何桶谓词。
 */
export function buildDrillQuery(
  params: QuiverParams,
  groupBy: AggregationGroupByRequest | null,
  bucketKey: string,
  page: number,
  size: number,
  options: DrillQueryOptions = {}
): ObjectQueryRequest {
  const base = buildAggregateWhere(params, options.handoff);
  const children: ObjectQueryExpression[] = [];
  if (base?.where?.kind === 'GROUP') {
    children.push(...(base.where.children ?? []));
  } else if (base?.where) {
    children.push(base.where);
  }
  // 聚合把时间窗口当候选集过滤下发,钻取没有这个入口,只能展开成同一属性的区间下界
  const window = timeWindowPredicate(params.timeWindow, options.now);
  if (window) {
    children.push(window);
  }
  const predicate = groupBy
    ? bucketToPredicate(groupBy, bucketKey) ?? missingBucketPredicate(groupBy, bucketKey)
    : null;
  if (predicate) {
    children.push(predicate);
  }
  return {
    objectTypeId: params.objectTypeId,
    // handoff 的文本检索同样属于图表的统计口径,钻取必须一并带上
    text: base?.text,
    where: children.length ? { kind: 'GROUP', operator: 'AND', children } : undefined,
    sort: [{ field: 'primaryKey', direction: 'ASC' }],
    page,
    size
  };
}

/**
 * 时间窗口 → 钻取谓词。
 *
 * <p>聚合的窗口是执行器层的候选集过滤(ObjectAggregationService.windowStart),钻取走
 * {@code POST /object-query/search},没有对应入口,因此表达成同一属性上的闭区间下界 {@code GTE},
 * 与后端 {@code !timestamp.isBefore(start)} 的闭区间语义一致。
 *
 * <p>零点的窗口起点写成纯日期:datetime 属性可能只存到日(如 {@code 2026-07-01}),
 * 后端把属性值补成 {@code T00:00} 后与窗口起点相等,写成 {@code T00:00:00} 反而会把当天整日排除。
 */
export function timeWindowPredicate(timeWindow?: AggregationTimeWindow, now = new Date()): ObjectQueryExpression | null {
  if (!timeWindow?.property) {
    return null;
  }
  return {
    kind: 'PREDICATE',
    operator: 'GTE',
    property: timeWindow.property,
    value: formatWindowStart(timeWindow.range, now)
  };
}

/** 与后端 {@code LocalDateTime.minusDays} 一致的本地日历运算(不是固定 86 400 000 毫秒)。 */
function formatWindowStart(range: AggregationTimeWindow['range'], now: Date): string {
  const start = new Date(now.getTime());
  if (range === 'qtd') {
    start.setMonth(Math.floor(start.getMonth() / 3) * 3, 1);
    start.setHours(0, 0, 0, 0);
  } else {
    start.setDate(start.getDate() - (range === '7d' ? 7 : range === '30d' ? 30 : 90));
  }
  const pad = (value: number) => String(value).padStart(2, '0');
  const date = `${start.getFullYear()}-${pad(start.getMonth() + 1)}-${pad(start.getDate())}`;
  const time = `${pad(start.getHours())}:${pad(start.getMinutes())}:${pad(start.getSeconds())}`;
  return time === '00:00:00' ? date : `${date}T${time}`;
}

export function formatAmount(value: number): string {
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(2)}M`;
  if (value >= 1_000) return `${(value / 1_000).toFixed(1)}K`;
  return String(value);
}

/**
 * 桶被截断时的提示文案(两张图表卡共用同一入口,避免一处读语义、一处读裸标志)。
 *
 * <p>后端用 {@code truncatedEnd} 上报保留的是哪一端:日期桶保留最近的一段(升序返回,图上仍是从旧到新),
 * 属性桶按计数降序保留最高的前缀。提示必须跟着那一端说:对日期桶写“仅展示前 N 个”会让用户以为
 * 丢的是最新数据,而这恰好是分析最关心的一端。
 *
 * <p>{@code truncatedEnd} 缺失或为 null(旧响应)时退回原有文案——截断本身仍然要如实说出来。
 */
export function truncationNotice(result: AggregationResult | undefined, unit: string): string | null {
  if (!result?.truncated) {
    return null;
  }
  const count = result.buckets.length;
  return result.truncatedEnd === 'LATEST'
    ? `已截断:仅展示最近 ${count} 个${unit}。`
    : `已截断:仅展示前 ${count} 个${unit}。`;
}

/** 聚合桶 → SVG 折线点(x/y 像素坐标),值越高 y 越小。 */
export function trendPoints(buckets: AggregationBucket[], valueKey: string, width: number, height: number): Array<[number, number]> {
  if (!buckets.length) {
    return [];
  }
  const pad = 18;
  const values = buckets.map((bucket) => Number(bucket.values[valueKey] ?? 0));
  const max = Math.max(...values, 1);
  const span = Math.max(buckets.length - 1, 1);
  return buckets.map((bucket, index) => {
    const x = pad + (index * (width - pad * 2)) / span;
    const y = height - pad - (values[index] / max) * (height - pad * 2);
    return [x, y] as [number, number];
  });
}
