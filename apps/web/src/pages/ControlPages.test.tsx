import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { AuditPage } from './AuditPage';
import { MenuPage } from './MenuPage';
import { MembersPage } from './MembersPage';
import { OntologyPage } from './OntologyPage';
import { UnsavedChangesProvider } from '../navigation/UnsavedChangesGuard';
import { adminPermissions, apiResponse, readOnlyPermissions, renderWithProviders } from '../test/testUtils';

describe('control pages', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('renders ontology canvas as a dedicated full-page workspace', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([
          { id: 'customer', projectId: 'p1', code: 'customer', name: '客户', status: 'DRAFT' },
          { id: 'order', projectId: 'p1', code: 'order', name: '订单', status: 'DRAFT' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) {
        return apiResponse([{ id: 'l1', projectId: 'p1', code: 'customer_order', name: '客户下单', sourceObjectTypeId: 'customer', targetObjectTypeId: 'order', cardinality: 'ONE_TO_MANY' }]);
      }
      if (url.endsWith('/projects/p1/ontology/proposals')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/canvas-layout')) return apiResponse({ projectId: 'p1', layoutJson: '{"nodes":[],"edges":[]}' });
      return apiResponse([]);
    }));

    renderOntologyPage();

    const workspace = await screen.findByLabelText('画布建模工作区');
    expect(workspace).toHaveClass('canvas-page');
    expect(screen.getByLabelText('本体关系画布')).toHaveClass('canvas-view');
    expect((await screen.findAllByText('客户')).length).toBeGreaterThan(0);
    expect((await screen.findAllByText('订单')).length).toBeGreaterThan(0);
    expect(screen.getByText('2 对象 · 1 关系')).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('定位对象类型'), 'customer');
    expect(screen.getByRole('button', { name: '关闭属性面板' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '关闭属性面板' }));
    expect(screen.getByRole('button', { name: '自动布局' })).toBeInTheDocument();
    expect(workspace.querySelector('.react-flow__controls')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '保存画布' })).not.toBeInTheDocument();
    const workflowCta = workspace.querySelector('.canvas-workflow-cta');
    expect(workflowCta).toHaveTextContent('变更工作流');
    expect(workspace.querySelector('.canvas-workflow-dock')).not.toBeInTheDocument();
    await userEvent.click(workflowCta as HTMLElement);
    expect(workspace.querySelector('.canvas-workflow-dock')).toBeInTheDocument();
    expect(await screen.findByRole('tab', { name: '分支' })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '工作区' })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '提交' })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '合并提案' })).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: '新建分支' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '收起工作流' }));
    expect(workspace.querySelector('.canvas-workflow-dock')).not.toBeInTheDocument();
    expect(screen.queryByText('本体对象类型')).not.toBeInTheDocument();
    expect(screen.queryByText('属性管理')).not.toBeInTheDocument();
    expect(screen.queryByText('链接类型')).not.toBeInTheDocument();
    expect(screen.queryByText('提案发布')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '编辑对象' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '删除对象' })).not.toBeInTheDocument();
  });

  it('creates a branch, records a canvas node change, commits it, and creates a merge proposal', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    let branchCreated = false;
    let committed = false;
    let committedDiffJson = '{}';
    let proposalCreated = false;
    vi.stubGlobal('crypto', { randomUUID: () => '00000000-0000-0000-0000-000000000901' });
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/projects/p1/ontology/object-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/canvas-layout')) return apiResponse({ projectId: 'p1', layoutJson: '{"nodes":[],"edges":[]}' });
      if (url.endsWith('/projects/p1/ontology/branches') && init?.method === 'POST') {
        branchCreated = true;
        return apiResponse({ id: 'b1', projectId: 'p1', name: 'feature/new-ontology', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-02T00:00:00', updatedAt: '2026-07-02T00:00:00' });
      }
      if (url.endsWith('/projects/p1/ontology/branches')) {
        return apiResponse(branchCreated ? [{ id: 'b1', projectId: 'p1', name: 'feature/new-ontology', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-02T00:00:00', updatedAt: '2026-07-02T00:00:00' }] : []);
      }
      if (url.endsWith('/projects/p1/ontology/branches/b1/commits') && init?.method === 'POST') {
        committed = true;
        committedDiffJson = JSON.parse(String(init.body)).diffJson;
        return apiResponse({ id: 'c1', projectId: 'p1', branchId: 'b1', commitNo: 1, title: '新增合同节点', diffJson: committedDiffJson, createdAt: '2026-07-02T00:01:00' });
      }
      if (url.endsWith('/projects/p1/ontology/branches/b1/commits')) {
        return apiResponse(committed ? [{ id: 'c1', projectId: 'p1', branchId: 'b1', commitNo: 1, title: '新增合同节点', diffJson: committedDiffJson, createdAt: '2026-07-02T00:01:00' }] : []);
      }
      if (url.endsWith('/projects/p1/ontology/branches/b1/proposal')) {
        proposalCreated = true;
        return apiResponse({ id: 'mp1', projectId: 'p1', branchId: 'b1', title: '合并合同模型', status: 'DRAFT', diffJson: '{}', createdAt: '2026-07-02T00:02:00', updatedAt: '2026-07-02T00:02:00' });
      }
      if (url.endsWith('/projects/p1/ontology/proposals')) {
        return apiResponse(proposalCreated ? [{ id: 'mp1', projectId: 'p1', branchId: 'b1', title: '合并合同模型', status: 'DRAFT', diffJson: '{}', createdAt: '2026-07-02T00:02:00', updatedAt: '2026-07-02T00:02:00' }] : []);
      }
      if (url.endsWith('/projects/p1/ontology/versions/latest')) return apiResponse({ id: 'v0', projectId: 'p1', versionNo: 0, schemaSnapshot: '{}', publishedAt: '2026-07-02T00:00:00' });
      return apiResponse([]);
    }));

    renderOntologyPage();

    const workspace = await screen.findByLabelText('画布建模工作区');
    await userEvent.click(workspace.querySelector('.canvas-workflow-cta') as HTMLElement);
    await userEvent.click(await screen.findByRole('button', { name: '新建分支' }));
    expect(await screen.findByText(/feature\/new-ontology/)).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '对象类型' }));
    expect(screen.getByRole('heading', { name: '新建对象类型' })).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: '新建节点' })).not.toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText('对象类型名称'));
    await userEvent.type(screen.getByLabelText('对象类型名称'), '合同');
    await userEvent.clear(screen.getByLabelText('标识符'));
    await userEvent.type(screen.getByLabelText('标识符'), 'contract');
    await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));
    await userEvent.click(screen.getByRole('button', { name: '自动布局' }));
    expect(workspace).toHaveTextContent('合同');

    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));
    expect(await screen.findByText('新增对象：合同')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('tab', { name: '提交' }));
    await userEvent.type(screen.getByLabelText('提交标题'), '新增合同节点');
    await userEvent.click(screen.getByRole('button', { name: '创建 commit' }));
    expect(await screen.findByText(/#1 新增合同节点/)).toBeInTheDocument();
    expect(workspace.querySelector('[data-id="00000000-0000-0000-0000-000000000901"]')).toHaveTextContent('合同');

    await userEvent.click(screen.getByRole('tab', { name: '合并提案' }));
    await userEvent.type(screen.getByLabelText('提案标题'), '合并合同模型');
    await userEvent.click(screen.getByRole('button', { name: '创建提案' }));

    expect(calls.some((call) => call.url.endsWith('/projects/p1/ontology/branches') && call.init?.method === 'POST')).toBe(true);
    expect(calls.some((call) => call.url.endsWith('/projects/p1/ontology/branches/b1/commits') && call.init?.method === 'POST')).toBe(true);
    expect(calls.some((call) => call.url.endsWith('/projects/p1/ontology/branches/b1/proposal') && call.init?.method === 'POST')).toBe(true);
  });

  it('edits canvas nodes properties and links with visible diffs', async () => {
    vi.stubGlobal('crypto', { randomUUID: vi.fn()
      .mockReturnValueOnce('00000000-0000-0000-0000-000000000901')
      .mockReturnValueOnce('00000000-0000-0000-0000-000000000902')
      .mockReturnValueOnce('00000000-0000-0000-0000-000000000903')
    });
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([{ id: 'customer', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'id', status: 'DRAFT' }]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer/properties')) {
        return apiResponse([{ id: 'prop1', projectId: 'p1', objectTypeId: 'customer', code: 'name', name: '客户姓名', dataType: 'string', required: false, ruleJson: '{}', sortOrder: 10 }]);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/canvas-layout')) return apiResponse({ projectId: 'p1', layoutJson: '{"nodes":[],"edges":[]}' });
      if (url.endsWith('/projects/p1/ontology/branches')) return apiResponse([{ id: 'b1', projectId: 'p1', name: 'feature/editing', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' }]);
      if (url.endsWith('/projects/p1/ontology/proposals')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/versions/latest')) return apiResponse({ id: 'v0', projectId: 'p1', versionNo: 0, schemaSnapshot: '{}', publishedAt: '2026-07-03T00:00:00' });
      if (url.endsWith('/projects/p1/ontology/branches/b1/commits')) return apiResponse([]);
      return apiResponse([]);
    }));

    renderOntologyPage();

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/editing'));
    fireEvent.click(await screen.findByText('客户'));
    await userEvent.clear(screen.getByLabelText('对象类型名称'));
    await userEvent.type(screen.getByLabelText('对象类型名称'), '企业客户');
    await userEvent.click(screen.getByRole('button', { name: '添加属性' }));
    await userEvent.type(screen.getByLabelText('属性名称'), '客户电话');
    await userEvent.clear(screen.getByLabelText('属性标识符'));
    await userEvent.type(screen.getByLabelText('属性标识符'), 'phone');
    await userEvent.click(screen.getByRole('button', { name: '保存属性' }));
    await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));

    await userEvent.click(screen.getByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    expect(await screen.findByText('修改对象：企业客户')).toBeInTheDocument();
    expect(await screen.findByText('新增属性：客户电话')).toBeInTheDocument();
    expect(screen.getByText('修改')).toBeInTheDocument();
  });

  it('does not mark unchanged properties when only object type fields are edited', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return apiResponse([{ id: 'customer', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'id', status: 'DRAFT' }]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types/customer/properties')) {
        return apiResponse([{ id: 'prop1', projectId: 'p1', objectTypeId: 'customer', code: 'name', name: '客户姓名', dataType: 'string', required: false, ruleJson: '{}', sortOrder: 10 }]);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/canvas-layout')) return apiResponse({ projectId: 'p1', layoutJson: '{"nodes":[],"edges":[]}' });
      if (url.endsWith('/projects/p1/ontology/branches')) return apiResponse([{ id: 'b1', projectId: 'p1', name: 'feature/editing', baseVersionNo: 0, status: 'OPEN', createdAt: '2026-07-03T00:00:00', updatedAt: '2026-07-03T00:00:00' }]);
      if (url.endsWith('/projects/p1/ontology/proposals')) return apiResponse([]);
      if (url.endsWith('/projects/p1/ontology/versions/latest')) return apiResponse({ id: 'v0', projectId: 'p1', versionNo: 0, schemaSnapshot: '{}', publishedAt: '2026-07-03T00:00:00' });
      if (url.endsWith('/projects/p1/ontology/branches/b1/commits')) return apiResponse([]);
      return apiResponse([]);
    }));

    renderOntologyPage();

    await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
    await userEvent.click(await screen.findByText('feature/editing'));
    fireEvent.click(await screen.findByText('客户'));
    await userEvent.clear(screen.getByLabelText('对象类型名称'));
    await userEvent.type(screen.getByLabelText('对象类型名称'), '企业客户');
    await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));

    await userEvent.click(screen.getByRole('tab', { name: '工作区' }));

    expect(await screen.findByText('修改对象：企业客户')).toBeInTheDocument();
    expect(screen.queryByText('修改属性：客户姓名')).not.toBeInTheDocument();
  });

  it('adds, updates, and removes members from the members page', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      return apiResponse([
        { id: 'm1', projectId: 'p1', userId: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', role: 'PROJECT_ADMIN' }
      ]);
    }));

    renderWithProviders(<MembersPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('管理项目成员与角色，角色决定成员在本项目内可执行的操作。')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '邀请成员' })).toBeInTheDocument();
    expect(screen.getByRole('table')).toHaveClass('table');
    expect(await screen.findByText('平台管理员')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '邀请成员' }));
    await userEvent.type(screen.getByLabelText(/用户账号/), 'analyst');
    await userEvent.selectOptions(screen.getByLabelText('新成员角色'), 'VIEWER');
    await userEvent.click(screen.getByRole('button', { name: '添加成员' }));

    const row = screen.getByRole('row', { name: /平台管理员/ });
    await userEvent.selectOptions(within(row).getByLabelText('成员角色'), 'VIEWER');
    await userEvent.click(within(row).getByRole('button', { name: '保存角色' }));
    await userEvent.click(within(row).getByRole('button', { name: '移除' }));

    const addCall = calls.find((call) => call.url.endsWith('/projects/p1/members') && call.init?.method === 'POST');
    expect(addCall).toBeDefined();
    expect(JSON.parse(String(addCall?.init?.body))).toMatchObject({ username: 'analyst', role: 'VIEWER' });
    expect(calls.some((call) => call.url.endsWith('/projects/p1/members/m1') && call.init?.method === 'PATCH')).toBe(true);
    expect(calls.some((call) => call.url.endsWith('/projects/p1/members/m1') && call.init?.method === 'DELETE')).toBe(true);
  });

  it('submits numeric-looking member accounts without UUID validation', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      return apiResponse([
        { id: 'm1', projectId: 'p1', userId: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', role: 'PROJECT_ADMIN' }
      ]);
    }));

    renderWithProviders(<MembersPage projectId="p1" permissions={adminPermissions} />);

    await screen.findByText('管理项目成员与角色，角色决定成员在本项目内可执行的操作。');
    await userEvent.click(screen.getByRole('button', { name: '邀请成员' }));
    await userEvent.type(screen.getByLabelText(/用户账号/), '1');
    await userEvent.click(screen.getByRole('button', { name: '添加成员' }));

    const addCall = calls.find((call) => call.url.endsWith('/projects/p1/members') && call.init?.method === 'POST');
    expect(addCall).toBeDefined();
    expect(JSON.parse(String(addCall?.init?.body))).toMatchObject({ username: '1', role: 'VIEWER' });
  });

  it('shows one error toast when inviting an unknown member account fails', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/members') && init?.method === 'POST') {
        return new Response(JSON.stringify({ success: false, message: 'System user not found', timestamp: '2026-07-02T00:00:00' }), {
          status: 404,
          headers: { 'Content-Type': 'application/json' }
        });
      }
      return apiResponse([
        { id: 'm1', projectId: 'p1', userId: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', role: 'PROJECT_ADMIN' }
      ]);
    }));

    renderWithProviders(<MembersPage projectId="p1" permissions={adminPermissions} />);

    await screen.findByText('管理项目成员与角色，角色决定成员在本项目内可执行的操作。');
    await userEvent.click(screen.getByRole('button', { name: '邀请成员' }));
    await userEvent.type(screen.getByLabelText(/用户账号/), 'missing-user');
    await userEvent.click(screen.getByRole('button', { name: '添加成员' }));

    const alerts = await screen.findAllByRole('alert');
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toHaveTextContent('System user not found');
  });

  it('disables member management controls without member manage permission', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse([
      { id: 'm1', projectId: 'p1', userId: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', role: 'PROJECT_ADMIN' }
    ])));

    renderWithProviders(<MembersPage projectId="p1" permissions={readOnlyPermissions} />);

    expect(await screen.findByText('管理项目成员与角色，角色决定成员在本项目内可执行的操作。')).toBeInTheDocument();
    expect(await screen.findByText('平台管理员')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '邀请成员' })).toBeDisabled();
    const row = screen.getByRole('row', { name: /平台管理员/ });
    expect(within(row).getByLabelText('成员角色')).toBeDisabled();
    expect(within(row).getByRole('button', { name: '保存角色' })).toBeDisabled();
    expect(within(row).getByRole('button', { name: '移除' })).toBeDisabled();
  });

  it('adds, edits, previews, and saves system menu items explicitly', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/system/menu-items') && init?.method === 'PUT') {
        return apiResponse(JSON.parse(String(init.body)).items);
      }
      return apiResponse([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 10 }
      ]);
    }));

    renderWithProviders(<MenuPage systemPermissions={['SYSTEM_MENU_MANAGE']} />);

    expect(await screen.findByText('实时预览')).toBeInTheDocument();
    expect((await screen.findAllByText('数据源')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('概览').length).toBeGreaterThan(0);
    await userEvent.click(screen.getByRole('button', { name: '新增菜单' }));
    fireEvent.change(screen.getByLabelText('菜单标识'), { target: { value: 'custom-report' } });
    fireEvent.change(screen.getByLabelText('菜单名称'), { target: { value: '自定义报表' } });
    fireEvent.change(screen.getByLabelText('路径'), { target: { value: 'future/report' } });
    fireEvent.change(screen.getByLabelText('图标'), { target: { value: 'circle' } });
    fireEvent.change(screen.getByLabelText('分组标识'), { target: { value: 'custom' } });
    fireEvent.change(screen.getByLabelText('分组名称'), { target: { value: '自定义' } });
    fireEvent.change(screen.getByLabelText('分组排序'), { target: { value: '80' } });
    fireEvent.change(screen.getByLabelText('菜单排序'), { target: { value: '10' } });
    await userEvent.click(screen.getByRole('button', { name: '保存菜单' }));

    await userEvent.click(screen.getByRole('button', { name: '编辑 数据源' }));
    fireEvent.change(screen.getByLabelText('菜单名称'), { target: { value: '数据连接' } });
    fireEvent.change(screen.getByLabelText('路径'), { target: { value: '/data-sources/connections' } });
    await userEvent.click(screen.getByRole('button', { name: '保存菜单' }));

    await userEvent.click(screen.getByRole('switch', { name: '启用 数据连接' }));
    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));

    const saveCall = calls.find((call) => call.url.endsWith('/system/menu-items') && call.init?.method === 'PUT');
    expect(saveCall).toBeDefined();
    const body = JSON.parse(String(saveCall?.init?.body));
    expect(body.items).toEqual(expect.arrayContaining([
      expect.objectContaining({ itemKey: 'custom-report', label: '自定义报表', path: '/future/report' }),
      expect.objectContaining({ itemKey: 'data-sources', label: '数据连接', path: '/data-sources/connections', enabled: false })
    ]));
  });

  it('rejects a reserved menu item key without crashing the menu settings page', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/system/menu-items') && init?.method === 'PUT') {
        return apiResponse(JSON.parse(String(init.body)).items);
      }
      return apiResponse([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 10 }
      ]);
    }));

    renderWithProviders(<MenuPage systemPermissions={['SYSTEM_MENU_MANAGE']} />);

    expect(await screen.findByText('实时预览')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '新增菜单' }));
    fireEvent.change(screen.getByLabelText('菜单标识'), { target: { value: 'oauth-clients' } });
    fireEvent.change(screen.getByLabelText('菜单名称'), { target: { value: 'OAuth 应用' } });
    fireEvent.change(screen.getByLabelText('路径'), { target: { value: '/system/oauth-clients' } });
    fireEvent.change(screen.getByLabelText('分组标识'), { target: { value: 'admin' } });
    fireEvent.change(screen.getByLabelText('分组名称'), { target: { value: '管理' } });
    await userEvent.click(screen.getByRole('button', { name: '保存菜单' }));

    expect(await screen.findByText('该菜单标识已被系统保留，不能作为自定义菜单项')).toBeInTheDocument();
    expect(screen.getByText('实时预览')).toBeInTheDocument();
    expect(screen.getByRole('dialog', { name: '新增菜单' })).toBeInTheDocument();
    expect(screen.queryByText('OAuth 应用')).not.toBeInTheDocument();
    expect(screen.queryByText('/system/oauth-clients')).not.toBeInTheDocument();
  });

  it('disables menu editing controls without menu manage permission', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      return apiResponse([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 10 }
      ]);
    }));

    renderWithProviders(<MenuPage systemPermissions={[]} />);

    expect(await screen.findByText('实时预览')).toBeInTheDocument();
    expect((await screen.findAllByText('数据源')).length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: '保存配置' })).toBeDisabled();
    const dataSourceSwitch = screen.getByRole('switch', { name: '启用 数据源' });
    expect(dataSourceSwitch).toBeDisabled();
    await userEvent.click(dataSourceSwitch);
    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));
    expect(calls.some((call) => call.url.endsWith('/system/menu-items') && call.init?.method === 'PUT')).toBe(false);
  });

  it('shows an error toast when saving menu settings fails', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/system/menu-items') && init?.method === 'PUT') {
        return new Response(JSON.stringify({ success: false, message: '没有权限保存菜单配置', timestamp: '2026-07-02T00:00:00' }), {
          status: 403,
          headers: { 'Content-Type': 'application/json' }
        });
      }
      return apiResponse([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 10 }
      ]);
    }));

    renderWithProviders(<MenuPage systemPermissions={['SYSTEM_MENU_MANAGE']} />);

    await screen.findByText('实时预览');
    await userEvent.click(screen.getByRole('button', { name: '保存配置' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('没有权限保存菜单配置');
  });

  it('filters audit events by event type and actor display name', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse([
      { id: 'a1', projectId: 'p1', actorId: '00000000-0000-0000-0000-000000000001', actorDisplayName: '平台管理员', eventType: 'PROJECT_MENU_UPDATED', resourceType: 'menu_item', payloadJson: '{}', createdAt: '2026-07-02T00:00:00' },
      { id: 'a2', projectId: 'p1', actorId: '00000000-0000-0000-0000-000000000002', actorDisplayName: '业务分析师', eventType: 'ONTOLOGY_OBJECT_TYPE_CREATED', resourceType: 'ontology_object_type', payloadJson: '{}', createdAt: '2026-07-02T00:01:00' }
    ])));

    renderWithProviders(<AuditPage projectId="p1" />);

    const auditList = await screen.findByRole('table', { name: '审计事件列表' });
    expect(auditList).toHaveClass('table');
    expect(await within(auditList).findByText('PROJECT_MENU_UPDATED')).toBeInTheDocument();
    expect(within(auditList).getByText('平台管理员')).toBeInTheDocument();
    expect(within(auditList).queryByText('00000000-0000-0000-0000-000000000001')).not.toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('事件类型'), 'ONTOLOGY_OBJECT_TYPE_CREATED');
    await userEvent.type(screen.getByLabelText('操作者'), '业务分析师');

    expect(within(auditList).queryByText('PROJECT_MENU_UPDATED')).not.toBeInTheDocument();
    expect(within(auditList).getByText('ONTOLOGY_OBJECT_TYPE_CREATED')).toBeInTheDocument();
    expect(within(auditList).getByText('业务分析师')).toBeInTheDocument();

    const inspector = screen.getByLabelText('审计事件详情');
    expect(within(inspector).getByRole('heading', { name: 'ONTOLOGY_OBJECT_TYPE_CREATED' })).toBeInTheDocument();
    expect(within(inspector).getByText('业务分析师')).toBeInTheDocument();
  });

  it('searches members and filters by role chip on the members page', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse([
      { id: 'm1', projectId: 'p1', userId: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', role: 'PROJECT_ADMIN' },
      { id: 'm2', projectId: 'p1', userId: 'u2', username: 'analyst', displayName: '风控分析师', email: 'analyst@local', role: 'ANALYST' }
    ])));

    renderWithProviders(<MembersPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('平台管理员')).toBeInTheDocument();
    expect(screen.getByText('风控分析师')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'ANALYST' }));
    expect(screen.queryByText('平台管理员')).not.toBeInTheDocument();
    expect(screen.getByText('风控分析师')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /全部/ }));
    await userEvent.type(screen.getByLabelText('搜索成员'), 'admin');
    expect(screen.getByText('平台管理员')).toBeInTheDocument();
    expect(screen.queryByText('风控分析师')).not.toBeInTheDocument();
  });

  it('searches and filters menu configuration items while keeping live preview intact', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse([
      { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
      { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: false, fixed: false, sortOrder: 10 }
    ])));

    renderWithProviders(<MenuPage systemPermissions={['SYSTEM_MENU_MANAGE']} />);

    expect(await screen.findByRole('button', { name: '未启用 1' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '未启用 1' }));
    expect(screen.getByRole('button', { name: '编辑 数据源' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '编辑 工作台' })).not.toBeInTheDocument();
    // 左侧实时预览不受右侧筛选影响
    expect(screen.getByText('工作台')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '全部 2' }));
    await userEvent.type(screen.getByLabelText('搜索菜单项'), '/home');
    expect(screen.getByRole('button', { name: '编辑 工作台' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '编辑 数据源' })).not.toBeInTheDocument();
  });
});

function renderOntologyPage() {
  return renderWithProviders(
    <UnsavedChangesProvider>
      <OntologyPage projectId="p1" permissions={adminPermissions} />
    </UnsavedChangesProvider>
  );
}
