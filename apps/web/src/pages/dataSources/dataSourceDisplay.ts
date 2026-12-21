import type { DataSourceType, SyncMode } from '../../api/types';

/** 数据源列表左边的类型筛选项。 */
export type DataSourceFilter = 'ALL' | 'DATABASE' | 'API' | 'FILE' | 'CLOUD' | 'CUSTOM';

export const DATA_SOURCE_FILTER_OPTIONS: Array<{ value: DataSourceFilter; label: string }> = [
  { value: 'ALL', label: '全部' },
  { value: 'DATABASE', label: '数据库' },
  { value: 'API', label: 'API' },
  { value: 'FILE', label: '文件' },
  { value: 'CLOUD', label: '云存储' },
  { value: 'CUSTOM', label: '自定义' }
];

const DATABASE_SOURCE_TYPES: DataSourceType[] = ['POSTGRES', 'MYSQL', 'ORACLE', 'SQLSERVER'];

export function matchesDataSourceFilter(type: DataSourceType, filter: DataSourceFilter): boolean {
  if (filter === 'ALL') return true;
  if (filter === 'DATABASE') return DATABASE_SOURCE_TYPES.includes(type);
  if (filter === 'API') return type === 'REST_API';
  if (filter === 'FILE') return type === 'CSV';
  if (filter === 'CLOUD') return type === 'S3';
  return type === 'CUSTOM';
}

const TYPE_LABELS: Record<DataSourceType, string> = {
  POSTGRES: '数据库',
  MYSQL: '数据库',
  ORACLE: '数据库',
  SQLSERVER: '数据库',
  REST_API: 'API',
  CSV: '文件',
  S3: '云存储',
  CUSTOM: '自定义'
};

export function displayDataSourceType(type: DataSourceType): string {
  return TYPE_LABELS[type] ?? type;
}

/** 类型徽标块的短码：等宽字体显示在列表卡片/详情头部的 2~3 字母标识。 */
const TYPE_SHORT_CODES: Record<DataSourceType, string> = {
  POSTGRES: 'PG',
  MYSQL: 'MY',
  ORACLE: 'ORA',
  SQLSERVER: 'MSS',
  REST_API: 'API',
  CSV: 'CSV',
  S3: 'S3',
  CUSTOM: 'CUS'
};

/** 类型徽标块的语义色调（对应 DESIGN.md §2.3 的类型色系统）。 */
const TYPE_TONES: Record<DataSourceType, 'object' | 'action' | 'event' | 'rule'> = {
  POSTGRES: 'object',
  MYSQL: 'object',
  ORACLE: 'object',
  SQLSERVER: 'object',
  REST_API: 'event',
  CSV: 'event',
  S3: 'action',
  CUSTOM: 'rule'
};

export function dataSourceTypeCode(type: DataSourceType): string {
  return TYPE_SHORT_CODES[type] ?? type.slice(0, 3).toUpperCase();
}

export function dataSourceTypeTone(type: DataSourceType): 'object' | 'action' | 'event' | 'rule' {
  return TYPE_TONES[type] ?? 'rule';
}

/**
 * 按具体引擎取色（参考原型：PG 天蓝 / MySQL 蓝 / ClickHouse 琥珀 / Kafka 橙）。
 * 列表卡片与详情头部的徽章都用这一套，保证同一个数据源在列表和详情里颜色一致。
 */
export type DataSourceEngineTone =
  | 'postgres'
  | 'mysql'
  | 'oracle'
  | 'sqlserver'
  | 'api'
  | 'csv'
  | 's3'
  | 'custom';

const ENGINE_TONES: Record<DataSourceType, DataSourceEngineTone> = {
  POSTGRES: 'postgres',
  MYSQL: 'mysql',
  ORACLE: 'oracle',
  SQLSERVER: 'sqlserver',
  REST_API: 'api',
  CSV: 'csv',
  S3: 's3',
  CUSTOM: 'custom'
};

export function dataSourceEngineTone(type: DataSourceType): DataSourceEngineTone {
  return ENGINE_TONES[type] ?? 'custom';
}

const DATA_SOURCE_STATUS_LABELS: Record<string, string> = {
  ACTIVE: '启用',
  DISABLED: '停用',
  ARCHIVED: '归档'
};

export function displayDataSourceStatus(status: string): string {
  return DATA_SOURCE_STATUS_LABELS[status] ?? displayStatusLabel(status);
}

const GENERIC_STATUS_LABELS: Record<string, string> = {
  ACTIVE: '生效',
  DISABLED: '停用',
  INACTIVE: '停用',
  ARCHIVED: '归档',
  DRAFT: '草稿',
  SYNCED: '已同步',
  PENDING: '等待中',
  RUNNING: '运行中',
  SUCCEEDED: '成功',
  FAILED: '失败',
  CANCELLED: '已取消'
};

/** 管道、映射、外部引擎绑定等通用状态的展示文案。 */
export function displayStatusLabel(status: string | null | undefined): string {
  if (!status) return '—';
  return GENERIC_STATUS_LABELS[status] ?? status;
}

const SYNC_MODE_LABELS: Record<SyncMode, string> = {
  FULL_REFRESH: '全量刷新',
  INCREMENTAL: '增量',
  CDC: 'CDC'
};

export function displaySyncMode(syncMode: SyncMode): string {
  return SYNC_MODE_LABELS[syncMode] ?? syncMode;
}

const DATASET_TYPE_LABELS: Record<string, string> = {
  TABLE: '表',
  VIEW: '视图',
  COLLECTION: '集合',
  FILE: '文件'
};

export function displayDatasetType(datasetType: string): string {
  return DATASET_TYPE_LABELS[datasetType] ?? datasetType;
}

/** 复用的状态徽标色调：成功=ok、失败=fail、归档=muted，其余（含空值）重点关注=warn。 */
export function statusBadgeTone(status: string | null | undefined): 'ok' | 'warn' | 'fail' | 'muted' {
  switch ((status ?? '').toUpperCase()) {
    case 'ACTIVE':
    case 'ENABLED':
    case 'SYNCED':
    case 'SUCCEEDED':
      return 'ok';
    case 'FAILED':
      return 'fail';
    case 'ARCHIVED':
    case 'INACTIVE':
      return 'muted';
    default:
      return 'warn';
  }
}
