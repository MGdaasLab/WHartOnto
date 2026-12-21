import { afterEach, describe, expect, it, vi } from 'vitest';
import { useState } from 'react';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ObjectExplorerPage } from './ObjectExplorerPage';
import { adminPermissions, apiResponse, renderWithProviders } from '../test/testUtils';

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

const actionPermissions = [...adminPermissions, 'ACTION_EXECUTE' as const];

describe('ObjectExplorerPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('renders the workspace shell and saved-set navigation', async () => {
    const requests: string[] = [];
    let resolveTraversal: (() => void) | undefined;
    const traversalRequest = new Promise<void>((resolve) => { resolveTraversal = resolve; });
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      requests.push(url);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' },
          { id: 'order-type', projectId: 'p1', code: 'order', name: '订单', primaryKeyProperty: 'order_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) {
        return apiResponse([{ id: 'link-order-customer', projectId: 'p1', code: 'order_customer', name: '订单客户', sourceObjectTypeId: 'order-type', targetObjectTypeId: 'customer-type', cardinality: 'MANY_TO_ONE' }]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        return apiResponse([
          { id: 'prop-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'name', name: '客户名称', dataType: 'string', required: false, sortOrder: 1 }
        ]);
      }
      if (url.includes('/object-types/customer-type/objects?')) {
        const page = new URL(url, 'http://localhost').searchParams.get('page');
        return apiResponse({
          items: page === '1' ? [{
            id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'CUST-10087', objectKey: 'Q1VTVC0xMDA4Nw',
            properties: { customer_id: 'CUST-10087', name: '华南制造集团' }, objectVersion: 1,
            ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
          }] : [{
            id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-10086', objectKey: 'Q1VTVC0xMDA4Ng',
            properties: { customer_id: 'CUST-10086', name: '华东能源集团' }, objectVersion: 2,
            ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T01:00:00'
          }],
          page: Number(page ?? 0), size: 50, totalElements: 51, totalPages: 2
        });
      }
      if (url.includes('/object-types/customer-type/objects/Q1VTVC0xMDA4Ng/links?')) {
        return apiResponse({
          items: [{
            id: 'object-link-1', linkTypeId: 'link-order-customer', direction: 'INCOMING',
            neighbor: {
              id: 'object-order-1', objectTypeId: 'order-type', primaryKey: 'ORDER-1001', objectKey: 'T1JERVItMTAwMQ',
              properties: { order_id: 'ORDER-1001', amount: 1200 }, objectVersion: 1,
              ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
            }
          }],
          page: 0, size: 50, totalElements: 1, totalPages: 1
        });
      }
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0xMDA4Ng/lineage')) {
        return apiResponse([
          {
            propertyCode: 'name', value: '华东能源集团', mappingId: 'mapping-crm',
            sourceVersion: 'dataset-version-1', sourceRunId: 'funnel-run-1',
            sourcePriority: 25, conflictPolicy: 'PRIORITY', winner: true
          },
          {
            propertyCode: 'name', value: '华东能源', mappingId: 'mapping-erp',
            sourceVersion: 'dataset-version-2', sourceRunId: 'funnel-run-2',
            sourcePriority: 10, conflictPolicy: 'PRIORITY', winner: false
          }
        ]);
      }
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0xMDA4Ng')) {
        return apiResponse({
          id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-10086', objectKey: 'Q1VTVC0xMDA4Ng',
          properties: { customer_id: 'CUST-10086', name: '华东能源集团', risk_level: 'LOW' }, objectVersion: 2,
          ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T01:00:00'
        });
      }
      if (url.includes('/object-query/traverse')) {
        await traversalRequest;
        return apiResponse({
          nodes: [{
            depth: 2,
            object: {
              id: 'stale-customer', objectTypeId: 'customer-type', primaryKey: 'STALE-CUSTOMER', objectKey: 'U1RBTEU',
              properties: {}, objectVersion: 1, ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1',
              createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
            }
          }],
          edges: [], reachedDepth: 2, truncated: false
        });
      }
      if (url.endsWith('/object-types/order-type/objects/T1JERVItMTAwMQ')) {
        return apiResponse({
          id: 'object-order-1', objectTypeId: 'order-type', primaryKey: 'ORDER-1001', objectKey: 'T1JERVItMTAwMQ',
          properties: { order_id: 'ORDER-1001', amount: 1200 }, objectVersion: 1,
          ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    expect(screen.queryByRole('heading', { name: 'Object Explorer 对象探索器' })).not.toBeInTheDocument();
    // 未选择对象类型时隐藏左栏与右侧空探索上下文，主区域以全宽 Launcher 矩阵展示
    expect(screen.queryByRole('region', { name: '对象集导航' })).not.toBeInTheDocument();
    expect(screen.queryByRole('complementary', { name: '探索上下文' })).not.toBeInTheDocument();
    expect(screen.getByRole('region', { name: '对象探索结果' })).toHaveClass('object-set-main');
    expect(screen.getByRole('region', { name: '对象探索结果' }).parentElement).toHaveClass('object-set-shell', 'launcher-mode');
    // 支持按关键词快速筛选对象类型卡片
    const customerCard = await screen.findByRole('button', { name: /客户.*customer/ });
    expect(customerCard).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /订单.*order/ })).toBeInTheDocument();
    await user.type(screen.getByLabelText('筛选对象类型'), 'customer');
    expect(screen.queryByRole('button', { name: /订单.*order/ })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '清空对象类型筛选' }));
    expect(screen.getByRole('button', { name: /订单.*order/ })).toBeInTheDocument();

    // 点选类型卡片进入工作台后，顶部呈现对象集导航条、右侧出现探索上下文
    await user.click(screen.getByRole('button', { name: /客户.*customer/ }));
    expect(screen.getByRole('region', { name: '对象集导航' })).toHaveClass('object-scope-bar');
    expect(screen.getByRole('region', { name: '对象探索结果' }).parentElement).not.toHaveClass('launcher-mode');
    expect(screen.getByRole('region', { name: '对象探索结果' }).parentElement).not.toHaveClass('detail-pane-collapsed');
    const contextPanel = screen.getByRole('complementary', { name: '探索上下文' });
    expect(contextPanel).toHaveClass('object-set-right');
    const currentQueryCard = within(contextPanel).getByRole('region', { name: '当前查询' });
    expect(currentQueryCard).toHaveClass('context-card', 'current-query-card');
    expect(within(currentQueryCard).getByText('对象类型')).toBeInTheDocument();
    expect(within(contextPanel).getByRole('region', { name: '类型 Schema 摘要' })).toBeInTheDocument();
    expect(within(contextPanel).getByText('点击结果记录,以大窗口查看对象 360° 详情。')).toBeInTheDocument();
    expect(await screen.findByText('51')).toBeInTheDocument();
    expect(screen.getByText('当前结果')).toBeInTheDocument();
    expect(screen.getByText('保存集合')).toBeInTheDocument();
    const resultToolbar = screen.getByRole('group', { name: '对象结果操作' });
    expect(resultToolbar).toHaveClass('object-result-toolbar');
    expect(within(resultToolbar).getByRole('button', { name: '保存动态集' })).toBeInTheDocument();
    expect(within(resultToolbar).getByRole('button', { name: '保存静态快照' })).toBeInTheDocument();
    const table = await screen.findByRole('table', { name: '对象列表' });
    expect(table.parentElement).toHaveClass('object-result-table-wrap');
    expect(table).not.toHaveAttribute('style');
    expect(table.parentElement).not.toHaveAttribute('style');
    expect(within(table).getByRole('columnheader', { name: '客户名称' })).toBeInTheDocument();
    const row = within(table).getByRole('row', { name: /CUST-10086/ });
    await user.click(row);
    expect(row).toHaveAttribute('aria-selected', 'true');
    const dialog = await screen.findByRole('dialog', { name: '对象 360°' });
    expect(dialog).toHaveClass('modal-lg');
    const merged = within(dialog).getByRole('table', { name: '属性与来源' });
    expect(within(merged).getByText('华东能源集团')).toBeInTheDocument();
    expect(within(merged).getByText('mapping-crm')).toBeInTheDocument();
    expect(within(merged).queryByText('mapping-erp')).not.toBeInTheDocument();
    await user.click(within(merged).getByRole('button', { name: '展开属性 name 的候选来源' }));
    expect(within(merged).getByText('mapping-erp')).toBeInTheDocument();
    expect(within(merged).getAllByText('—').length).toBeGreaterThanOrEqual(3);
    // 右栏不再承载详情
    const context = screen.getByRole('complementary', { name: '探索上下文' });
    expect(within(context).queryByTestId('object-overview-card')).not.toBeInTheDocument();
    expect(within(context).queryByRole('table')).not.toBeInTheDocument();

    await user.click(within(screen.getByLabelText('对象分页')).getByRole('button', { name: '下一页' }));
    expect(await screen.findByText('CUST-10087')).toBeInTheDocument();
    expect(requests.some((url) => url.includes('page=1&size=50'))).toBe(true);

    // 切到列表视图,跳转邻居对象(面包屑 +1)
    await user.click(within(dialog).getByRole('button', { name: '切换到列表视图' }));
    await user.click(within(dialog).getByRole('button', { name: '查看 ORDER-1001' }));
    const metadata = await within(dialog).findByRole('region', { name: '对象元数据' }).catch(() => undefined);
    if (metadata) {
      expect(within(metadata).getByText('订单')).toBeInTheDocument();
    }
    expect(await within(dialog).findByText('amount')).toBeInTheDocument();
    expect(requests.some((url) => url.endsWith('/object-types/order-type/objects/T1JERVItMTAwMQ'))).toBe(true);

    // 跳转前的过期遍历结果(STALE-CUSTOMER 属于客户类型)不应残留在订单对象的周边列表中
    await waitFor(() => expect(within(dialog).queryByText('STALE-CUSTOMER')).not.toBeInTheDocument());

    await user.click(within(context).getByRole('button', { name: '收起详情栏' }));
    const expandContext = screen.getByRole('button', { name: '展开详情栏' });
    expect(expandContext).toHaveAttribute('aria-expanded', 'false');
    expect(expandContext).toHaveClass('object-context-rail-toggle');
    expect(screen.getByRole('region', { name: '对象探索结果' }).parentElement).toHaveClass('detail-pane-collapsed');

    // 点击全部类型可回到全宽 Launcher 状态
    await user.click(screen.getByRole('button', { name: '全部类型' }));
    expect(screen.queryByRole('region', { name: '对象集导航' })).not.toBeInTheDocument();
    expect(screen.queryByRole('complementary', { name: '探索上下文' })).not.toBeInTheDocument();
  });

  it('auto-traverses on modal open and supports breadcrumb back navigation', async () => {
    const requests: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      requests.push(url);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([
        { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' },
        { id: 'order-type', projectId: 'p1', code: 'order', name: '订单', primaryKeyProperty: 'order_id', status: 'ACTIVE' }
      ]);
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse([]);
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse({
        items: [{
          id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x',
          properties: { customer_id: 'CUST-1' }, objectVersion: 1,
          ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01'
        }],
        page: 0, size: 50, totalElements: 1, totalPages: 1
      });
      if (url.includes('/object-types/customer-type/objects/Q1VTVC0x/links?')) return apiResponse({
        items: [{
          id: 'link-1', linkTypeId: 'lt-1', direction: 'INCOMING',
          neighbor: { id: 'object-2', objectTypeId: 'order-type', primaryKey: 'ORDER-1001', objectKey: 'T1JERVIx', properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01' }
        }],
        page: 0, size: 50, totalElements: 1, totalPages: 1
      });
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0x/lineage')) return apiResponse([]);
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0x')) return apiResponse({
        id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x',
        properties: { customer_id: 'CUST-1' }, objectVersion: 1,
        ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01'
      });
      if (url.endsWith('/object-types/order-type/objects/T1JERVIx')) return apiResponse({
        id: 'object-2', objectTypeId: 'order-type', primaryKey: 'ORDER-1001', objectKey: 'T1JERVIx',
        properties: { order_id: 'ORDER-1001' }, objectVersion: 1,
        ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01'
      });
      if (url.endsWith('/object-types/order-type/objects/T1JERVIx/links?')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      if (url.endsWith('/object-types/order-type/objects/T1JERVIx/lineage')) return apiResponse([]);
      if (url.includes('/object-query/traverse')) return apiResponse({
        nodes: [{ depth: 0, object: { id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x', properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-01-01', updatedAt: '2026-01-01' } }],
        edges: [], reachedDepth: 0, truncated: false
      });
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await user.click(within(await screen.findByRole('table', { name: '对象列表' })).getByRole('row', { name: /CUST-1/ }));

    const dialog = await screen.findByRole('dialog', { name: '对象 360°' });
    await waitFor(() => expect(requests.some((url) => url.includes('/object-query/traverse'))).toBe(true));

    // 列表视图里跳转邻居
    await user.click(within(dialog).getByRole('button', { name: '切换到列表视图' }));
    await user.click(within(dialog).getByRole('button', { name: '查看 ORDER-1001' }));
    expect(await within(dialog).findByText('订单 ORDER-1001')).toBeInTheDocument();

    // 面包屑回退到客户
    await user.click(within(dialog).getByRole('button', { name: '返回 客户 CUST-1' }));
    expect(await within(dialog).findByText('客户 CUST-1')).toBeInTheDocument();
    await waitFor(() => expect(within(dialog).queryByText('订单 ORDER-1001')).not.toBeInTheDocument());

    // 关闭弹窗取消选中
    await user.click(within(dialog).getByRole('button', { name: '关闭' }));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: '对象 360°' })).not.toBeInTheDocument());
    expect(screen.getByRole('row', { name: /CUST-1/ })).not.toHaveAttribute('aria-selected', 'true');
  });

  it('shows an empty relation state and paginates relation results', async () => {
    const requests: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      requests.push(url);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([{ id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }]);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse({
        items: [{ id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x', properties: { customer_id: 'CUST-1' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' }],
        page: 0, size: 50, totalElements: 1, totalPages: 1
      });
      if (url.includes('/object-types/customer-type/objects/Q1VTVC0x/links?')) {
        const second = new URL(url, 'http://localhost').searchParams.get('page') === '1';
        return apiResponse({ items: second ? [{ id: 'link-2', linkTypeId: 'related', direction: 'OUTGOING', neighbor: { id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'CUST-2', objectKey: 'Q1VTVC0y', properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' } }] : [{ id: 'link-1', linkTypeId: 'related', direction: 'OUTGOING', neighbor: { id: 'object-3', objectTypeId: 'customer-type', primaryKey: 'CUST-FIRST', objectKey: 'RklSU1Q', properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' } }], page: second ? 1 : 0, size: 50, totalElements: 2, totalPages: 2 });
      }
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0x')) return apiResponse({ id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x', properties: { customer_id: 'CUST-1' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' });
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await user.click(within(await screen.findByRole('table', { name: '对象列表' })).getByRole('row', { name: /CUST-1/ }));
    const dialog = await screen.findByRole('dialog', { name: '对象 360°' });
    await user.click(within(dialog).getByRole('button', { name: '切换到列表视图' }));
    expect(await within(dialog).findByText('CUST-FIRST')).toBeInTheDocument();
    await user.click(within(within(dialog).getByLabelText('关系分页')).getByRole('button', { name: '下一页' }));
    expect(await within(dialog).findByText('CUST-2')).toBeInTheDocument();
    expect(requests.some((url) => url.includes('/links?direction=BOTH&page=1&size=50'))).toBe(true);
    expect(requests.some((url) => url.includes('/links?direction=BOTH&page=0&size=50'))).toBe(true);
  });

  it('shows a permission-aware empty state', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse([])));
    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={[]} />);
    expect(await screen.findByText('当前角色无权浏览对象')).toBeInTheDocument();
  });

  it('searches with filters, saves a dynamic set, and traverses two hops', async () => {
    const bodies: Array<Record<string, unknown>> = [];
    let createdSet = false;
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (init?.body) bodies.push(JSON.parse(String(init.body)));
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([
        { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
      ]);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse([
        { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 }
      ]);
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      const savedSet = {
        id: 'set-1', projectId: 'p1', objectTypeId: 'customer-type', name: '活跃客户', mode: 'DYNAMIC', visibility: 'PRIVATE', ownerId: 'u1',
        query: bodies.at(-1)?.query, memberCount: 0, createdAt: '2026-07-29T00:00:00', updatedAt: '2026-07-29T00:00:00'
      };
      if (url.endsWith('/projects/p1/object-sets') && init?.method === 'POST') {
        createdSet = true;
        return apiResponse(savedSet);
      }
      if (url.endsWith('/projects/p1/object-sets')) return apiResponse(createdSet ? [savedSet] : []);
      const objectPage = {
        items: [{ id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x', properties: { status: 'ACTIVE' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-29T00:00:00', updatedAt: '2026-07-29T00:00:00' }],
        page: 0, size: 50, totalElements: 1, totalPages: 1
      };
      if (url.includes('/object-query/search')) return apiResponse(objectPage);
      if (url.includes('/object-sets/set-1/resolve')) return apiResponse(objectPage);
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0x')) return apiResponse(objectPage.items[0]);
      if (url.includes('/object-types/customer-type/objects/Q1VTVC0x/links')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      if (url.endsWith('/object-types/customer-type/objects/Q1VTVC0x/lineage')) return apiResponse([]);
      if (url.includes('/object-query/traverse')) return apiResponse({
        nodes: [{ depth: 0, object: objectPage.items[0] }, { depth: 2, object: { ...objectPage.items[0], id: 'object-2', primaryKey: 'CUST-2' } }],
        edges: [], reachedDepth: 2, truncated: false
      });
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse(objectPage);
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    const queryRegion = await screen.findByRole('region', { name: '对象查询' });
    const queryInput = within(queryRegion).getByLabelText('搜索对象');
    await user.type(queryInput, '华东{Enter}');
    await waitFor(() => {
      expect(bodies.some((body) => body.text === '华东')).toBe(true);
    });
    await user.click(within(queryRegion).getByRole('button', { name: '添加筛选条件' }));
    await user.selectOptions(within(queryRegion).getByLabelText('筛选属性 1'), 'status');
    await user.type(within(queryRegion).getByLabelText('筛选值 1'), 'ACTIVE');
    await user.click(within(queryRegion).getByRole('button', { name: '条件查询' }));
    expect(await screen.findByText('CUST-1')).toBeInTheDocument();
    expect(bodies.some((body) => {
      const where = body.where as { children?: unknown[] } | undefined;
      return where?.children?.length === 1;
    })).toBe(true);

    await user.click(within(await screen.findByRole('table', { name: '对象列表' })).getByRole('row', { name: /CUST-1/ }));
    await screen.findByRole('dialog', { name: '对象 360°' });

    await user.click(within(queryRegion).getByRole('button', { name: '保存动态集' }));
    const saveDialog = await screen.findByRole('dialog', { name: '保存动态对象集' });
    await user.type(within(saveDialog).getByLabelText('对象集名称'), '活跃客户');
    await user.click(within(saveDialog).getByRole('button', { name: '保存' }));
    await waitFor(() => {
      expect(within(screen.getByRole('button', { name: '我的对象集' })).getByText('活跃客户')).toBeInTheDocument();
    });
    await waitFor(() => expect(screen.queryByRole('dialog', { name: '对象 360°' })).not.toBeInTheDocument());

    await user.click(within(await screen.findByRole('table', { name: '对象列表' })).getByRole('row', { name: /CUST-1/ }));
    const detailDialog = await screen.findByRole('dialog', { name: '对象 360°' });
    await waitFor(() => expect(bodies.filter((body) => body.maxDepth !== undefined).length).toBeGreaterThanOrEqual(1));
    await user.click(within(detailDialog).getByRole('button', { name: '切换到列表视图' }));
    const around = await within(detailDialog).findByRole('table', { name: '周边对象列表' });
    expect(within(around).getByText('CUST-2')).toBeInTheDocument();
    expect(bodies.some((body) => body.maxDepth === 1 && body.maxNodes === 100)).toBe(true);
  });

  it('does not apply a pending save to a switched project', async () => {
    let resolveCreate: ((value: Response) => void) | undefined;
    const createResponse = new Promise<Response>((resolve) => { resolveCreate = resolve; });
    const calls: Array<{ url: string; method?: string }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, method: init?.method });
      if (url.endsWith('/projects/p1/ontology/object-types') || url.endsWith('/projects/p2/ontology/object-types')) return apiResponse([{ id: 'customer-type', projectId: url.includes('/p1/') ? 'p1' : 'p2', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }]);
      if (url.endsWith('/projects/p1/object-sets') && init?.method === 'POST') return createResponse;
      if (url.endsWith('/projects/p1/object-sets') || url.endsWith('/projects/p2/object-sets')) return apiResponse([]);
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      return apiResponse([]);
    }));
    function Harness() { const [project, setProject] = useState('p1'); return <><button onClick={() => setProject('p2')}>切换项目</button><ObjectExplorerPage projectId={project} permissions={adminPermissions} /></>; }
    renderWithProviders(<Harness />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await user.click(screen.getByRole('button', { name: '保存动态集' }));
    const dialog = await screen.findByRole('dialog', { name: '保存动态对象集' });
    await user.type(within(dialog).getByLabelText('对象集名称'), '旧项目集');
    await user.click(within(dialog).getByRole('button', { name: '保存' }));
    await user.click(screen.getByRole('button', { name: '切换项目' }));
    resolveCreate?.(apiResponse({ id: 'set-p1', projectId: 'p1', objectTypeId: 'customer-type', name: '旧项目集', mode: 'DYNAMIC', visibility: 'PRIVATE', ownerId: 'u1', query: { objectTypeId: 'customer-type', page: 0, size: 50, sort: [] }, memberCount: 0 }));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: '保存动态对象集' })).not.toBeInTheDocument());
    expect(screen.queryByRole('button', { name: '旧项目集', pressed: true })).not.toBeInTheDocument();
    expect(calls.some((call) => call.url.includes('/projects/p2/object-sets/set-p1'))).toBe(false);
  });

  it('does not apply a saved set when the project changes during cache refresh', async () => {
    let resolveRefresh: ((value: Response) => void) | undefined;
    const refreshResponse = new Promise<Response>((resolve) => { resolveRefresh = resolve; });
    let p1SetReads = 0;
    const calls: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push(url);
      if (url.endsWith('/projects/p1/ontology/object-types') || url.endsWith('/projects/p2/ontology/object-types')) return apiResponse([{ id: 'customer-type', projectId: url.includes('/p1/') ? 'p1' : 'p2', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }]);
      if (url.endsWith('/projects/p1/object-sets') && init?.method === 'POST') return apiResponse({ id: 'set-p1', projectId: 'p1', objectTypeId: 'customer-type', name: '旧项目集', mode: 'DYNAMIC', visibility: 'PRIVATE', ownerId: 'u1', query: { objectTypeId: 'customer-type', page: 0, size: 50, sort: [] }, memberCount: 0 });
      if (url.endsWith('/projects/p1/object-sets')) {
        p1SetReads += 1;
        return p1SetReads === 1 ? apiResponse([]) : refreshResponse;
      }
      if (url.endsWith('/projects/p2/object-sets')) return apiResponse([]);
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      if (url.includes('/object-sets/set-p1/resolve')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      return apiResponse([]);
    }));
    function Harness() { const [project, setProject] = useState('p1'); return <><button onClick={() => setProject('p2')}>切换项目</button><ObjectExplorerPage projectId={project} permissions={adminPermissions} /></>; }
    renderWithProviders(<Harness />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await user.click(screen.getByRole('button', { name: '保存动态集' }));
    const dialog = await screen.findByRole('dialog', { name: '保存动态对象集' });
    await user.type(within(dialog).getByLabelText('对象集名称'), '旧项目集');
    await user.click(within(dialog).getByRole('button', { name: '保存' }));
    await waitFor(() => expect(p1SetReads).toBe(2));
    await user.click(screen.getByRole('button', { name: '切换项目' }));
    resolveRefresh?.(apiResponse([]));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: '保存动态对象集' })).not.toBeInTheDocument());
    expect(calls.some((url) => url.includes('/projects/p2/object-sets/set-p1/resolve'))).toBe(false);
  });

  it('does not apply a pending deletion after switching projects', async () => {
    let resolveDelete: ((value: Response) => void) | undefined;
    const deleteResponse = new Promise<Response>((resolve) => { resolveDelete = resolve; });
    const calls: Array<{ url: string; method?: string }> = [];
    const savedSet = {
      id: 'set-p1', projectId: 'p1', objectTypeId: 'customer-type', name: '旧项目集', mode: 'DYNAMIC' as const,
      visibility: 'PRIVATE' as const, ownerId: 'u1', query: { objectTypeId: 'customer-type', sort: [], page: 0, size: 50 },
      memberCount: 0, createdAt: '2026-07-29T00:00:00', updatedAt: '2026-07-29T00:00:00'
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, method: init?.method });
      if (url.endsWith('/projects/p1/ontology/object-types') || url.endsWith('/projects/p2/ontology/object-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-sets')) return apiResponse([savedSet]);
      if (url.endsWith('/projects/p2/object-sets')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-sets/set-p1') && init?.method === 'DELETE') return deleteResponse;
      return apiResponse([]);
    }));
    function Harness() { const [project, setProject] = useState('p1'); return <><button onClick={() => setProject('p2')}>切换项目</button><ObjectExplorerPage projectId={project} permissions={adminPermissions} /></>; }
    renderWithProviders(<Harness />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: '删除 旧项目集' }));
    await user.click(within(await screen.findByRole('dialog', { name: '删除对象集' })).getByRole('button', { name: '确认删除' }));
    await user.click(screen.getByRole('button', { name: '切换项目' }));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: '删除对象集' })).not.toBeInTheDocument());
    resolveDelete?.(apiResponse(undefined));
    await waitFor(() => expect(calls.some((call) => call.url.endsWith('/projects/p1/object-sets/set-p1') && call.method === 'DELETE')).toBe(true));
    expect(calls.some((call) => call.url.endsWith('/projects/p2/object-sets/set-p1'))).toBe(false);
    expect(screen.queryByRole('button', { name: '旧项目集', pressed: true })).not.toBeInTheDocument();
  });

  it('removes individual filters and clears the current query state', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([{ id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }]);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse([{ id: 'status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 }]);
      if (url.includes('/object-query/search') || url.includes('/object-types/customer-type/objects?')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      return apiResponse([]);
    }));
    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    const query = screen.getByRole('region', { name: '对象查询' });
    await user.type(within(query).getByLabelText('搜索对象'), 'Alpha');
    await user.click(within(query).getByRole('button', { name: '添加筛选条件' }));
    expect(within(query).getByLabelText('筛选属性 1')).toBeInTheDocument();
    await user.click(within(query).getByRole('button', { name: '删除筛选条件 1' }));
    expect(within(query).queryByLabelText('筛选属性 1')).not.toBeInTheDocument();
    await user.click(within(query).getByRole('button', { name: '运行查询' }));
    await user.click(within(query).getByRole('button', { name: '清除条件' }));
    expect(within(query).getByLabelText('搜索对象')).toHaveValue('');
    expect(within(query).getByLabelText('排序字段')).toHaveValue('primaryKey');
    expect(within(query).getByLabelText('排序方向')).toHaveValue('ASC');
    expect(screen.queryByRole('dialog', { name: '对象 360°' })).not.toBeInTheDocument();
  });

  it('shows visibility and static member metadata for every saved set', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/object-sets')) return apiResponse([
        { id: 'private', projectId: 'p1', objectTypeId: 'customer-type', name: '私有', mode: 'DYNAMIC', visibility: 'PRIVATE', ownerId: 'u1', query: { objectTypeId: 'customer-type', page: 0, size: 50, sort: [] }, memberCount: 0 },
        { id: 'static', projectId: 'p1', objectTypeId: 'customer-type', name: '项目快照', mode: 'STATIC', visibility: 'PROJECT', ownerId: 'u1', query: { objectTypeId: 'customer-type', page: 0, size: 50, sort: [] }, memberCount: 3 }
      ]);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([]);
      return apiResponse([]);
    }));
    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    expect(await screen.findByText('仅自己')).toBeInTheDocument();
    expect(await screen.findByText('项目成员')).toBeInTheDocument();
    expect(screen.getByText('静态')).toBeInTheDocument();
    expect(screen.getByText('3 个对象')).toBeInTheDocument();
  });

  it('shows current result count in the result actions toolbar', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([{ id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }]);
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 7, totalPages: 1 });
      return apiResponse([]);
    }));
    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    const toolbar = screen.getByRole('group', { name: '对象结果操作' });
    expect(await within(toolbar).findByText('7 个对象')).toBeInTheDocument();
  });

  it('keeps delete confirmation locked while pending and retains retry context on failure', async () => {
    let resolveFirstDelete: (() => void) | undefined;
    const firstDeleteRequest = new Promise<void>((resolve) => { resolveFirstDelete = resolve; });
    let deleteAttempts = 0;
    const requests: Array<{ url: string; method?: string }> = [];
    const savedSet = {
      id: 'set-1', projectId: 'p1', objectTypeId: 'customer-type', name: '活跃客户', mode: 'DYNAMIC' as const,
      visibility: 'PRIVATE' as const, ownerId: 'u1', query: { objectTypeId: 'customer-type', sort: [], page: 0, size: 50 },
      memberCount: 1, createdAt: '2026-07-29T00:00:00', updatedAt: '2026-07-29T00:00:00'
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      requests.push({ url, method: init?.method });
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([
        { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
      ]);
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-sets')) return apiResponse([savedSet]);
      if (url.includes('/object-sets/set-1/resolve')) return apiResponse({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      if (url.endsWith('/projects/p1/object-sets/set-1') && init?.method === 'DELETE') {
        deleteAttempts += 1;
        if (deleteAttempts === 1) {
          await firstDeleteRequest;
          return new Response(JSON.stringify({ success: false, message: 'delete failed', timestamp: '2026-07-02T00:00:00' }), {
            status: 500,
            headers: { 'Content-Type': 'application/json' }
          });
        }
        return apiResponse(undefined);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    const savedSetButton = await screen.findByRole('button', { name: '活跃客户' });
    await user.click(savedSetButton);
    await user.click(screen.getByRole('button', { name: '我的对象集' }));
    await user.click(await screen.findByRole('button', { name: '删除 活跃客户' }));
    const confirm = await screen.findByRole('dialog', { name: '删除对象集' });
    expect(within(confirm).getByText(/删除后无法恢复/)).toBeInTheDocument();
    expect(requests.some(({ method }) => method === 'DELETE')).toBe(false);

    await user.click(within(confirm).getByRole('button', { name: '确认删除' }));
    expect(within(confirm).getByRole('button', { name: '取消' })).toBeDisabled();
    await user.click(within(confirm).getByRole('button', { name: '取消' }));
    await user.click(within(confirm).getByRole('button', { name: '关闭' }));
    expect(screen.getByRole('dialog', { name: '删除对象集' })).toBeInTheDocument();
    expect(within(screen.getByRole('button', { name: '我的对象集' })).getByText('活跃客户')).toBeInTheDocument();
    expect(requests.some(({ method }) => method === 'DELETE')).toBe(true);

    resolveFirstDelete?.();
    expect(await screen.findByText('delete failed')).toBeInTheDocument();
    expect(screen.getByRole('dialog', { name: '删除对象集' })).toBeInTheDocument();
    expect(within(screen.getByRole('button', { name: '我的对象集' })).getByText('活跃客户')).toBeInTheDocument();

    await user.click(within(confirm).getByRole('button', { name: '确认删除' }));
    expect(deleteAttempts).toBe(2);
    await waitFor(() => expect(screen.queryByRole('dialog', { name: '删除对象集' })).not.toBeInTheDocument());
  });

  it('executes actions on checked objects only and supports select-all across pages', async () => {
    const executedRequests: Array<{ objectIds?: string[] }> = [];
    const actionTypeUrls: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (init?.body && url.includes('/execute')) {
        executedRequests.push(JSON.parse(String(init.body)));
      }
      if (url.includes('/action-types') && !url.includes('/execute')) {
        actionTypeUrls.push(url);
      }
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([
        { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
      ]);
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) return apiResponse([
        { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 }
      ]);
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-sets')) return apiResponse([]);
      if (url.includes('/object-types/customer-type/objects?')) {
        const pageNumber = new URL(url, 'http://localhost').searchParams.get('page');
        return apiResponse(pageNumber === '1' ? {
          items: [
            { id: 'object-3', objectTypeId: 'customer-type', primaryKey: 'CUST-3', objectKey: 'Q1VTVC0z', properties: { status: 'ACTIVE' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' }
          ], page: 1, size: 50, totalElements: 3, totalPages: 2
        } : {
          items: [
            { id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x', properties: { status: 'ACTIVE' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' },
            { id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'CUST-2', objectKey: 'Q1VTVC0y', properties: { status: 'FROZEN' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' }
          ], page: 0, size: 50, totalElements: 3, totalPages: 2
        });
      }
      if (url.includes('/action-types') && !url.includes('/execute')) return apiResponse({
        items: [
          {
            id: 'action-1', code: 'freeze_customer', name: '冻结客户', targetObjectTypeId: 'customer-type', status: 'ENABLED',
            parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
          }
        ], page: 0, size: 20, totalElements: 1, totalPages: 1
      });
      if (url.includes('/execute')) return apiResponse({
        id: 'run-1', actionTypeId: 'action-1', actionTypeName: '冻结客户', requestId: 'req-1', status: 'SUCCEEDED',
        targetSource: 'OBJECT_SELECTION', targetCount: 1, succeeded: 1, failed: 0, requestedBy: 'u1',
        startedAt: '2026-07-27T00:00:00', finishedAt: '2026-07-27T00:00:01', reverted: false,
        objectResults: [], sideEffects: []
      });
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={actionPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    const table = await screen.findByRole('table', { name: '对象列表' });
    expect(within(table).getByRole('checkbox', { name: '全选当页对象' })).toBeInTheDocument();

    // default: batch hint mentions the whole page
    expect(screen.getByText(/的 2 个对象批量执行/)).toBeInTheDocument();

    // check one object -> execute only that object
    await user.click(within(table).getByRole('checkbox', { name: '选择 CUST-1' }));
    expect(screen.getByText(/已选 1 个对象/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '执行动作' }));
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText(/已选择 1 个对象/)).toBeInTheDocument();
    // the modal pushes the object-type scoping and page-size down to the API
    const modalUrl = actionTypeUrls.at(-1) ?? '';
    expect(modalUrl).toContain('targetObjectTypeId=customer-type');
    expect(modalUrl).toContain('enabledOnly=true');
    expect(modalUrl).toContain('size=200');
    await user.selectOptions(within(dialog).getByLabelText('动作类型'), 'action-1');
    await user.click(within(dialog).getByRole('button', { name: '执行动作' }));
    await waitFor(() => expect(executedRequests.length).toBe(1));
    expect(executedRequests[0].objectIds).toEqual(['object-1']);
    await user.click(within(dialog).getAllByRole('button', { name: '关闭' })[0]);

    // select-all on page 1, then go to page 2 and check one more -> cumulative selection
    await user.click(within(table).getByRole('checkbox', { name: '全选当页对象' }));
    expect(screen.getByText(/已选 2 个对象/)).toBeInTheDocument();
    await user.click(within(screen.getByLabelText('对象分页')).getByRole('button', { name: '下一页' }));
    const pageTwoTable = await screen.findByRole('table', { name: '对象列表' });
    await user.click(within(pageTwoTable).getByRole('checkbox', { name: '选择 CUST-3' }));
    expect(await screen.findByText(/已选 3 个对象/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '清除选择' }));
    expect(await screen.findByText(/的 1 个对象批量执行/)).toBeInTheDocument();
  });

  it('sends the current result to the quiver analysis context', async () => {
    const requests: Array<{ method: string; url: string; body?: string }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      requests.push({ method: init?.method ?? 'GET', url, body: init?.body ? String(init.body) : undefined });
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer-type/properties')) {
        return apiResponse([
          { id: 'prop-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'name', name: '客户名称', dataType: 'string', required: false, sortOrder: 1 }
        ]);
      }
      if (url.includes('/object-types/customer-type/objects?')) {
        return apiResponse({
          items: [{
            id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-10086', objectKey: 'Q1VTVC0xMDA4Ng',
            properties: { customer_id: 'CUST-10086', name: '华东能源集团' }, objectVersion: 1,
            ontologyVersionId: 'ontology-v1', sourceVersion: 'source-v1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
          }],
          page: 0, size: 50, totalElements: 1, totalPages: 1
        });
      }
      if (url.endsWith('/projects/p1/object-sets')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p1/analysis-contexts')) {
        return apiResponse({
          id: 'ctx-42', projectId: 'p1', sourceType: 'QUERY',
          query: { objectTypeId: 'customer-type', sort: [], page: 0, size: 50 },
          objectTypeId: 'customer-type',
          summary: { hitCount: 1, description: '查询上下文' },
          createdAt: '2026-09-15T00:00:00'
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await screen.findByRole('table', { name: '对象列表' });

    await user.click(screen.getByRole('button', { name: '发送到高级分析' }));

    await waitFor(() => {
      const create = requests.find((request) => request.method === 'POST' && request.url.endsWith('/projects/p1/analysis-contexts'));
      expect(create).toBeDefined();
      expect(JSON.parse(create!.body!)).toMatchObject({
        sourceType: 'QUERY',
        query: { objectTypeId: 'customer-type', page: 0, size: 50 }
      });
    });
  });

  // ---- WHONTO-38 数据权限门控 ----

  const unrestrictedMe = {
    unrestricted: true, objectTypeDenyIds: [], propertyViewDenyCodes: [],
    propertyEditDenyIds: [], actionApplyDenyIds: [], clearanceMarkingIds: [], allMarkingIds: []
  };

  function stubGatingExplorer(overrides: {
    me?: Record<string, unknown>;
    permissions?: string[];
    objectTypes?: unknown[];
    actionTypes?: unknown[];
    objects?: unknown[];
    markings?: unknown[];
  } = {}) {
    const mutations: Array<{ method: string; url: string; body?: Record<string, unknown> }> = [];
    const meProfile = overrides.me ?? unrestrictedMe;
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = (init?.method ?? 'GET').toUpperCase();
      if (init?.body) mutations.push({ method, url, body: JSON.parse(String(init.body)) });
      if (url.endsWith('/data-permissions/me')) return apiResponse(meProfile);
      if (url.endsWith('/data-permissions/markings')) return apiResponse(overrides.markings ?? []);
      if (url.includes('/data-permissions/object-markings')) {
        const objectIds = (mutations.at(-1)?.body?.objectIds ?? []) as string[];
        return apiResponse({ applied: objectIds.length });
      }
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse(overrides.objectTypes ?? [
          { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' },
          { id: 'order-type', projectId: 'p1', code: 'order', name: '订单', primaryKeyProperty: 'order_id', status: 'ACTIVE' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/object-sets')) return apiResponse([]);
      if (url.includes('/object-types/customer-type/properties')) return apiResponse([
        { id: 'prop-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'name', name: '客户名称', dataType: 'string', required: false, sortOrder: 1 }
      ]);
      if (url.includes('/object-types/customer-type/objects?')) return apiResponse({
        items: overrides.objects ?? [{
          id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'CUST-1', objectKey: 'Q1VTVC0x',
          properties: { customer_id: 'CUST-1', name: '张三' }, objectVersion: 1,
          ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
        }],
        page: 0, size: 50, totalElements: 1, totalPages: 1
      });
      if (url.includes('/action-types') && !url.includes('/execute')) return apiResponse({
        items: overrides.actionTypes ?? [{
          id: 'action-1', code: 'freeze_customer', name: '冻结客户', targetObjectTypeId: 'customer-type', status: 'ENABLED',
          parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
        }],
        page: 0, size: 20, totalElements: 1, totalPages: 1
      });
      return apiResponse([]);
    }));
    return mutations;
  }

  it('hides action types denied by the data-permission me profile', async () => {
    stubGatingExplorer({
      permissions: ['PROJECT_READ', 'OBJECT_EXPLORE', 'ANALYTICS_READ', 'ACTION_EXECUTE'],
      me: { ...unrestrictedMe, unrestricted: false, actionApplyDenyIds: ['action-1'] },
      actionTypes: [
        {
          id: 'action-1', code: 'freeze_customer', name: '冻结客户', targetObjectTypeId: 'customer-type', status: 'ENABLED',
          parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
        },
        {
          id: 'action-2', code: 'revive_customer', name: '激活客户', targetObjectTypeId: 'customer-type', status: 'ENABLED',
          parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
        }
      ]
    });

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={[...adminPermissions, 'ACTION_EXECUTE' as const]} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await user.click(screen.getByRole('button', { name: '执行动作' }));
    const dialog = await screen.findByRole('dialog');
    const select = within(dialog).getByLabelText('动作类型') as HTMLSelectElement;
    const optionValues = Array.from(select.options).map((option) => option.value);
    expect(optionValues).not.toContain('action-1');
    expect(optionValues).toContain('action-2');
  });

  it('filters denied object types out of the type dropdown', async () => {
    stubGatingExplorer({
      me: { ...unrestrictedMe, unrestricted: false, objectTypeDenyIds: ['order-type'] }
    });

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await screen.findByRole('button', { name: /客户.*customer/ });
    expect(screen.queryByRole('button', { name: /订单.*order/ })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /客户.*customer/ }));
    const select = screen.getByLabelText('对象类型') as HTMLSelectElement;
    const optionValues = Array.from(select.options).map((option) => option.value);
    expect(optionValues).not.toContain('order-type');
    expect(optionValues).toContain('customer-type');
  });

  it('shows the marking toolbar for MEMBER_MANAGE and applies markings to selected ids', async () => {
    const mutations = stubGatingExplorer({
      markings: [
        { id: 'marking-1', code: 'confidential', name: '机密', createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00' }
      ]
    });

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    const table = await screen.findByRole('table', { name: '对象列表' });
    // MEMBER_MANAGE 上下文可见勾选列与打标工具栏
    expect(within(table).getByRole('checkbox', { name: '选择 CUST-1' })).toBeInTheDocument();
    await user.click(within(table).getByRole('checkbox', { name: '选择 CUST-1' }));
    await user.click(screen.getByRole('button', { name: '打标' }));
    const dialog = await screen.findByRole('dialog', { name: '对象打标' });
    await user.selectOptions(within(dialog).getByLabelText('安全标记'), 'marking-1');
    await user.type(within(dialog).getByLabelText('原因（可选）'), '涉密客户');
    await user.click(within(dialog).getByRole('button', { name: '确认打标' }));
    await waitFor(() => {
      const apply = mutations.find((mutation) => mutation.url.includes('/data-permissions/object-markings') && mutation.method === 'POST');
      expect(apply).toBeDefined();
      expect(apply!.body).toMatchObject({ objectIds: ['object-1'], markingId: 'marking-1', reason: '涉密客户' });
    });
    // 成功后清空选择
    await waitFor(() => expect(screen.queryByRole('checkbox', { name: '选择 CUST-1' })).not.toBeChecked());
  });

  it('hides the marking toolbar without MEMBER_MANAGE permission', async () => {
    stubGatingExplorer({});
    const viewerPermissions = adminPermissions.filter((permission) => permission !== 'MEMBER_MANAGE');

    renderWithProviders(<ObjectExplorerPage projectId="p1" permissions={viewerPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /客户.*customer/ }));
    await screen.findByRole('table', { name: '对象列表' });
    expect(screen.queryByRole('button', { name: '打标' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '撤标' })).not.toBeInTheDocument();
  });
});
