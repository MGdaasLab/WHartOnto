import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App } from './App';
import type { ProjectPermission } from './api/types';
import { apiResponse, projectAccess, renderWithProviders } from './test/testUtils';

function unauthorized() {
  return new Response(JSON.stringify({
    success: false,
    errorCode: 'AUTH_SESSION_INVALID',
    message: 'Unauthorized',
    timestamp: '2026-07-17T00:00:00'
  }), {
    status: 401,
    headers: { 'Content-Type': 'application/json' }
  });
}

describe('App authentication', () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('clears the active shell when a protected request returns 401', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/auth/me')) {
        return apiResponse({
          user: {
            id: 'u1', username: 'admin', displayName: '平台管理员',
            email: 'admin@local'
          },
          systemRole: 'SYSTEM_ADMIN',
          systemPermissions: [],
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/system/menu-items')) return unauthorized();
      if (url.endsWith('/auth/config')) {
        return apiResponse({
          strategy: 'LOCAL',
          loginPath: '/api/v1/auth/session',
          logoutPath: '/api/v1/auth/session'
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    expect(await screen.findByRole('heading', { name: 'WHartOnto' }))
      .toBeInTheDocument();
    await waitFor(() => {
      expect(screen.queryByRole('navigation', { name: '主导航' }))
        .not.toBeInTheDocument();
    });
  });

  it('logs in and authenticates with a cookie session on project API calls', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session') && init?.method === 'POST') {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          systemRole: 'SYSTEM_ADMIN',
          systemPermissions: ['SYSTEM_USER_MANAGE', 'SYSTEM_MENU_MANAGE'],
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/auth/session') && init?.method === 'DELETE') {
        return apiResponse(null);
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([
          {
            itemKey: 'home',
            label: '工作台',
            path: '/home',
            iconKey: 'home',
            groupKey: 'overview',
            groupLabel: '概览',
            groupSortOrder: 10,
            enabled: true,
            fixed: true,
            sortOrder: 10
          },
          {
            itemKey: 'data-sources',
            label: '数据源',
            path: '/data-sources',
            iconKey: 'database',
            groupKey: 'data',
            groupLabel: '数据',
            groupSortOrder: 20,
            enabled: true,
            fixed: false,
            sortOrder: 10
          },
          {
            itemKey: 'audit-events',
            label: '审计日志',
            path: '/audit-events',
            iconKey: 'shield-check',
            groupKey: 'admin',
            groupLabel: '管理',
            groupSortOrder: 50,
            enabled: true,
            fixed: true,
            sortOrder: 30
          }
        ]);
      }
      if (url.endsWith('/projects/p1/audit-events')) {
        return apiResponse([
          { id: 'a1', projectId: 'p1', actorId: 'u1', actorDisplayName: '平台管理员', eventType: 'PROJECT_MENU_UPDATED', resourceType: 'menu_item', payloadJson: '{}', createdAt: '2026-07-02T00:00:00' }
        ]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types') || url.endsWith('/projects/p1/members') || url.endsWith('/projects/p1/ontology/proposals')) {
        return apiResponse([]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    expect(await screen.findByRole('heading', { name: 'WHartOnto' })).toBeInTheDocument();
    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: '主导航' })).toBeInTheDocument();
    expect(screen.getByText('概览')).toBeInTheDocument();
    expect(screen.getByText('系统管理')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /菜单设置/ })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: /数据源/ }));
    expect(await screen.findByRole('heading', { level: 1, name: '数据源' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: '审计日志' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('link', { name: /审计日志/ }));
    expect(await screen.findByRole('heading', { level: 1, name: '审计日志' })).toBeInTheDocument();
    const auditTable = await screen.findByRole('table', { name: '审计事件列表' });
    expect(within(auditTable).getByText('PROJECT_MENU_UPDATED')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /用户管理/ })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /AI 模型配置/ })).not.toBeInTheDocument();
    expect(screen.getAllByText('通用经营项目').length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: /平台管理员/ })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /平台管理员/ }));
    await userEvent.click(screen.getByRole('menuitem', { name: '个人资料' }));
    expect(await screen.findByRole('heading', { level: 1, name: '个人设置' })).toBeInTheDocument();
    const systemMenuCall = calls.find((call) => call.url.endsWith('/system/menu-items'));
    expect((systemMenuCall?.init?.headers as Record<string, string>).Authorization).toBeUndefined();
    expect(systemMenuCall?.init?.credentials).toBe('include');
  });

  it('renders an explicit initial route', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session')) {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          systemRole: 'SYSTEM_ADMIN',
          systemPermissions: ['SYSTEM_USER_MANAGE'],
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/auth/profile')) {
        return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />, { initialEntries: ['/profile'] });

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(await screen.findByRole('heading', { level: 1, name: '个人设置' })).toBeInTheDocument();
  });

  it('keeps the selected project after the app reloads', async () => {
    const projects = [
      projectAccess(),
      projectAccess({ id: 'p2', code: 'drp', name: '穿透监管项目' })
    ];
    let authenticated = false;
    const mePayload = {
      user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
      systemRole: 'SYSTEM_ADMIN',
      systemPermissions: ['SYSTEM_USER_MANAGE'],
      projects
    };
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/auth/me')) {
        return authenticated ? apiResponse(mePayload) : unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session') && init?.method === 'POST') {
        authenticated = true;
        return apiResponse(mePayload);
      }
      if (url.endsWith('/auth/session') && init?.method === 'DELETE') {
        authenticated = false;
        return apiResponse(null);
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([
          {
            itemKey: 'home',
            label: '工作台',
            path: '/home',
            iconKey: 'home',
            groupKey: 'overview',
            groupLabel: '概览',
            groupSortOrder: 10,
            enabled: true,
            fixed: true,
            sortOrder: 10
          }
        ]);
      }
      if (url.includes('/ontology/object-types') || url.includes('/members') || url.includes('/ontology/proposals')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p2/switch')) {
        return apiResponse(null);
      }
      return apiResponse([]);
    }));

    const firstRender = renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));
    await screen.findByRole('heading', { level: 1, name: '工作台' });

    await userEvent.selectOptions(screen.getByRole('combobox', { name: '当前项目' }), 'p2');
    expect(screen.getByRole('combobox', { name: '当前项目' })).toHaveValue('p2');
    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p2/switch') && call.init?.method === 'POST')).toBe(true);
    });

    firstRender.unmount();
    renderWithProviders(<App />);

    expect(await screen.findByRole('combobox', { name: '当前项目' })).toHaveValue('p2');
    expect(screen.getByText('系统管理')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /用户管理/ })).toBeInTheDocument();
    expect(calls.filter((call) => call.url.endsWith('/system/menu-items')).length).toBeGreaterThan(0);
    expect(screen.queryByRole('link', { name: /AI 模型配置/ })).not.toBeInTheDocument();
  });

  it('hides system management navigation without system permissions', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session')) {
        return apiResponse({
          user: { id: 'u2', username: 'analyst', displayName: '业务分析师', email: 'analyst@local' },
          systemRole: 'USER',
          systemPermissions: [],
          projects: [projectAccess({ role: 'ANALYST' })]
        });
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([]);
      }
      if (url.endsWith('/projects/p1/ontology/object-types') || url.endsWith('/projects/p1/members') || url.endsWith('/projects/p1/ontology/proposals')) {
        return apiResponse([]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'analyst');
    await userEvent.type(screen.getByLabelText('密码'), 'analyst');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();
    expect(screen.queryByText('系统管理')).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /用户管理/ })).not.toBeInTheDocument();
  });

  it('creates a project from the project picker menu and selects it', async () => {
    const createdProject = projectAccess({ id: 'p3', code: 'new-retail', name: '新零售项目' });
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session')) {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/projects') && init?.method === 'POST') {
        return apiResponse({ id: 'p3', code: 'new-retail', name: '新零售项目', status: 'ACTIVE' });
      }
      if (url.endsWith('/projects') && !init?.method) {
        return apiResponse([projectAccess(), createdProject]);
      }
      if (url.endsWith('/projects/p3/switch')) {
        return apiResponse(null);
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));
    await screen.findByRole('heading', { level: 1, name: '工作台' });

    await userEvent.click(screen.getByRole('button', { name: '当前项目：通用经营项目' }));
    await userEvent.click(screen.getByRole('button', { name: '新建项目' }));
    await userEvent.type(screen.getByLabelText('项目名称'), '新零售项目');
    await userEvent.type(screen.getByLabelText('项目编码'), 'new-retail');
    await userEvent.click(screen.getByRole('button', { name: '创建项目' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects') && call.init?.method === 'POST')).toBe(true);
    });
    await waitFor(() => {
      expect(screen.getByRole('button', { name: '当前项目：新零售项目' })).toBeInTheDocument();
    });
    expect(calls.some((call) => call.url.endsWith('/projects/p3/switch') && call.init?.method === 'POST')).toBe(true);
  });

  it('shows project settings navigation and refreshes the shell after editing a project', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session')) {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          systemRole: 'USER',
          systemPermissions: [],
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([
          { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
          { itemKey: 'project-settings', label: '项目设置', path: '/project-settings', iconKey: 'settings', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: true, sortOrder: 20 }
        ]);
      }
      if (url.endsWith('/projects/p1') && init?.method === 'PATCH') {
        return apiResponse({ id: 'p1', code: 'general-next', name: '经营项目设置', description: '更新后的描述', status: 'ACTIVE' });
      }
      if (url.endsWith('/projects') && !init?.method) {
        return apiResponse([projectAccess({ code: 'general-next', name: '经营项目设置', description: '更新后的描述' })]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    await userEvent.click(await screen.findByRole('link', { name: /项目设置/ }));
    expect(await screen.findByRole('heading', { level: 1, name: '项目设置' })).toBeInTheDocument();

    await userEvent.clear(screen.getByLabelText('项目名称'));
    await userEvent.type(screen.getByLabelText('项目名称'), '经营项目设置');
    await userEvent.clear(screen.getByLabelText('项目编码'));
    await userEvent.type(screen.getByLabelText('项目编码'), 'general-next');
    await userEvent.click(screen.getByRole('button', { name: '保存设置' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1') && call.init?.method === 'PATCH')).toBe(true);
    });
    expect(await screen.findByRole('button', { name: '当前项目：经营项目设置' })).toBeInTheDocument();
  });

  it('switches to another project after soft deleting the selected project', async () => {
    const projects = [
      projectAccess(),
      projectAccess({ id: 'p2', code: 'backup', name: '备用项目' })
    ];
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session')) {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          systemRole: 'USER',
          systemPermissions: [],
          projects
        });
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([
          { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
          { itemKey: 'project-settings', label: '项目设置', path: '/project-settings', iconKey: 'settings', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: true, sortOrder: 20 }
        ]);
      }
      if (url.endsWith('/projects/p1') && init?.method === 'DELETE') {
        return apiResponse(null);
      }
      if (url.endsWith('/projects') && !init?.method) {
        return apiResponse([projects[1]]);
      }
      if (url.endsWith('/projects/p2/switch')) {
        return apiResponse(null);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    await userEvent.click(await screen.findByRole('link', { name: /项目设置/ }));
    await userEvent.click(screen.getByRole('button', { name: '删除项目' }));
    await userEvent.type(screen.getByLabelText('输入项目名称确认'), '通用经营项目');
    await userEvent.click(screen.getByRole('button', { name: '确认删除' }));

    await waitFor(() => {
      expect(calls.some((call) => call.url.endsWith('/projects/p1') && call.init?.method === 'DELETE')).toBe(true);
    });
    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '当前项目：备用项目' })).toBeInTheDocument();
    expect(calls.some((call) => call.url.endsWith('/projects/p2/switch') && call.init?.method === 'POST')).toBe(true);
  });

  it('redirects away from AI provider config without AI_CONFIG_READ and never requests provider data', async () => {
    window.history.replaceState({}, '', '/ai/providers');
    const calls: Array<string> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      calls.push(url);
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      }
      if (url.endsWith('/auth/session')) {
        return apiResponse({
          user: { id: 'u2', username: 'viewer', displayName: '只读成员', email: 'viewer@local' },
          systemRole: 'USER',
          systemPermissions: [],
          projects: [projectAccess({ permissions: readOnlyProjectPermissionsWithoutAiRead() })]
        });
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'viewer');
    await userEvent.type(screen.getByLabelText('密码'), 'viewer');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));

    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'AI 供应商配置' })).not.toBeInTheDocument();
    expect(calls.some((url) => url.endsWith('/projects/p1/ai/providers'))).toBe(false);
  });

  it('guards project changes from the unsaved canvas', async () => {
    const fetch = stubUnsavedCanvasAppApi();
    await loginAndCreateUnsavedCanvasChange();

    await userEvent.selectOptions(screen.getByRole('combobox', { name: '当前项目' }), 'p2');

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.getByRole('combobox', { name: '当前项目' })).toHaveValue('p1');
    expect(findProjectSwitchCall(fetch, 'p2')).toBeUndefined();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    await waitFor(() => expect(screen.getByRole('combobox', { name: '当前项目' })).toHaveValue('p2'));
    expect(findProjectSwitchCall(fetch, 'p2')).toBeDefined();
  });

  it('guards profile navigation from the unsaved canvas', async () => {
    stubUnsavedCanvasAppApi();
    await loginAndCreateUnsavedCanvasChange();

    await userEvent.click(screen.getByRole('button', { name: /用户菜单：平台管理员/ }));
    await userEvent.click(screen.getByRole('menuitem', { name: '个人资料' }));

    expect(await screen.findByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 1, name: '个人设置' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(await screen.findByRole('heading', { level: 1, name: '个人设置' })).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('guards logout from the unsaved canvas', async () => {
    stubUnsavedCanvasAppApi();
    await loginAndCreateUnsavedCanvasChange();

    await userEvent.click(screen.getByRole('button', { name: /用户菜单：平台管理员/ }));
    await userEvent.click(screen.getByRole('menuitem', { name: '注销' }));

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'WHartOnto' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(await screen.findByRole('heading', { name: 'WHartOnto' })).toBeInTheDocument();
  });

  it('returns to the login page on logout', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        return apiResponse({
          strategy: 'LOCAL',
          loginPath: '/api/v1/auth/session',
          logoutPath: '/api/v1/auth/session',
          loginMethod: 'PASSWORD'
        });
      }
      if (url.endsWith('/auth/session') && init?.method === 'POST') {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          systemRole: 'SYSTEM_ADMIN',
          systemPermissions: ['SYSTEM_USER_MANAGE'],
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/auth/session') && init?.method === 'DELETE') {
        return apiResponse(null);
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([
          {
            itemKey: 'home',
            label: '工作台',
            path: '/home',
            iconKey: 'home',
            groupKey: 'overview',
            groupLabel: '概览',
            groupSortOrder: 10,
            enabled: true,
            fixed: true,
            sortOrder: 10
          }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));
    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /用户菜单：平台管理员/ }));
    await userEvent.click(screen.getByRole('menuitem', { name: '注销' }));

    expect(await screen.findByRole('heading', { name: 'WHartOnto' })).toBeInTheDocument();
    expect(await screen.findByLabelText('用户名')).toBeInTheDocument();
  });

  it('guards sidebar navigation from the unsaved canvas', async () => {
    stubUnsavedCanvasAppApi();
    await loginAndCreateUnsavedCanvasChange();

    await userEvent.click(screen.getByRole('link', { name: /工作台/ }));

    expect(screen.getByRole('dialog', { name: '未提交的建模变更' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 1, name: '工作台' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '丢弃并继续' }));

    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();
    expect(screen.queryByRole('dialog', { name: '未提交的建模变更' })).not.toBeInTheDocument();
  });

  it('finishes DELETE /auth/session before remounting LoginPage and fetching /auth/config on logout', async () => {
    const events: string[] = [];
    let loggedOut = false;
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/me')) {
        return unauthorized();
      }
      if (url.includes('/auth/config')) {
        events.push('config');
        if (events.includes('logout-start') && !loggedOut) {
          return new Response(
            JSON.stringify({ success: false, errorCode: 'AUTH_SESSION_INVALID', message: 'Authentication session is invalid', timestamp: '2026-11-30T00:00:00' }),
            { status: 401, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return apiResponse({
          strategy: 'LOCAL',
          loginPath: '/api/v1/auth/session',
          logoutPath: '/api/v1/auth/session',
          loginMethod: 'PASSWORD'
        });
      }
      if (url.endsWith('/auth/session') && init?.method === 'POST') {
        return apiResponse({
          user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
          systemRole: 'SYSTEM_ADMIN',
          systemPermissions: [],
          projects: [projectAccess()]
        });
      }
      if (url.endsWith('/auth/session') && init?.method === 'DELETE') {
        events.push('logout-start');
        await new Promise((resolve) => setTimeout(resolve, 25));
        loggedOut = true;
        events.push('logout-end');
        return apiResponse(null);
      }
      if (url.endsWith('/system/menu-items')) {
        return apiResponse([
          { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<App />);

    await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
    await userEvent.type(screen.getByLabelText('密码'), 'admin');
    await userEvent.click(screen.getByRole('button', { name: '登录' }));
    expect(await screen.findByRole('heading', { level: 1, name: '工作台' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /用户菜单：平台管理员/ }));
    await userEvent.click(screen.getByRole('menuitem', { name: '注销' }));

    expect(await screen.findByLabelText('用户名')).toBeInTheDocument();
    expect(screen.queryByText('Authentication session is invalid')).not.toBeInTheDocument();
    expect(events.slice(events.indexOf('logout-start'))).toEqual(['logout-start', 'logout-end', 'config']);
  });
});

function stubUnsavedCanvasAppApi() {
  const projects = [
    projectAccess(),
    projectAccess({ id: 'p2', code: 'drp', name: '穿透监管项目' })
  ];
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (url.endsWith('/auth/me')) {
      return unauthorized();
    }
    const projectId = url.match(/\/projects\/(p\d+)/)?.[1] ?? 'p1';
    if (url.includes('/auth/config')) {
      return apiResponse({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
    }
    if (url.endsWith('/auth/session') && init?.method === 'DELETE') {
      return apiResponse(null);
    }
    if (url.endsWith('/auth/session')) {
      return apiResponse({
        user: { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' },
        systemRole: 'USER',
        systemPermissions: [],
        projects
      });
    }
    if (url.endsWith('/auth/profile')) {
      return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
    }
    if (url.endsWith('/system/menu-items')) {
      return apiResponse([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'canvas', label: '本体建模', path: '/ontology/canvas', iconKey: 'canvas', groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, enabled: true, fixed: true, sortOrder: 10 }
      ]);
    }
    if (url.endsWith('/ontology/object-types') || url.endsWith('/ontology/link-types') || url.endsWith('/ontology/proposals')) {
      return apiResponse([]);
    }
    if (url.endsWith('/ontology/canvas-layout')) {
      return apiResponse({ projectId, layoutJson: JSON.stringify({ nodes: [], edges: [] }) });
    }
    if (url.endsWith('/ai/model-options')) {
      return apiResponse({ projectId, defaultModelId: undefined, models: [] });
    }
    if (url.endsWith('/ontology/branches')) {
      return apiResponse([openOntologyBranch(projectId)]);
    }
    if (url.includes('/ontology/branches/b1/commits')) {
      return apiResponse([]);
    }
    if (url.includes('/ai/modeling/conversations/latest')) {
      return apiResponse(null);
    }
    if (url.endsWith('/ontology/versions/latest')) {
      return apiResponse({ id: 'v0', projectId, versionNo: 0, schemaSnapshot: '{}', publishedAt: '2026-07-03T00:00:00' });
    }
    if (url.endsWith('/switch') && init?.method === 'POST') {
      return apiResponse(null);
    }
    return apiResponse([]);
  });
  vi.stubGlobal('fetch', fetch);
  return fetch;
}

async function loginAndCreateUnsavedCanvasChange() {
  renderWithProviders(<App />);

  await userEvent.type(await screen.findByLabelText('用户名'), 'admin');
  await userEvent.type(screen.getByLabelText('密码'), 'admin');
  await userEvent.click(screen.getByRole('button', { name: '登录' }));
  await userEvent.click(await screen.findByRole('link', { name: /本体建模/ }));
  await userEvent.click(await screen.findByRole('button', { name: '打开变更工作流' }));
  await userEvent.click(await screen.findByText('feature/app-guard'));
  await userEvent.click(screen.getByRole('button', { name: '对象类型' }));
  await userEvent.click(screen.getByRole('button', { name: '保存对象类型' }));

  expect(await screen.findByText('1 个未提交变更 · OPEN')).toBeInTheDocument();
}

function openOntologyBranch(projectId: string) {
  return {
    id: 'b1',
    projectId,
    name: 'feature/app-guard',
    baseVersionNo: 0,
    status: 'OPEN',
    createdAt: '2026-07-03T00:00:00',
    updatedAt: '2026-07-03T00:00:00'
  };
}

function findProjectSwitchCall(fetch: ReturnType<typeof stubUnsavedCanvasAppApi>, projectId: string) {
  return fetch.mock.calls.find(([input, init]) => (
    String(input).endsWith(`/projects/${projectId}/switch`)
    && (init as RequestInit | undefined)?.method === 'POST'
  ));
}

function readOnlyProjectPermissionsWithoutAiRead(): ProjectPermission[] {
  return ['PROJECT_READ', 'MEMBER_READ', 'ONTOLOGY_READ'];
}
