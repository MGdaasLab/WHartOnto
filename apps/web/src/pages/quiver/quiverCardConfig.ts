import type { OntologyProperty, QuiverCard } from '../../api/types';

/**
 * 卡片配置的自动推导(设计文档 §13:卡片配置 UI 未实现,首版按对象类型推导可用的维度与日期属性,
 * 推导不出时卡片渲染显式空态而不发请求)。
 *
 * 推导规则与后端校验保持一致:
 * - 拆分维度:声明的 string/text/enum/boolean 属性(AggregationValidator.PROPERTY / QuiverDashboardService.BREAKDOWN);
 * - 时间属性:声明的 date/datetime/timestamp 属性,或系统时间戳 updatedAt/createdAt(不在属性表里,后端显式接受)。
 * 推导不出合法属性时,卡片既不下发聚合请求(会拿到 ANALYSIS_GROUP_PROPERTY_INVALID),
 * 也不进入看板保存载荷(会拿到 ANALYSIS_CARD_CONFIG_INVALID)。
 */

/** 后端认可的拆分组属性类型。 */
const DIMENSION_DATA_TYPES = new Set(['string', 'text', 'enum', 'boolean']);

/** 后端认可的时间属性类型。 */
const DATE_DATA_TYPES = new Set(['date', 'datetime', 'timestamp']);

/** 系统时间戳:存在 object_record 列上,不在属性表里,后端对它们免于属性校验。 */
const SYSTEM_TIMESTAMP_PROPERTIES = new Set(['updatedAt', 'createdAt']);

/** 卡片不能按当前对象类型聚合的原因。 */
export type CardUnavailableReason = 'NO_DIMENSION_PROPERTY' | 'NO_DATE_PROPERTY' | 'PROPERTIES_UNKNOWN';

/** 卡片级空态文案:说明为什么这张卡在当前对象类型下不可用。 */
export const CARD_UNAVAILABLE_MESSAGE: Record<CardUnavailableReason, string> = {
  NO_DIMENSION_PROPERTY: '该对象类型没有可拆分的维度属性',
  NO_DATE_PROPERTY: '该对象类型没有可做时间分桶的日期属性',
  PROPERTIES_UNKNOWN: '正在读取对象类型属性…'
};

/** 推导结果:card 是可直接下发请求的卡片;unavailable 存在时该卡片不发请求。 */
export interface ResolvedQuiverCard {
  card: QuiverCard;
  unavailable?: CardUnavailableReason;
}

/**
 * 卡片是否进入看板保存载荷。
 *
 * <p>属性尚未加载时只是“暂时无法证明卡片合法”:此时剔除卡片会静默丢掉用户的配置,
 * 所以保留原样交给后端校验;只有已知对象类型没有可用属性时才剔除(否则整单保存会被拒)。
 */
export function isSavableCard(entry: ResolvedQuiverCard): boolean {
  return entry.unavailable === undefined || entry.unavailable === 'PROPERTIES_UNKNOWN';
}

/** 与后端 dataType() 一致:空类型按 string 处理。 */
function dataType(property: OntologyProperty): string {
  return property.dataType?.trim().toLowerCase() ?? 'string';
}

/** 属性是否可作为拆分维度。 */
export function isDimensionProperty(property: OntologyProperty): boolean {
  return DIMENSION_DATA_TYPES.has(dataType(property));
}

/** 属性是否可作为时间分桶属性。 */
export function isDateProperty(property: OntologyProperty): boolean {
  return DATE_DATA_TYPES.has(dataType(property));
}

/** 是否系统时间戳(updatedAt/createdAt)。 */
export function isSystemTimestampProperty(code: string): boolean {
  return SYSTEM_TIMESTAMP_PROPERTIES.has(code);
}

function firstProperty(
  properties: OntologyProperty[] | undefined,
  predicate: (property: OntologyProperty) => boolean
): OntologyProperty | undefined {
  return (properties ?? []).find(predicate);
}

/**
 * 单张卡片的推导。
 *
 * <p>属性列表未知(未加载)时按“暂时无法证明”处理:同样不下发可能被后端拒绝的请求,
 * 但保存载荷里保留作者配置(见 {@link isSavableCard});属性到达后卡片会自动恢复。
 */
export function resolveQuiverCard(card: QuiverCard, properties: OntologyProperty[] | undefined): ResolvedQuiverCard {
  switch (card.type) {
    case 'BREAKDOWN': {
      const declared = (properties ?? []).find((property) => property.code === card.dimension);
      if (declared && isDimensionProperty(declared)) {
        return { card };
      }
      const derived = firstProperty(properties, isDimensionProperty);
      if (derived) {
        return { card: { ...card, dimension: derived.code } };
      }
      return { card, unavailable: properties ? 'NO_DIMENSION_PROPERTY' : 'PROPERTIES_UNKNOWN' };
    }
    case 'TREND': {
      if (isSystemTimestampProperty(card.dateProperty)) {
        return { card };
      }
      const declared = (properties ?? []).find((property) => property.code === card.dateProperty);
      if (declared && isDateProperty(declared)) {
        return { card };
      }
      const derived = firstProperty(properties, isDateProperty);
      if (derived) {
        return { card: { ...card, dateProperty: derived.code } };
      }
      return { card, unavailable: properties ? 'NO_DATE_PROPERTY' : 'PROPERTIES_UNKNOWN' };
    }
    default:
      // KPI 与多数据源矩阵卡不依赖分组属性
      return { card };
  }
}

/** 整份卡片列表的推导;顺序、id、position 原样保留。 */
export function resolveQuiverCards(cards: QuiverCard[], properties: OntologyProperty[] | undefined): ResolvedQuiverCard[] {
  return cards.map((card) => resolveQuiverCard(card, properties));
}
