import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, configure, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QuiverPage } from './QuiverPage';
import { adminPermissions, apiResponse, renderWithProviders } from '../../test/testUtils';

// 全量并发跑套件时机器会被 oversubscribe,默认 1s 的异步等待会误报超时
configure({ asyncUtilTimeout: 5000 });

vi.mock('@xyflow/react', () => ({
  Background: () => null,
  Handle: () => null,
  Controls: () => null,
  ReactFlow: () => null,
  ReactFlowProvider: ({ children }: { children?: React.ReactNode }) => <>{children}</>,
  useReactFlow: () => ({ zoomIn: vi.fn(), zoomOut: vi.fn(), fitView: vi.fn() }),
  useNodesInitialized: () => true,
  useViewport: () => ({ x: 0, y: 0, zoom: 1 }),
  useStore: () => undefined,
  BaseEdge: () => null,
  EdgeLabelRenderer: ({ children }: { children?: React.ReactNode }) => <>{children}</>,
  Position: { Top: 'top', Bottom: 'bottom', Left: 'left', Right: 'right' },
  MarkerType: { ArrowClosed: 'arrowclosed' }
}));

const aggregateKpi = { buckets: [{ key: '', values: { COUNT: 3, SUM_amount: 350 } }], objectCount: 3, truncated: false, skippedValues: {} };
const aggregateTrend = {
  buckets: [
    { key: '2026-09-01', values: { COUNT: 1 } },
    { key: '2026-09-02', values: { COUNT: 2 } }
  ],
  objectCount: 3, truncated: false, skippedValues: {}
};
const aggregateBreakdown = {
  buckets: [
    { key: 'ACTIVE', values: { COUNT: 2 } },
    { key: 'CLOSED', values: { COUNT: 1 } }
  ],
  objectCount: 3, truncated: false, skippedValues: {}
};

/** 后端对非法聚合请求的真实拒绝形状(400 + 错误码)。 */
const aggregateRejection = (errorCode: string, message: string) => new Response(
  JSON.stringify({ success: false, errorCode, message, timestamp: '2026-09-15T00:00:00' }),
  { status: 400, headers: { 'Content-Type': 'application/json' } }
);

/**
 * customer-type 的属性夹具。拆分卡的维度只能取自对象类型声明的属性,
 * 所以凡是钻取「status」桶的用例都必须在 properties 路由里声明它(否则卡片会渲染显式空态)。
 */
const customerProperties = [
  { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 },
  { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 2 }
];

describe('QuiverPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('runs analysis with parameters, renders cards, and drills into buckets', async () => {
    const requests: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      requests.push(`${init?.method ?? 'GET'} ${url}`);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        return apiResponse([
          { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 },
          { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 2 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p1/ontology-mappings')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p1/datasets')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        return apiResponse({
          items: [{
            id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
            properties: { status: 'ACTIVE', amount: 100 }, objectVersion: 1,
            ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
          }],
          page: 0, size: 50, totalElements: 1, totalPages: 1
        });
      }
      if (url.endsWith('/object-types/customer-type/objects/Qy0wMDE')) {
        return apiResponse({
          id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
          properties: { status: 'ACTIVE', amount: 100 }, objectVersion: 1,
          ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    // 对象类型列表是异步加载的
    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    // KPI renders from aggregate response
    const kpiGrid = await screen.findByLabelText('KPI 指标卡');
    await waitFor(() => expect(within(kpiGrid).getAllByText('3').length).toBeGreaterThanOrEqual(1));
    expect(within(kpiGrid).getByText('对象数量')).toBeInTheDocument();
    // trend + breakdown cards render
    expect(screen.getByRole('img', { name: '时间序列趋势' })).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: '钻取 ACTIVE' })).toBeInTheDocument();
    // SOURCE_MATRIX 卡仍渲染映射派生结果(它不产生聚合请求)
    expect(await screen.findByText('当前对象类型还没有可追溯的数据源映射。')).toBeInTheDocument();

    // click a breakdown bucket → drill panel shows objects
    await user.click(screen.getByRole('button', { name: '钻取 ACTIVE' }));
    await waitFor(() => expect(requests.some((entry) => entry.includes('POST') && entry.includes('/object-query/search'))).toBe(true));
    expect(await screen.findByText('C-001')).toBeInTheDocument();

    // drill row opens Object 360° modal
    await user.click(screen.getByRole('button', { name: 'C-001' }));
    await waitFor(() => expect(requests.some((entry) => entry.endsWith('/objects/Qy0wMDE'))).toBe(true));
  });
  it('drills a trend bucket with a two-sided date window', async () => {
    const searches: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        searches.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    // 趋势图元钻取:桶 key 与 DATE_BUCKET groupBy 一起传入,谓词覆盖 [桶起点, 下一桶起点)
    await user.click(await screen.findByRole('button', { name: '钻取 2026-09-01' }));

    await waitFor(() => expect(searches).toHaveLength(1));
    // 时间窗口谓词在前(见 "drills inside the handed-off context…"),随后是桶区间
    expect(searches[0].where).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/) },
        {
          kind: 'GROUP',
          operator: 'AND',
          children: [
            { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: '2026-09-01' },
            { kind: 'PREDICATE', operator: 'LT', property: 'updatedAt', value: '2026-09-02' }
          ]
        }
      ]
    });
  });

  it('drills the parameterised universe from a KPI card', async () => {
    const searches: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        searches.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    // KPI 卡没有 groupBy:它只有一个桶,点击后钻取的应是参数化的整个对象全集
    const kpiGrid = await screen.findByLabelText('KPI 指标卡');
    await user.click(within(kpiGrid).getByRole('button', { name: '钻取 对象数量' }));

    await waitFor(() => expect(searches).toHaveLength(1));
    // 没有桶谓词,只有已应用参数的时间窗口下界
    expect(searches[0].where).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/) }
      ]
    });
  });

  it('adds, reorders and removes cards from the sidebar', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });
    // 「当前卡片」展示卡片库里的中文名,而不是 KPI/TREND 这类原始枚举
    const cardTypes = () => Array.from(sidebar.querySelectorAll('.quiver-current-card > span')).map((row) => row.textContent);

    expect(cardTypes()).toEqual(['KPI 指标', '时间序列趋势', '维度拆分', '多数据源矩阵']);

    await user.click(within(sidebar).getByRole('button', { name: /维度拆分/ }));
    expect(cardTypes()).toEqual(['KPI 指标', '时间序列趋势', '维度拆分', '多数据源矩阵', '维度拆分']);

    await user.click(within(sidebar).getByRole('button', { name: '下移 kpi-1' }));
    expect(cardTypes()).toEqual(['时间序列趋势', 'KPI 指标', '维度拆分', '多数据源矩阵', '维度拆分']);

    await user.click(within(sidebar).getByRole('button', { name: '移除 kpi-1' }));
    expect(cardTypes()).toEqual(['时间序列趋势', '维度拆分', '多数据源矩阵', '维度拆分']);
  });

  it('sends the selected time window with the aggregate request', async () => {
    const aggregates: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        aggregates.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    await waitFor(() => expect(aggregates.length).toBeGreaterThan(0));
    expect(aggregates.at(-1)?.timeWindow).toEqual({ property: 'updatedAt', interval: 'DAY', range: '30d' });

    // 切换时间窗口后重跑,请求体里的时间窗口必须随之变化(执行器按它过滤候选集)
    aggregates.length = 0;
    await user.selectOptions(screen.getByLabelText('时间窗口'), '7d');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    await waitFor(() => expect(aggregates.length).toBeGreaterThan(0));
    expect(aggregates.at(-1)?.timeWindow).toEqual({ property: 'updatedAt', interval: 'DAY', range: '7d' });
  });

  it('keeps card ids unique when cards are removed and added again', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });
    const cardIds = () => Array.from(sidebar.querySelectorAll('button[aria-label^="移除 "]'))
      .map((button) => (button.getAttribute('aria-label') ?? '').replace('移除 ', ''));

    expect(cardIds()).toEqual(['kpi-1', 'trend-1', 'breakdown-1', 'matrix-1']);

    // 审查给出的确定性反例:数组缩短后再新增,不得复活已删除的 id
    for (const removed of ['trend-1', 'breakdown-1', 'matrix-1']) {
      await user.click(within(sidebar).getByRole('button', { name: `移除 ${removed}` }));
    }
    expect(cardIds()).toEqual(['kpi-1']);

    await user.click(within(sidebar).getByRole('button', { name: /KPI 指标/ }));
    expect(cardIds()).toHaveLength(2);
    const firstAdded = cardIds()[1];

    await user.click(within(sidebar).getByRole('button', { name: '移除 kpi-1' }));
    expect(cardIds()).toEqual([firstAdded]);

    await user.click(within(sidebar).getByRole('button', { name: /KPI 指标/ }));
    expect(cardIds()).toHaveLength(2);
    expect(new Set(cardIds()).size).toBe(2);
    expect(cardIds()[1]).not.toBe(firstAdded);
  });

  it('drills the (missing) breakdown bucket as property absent', async () => {
    const searches: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') {
          return apiResponse({
            buckets: [{ key: 'ACTIVE', values: { COUNT: 2 } }, { key: '(missing)', values: { COUNT: 1 } }],
            objectCount: 3, truncated: false, skippedValues: {}
          });
        }
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        searches.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 (missing)' }));

    await waitFor(() => expect(searches).toHaveLength(1));
    expect(searches[0].where).toEqual({
      kind: 'GROUP',
      operator: 'AND',
      children: [
        { kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt', value: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/) },
        {
          kind: 'GROUP',
          operator: 'NOT',
          children: [{ kind: 'PREDICATE', operator: 'EXISTS', property: 'status' }]
        }
      ]
    });
  });

  it('labels the action panel with the objects it will actually execute on', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.endsWith('/projects/p1/object-query/search')) {
        // 钻取结果有 400 个对象、每页 50 条,动作面板只能作用于当前页
        return apiResponse({
          items: [{
            id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
            properties: { status: 'ACTIVE', amount: 100 }, objectVersion: 1,
            ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
          }],
          page: 0, size: 50, totalElements: 400, totalPages: 8
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));
    await user.click(screen.getByRole('tab', { name: '动作' }));

    // 按钮上的数字必须是真正传给 ExecuteActionModal 的对象数(当前页 1 个),不能是 400
    const execute = await screen.findByRole('button', { name: /对当前页 1 个对象执行动作/ });
    expect(execute).not.toHaveTextContent('400');
    expect(screen.getByText(/钻取结果共 400 个对象/)).toBeInTheDocument();

    await user.click(execute);
    expect(await screen.findByText(/执行范围：钻取结果当前页 1 个对象/)).toBeInTheDocument();
  });

  it('clears the save name after updating a dashboard', async () => {
    const saved = {
      id: 'd1', projectId: 'p1', name: '客户看板', objectTypeId: 'customer-type',
      params: { objectTypeId: 'customer-type', filters: [], timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' } },
      cards: [{ id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] }],
      ownerId: 'u1', visibility: 'PRIVATE', version: 3,
      createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00'
    };
    const puts: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([saved]);
      if (url.endsWith('/projects/p1/quiver-dashboards/d1')) {
        puts.push(String(init?.method));
        return apiResponse(saved);
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) return apiResponse(aggregateKpi);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });

    // 打开已有看板后再保存会走更新分支
    await user.click(await within(sidebar).findByRole('button', { name: '客户看板' }));
    await user.click(within(sidebar).getByRole('button', { name: /保存当前看板/ }));
    await user.type(await screen.findByLabelText('看板名称'), '客户看板 v2');
    await user.click(screen.getByRole('button', { name: '保存' }));

    await waitFor(() => expect(puts).toContain('PUT'));
    // 重新打开保存弹窗:名称必须已清空,不能残留上一次的名字
    await user.click(within(sidebar).getByRole('button', { name: /保存当前看板/ }));
    expect(await screen.findByLabelText('看板名称')).toHaveValue('');
  });

  it('flags a background drill refresh while the already-fetched rows stay visible', async () => {
    let releaseRefresh: (() => void) | undefined;
    let searchCalls = 0;
    const searchPayload = {
      items: [{
        id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
        properties: { status: 'ACTIVE', amount: 100 }, objectVersion: 1,
        ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
      }],
      page: 0, size: 50, totalElements: 1, totalPages: 1
    };
    vi.stubGlobal('fetch', vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return Promise.resolve(apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]));
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return Promise.resolve(apiResponse([]));
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return Promise.resolve(apiResponse(customerProperties));
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return Promise.resolve(apiResponse([]));
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return Promise.resolve(apiResponse(aggregateBreakdown));
        if (body.groupBy?.type === 'DATE_BUCKET') return Promise.resolve(apiResponse(aggregateTrend));
        return Promise.resolve(apiResponse(aggregateKpi));
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        searchCalls += 1;
        if (searchCalls === 1) return Promise.resolve(apiResponse(searchPayload));
        // 同一个 queryKey 的后台刷新:数据还在,所以 isLoading 为 false,只有 isFetching 能提示刷新中
        return new Promise<Response>((resolve) => {
          releaseRefresh = () => resolve(apiResponse(searchPayload));
        });
      }
      return Promise.resolve(apiResponse([]));
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));
    expect(await screen.findByText('C-001')).toBeInTheDocument();

    // TanStack Query 的 focusManager 监听 visibilitychange:回到可见即触发过期查询的后台刷新
    await act(async () => {
      window.dispatchEvent(new Event('visibilitychange'));
    });

    expect(await screen.findByText('正在加载明细…')).toBeInTheDocument();
    expect(screen.getByText('C-001')).toBeInTheDocument();

    releaseRefresh?.();
    await waitFor(() => expect(screen.queryByText('正在加载明细…')).not.toBeInTheDocument());
  });

  it('drills a breakdown card whose dimension is not the default status', async () => {
    const searches: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        // level 排在前面:新增的维度拆分卡用 level 而不是默认的 status,才能发现写死的 property
        return apiResponse([
          { id: 'prop-level', projectId: 'p1', objectTypeId: 'customer-type', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 1 },
          { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 2 }
        ]);
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') {
          return apiResponse(body.groupBy.property === 'level'
            ? { buckets: [{ key: 'GOLD', values: { COUNT: 2 } }], objectCount: 2, truncated: false, skippedValues: {} }
            : aggregateBreakdown);
        }
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        searches.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    // 新增一张维度拆分卡,它的维度取自第一个 string 属性(level)
    await user.click(await within(sidebar).findByRole('button', { name: /维度拆分/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 GOLD' }));

    // 断言完整请求体(除时间窗口下界):写死 { property: 'status' } 的实现在这里必然失败
    await waitFor(() => expect(searches).toHaveLength(1));
    const children = (searches[0].where as { children: Array<Record<string, unknown>> }).children;
    expect(children[0]).toEqual({
      kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt',
      value: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/)
    });
    expect(children.slice(1)).toEqual([{ kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'GOLD' }]);
    const { where: _where, ...rest } = searches[0];
    expect(rest).toEqual({
      objectTypeId: 'customer-type',
      sort: [{ field: 'primaryKey', direction: 'ASC' }],
      page: 0,
      size: 50
    });
  });

  it('saves, opens and deletes a dashboard', async () => {
    const saved = {
      id: 'd1', projectId: 'p1', name: '客户看板', objectTypeId: 'customer-type',
      params: { objectTypeId: 'customer-type', filters: [], timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' } },
      cards: [
        { id: 'kpi-1', type: 'KPI', position: 0, metrics: [{ agg: 'COUNT' }] },
        { id: 'breakdown-1', type: 'BREAKDOWN', position: 1, dimension: 'status', metric: { agg: 'COUNT' } }
      ],
      ownerId: 'u1', visibility: 'PRIVATE', version: 1,
      createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00'
    };
    let created = false;
    const posts: Array<Record<string, unknown>> = [];
    const deletes: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.endsWith('/projects/p1/quiver-dashboards')) {
        if (method === 'POST') {
          posts.push(JSON.parse(String(init?.body ?? '{}')));
          created = true;
          return apiResponse(saved);
        }
        return apiResponse(created ? [saved] : []);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards/d1')) {
        deletes.push(method);
        return apiResponse(saved);
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) return apiResponse(aggregateKpi);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });
    const cardTypes = () => Array.from(sidebar.querySelectorAll('.quiver-current-card > span')).map((row) => row.textContent);

    // 保存(新建):请求体带上参数与卡片
    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(within(sidebar).getByRole('button', { name: /保存当前看板/ }));
    await user.type(await screen.findByLabelText('看板名称'), '客户看板');
    await user.click(screen.getByRole('button', { name: '保存' }));

    await waitFor(() => expect(posts).toHaveLength(1));
    expect(posts[0]).toMatchObject({
      name: '客户看板',
      objectTypeId: 'customer-type',
      visibility: 'PRIVATE',
      params: { objectTypeId: 'customer-type', timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' } }
    });
    expect((posts[0].cards as unknown[]).length).toBe(4);

    // 打开:点看板模板卡后采用看板自己的参数与卡片
    await user.click(await within(sidebar).findByRole('button', { name: '客户看板' }));
    await waitFor(() => expect(cardTypes()).toEqual(['KPI 指标', '维度拆分']));

    // 删除:确认弹窗 → DELETE → 卡片回到默认
    await user.click(within(sidebar).getByRole('button', { name: '删除 客户看板' }));
    await user.click(await screen.findByRole('button', { name: '确认删除' }));

    await waitFor(() => expect(deletes).toContain('DELETE'));
    await waitFor(() => expect(cardTypes()).toEqual(['KPI 指标', '时间序列趋势', '维度拆分', '多数据源矩阵']));
  });

  it('runs an action on the drilled objects from the action tab', async () => {
    const executions: Array<Record<string, unknown>> = [];
    const searchPayload = {
      items: [
        {
          id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
          properties: { status: 'ACTIVE' }, objectVersion: 1,
          ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
        },
        {
          id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'C-002', objectKey: 'Qy0wMDI',
          properties: { status: 'ACTIVE' }, objectVersion: 1,
          ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
        }
      ],
      page: 0, size: 50, totalElements: 2, totalPages: 1
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) return apiResponse(searchPayload);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.split('?')[0].endsWith('/projects/p1/action-types')) {
        return apiResponse({
          items: [{
            id: 'action-1', code: 'MARK_ACTIVE', name: '标记活跃', targetObjectTypeId: 'customer-type',
            status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
          }],
          page: 0, size: 20, totalElements: 1, totalPages: 1
        });
      }
      if (url.endsWith('/projects/p1/action-types/action-1/execute')) {
        executions.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse({
          id: 'run-1', actionTypeId: 'action-1', requestId: 'req-1', status: 'SUCCEEDED', targetSource: 'OBJECT_IDS',
          targetCount: 2, succeeded: 2, failed: 0, reverted: false, objectResults: []
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));
    await screen.findByText('C-001');

    await user.click(screen.getByRole('tab', { name: '动作' }));
    await user.click(await screen.findByRole('button', { name: /对当前页 2 个对象执行动作/ }));

    // 动作弹窗拿到的是当前钻取页的对象集合
    await user.selectOptions(await screen.findByLabelText('动作类型'), 'action-1');
    await user.click(screen.getByRole('button', { name: '执行动作' }));

    await waitFor(() => expect(executions).toHaveLength(1));
    expect(executions[0].objectIds).toEqual(['object-1', 'object-2']);
    expect(await screen.findByText(/成功/)).toBeInTheDocument();
  });

  it('hides Apply-DENY actions from the drill→execute modal via the me profile', async () => {
    // WHONTO-38:Quiver 的钻取→执行入口必须消费 me 简档,被拒动作不进选项(后端仍 403 兜底)
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/data-permissions/me')) {
        return apiResponse({
          unrestricted: false, objectTypeDenyIds: [], propertyViewDenyCodes: [],
          propertyEditDenyIds: [], actionApplyDenyIds: ['action-1'],
          clearanceMarkingIds: [], allMarkingIds: []
        });
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        return apiResponse({
          items: [{
            id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
            properties: { status: 'ACTIVE' }, objectVersion: 1,
            ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
          }],
          page: 0, size: 50, totalElements: 1, totalPages: 1
        });
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.split('?')[0].endsWith('/projects/p1/action-types')) {
        return apiResponse({
          items: [
            {
              id: 'action-1', code: 'freeze_customer', name: '冻结客户', targetObjectTypeId: 'customer-type',
              status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
            },
            {
              id: 'action-2', code: 'revive_customer', name: '激活客户', targetObjectTypeId: 'customer-type',
              status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
            }
          ],
          page: 0, size: 20, totalElements: 2, totalPages: 1
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));
    await screen.findByText('C-001');

    await user.click(screen.getByRole('tab', { name: '动作' }));
    await user.click(await screen.findByRole('button', { name: /对当前页 1 个对象执行动作/ }));

    const select = await screen.findByLabelText('动作类型') as HTMLSelectElement;
    const optionValues = Array.from(select.options).map((option) => option.value);
    expect(optionValues).not.toContain('action-1');
    expect(optionValues).toContain('action-2');
  });

  it('pages the drill result and requests the next page', async () => {
    const searches: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.endsWith('/projects/p1/object-query/search')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        searches.push(body);
        const page = Number(body.page ?? 0);
        return apiResponse({
          items: [{
            id: `object-${page + 1}`, objectTypeId: 'customer-type', primaryKey: page === 0 ? 'C-001' : 'C-002', objectKey: 'Qy0wMDE',
            properties: { status: 'ACTIVE' }, objectVersion: 1,
            ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
          }],
          page, size: 50, totalElements: 2, totalPages: 2
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));
    expect(await screen.findByText('C-001')).toBeInTheDocument();
    expect(screen.getByText('1 / 2')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '下一页' }));

    await waitFor(() => expect(searches).toHaveLength(2));
    expect(searches[1]).toMatchObject({ page: 1, size: 50 });
    expect(await screen.findByText('C-002')).toBeInTheDocument();
    expect(screen.getByText('2 / 2')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '上一页' }));
    await waitFor(() => expect(searches).toHaveLength(3));
    expect(searches[2]).toMatchObject({ page: 0 });
    expect(await screen.findByText('C-001')).toBeInTheDocument();
  });

  it('loads a handoff context from the URL and shows the banner', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.includes('/projects/p1/analysis-contexts/ctx-1')) {
        return apiResponse({
          id: 'ctx-1', projectId: 'p1', sourceType: 'QUERY',
          query: { objectTypeId: 'customer-type', where: { kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' }, sort: [], page: 0, size: 50 },
          objectTypeId: 'customer-type',
          summary: { hitCount: 2, description: '查询上下文' },
          createdAt: '2026-09-15T00:00:00'
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />, { initialEntries: ['/quiver?contextId=ctx-1'] });

    expect(await screen.findByText('已载入分析上下文')).toBeInTheDocument();
    const banner = document.querySelector('.quiver-handoff-banner');
    expect(banner).not.toBeNull();
    expect(within(banner as HTMLElement).getByText(/2 个对象/)).toBeInTheDocument();
    const sidebar = screen.getByRole('complementary', { name: '分析上下文导航' });
    expect(within(sidebar).getByText('来自对象探索器')).toBeInTheDocument();
    expect(within(sidebar).getByText(/2 个对象已进入分析上下文/)).toBeInTheDocument();
  });

  it('adopts the handoff context as the default analysis parameters', async () => {
    const aggregates: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.includes('/projects/p1/analysis-contexts/ctx-1')) {
        return apiResponse({
          id: 'ctx-1', projectId: 'p1', sourceType: 'QUERY',
          query: { objectTypeId: 'customer-type', where: { kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' }, sort: [], page: 0, size: 50 },
          objectTypeId: 'customer-type',
          summary: { hitCount: 2, description: '查询上下文' },
          createdAt: '2026-09-15T00:00:00'
        });
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        aggregates.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />, { initialEntries: ['/quiver?contextId=ctx-1'] });
    const user = userEvent.setup();

    // 对象类型不再为空:上下文的对象类型成为默认参数
    await waitFor(() => expect(screen.getByLabelText('对象类型')).toHaveValue('customer-type'));
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    await waitFor(() => expect(aggregates.length).toBeGreaterThan(0));
    expect(aggregates[0].objectTypeId).toBe('customer-type');
    // where 是 handoff 查询条件与参数的 AND 合并(base.where 为 Query DSL 表达式)
    expect((aggregates[0].where as { where: unknown }).where).toMatchObject({
      kind: 'GROUP',
      operator: 'AND',
      children: [{ kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' }]
    });
  });

  it('replays a dynamic object set handoff from the set itself', async () => {
    const aggregates: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      // V49 约束:OBJECT_SET 上下文的 query 必须为空,只有 objectSetId 可用于回读
      if (url.includes('/projects/p1/analysis-contexts/ctx-set')) {
        return apiResponse({
          id: 'ctx-set', projectId: 'p1', sourceType: 'OBJECT_SET',
          objectSetId: 'set-7', objectSetName: '高风险客户', query: null,
          objectTypeId: 'customer-type',
          summary: { hitCount: 2, description: '对象集「高风险客户」' },
          createdAt: '2026-09-15T00:00:00'
        });
      }
      if (url.endsWith('/projects/p1/object-sets/set-7')) {
        return apiResponse({
          id: 'set-7', projectId: 'p1', objectTypeId: 'customer-type', name: '高风险客户',
          mode: 'DYNAMIC', visibility: 'PROJECT', ownerId: 'u1', memberCount: 2,
          query: {
            objectTypeId: 'customer-type',
            where: { kind: 'PREDICATE', operator: 'GTE', property: 'riskScore', value: 0.6 },
            sort: [], page: 0, size: 50
          },
          createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
        });
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        aggregates.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />, { initialEntries: ['/quiver?contextId=ctx-set'] });
    const user = userEvent.setup();

    await waitFor(() => expect(screen.getByLabelText('对象类型')).toHaveValue('customer-type'));
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    // 动态集保存的 DSL 必须进入聚合条件,否则 handoff 只对齐了对象类型、过滤器丢失
    await waitFor(() => expect(aggregates.length).toBeGreaterThan(0));
    expect((aggregates[0].where as { where: unknown }).where).toMatchObject({
      kind: 'GROUP',
      operator: 'AND',
      children: [{ kind: 'PREDICATE', operator: 'GTE', property: 'riskScore', value: 0.6 }]
    });
    // 动态集确实被回放了,不该出现「无法作为分析范围」的提示
    expect(screen.queryByText(/静态对象集无法直接作为分析范围/)).not.toBeInTheDocument();
  });

  it('drills inside the handed-off context and the applied time window', async () => {
    const searches: Array<Record<string, any>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.includes('/projects/p1/analysis-contexts/ctx-1')) {
        return apiResponse({
          id: 'ctx-1', projectId: 'p1', sourceType: 'QUERY',
          query: { objectTypeId: 'customer-type', where: { kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' }, sort: [], page: 0, size: 50 },
          objectTypeId: 'customer-type',
          summary: { hitCount: 2, description: '查询上下文' },
          createdAt: '2026-09-15T00:00:00'
        });
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse(customerProperties);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      if (url.endsWith('/projects/p1/object-query/search')) {
        searches.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />, { initialEntries: ['/quiver?contextId=ctx-1'] });
    const user = userEvent.setup();
    const windowValue = (search: Record<string, any>): string => {
      const predicate = (search.where.children as Array<Record<string, any>>)
        .find((child) => child.kind === 'PREDICATE' && child.property === 'updatedAt');
      return String(predicate?.value ?? '');
    };

    await waitFor(() => expect(screen.getByLabelText('对象类型')).toHaveValue('customer-type'));
    await user.selectOptions(screen.getByLabelText('时间窗口'), '7d');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));

    await waitFor(() => expect(searches).toHaveLength(1));
    // 图表被 handoff 条件收窄,钻取必须带上同一条谓词,并且落在同一个时间窗口里
    expect(searches[0].where.children[0]).toEqual({ kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' });
    expect(searches[0].where.children[1]).toEqual({
      kind: 'PREDICATE', operator: 'GTE', property: 'updatedAt',
      value: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/)
    });

    // 换成 30d 重跑:钻取窗口下界必须跟着退 23 天,说明它确实来自已应用的参数
    await user.selectOptions(screen.getByLabelText('时间窗口'), '30d');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await user.click(await screen.findByRole('button', { name: '钻取 ACTIVE' }));

    await waitFor(() => expect(searches).toHaveLength(2));
    const days = (new Date(windowValue(searches[0])).getTime() - new Date(windowValue(searches[1])).getTime()) / 86_400_000;
    expect(days).toBeGreaterThan(22.9);
    expect(days).toBeLessThan(23.1);

    // 动作面板说明它作用的是与图表同口径的钻取结果
    await user.click(screen.getByRole('tab', { name: '动作' }));
    expect(await screen.findByText(/与图表同参数/)).toBeInTheDocument();
  });

  it('denies access without ANALYTICS_READ or OBJECT_EXPLORE', () => {
    renderWithProviders(<QuiverPage projectId="p1" permissions={[]} />);
    expect(screen.getByText('当前角色无权访问分析看板')).toBeInTheDocument();
  });

  it('derives the breakdown dimension from the object type instead of assuming status', async () => {
    const aggregates: Array<Record<string, any>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        // 该对象类型没有 status 属性:写死 status 的维度请求会被后端 400 拒绝
        return apiResponse([
          { id: 'prop-level', projectId: 'p1', objectTypeId: 'customer-type', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 1 },
          { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 2 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        aggregates.push(body);
        if (body.groupBy?.type === 'PROPERTY') {
          if (body.groupBy.property !== 'level') {
            return aggregateRejection('ANALYSIS_GROUP_PROPERTY_INVALID', 'Group-by property must be a declared string, enum, or boolean property');
          }
          return apiResponse({ buckets: [{ key: 'GOLD', values: { COUNT: 2 } }], objectCount: 2, truncated: false, skippedValues: {} });
        }
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    // 维度取自对象类型声明的第一个 string 属性,而不是默认的 status
    expect(await screen.findByRole('button', { name: '钻取 GOLD' })).toBeInTheDocument();
    expect(aggregates.filter((body) => body.groupBy?.type === 'PROPERTY').map((body) => body.groupBy.property)).toEqual(['level']);
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('renders an explicit state instead of an aggregate request when the type has no dimension', async () => {
    const aggregates: Array<Record<string, any>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        // 只有数值属性:没有任何可拆分的维度
        return apiResponse([
          { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 1 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        aggregates.push(body);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    // 推导不出维度:渲染显式空态,不下发注定被拒的聚合请求
    expect(await screen.findByText('该对象类型没有可拆分的维度属性')).toBeInTheDocument();
    expect(aggregates.some((body) => body.groupBy?.type === 'PROPERTY')).toBe(false);
    // 其余卡片照常聚合(KPI 与系统时间戳趋势不依赖维度属性)
    expect(aggregates.length).toBeGreaterThan(0);
    expect(await screen.findByLabelText('KPI 指标卡')).toBeInTheDocument();
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('re-derives the card properties when the object type changes', async () => {
    const propertyRequests: Array<{ objectTypeId: string; property: string }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' },
          { id: 'order-type', projectId: 'p1', code: 'order', name: '订单', primaryKeyProperty: 'order_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        return apiResponse([
          { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/order-type/properties')) {
        return apiResponse([
          { id: 'prop-level', projectId: 'p1', objectTypeId: 'order-type', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 1 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'PROPERTY') {
          propertyRequests.push({ objectTypeId: body.objectTypeId, property: body.groupBy.property });
          return apiResponse({ buckets: [{ key: 'B1', values: { COUNT: 1 } }], objectCount: 1, truncated: false, skippedValues: {} });
        }
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));
    await waitFor(() => expect(propertyRequests.map((entry) => entry.property)).toEqual(['status']));

    // 切换对象类型后重跑:卡片维度必须跟着新类型走,不能留着上一个类型的 status
    await user.selectOptions(screen.getByLabelText('对象类型'), 'order-type');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    await waitFor(() => expect(propertyRequests).toHaveLength(2));
    expect(propertyRequests.filter((entry) => entry.objectTypeId === 'order-type')).toEqual([
      { objectTypeId: 'order-type', property: 'level' }
    ]);
  });

  it('re-derives a trend date property the object type no longer declares', async () => {
    const dateProperties: string[] = [];
    const saved = {
      id: 'd-trend', projectId: 'p1', name: '趋势看板', objectTypeId: 'customer-type',
      params: { objectTypeId: 'customer-type', filters: [], timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' } },
      cards: [{ id: 'trend-1', type: 'TREND', position: 0, wide: true, dateProperty: 'closed_at', interval: 'DAY', metric: { agg: 'COUNT' } }],
      ownerId: 'u1', visibility: 'PRIVATE', version: 1,
      createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00'
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        // 看板里配置的 closed_at 已不在对象类型上,声明的时间属性只有 opened_at
        return apiResponse([
          { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 1 },
          { id: 'prop-opened', projectId: 'p1', objectTypeId: 'customer-type', code: 'opened_at', name: '开通时间', dataType: 'datetime', required: false, sortOrder: 2 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([saved]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'DATE_BUCKET') {
          dateProperties.push(body.groupBy.property);
          return apiResponse(aggregateTrend);
        }
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });

    // 打开已保存的看板:卡片自带的日期属性已经失效,必须重新指向对象类型声明的时间属性
    await user.click(await within(sidebar).findByRole('button', { name: '趋势看板' }));

    await waitFor(() => expect(dateProperties).toEqual(['opened_at']));
    expect(dateProperties).not.toContain('closed_at');
  });

  it('renders an explicit state when a trend card has no usable date property', async () => {
    const dateProperties: string[] = [];
    const saved = {
      id: 'd-trend', projectId: 'p1', name: '趋势看板', objectTypeId: 'customer-type',
      params: { objectTypeId: 'customer-type', filters: [], timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' } },
      cards: [{ id: 'trend-1', type: 'TREND', position: 0, wide: true, dateProperty: 'closed_at', interval: 'DAY', metric: { agg: 'COUNT' } }],
      ownerId: 'u1', visibility: 'PRIVATE', version: 1,
      createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00'
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        // 该对象类型没有任何日期属性可供分桶
        return apiResponse([
          { id: 'prop-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'name', name: '名称', dataType: 'string', required: false, sortOrder: 1 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([saved]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        if (body.groupBy?.type === 'DATE_BUCKET') {
          dateProperties.push(body.groupBy.property);
          return apiResponse(aggregateTrend);
        }
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });

    await user.click(await within(sidebar).findByRole('button', { name: '趋势看板' }));

    expect(await screen.findByText('该对象类型没有可做时间分桶的日期属性')).toBeInTheDocument();
    expect(dateProperties).toEqual([]);
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('keeps cards in the save payload while the object type properties are still unknown', async () => {
    const posts: Array<Record<string, unknown>> = [];
    const saved = {
      id: 'd-unknown', projectId: 'p1', name: '客户看板', objectTypeId: 'customer-type',
      params: { objectTypeId: 'customer-type', filters: [], timeWindow: { property: 'updatedAt', interval: 'DAY', range: '30d' } },
      cards: [], ownerId: 'u1', visibility: 'PRIVATE', version: 1,
      createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00'
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        // 属性请求悬挂(网络慢或失败):推导不出结论时不能把用户的卡片配置静默丢掉
        return new Promise<Response>(() => {});
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) {
        if (method === 'POST') {
          posts.push(JSON.parse(String(init?.body ?? '{}')));
          return apiResponse(saved);
        }
        return apiResponse([]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const sidebar = await screen.findByRole('complementary', { name: '分析上下文导航' });

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    await user.click(within(sidebar).getByRole('button', { name: /保存当前看板/ }));
    await user.type(await screen.findByLabelText('看板名称'), '客户看板');
    await user.click(screen.getByRole('button', { name: '保存' }));

    // 属性未知只能让卡片“暂时不聚合”,保存载荷必须原样带上 4 张卡(否则一次保存就永久丢卡)
    await waitFor(() => expect(posts).toHaveLength(1));
    expect((posts[0].cards as unknown[]).length).toBe(4);
  });

  it('falls back to the global analysis space when the handoff context is gone, without an error toast', async () => {
    const contextRequests: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.includes('/projects/p1/analysis-contexts/ctx-gone')) {
        // 7 天过期(无清理任务)或已被创建者删除:书签链接会拿到 404
        contextRequests.push(url);
        return new Response(JSON.stringify({
          success: false, errorCode: 'ANALYSIS_CONTEXT_NOT_FOUND', message: 'Analysis context not found', timestamp: '2026-09-15T00:00:00'
        }), { status: 404, headers: { 'Content-Type': 'application/json' } });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />, { initialEntries: ['/quiver?contextId=ctx-gone'] });

    // §7:回退到全局分析空间,不报错(全局 toast 必须被抑制)
    await waitFor(() => expect(contextRequests).toHaveLength(1));
    // 让 404 真正落地并跑完 QueryClient 的通知再断言,否则“没有 toast”只是断言得太早
    await act(async () => { await new Promise((resolve) => setTimeout(resolve, 50)); });

    expect(await screen.findByText('全局分析空间')).toBeInTheDocument();
    expect(screen.getByText(/未接收对象集合上下文/)).toBeInTheDocument();
    expect(screen.queryByText('已载入分析上下文')).not.toBeInTheDocument();
    expect(document.querySelector('.toast.error')).not.toBeInTheDocument();
  });

  it('discloses that a static object set handoff cannot narrow the analysis', async () => {
    const aggregates: Array<Record<string, any>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) return apiResponse([]);
      if (url.includes('/projects/p1/analysis-contexts/ctx-static')) {
        return apiResponse({
          id: 'ctx-static', projectId: 'p1', sourceType: 'OBJECT_SET',
          objectSetId: 'set-9', objectSetName: '低风险客户', query: null,
          objectTypeId: 'customer-type',
          summary: { hitCount: 2, description: '对象集「低风险客户」' },
          createdAt: '2026-09-15T00:00:00'
        });
      }
      if (url.endsWith('/projects/p1/object-sets/set-9')) {
        // 静态集的 query 是快照时的捕获条件,不是成员集合本身:不能当作分析范围回放
        return apiResponse({
          id: 'set-9', projectId: 'p1', objectTypeId: 'customer-type', name: '低风险客户',
          mode: 'STATIC', visibility: 'PROJECT', ownerId: 'u1', memberCount: 2,
          query: {
            objectTypeId: 'customer-type',
            where: { kind: 'PREDICATE', operator: 'LTE', property: 'riskScore', value: 0.2 },
            sort: [], page: 0, size: 50
          },
          createdAt: '2026-09-15T00:00:00', updatedAt: '2026-09-15T00:00:00'
        });
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        aggregates.push(JSON.parse(String(init?.body ?? '{}')));
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />, { initialEntries: ['/quiver?contextId=ctx-static'] });
    const user = userEvent.setup();

    await waitFor(() => expect(screen.getByLabelText('对象类型')).toHaveValue('customer-type'));
    // 静默扩大分析范围是不可接受的:必须在交接横幅处明说
    expect(await screen.findByText('静态对象集无法直接作为分析范围，已按对象类型「客户」分析')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    await waitFor(() => expect(aggregates.length).toBeGreaterThan(0));
    expect(aggregates[0].objectTypeId).toBe('customer-type');
    // 静态集不能被当作谓词回放:聚合条件里不能出现捕获查询
    expect(aggregates[0].where.where).toBeUndefined();
    expect(JSON.stringify(aggregates[0].where)).not.toContain('riskScore');
  });

  it('applies attribute filters, updates card interval/dimension inline, toggles detail rail and shows DSL modal', async () => {
    const aggregates: Array<Record<string, unknown>> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        return apiResponse([
          { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 },
          { id: 'prop-level', projectId: 'p1', objectTypeId: 'customer-type', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 2 },
          { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 3 }
        ]);
      }
      if (url.endsWith('/projects/p1/quiver-dashboards') || url.endsWith('/projects/p1/ontology-mappings') || url.endsWith('/projects/p1/datasets')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p1/object-query/aggregate')) {
        const body = JSON.parse(String(init?.body ?? '{}'));
        aggregates.push(body);
        if (body.groupBy?.type === 'PROPERTY') return apiResponse(aggregateBreakdown);
        if (body.groupBy?.type === 'DATE_BUCKET') return apiResponse(aggregateTrend);
        return apiResponse(aggregateKpi);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<QuiverPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await screen.findByRole('option', { name: /客户/ });
    await user.selectOptions(screen.getByLabelText('对象类型'), 'customer-type');
    // 等待属性加载后添加过滤条件
    await user.click(await screen.findByRole('button', { name: '筛选' }));
    await user.click(screen.getByRole('button', { name: /添加条件/ }));
    await user.selectOptions(screen.getByLabelText('筛选属性 1'), 'amount');
    await user.selectOptions(screen.getByLabelText('筛选操作符 1'), 'GTE');
    await user.type(screen.getByLabelText('筛选值 1'), '100');
    await user.click(screen.getByRole('button', { name: /运行分析/ }));

    await waitFor(() => expect(aggregates.length).toBeGreaterThan(0));
    expect(aggregates.at(-1)?.where).toMatchObject({
      where: {
        kind: 'GROUP',
        operator: 'AND',
        children: [{ kind: 'PREDICATE', operator: 'GTE', property: 'amount', value: 100 }]
      }
    });

    // 卡片头部即时切换趋势粒度与拆分维度
    aggregates.length = 0;
    await user.selectOptions(screen.getByLabelText('趋势粒度 trend-1'), 'WEEK');
    await user.selectOptions(screen.getByLabelText('拆分维度 breakdown-1'), 'level');
    await waitFor(() => expect(aggregates.some((req) => (req.groupBy as { interval?: string } | undefined)?.interval === 'WEEK')).toBe(true));
    expect(aggregates.some((req) => (req.groupBy as { property?: string } | undefined)?.property === 'level')).toBe(true);

    // 折叠与展开右侧钻取栏，并打开聚合 DSL 预览弹窗
    await user.click(screen.getByRole('button', { name: '收起详情栏' }));
    expect(screen.getByRole('button', { name: '展开分析详情' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '展开详情栏' }));
    expect(screen.getByRole('tab', { name: '钻取' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /聚合 DSL/ }));
    expect(await screen.findByRole('dialog', { name: '当前聚合查询 DSL' })).toBeInTheDocument();
  });
});
