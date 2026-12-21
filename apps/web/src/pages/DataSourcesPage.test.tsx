import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DataSourcesPage } from './DataSourcesPage';
import type { ProjectPermission } from '../api/types';
import { adminPermissions, apiResponse, renderWithProviders } from '../test/testUtils';

const source = {
  id: 'source-1',
  projectId: 'p1',
  name: 'DRP ERP',
  code: 'drp_erp',
  type: 'POSTGRES' as const,
  status: 'ACTIVE',
  createdAt: '2026-07-06T00:00:00',
  updatedAt: '2026-07-06T00:00:00'
};

const detail = {
  ...source,
  configVersion: 1,
  config: { host: 'db.internal', port: 5432, database: 'drp', schema: 'public', username: 'app', sslMode: 'prefer' }
};

const dataset = {
  id: 'dataset-1',
  projectId: 'p1',
  dataSourceId: 'source-1',
  schemaSnapshotId: 'snapshot-1',
  code: 'contract',
  name: '合同表',
  datasetType: 'TABLE',
  externalName: 'drp.contract',
  syncMode: 'FULL_REFRESH' as const
};

const fields = [
  {
    id: 'field-1',
    projectId: 'p1',
    datasetId: 'dataset-1',
    schemaSnapshotId: 'snapshot-1',
    code: 'amount',
    name: '合同金额',
    dataType: 'DECIMAL',
    nullable: true,
    ordinal: 1
  }
];

const apiSource = {
  id: 'source-2',
  projectId: 'p1',
  name: 'CRM API',
  code: 'crm_api',
  type: 'REST_API' as const,
  status: 'ACTIVE',
  createdAt: '2026-07-06T00:00:00',
  updatedAt: '2026-07-06T00:00:00'
};

const apiDetail = {
  ...apiSource,
  configVersion: 1,
  config: { baseUrl: 'https://crm.example.com', method: 'GET', authType: 'NONE', authHeader: 'Authorization' }
};

type FetchCall = { url: string; init?: RequestInit };
type FetchOverride = (call: FetchCall) => Response | undefined;

function apiError(status: number, errorCode: string, message: string) {
  return new Response(JSON.stringify({
    success: false,
    data: null,
    errorCode,
    message,
    timestamp: '2026-07-06T00:00:00'
  }), { status, headers: { 'Content-Type': 'application/json' } });
}

function methodOf(call: FetchCall) {
  return (call.init?.method ?? 'GET').toUpperCase();
}

function stubFetch(override: FetchOverride = () => undefined) {
  const calls: FetchCall[] = [];
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const call = { url: String(input), init };
    calls.push(call);
    return override(call) ?? defaultResponse(call);
  }));
  return calls;
}

function defaultResponse(call: FetchCall): Response {
  const { url } = call;
  const method = methodOf(call);
  if (method === 'GET' && url.endsWith('/projects/p1/data-sources')) return apiResponse([source]);
  if (method === 'GET' && url.endsWith('/projects/p1/data-sources/source-1')) return apiResponse(detail);
  if (method === 'GET' && url.endsWith('/projects/p1/data-sources/source-2')) return apiResponse(apiDetail);
  if (method === 'GET' && url.endsWith('/projects/p1/datasets')) return apiResponse([dataset]);
  if (method === 'GET' && url.endsWith('/projects/p1/datasets/dataset-1/fields')) return apiResponse(fields);
  if (method === 'GET' && url.endsWith('/projects/p1/ontology-mappings')) return apiResponse([]);
  if (method !== 'GET') {
    // 写请求漏 mock 时返回 404，避免测试把未预期的写操作当成成功而掩盖问题。
    return apiError(404, 'NOT_FOUND', 'Not found');
  }
  return apiResponse([]);
}

async function renderPage(permissions: ProjectPermission[] = adminPermissions) {
  renderWithProviders(<DataSourcesPage projectId="p1" permissions={permissions} />);
  // 等列表骨架出现（不再依赖页头文案，页头已换成 Hero 横幅）
  const list = await screen.findByRole('list', { name: '数据源列表' });
  return list;
}

async function waitForSelectedDetail(name = 'DRP ERP') {
  return await screen.findByRole('heading', { name, level: 3 });
}

describe('DataSourcesPage', () => {
  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('自动选中首个数据源并展示基本信息，连接密钥绝不渲染到页面', async () => {
    stubFetch();
    await renderPage();

    const list = await screen.findByRole('list', { name: '数据源列表' });
    const sourceButton = within(list).getByRole('button', { name: /DRP ERP/ });
    // 自动选中依赖详情加载完成，异步时序下需等待而不是立即断言，否则偶发失败。
    await waitFor(() => expect(sourceButton).toHaveAttribute('aria-current', 'true'));

    await waitForSelectedDetail();
    // 连接配置块已从详情页移除，脱敏后的 host/port 也不再展示；无论展示与否，密钥都不能出现在 DOM 里
    // 编码同时出现在左侧列表卡片和右侧详情头部，只断言至少渲染了一处
    expect(screen.getAllByText('drp_erp').length).toBeGreaterThan(0);
    expect(screen.queryByText('db.internal')).not.toBeInTheDocument();
    expect(document.body).not.toHaveTextContent('top-secret');
  });

  it('按名称/编码/类型搜索并按类型分组筛选列表', async () => {
    const csvSource = {
      ...source,
      id: 'source-2',
      name: '合同 CSV',
      code: 'contract_csv',
      type: 'CSV' as const
    };
    const csvDetail = {
      ...csvSource,
      configVersion: 1,
      config: { filePath: '/data/a.csv', delimiter: ',', encoding: 'UTF-8', hasHeader: true }
    };
    stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources')) {
        return apiResponse([source, csvSource]);
      }
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources/source-2')) {
        return apiResponse(csvDetail);
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await screen.findByRole('button', { name: /DRP ERP/ });
    await screen.findByRole('button', { name: /合同 CSV/ });

    const search = screen.getByLabelText('搜索数据源');
    await user.type(search, 'csv');
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: /DRP ERP/ })).not.toBeInTheDocument();
      expect(screen.getByRole('button', { name: /合同 CSV/ })).toBeInTheDocument();
    });

    await user.clear(search);
    await screen.findByRole('button', { name: /DRP ERP/ });
    await user.click(screen.getByRole('button', { name: '数据库' }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /DRP ERP/ })).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /合同 CSV/ })).not.toBeInTheDocument();
    });
    expect(screen.getByRole('button', { name: '数据库' })).toHaveAttribute('aria-pressed', 'true');

    await user.type(search, 'zzz');
    expect(await screen.findByText('无匹配数据源')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '重置筛选条件' }));
    expect(await screen.findByRole('button', { name: /DRP ERP/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /合同 CSV/ })).toBeInTheDocument();
  });

  it('选中数据源后默认展开首张数据集的表结构，点击其他数据集就地切换', async () => {
    const calls = stubFetch();
    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    // 不再弹窗：首张表（合同表）的字段直接在 Inspector 卡内懒加载
    const datasetList = await screen.findByRole('list', { name: '数据源列表' });
    expect(within(datasetList).getByRole('button', { name: /DRP ERP/ })).toHaveAttribute('aria-current', 'true');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    await waitFor(() => {
      expect(calls.some((call) => methodOf(call) === 'GET'
        && call.url.endsWith('/projects/p1/datasets/dataset-1/fields'))).toBe(true);
    });
    expect(await screen.findByText('合同金额')).toBeInTheDocument();
    expect(screen.getByText('DECIMAL')).toBeInTheDocument();
    expect(screen.getByRole('table', { name: '合同表 字段' })).toBeInTheDocument();

    // 点数据集瓦片只是保持选中，不应再弹窗
    await user.click(screen.getByRole('button', { name: /^合同表/ }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByRole('table', { name: '合同表 字段' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^合同表/ })).toHaveAttribute('aria-pressed', 'true');
  });

  it('在详情内展示测试连接成功结果', async () => {
    stubFetch((call) => {
      if (methodOf(call) === 'POST' && call.url.endsWith('/projects/p1/data-sources/source-1/test-connection')) {
        return apiResponse({ success: true, message: 'Connection test succeeded' });
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    await user.click(screen.getByRole('button', { name: '测试连接' }));
    expect(await screen.findByRole('status')).toHaveTextContent('连接测试成功：Connection test succeeded');
    expect(screen.getByRole('button', { name: '测试连接' })).toBeEnabled();
  });

  it('测试连接失败时只弹一个全局错误提示并在详情内展示失败文案', async () => {
    stubFetch((call) => {
      if (methodOf(call) === 'POST' && call.url.endsWith('/projects/p1/data-sources/source-1/test-connection')) {
        return apiError(500, 'INTEGRATION_ADAPTER_NOT_FOUND', 'Integration adapter not found for engine: DEBEZIUM');
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    await user.click(screen.getByRole('button', { name: '测试连接' }));

    const alerts = await screen.findAllByRole('alert');
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toHaveTextContent('Integration adapter not found for engine: DEBEZIUM');
    expect(await screen.findByRole('status')).toHaveTextContent('连接测试失败');
  });

  it('发现 Schema 成功后在详情内反馈并刷新数据集', async () => {
    const orgDataset = { ...dataset, id: 'dataset-2', code: 'org_unit', name: '组织表', externalName: 'drp.org_unit' };
    let datasetRequests = 0;
    stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/datasets')) {
        datasetRequests += 1;
        return apiResponse([dataset, orgDataset]);
      }
      if (methodOf(call) === 'POST' && call.url.endsWith('/projects/p1/data-sources/source-1/discover-schema')) {
        return apiResponse({ snapshotId: 'snapshot-1', datasets: [dataset, orgDataset] });
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();
    // 合同表同时出现在数据集瓦片和表结构标题里，这里只断言数据集已渲染
    expect((await screen.findAllByText('合同表')).length).toBeGreaterThan(0);
    expect(await screen.findByText('组织表')).toBeInTheDocument();
    const initialDatasetRequests = datasetRequests;

    await user.click(screen.getByRole('button', { name: '发现 Schema' }));
    expect(await screen.findByRole('status')).toHaveTextContent('Schema 发现完成：2 个数据集');
    await waitFor(() => {
      expect(datasetRequests).toBeGreaterThan(initialDatasetRequests);
    });
  });

  it('从详情头部编辑数据源并提交现有 { name, status } 请求体', async () => {
    const calls = stubFetch((call) => {
      if (methodOf(call) === 'PATCH' && call.url.endsWith('/projects/p1/data-sources/source-1')) {
        return apiResponse({ ...source, name: 'DRP ERP Archive', status: 'DISABLED' });
      }
      if (methodOf(call) === 'POST' && call.url.endsWith('/projects/p1/data-sources/source-1/test-connection')) {
        return apiResponse({ success: true, message: 'Connection test succeeded' });
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    await user.click(screen.getByRole('button', { name: '编辑' }));
    const editDialog = screen.getByRole('dialog', { name: '编辑数据源' });
    expect(within(editDialog).queryByLabelText('执行引擎')).not.toBeInTheDocument();

    // 未勾选「替换连接信息」时，弹窗内测试连接应针对既有数据源发起 POST。
    await user.click(within(editDialog).getByRole('button', { name: '测试连接' }));
    expect(await within(editDialog).findByRole('status')).toHaveTextContent('连接测试成功：Connection test succeeded');
    await waitFor(() => {
      expect(calls.some((call) => methodOf(call) === 'POST'
        && call.url.endsWith('/projects/p1/data-sources/source-1/test-connection'))).toBe(true);
    });

    await user.clear(within(editDialog).getByLabelText('名称'));
    await user.type(within(editDialog).getByLabelText('名称'), 'DRP ERP Archive');
    await user.selectOptions(within(editDialog).getByLabelText('状态'), 'DISABLED');
    await user.click(within(editDialog).getByRole('button', { name: '保存修改' }));

    await waitFor(() => {
      expect(calls.some((call) => methodOf(call) === 'PATCH'
        && call.url.endsWith('/projects/p1/data-sources/source-1'))).toBe(true);
    });
    const updateCall = calls.find((call) => methodOf(call) === 'PATCH'
      && call.url.endsWith('/projects/p1/data-sources/source-1'));
    expect(JSON.parse(String(updateCall?.init?.body))).toEqual({
      name: 'DRP ERP Archive',
      status: 'DISABLED'
    });
  });

  it('从详情头部删除数据源需二次确认', async () => {
    const calls = stubFetch((call) => {
      if (methodOf(call) === 'DELETE' && call.url.endsWith('/projects/p1/data-sources/source-1')) {
        return apiResponse(undefined);
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    await user.click(screen.getAllByRole('button', { name: '删除' })[0]);
    const deleteDialog = screen.getByRole('dialog', { name: '删除数据源' });
    expect(within(deleteDialog).getByText(/关联的数据集、字段和映射会一并删除/)).toBeInTheDocument();
    await user.click(within(deleteDialog).getByRole('button', { name: '确认删除' }));

    await waitFor(() => {
      expect(calls.some((call) => methodOf(call) === 'DELETE'
        && call.url.endsWith('/projects/p1/data-sources/source-1'))).toBe(true);
    });
  });

  it('只读权限下不渲染任何管理操作按钮但可查看详情', async () => {
    stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      return undefined;
    });
    await renderPage(['PROJECT_READ', 'INTEGRATION_READ'] as ProjectPermission[]);
    await waitForSelectedDetail();

    // 只读用户仍能看到详情基本信息（编码），但看不到任何管理操作
    // 编码同时出现在左侧列表卡片和右侧详情头部，只断言至少渲染了一处
    expect(screen.getAllByText('drp_erp').length).toBeGreaterThan(0);
    for (const actionName of ['测试连接', '发现 Schema', '编辑', '删除']) {
      expect(screen.queryByRole('button', { name: actionName })).not.toBeInTheDocument();
    }
    expect(screen.getByRole('button', { name: '新建数据源' })).toBeDisabled();
    // 无管理权限时数据集空态不引导用户点击「发现 Schema」。
    expect(screen.getByText('尚未发现 Schema')).toBeInTheDocument();
    expect(screen.queryByText('尚未发现 Schema，点击「发现 Schema」拉取表结构')).not.toBeInTheDocument();
  });

  it('详情接口 404 时不重试、不弹 toast，静默回到空态并刷新列表', async () => {
    let listRequests = 0;
    const calls = stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources/source-1')) {
        return apiError(404, 'DATA_SOURCE_NOT_FOUND', '数据源不存在');
      }
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources')) {
        listRequests += 1;
        return apiResponse([source]);
      }
      return undefined;
    });

    await renderPage();

    await waitFor(() => {
      expect(listRequests).toBeGreaterThanOrEqual(2);
      expect(screen.getByText('选择一个数据源查看详情')).toBeInTheDocument();
    });

    const detailRequests = calls.filter((call) => methodOf(call) === 'GET'
      && call.url.endsWith('/projects/p1/data-sources/source-1'));
    expect(detailRequests).toHaveLength(1);
    expect(screen.queryAllByRole('alert')).toHaveLength(0);
  });

  it('详情接口 404 后自动选中下一个数据源并展示其详情', async () => {
    let sourceOneDetailRequests = 0;
    stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources')) {
        return apiResponse([source, apiSource]);
      }
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources/source-1')) {
        sourceOneDetailRequests += 1;
        return apiError(404, 'DATA_SOURCE_NOT_FOUND', '数据源不存在');
      }
      return undefined;
    });

    await renderPage();

    await waitForSelectedDetail('CRM API');
    // 详情只请求了一次（没有因为切换/重渲染重复拉取），基本信息用编码断言
    expect(screen.getAllByText('crm_api').length).toBeGreaterThan(0);
    expect(sourceOneDetailRequests).toBe(1);

    const list = screen.getByRole('list', { name: '数据源列表' });
    expect(within(list).getByRole('button', { name: /CRM API/ })).toHaveAttribute('aria-current', 'true');
    expect(screen.queryAllByRole('alert')).toHaveLength(0);
  });

  it('详情接口非 404 错误时展示失败空态并恰好提示一次错误', async () => {
    stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources/source-1')) {
        return apiError(500, 'INTERNAL_ERROR', 'Internal server error');
      }
      return undefined;
    });

    await renderPage();

    expect(await screen.findByText('详情加载失败')).toBeInTheDocument();
    const alerts = await screen.findAllByRole('alert');
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toHaveTextContent('Internal server error');
  });

  it('删除当前数据源后自动选中剩余数据源', async () => {
    let deleted = false;
    const calls = stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources')) {
        return apiResponse(deleted ? [apiSource] : [source, apiSource]);
      }
      if (methodOf(call) === 'DELETE' && call.url.endsWith('/projects/p1/data-sources/source-1')) {
        deleted = true;
        return apiResponse(undefined);
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail('DRP ERP');

    await user.click(screen.getAllByRole('button', { name: '删除' })[0]);
    await user.click(within(screen.getByRole('dialog', { name: '删除数据源' })).getByRole('button', { name: '确认删除' }));

    await waitFor(() => {
      expect(calls.some((call) => methodOf(call) === 'DELETE'
        && call.url.endsWith('/projects/p1/data-sources/source-1'))).toBe(true);
    });
    await waitForSelectedDetail('CRM API');
    const list = screen.getByRole('list', { name: '数据源列表' });
    expect(within(list).getByRole('button', { name: /CRM API/ })).toHaveAttribute('aria-current', 'true');
  });

  it('创建数据源后提交结构化连接配置并自动选中新数据源', async () => {
    const created = {
      id: 'source-2',
      projectId: 'p1',
      name: 'DRP Warehouse',
      code: 'drp_dw',
      type: 'POSTGRES' as const,
      status: 'ACTIVE',
      createdAt: '2026-07-06T00:00:00',
      updatedAt: '2026-07-06T00:00:00'
    };
    const createdDetail = {
      ...created,
      configVersion: 1,
      config: {
        host: 'postgres.internal',
        port: 5432,
        database: 'warehouse',
        schema: 'public',
        username: 'sync_user',
        sslMode: 'require'
      }
    };
    let createdFlag = false;
    const calls = stubFetch((call) => {
      if (methodOf(call) === 'POST' && call.url.endsWith('/projects/p1/data-sources')) {
        createdFlag = true;
        return apiResponse(created);
      }
      if (methodOf(call) === 'POST' && call.url.endsWith('/projects/p1/data-sources/test-connection')) {
        return apiResponse({ success: true, message: 'Connection test succeeded' });
      }
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources')) {
        return apiResponse(createdFlag ? [source, created] : [source]);
      }
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources/source-2')) {
        return apiResponse(createdDetail);
      }
      return undefined;
    });

    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    await user.click(screen.getByRole('button', { name: '新建数据源' }));

    expect(screen.queryByLabelText('连接配置 JSON')).not.toBeInTheDocument();
    const createDialog = screen.getByRole('dialog', { name: '新建数据源' });
    expect(within(createDialog).queryByLabelText('执行引擎')).not.toBeInTheDocument();
    await user.type(within(createDialog).getByLabelText('名称'), 'DRP Warehouse');
    await user.type(within(createDialog).getByLabelText('编码'), 'drp_dw');
    await user.type(within(createDialog).getByLabelText('主机'), 'postgres.internal');
    await user.clear(within(createDialog).getByLabelText('数据库名'));
    await user.type(within(createDialog).getByLabelText('数据库名'), 'warehouse');
    await user.type(within(createDialog).getByLabelText('Schema'), 'public');
    await user.type(within(createDialog).getByLabelText('用户名'), 'sync_user');
    await user.type(within(createDialog).getByLabelText('密码'), 'sync_secret');
    await user.selectOptions(within(createDialog).getByLabelText('SSL 模式'), 'require');
    await user.click(within(createDialog).getByRole('button', { name: '测试连接' }));
    expect(await within(createDialog).findByRole('status')).toHaveTextContent('连接测试成功：Connection test succeeded');
    await user.click(within(createDialog).getByRole('button', { name: '保存数据源' }));

    await waitFor(() => {
      expect(calls.some((call) => methodOf(call) === 'POST'
        && call.url.endsWith('/projects/p1/data-sources'))).toBe(true);
    });

    const createCall = calls.find((call) => methodOf(call) === 'POST'
      && call.url.endsWith('/projects/p1/data-sources'));
    expect(createCall).toBeDefined();
    const body = JSON.parse(String(createCall?.init?.body));
    expect(body).toMatchObject({
      name: 'DRP Warehouse',
      code: 'drp_dw',
      type: 'POSTGRES'
    });
    expect(body).not.toHaveProperty('engine');
    expect(JSON.parse(body.configJson)).toEqual({
      host: 'postgres.internal',
      port: 5432,
      database: 'warehouse',
      schema: 'public',
      username: 'sync_user',
      password: 'sync_secret',
      sslMode: 'require'
    });
    const testCall = calls.find((call) => methodOf(call) === 'POST'
      && call.url.endsWith('/projects/p1/data-sources/test-connection'));
    expect(JSON.parse(String(testCall?.init?.body))).not.toHaveProperty('engine');
    expect(JSON.parse(JSON.parse(String(testCall?.init?.body)).configJson)).toMatchObject({
      host: 'postgres.internal',
      database: 'warehouse',
      username: 'sync_user'
    });

    expect(await screen.findByRole('heading', { name: 'DRP Warehouse', level: 3 })).toBeInTheDocument();
  });

  it('首次使用（没有任何数据源）时只渲染一张引导卡，不铺主从骨架', async () => {
    const calls = stubFetch((call) => {
      if (methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources')) return apiResponse([]);
      return undefined;
    });

    const user = userEvent.setup();
    renderWithProviders(<DataSourcesPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('还没有接入数据源')).toBeInTheDocument();
    // 零状态不再渲染左列表与右侧“选择数据源”占位，避免两个空壳
    expect(screen.queryByRole('list', { name: '数据源列表' })).not.toBeInTheDocument();
    expect(screen.queryByText('选择一个数据源查看详情')).not.toBeInTheDocument();
    // 主操作只出现一次（在引导卡里），不会与页头按钮重复
    const createButtons = screen.getAllByRole('button', { name: '新建数据源' });
    expect(createButtons).toHaveLength(1);

    await user.click(createButtons[0]);
    expect(screen.getByRole('dialog', { name: '新建数据源' })).toBeInTheDocument();
    expect(calls.some((call) => methodOf(call) === 'GET' && call.url.endsWith('/projects/p1/data-sources'))).toBe(true);
  });

  it('在新建弹窗中通过连接器类型卡片切换数据源引擎并同步默认端口', async () => {
    stubFetch();
    const user = userEvent.setup();
    await renderPage();
    await waitForSelectedDetail();

    await user.click(screen.getByRole('button', { name: '新建数据源' }));
    const createDialog = screen.getByRole('dialog', { name: '新建数据源' });
    const typeGroup = within(createDialog).getByRole('radiogroup', { name: '选择数据源连接器类型' });
    expect(within(typeGroup).getByRole('radio', { name: /PostgreSQL/ })).toHaveAttribute('aria-checked', 'true');
    expect(within(createDialog).getByLabelText('端口')).toHaveValue(5432);

    await user.click(within(typeGroup).getByRole('radio', { name: /MySQL/ }));
    expect(within(typeGroup).getByRole('radio', { name: /MySQL/ })).toHaveAttribute('aria-checked', 'true');
    expect(within(createDialog).getByLabelText('端口')).toHaveValue(3306);
  });
});
