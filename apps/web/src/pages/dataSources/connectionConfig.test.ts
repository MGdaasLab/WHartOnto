import { describe, expect, it } from 'vitest';
import { SECRET_CONFIG_HINT, connectionConfigEntries } from './connectionConfig';

describe('connectionConfigEntries', () => {
  it('formats postgres connection fields in display order', () => {
    expect(connectionConfigEntries('POSTGRES', {
      host: 'db.internal',
      port: 5432,
      database: 'drp',
      schema: 'public',
      username: 'app',
      sslMode: 'require'
    })).toEqual([
      { label: '主机', value: 'db.internal' },
      { label: '端口', value: '5432' },
      { label: '数据库名', value: 'drp' },
      { label: 'Schema', value: 'public' },
      { label: '用户名', value: 'app' },
      { label: 'SSL 模式', value: 'require' }
    ]);
  });

  it('formats rest api, csv, s3 and custom configs', () => {
    expect(connectionConfigEntries('REST_API', { baseUrl: 'https://api.example.com', method: 'POST', authType: 'BEARER', authHeader: 'Authorization', authValue: 'hidden' }))
      .toEqual([
        { label: '接口地址', value: 'https://api.example.com' },
        { label: '请求方法', value: 'POST' },
        { label: '认证方式', value: 'BEARER' },
        { label: 'Header 名称', value: 'Authorization' }
      ]);
    expect(connectionConfigEntries('CSV', { filePath: '/data/a.csv', delimiter: ',', encoding: 'UTF-8', hasHeader: true }))
      .toEqual([
        { label: '文件路径', value: '/data/a.csv' },
        { label: '分隔符', value: ',' },
        { label: '编码', value: 'UTF-8' },
        { label: '首行标题', value: '是' }
      ]);
    expect(connectionConfigEntries('S3', { bucket: 'raw', region: 'ap-southeast-1', prefix: 'raw/contracts/', endpoint: 'https://s3.example.com' }))
      .toEqual([
        { label: 'Bucket', value: 'raw' },
        { label: 'Region', value: 'ap-southeast-1' },
        { label: '对象前缀', value: 'raw/contracts/' },
        { label: 'Endpoint', value: 'https://s3.example.com' }
      ]);
    expect(connectionConfigEntries('CUSTOM', { connectorName: 'crm', endpoint: 'https://crm', username: 'svc', parameters: { region: 'cn', mode: 'batch' } }))
      .toEqual([
        { label: '连接器名称', value: 'crm' },
        { label: '连接地址', value: 'https://crm' },
        { label: '用户名', value: 'svc' },
        { label: '参数 region', value: 'cn' },
        { label: '参数 mode', value: 'batch' }
      ]);
  });

  it('keeps empty values visible and never renders secret fields', () => {
    expect(connectionConfigEntries('POSTGRES', { host: 'db', password: 'top-secret' })).toEqual([
      { label: '主机', value: 'db' },
      { label: '端口', value: '—' },
      { label: '数据库名', value: '—' },
      { label: 'Schema', value: '—' },
      { label: '用户名', value: '—' },
      { label: 'SSL 模式', value: '—' }
    ]);
    expect(connectionConfigEntries('POSTGRES', {})).toHaveLength(6);
    expect(JSON.stringify(connectionConfigEntries('POSTGRES', { password: 'top-secret' }))).not.toContain('top-secret');
    expect(SECRET_CONFIG_HINT).toContain('不会回显');
  });

  it('filters secret keys out of custom parameters and unknown config shapes', () => {
    expect(connectionConfigEntries('CUSTOM', {
      connectorName: 'crm',
      endpoint: 'https://crm',
      parameters: { region: 'cn', token: 'top-secret', apiKey: 'top-secret', nested: { a: 1 } }
    })).toEqual([
      { label: '连接器名称', value: 'crm' },
      { label: '连接地址', value: 'https://crm' },
      { label: '用户名', value: '—' },
      { label: '参数 region', value: 'cn' },
      { label: '参数 nested', value: '{"a":1}' }
    ]);

    expect(connectionConfigEntries(
      'UNKNOWN' as never,
      { host: 'db', secretAccessKey: 'top-secret', parameters: { apiToken: 'top-secret' } }
    )).toEqual([
      { label: 'host', value: 'db' }
    ]);
  });
});
