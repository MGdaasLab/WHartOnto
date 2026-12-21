import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { apiResponse, renderWithProviders } from '../test/testUtils';
import { SystemUsersPage } from './SystemUsersPage';

describe('SystemUsersPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('lists, creates, and updates system users', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/system/users') && init?.method === 'POST') {
        return apiResponse({
          id: 'u3',
          username: 'operator',
          displayName: '运营人员',
          email: 'operator@local',
          status: 'ACTIVE',
          systemRole: 'USER',
          createdAt: '2026-07-06T00:00:00',
          updatedAt: '2026-07-06T00:00:00'
        });
      }
      if (url.endsWith('/system/users/u2') && init?.method === 'PATCH') {
        return apiResponse({
          id: 'u2',
          username: 'analyst',
          displayName: '业务分析师',
          email: 'analyst@local',
          status: 'DISABLED',
          systemRole: 'SYSTEM_AUDITOR',
          createdAt: '2026-07-06T00:00:00',
          updatedAt: '2026-07-06T00:01:00'
        });
      }
      if (url.endsWith('/system/users')) {
        return apiResponse([
          {
            id: 'u1',
            username: 'admin',
            displayName: '平台管理员',
            email: 'admin@local',
            status: 'ACTIVE',
            systemRole: 'SYSTEM_ADMIN',
            createdAt: '2026-07-06T00:00:00',
            updatedAt: '2026-07-06T00:00:00'
          },
          {
            id: 'u2',
            username: 'analyst',
            displayName: '业务分析师',
            email: 'analyst@local',
            status: 'ACTIVE',
            systemRole: 'USER',
            createdAt: '2026-07-06T00:00:00',
            updatedAt: '2026-07-06T00:00:00'
          }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<SystemUsersPage />);

    // 标题由外层页面壳渲染，这里断言页头说明与表格内容
    expect(await screen.findByText(/共 \d+ 个账号/)).toBeInTheDocument();
    expect(await screen.findByDisplayValue('平台管理员')).toBeInTheDocument();
    expect(screen.getAllByText('SYSTEM_ADMIN').length).toBeGreaterThan(0);

    await userEvent.click(screen.getByRole('button', { name: '新增用户' }));
    const dialog = screen.getByRole('dialog', { name: '新增用户' });
    await userEvent.type(within(dialog).getByLabelText('用户名'), 'operator');
    await userEvent.type(within(dialog).getByLabelText('显示名称'), '运营人员');
    await userEvent.type(within(dialog).getByLabelText('邮箱'), 'operator@local');
    await userEvent.type(within(dialog).getByLabelText('初始密码'), 'operator123');
    await userEvent.selectOptions(within(dialog).getByLabelText('系统角色'), 'USER');
    await userEvent.click(within(dialog).getByRole('button', { name: '创建用户' }));

    const analystRow = screen.getByDisplayValue('业务分析师').closest('tr') as HTMLElement;
    await userEvent.selectOptions(within(analystRow).getByLabelText('账号状态'), 'DISABLED');
    await userEvent.selectOptions(within(analystRow).getByLabelText('系统角色'), 'SYSTEM_AUDITOR');
    await userEvent.click(within(analystRow).getByRole('button', { name: '保存' }));

    expect(calls.some((call) => call.url.endsWith('/system/users') && call.init?.method === 'POST')).toBe(true);
    expect(calls.some((call) => call.url.endsWith('/system/users/u2') && call.init?.method === 'PATCH')).toBe(true);
  });

  it('resets a user password through the admin endpoint', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/system/users/u2/password-reset') && init?.method === 'POST') {
        return apiResponse(null);
      }
      if (url.endsWith('/system/users')) {
        return apiResponse([
          {
            id: 'u2',
            username: 'analyst',
            displayName: '业务分析师',
            email: 'analyst@local',
            status: 'ACTIVE',
            systemRole: 'USER',
            createdAt: '2026-07-06T00:00:00',
            updatedAt: '2026-07-06T00:00:00'
          }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<SystemUsersPage />);

    const row = (await screen.findByDisplayValue('业务分析师')).closest('tr') as HTMLElement;
    await userEvent.click(within(row).getByRole('button', { name: '重置密码' }));

    const dialog = screen.getByRole('dialog', { name: /重置密码：analyst/ });
    await userEvent.type(within(dialog).getByLabelText('新密码'), 'fresh-secret-1');
    await userEvent.type(within(dialog).getByLabelText('确认新密码'), 'fresh-secret-1');
    await userEvent.click(within(dialog).getByRole('button', { name: '确认重置' }));

    const resetCall = calls.find((call) => call.url.endsWith('/system/users/u2/password-reset'));
    expect(resetCall?.init?.method).toBe('POST');
    expect(String(resetCall?.init?.body)).toContain('fresh-secret-1');
  });

  it('rejects mismatched confirmation password locally without calling the API', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/system/users')) {
        return apiResponse([
          {
            id: 'u2',
            username: 'analyst',
            displayName: '业务分析师',
            email: 'analyst@local',
            status: 'ACTIVE',
            systemRole: 'USER',
            createdAt: '2026-07-06T00:00:00',
            updatedAt: '2026-07-06T00:00:00'
          }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<SystemUsersPage />);

    const row = (await screen.findByDisplayValue('业务分析师')).closest('tr') as HTMLElement;
    await userEvent.click(within(row).getByRole('button', { name: '重置密码' }));

    const dialog = screen.getByRole('dialog', { name: /重置密码：analyst/ });
    await userEvent.type(within(dialog).getByLabelText('新密码'), 'fresh-secret-1');
    await userEvent.type(within(dialog).getByLabelText('确认新密码'), 'different-secret');
    await userEvent.click(within(dialog).getByRole('button', { name: '确认重置' }));

    expect(await screen.findByText('两次输入的新密码不一致')).toBeInTheDocument();
    expect(calls.some((call) => call.url.includes('/password-reset'))).toBe(false);
  });

  it('disables the reset button for accounts without a local credential', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/system/users')) {
        return apiResponse([
          {
            id: 'u3',
            username: 'ldap:alice',
            displayName: 'LDAP 目录用户',
            email: undefined,
            status: 'ACTIVE',
            systemRole: 'USER',
            hasLocalCredential: false,
            createdAt: '2026-07-06T00:00:00',
            updatedAt: '2026-07-06T00:00:00'
          }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<SystemUsersPage />);

    const row = (await screen.findByText('ldap:alice')).closest('tr') as HTMLElement;
    const resetButton = within(row).getByRole('button', { name: '重置密码' });
    expect(resetButton).toBeDisabled();
    expect(resetButton).toHaveAttribute('title', '该账号使用 SSO 登录，没有本地密码可重置');
    expect(calls.some((call) => call.url.includes('/password-reset'))).toBe(false);
  });

  it('filters system users by keyword and role/status filter pills', async () => {
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/system/users')) {
        return apiResponse([
          {
            id: 'u1',
            username: 'admin',
            displayName: '平台管理员',
            email: 'admin@local',
            status: 'ACTIVE',
            systemRole: 'SYSTEM_ADMIN',
            createdAt: '2026-07-02T00:00:00',
            updatedAt: '2026-07-02T00:00:00'
          },
          {
            id: 'u2',
            username: 'auditor',
            displayName: '合规审计员',
            email: 'auditor@local',
            status: 'DISABLED',
            systemRole: 'SYSTEM_AUDITOR',
            createdAt: '2026-07-02T00:01:00',
            updatedAt: '2026-07-02T00:01:00'
          }
        ]);
      }
      return apiResponse([]);
    }));

    renderWithProviders(<SystemUsersPage />);

    expect(await screen.findByDisplayValue('平台管理员')).toBeInTheDocument();
    expect(screen.getByDisplayValue('合规审计员')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '停用 1' }));
    expect(screen.queryByDisplayValue('平台管理员')).not.toBeInTheDocument();
    expect(screen.getByDisplayValue('合规审计员')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: '全部 2' }));
    await userEvent.type(screen.getByLabelText('搜索系统用户'), 'admin@local');
    expect(screen.getByDisplayValue('平台管理员')).toBeInTheDocument();
    expect(screen.queryByDisplayValue('合规审计员')).not.toBeInTheDocument();
  });
});
