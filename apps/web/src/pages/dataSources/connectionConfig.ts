import type { DataSourceType } from '../../api/types';

export interface ConnectionConfigEntry {
  label: string;
  value: string;
}

const EMPTY_VALUE = '—';

export const SECRET_CONFIG_HINT = '密码、Token、Access Key 等敏感字段已加密存储，不会回显';

/** 数据源配置里已知的敏感字段名（即使出现在未知类型或自定义参数中也不展示）。 */
const SECRET_CONFIG_KEYS = new Set(['password', 'authValue', 'accessKeyId', 'secretAccessKey']);

/** 自定义参数（parameters）里按名称命中的敏感键同样不展示。 */
const SECRET_KEY_PATTERN = /password|passwd|token|secret|credential|api.?key|access.?key|private.?key/i;

type ConfigField = {
  key: string;
  label: string;
};

const CONFIG_FIELDS: Record<Exclude<DataSourceType, 'CUSTOM'>, ConfigField[]> = {
  POSTGRES: [
    { key: 'host', label: '主机' },
    { key: 'port', label: '端口' },
    { key: 'database', label: '数据库名' },
    { key: 'schema', label: 'Schema' },
    { key: 'username', label: '用户名' },
    { key: 'sslMode', label: 'SSL 模式' }
  ],
  MYSQL: [
    { key: 'host', label: '主机' },
    { key: 'port', label: '端口' },
    { key: 'database', label: '数据库名' },
    { key: 'schema', label: 'Schema' },
    { key: 'username', label: '用户名' },
    { key: 'sslMode', label: 'SSL 模式' }
  ],
  ORACLE: [
    { key: 'host', label: '主机' },
    { key: 'port', label: '端口' },
    { key: 'database', label: '数据库名' },
    { key: 'schema', label: 'Schema' },
    { key: 'username', label: '用户名' },
    { key: 'sslMode', label: 'SSL 模式' }
  ],
  SQLSERVER: [
    { key: 'host', label: '主机' },
    { key: 'port', label: '端口' },
    { key: 'database', label: '数据库名' },
    { key: 'schema', label: 'Schema' },
    { key: 'username', label: '用户名' },
    { key: 'sslMode', label: 'SSL 模式' }
  ],
  REST_API: [
    { key: 'baseUrl', label: '接口地址' },
    { key: 'method', label: '请求方法' },
    { key: 'authType', label: '认证方式' },
    { key: 'authHeader', label: 'Header 名称' }
  ],
  CSV: [
    { key: 'filePath', label: '文件路径' },
    { key: 'delimiter', label: '分隔符' },
    { key: 'encoding', label: '编码' },
    { key: 'hasHeader', label: '首行标题' }
  ],
  S3: [
    { key: 'bucket', label: 'Bucket' },
    { key: 'region', label: 'Region' },
    { key: 'prefix', label: '对象前缀' },
    { key: 'endpoint', label: 'Endpoint' }
  ]
};

const CUSTOM_FIELDS: ConfigField[] = [
  { key: 'connectorName', label: '连接器名称' },
  { key: 'endpoint', label: '连接地址' },
  { key: 'username', label: '用户名' }
];

/**
 * 按数据源类型生成「连接配置」展示项。
 *
 * 该函数只用于展示详情接口返回的脱敏配置；为了纵深防御，这里会再次剔除
 * 已知敏感字段及名称疑似密钥的配置键，绝不把密钥渲染到页面上。
 */
export function connectionConfigEntries(
  type: DataSourceType,
  config: Record<string, unknown> | null | undefined
): ConnectionConfigEntry[] {
  const safeConfig = config ?? {};

  if (type === 'CUSTOM') {
    return [
      ...CUSTOM_FIELDS.map((field) => ({
        label: field.label,
        value: formatValue(safeConfig[field.key])
      })),
      ...customParameterEntries(safeConfig.parameters)
    ];
  }

  const fields = CONFIG_FIELDS[type];
  if (fields) {
    return fields.map((field) => ({
      label: field.label,
      value: formatValue(safeConfig[field.key])
    }));
  }

  return fallbackEntries(safeConfig);
}

function customParameterEntries(parameters: unknown): ConnectionConfigEntry[] {
  if (!parameters || typeof parameters !== 'object' || Array.isArray(parameters)) return [];
  return Object.entries(parameters as Record<string, unknown>)
    .filter(([key]) => !isSecretConfigKey(key))
    .map(([key, value]) => ({
      label: `参数 ${key}`,
      value: formatValue(value)
    }));
}

function fallbackEntries(config: Record<string, unknown>): ConnectionConfigEntry[] {
  return Object.entries(config)
    .filter(([key, value]) => !isSecretConfigKey(key) && isScalarValue(value))
    .map(([key, value]) => ({
      label: key,
      value: formatValue(value)
    }));
}

function isSecretConfigKey(key: string): boolean {
  return SECRET_CONFIG_KEYS.has(key) || SECRET_KEY_PATTERN.test(key);
}

function isScalarValue(value: unknown): boolean {
  return typeof value === 'string'
    || typeof value === 'number'
    || typeof value === 'boolean'
    || typeof value === 'bigint';
}

function formatValue(value: unknown): string {
  if (value === undefined || value === null || value === '') return EMPTY_VALUE;
  if (typeof value === 'boolean') return value ? '是' : '否';
  if (typeof value === 'string') return value;
  if (typeof value === 'number' || typeof value === 'bigint') return String(value);
  if (Array.isArray(value) || typeof value === 'object') {
    try {
      return JSON.stringify(value);
    } catch {
      return EMPTY_VALUE;
    }
  }
  return String(value);
}
