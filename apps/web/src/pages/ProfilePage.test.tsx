import { cleanup, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { apiResponse, renderWithProviders } from '../test/testUtils';
import { ProfilePage } from './ProfilePage';
import { ProfileAuthorizedAppsCard } from './ProfileAuthorizedAppsCard';

describe('ProfilePage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('loads and saves current user profile', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    const onProfileUpdated = vi.fn();
    const avatarUrl = 'data:image/png;base64,YXZhdGFy';
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/auth/profile') && init?.method === 'PATCH') {
        return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员新名', email: 'admin.new@local', avatarUrl });
      }
      if (url.endsWith('/auth/profile')) {
        return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
      }
      return apiResponse(null);
    }));

    renderWithProviders(
      <ProfilePage
        currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' }}
        onProfileUpdated={onProfileUpdated}
        onPasswordChanged={vi.fn()}
      />
    );

    await screen.findByDisplayValue('平台管理员');
    await userEvent.clear(screen.getByLabelText('显示名称'));
    await userEvent.type(screen.getByLabelText('显示名称'), '平台管理员新名');
    await userEvent.clear(screen.getByLabelText('邮箱'));
    await userEvent.type(screen.getByLabelText('邮箱'), 'admin.new@local');
    await userEvent.upload(screen.getByLabelText('上传头像'), new File(['avatar'], 'avatar.png', { type: 'image/png' }));
    expect(await screen.findByRole('img', { name: '当前头像' })).toHaveAttribute('src', avatarUrl);
    await userEvent.click(screen.getByRole('button', { name: '保存资料' }));

    await waitFor(() => expect(onProfileUpdated).toHaveBeenCalledWith({
      id: 'u1',
      username: 'admin',
      displayName: '平台管理员新名',
      email: 'admin.new@local',
      avatarUrl
    }));
    const patchCall = calls.find((call) => call.url.endsWith('/auth/profile') && call.init?.method === 'PATCH');
    expect(JSON.parse(String(patchCall?.init?.body))).toEqual({
      displayName: '平台管理员新名',
      email: 'admin.new@local',
      avatarUrl
    });
  });

  it('rejects unsupported avatar files before saving', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    const user = userEvent.setup({ applyAccept: false });
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
    }));

    renderWithProviders(
      <ProfilePage
        currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' }}
        onProfileUpdated={vi.fn()}
        onPasswordChanged={vi.fn()}
      />
    );

    await user.upload(screen.getByLabelText('上传头像'), new File(['hello'], 'note.txt', { type: 'text/plain' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('头像仅支持 PNG、JPG 或 WebP');
    expect(calls.some((call) => call.url.endsWith('/auth/profile') && call.init?.method === 'PATCH')).toBe(false);
  });

  it('blocks mismatched password confirmation without an API call', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      calls.push({ url: String(input), init });
      return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
    }));

    renderWithProviders(
      <ProfilePage
        currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' }}
        onProfileUpdated={vi.fn()}
        onPasswordChanged={vi.fn()}
      />
    );

    await userEvent.type(screen.getByLabelText('旧密码'), 'admin');
    await userEvent.type(screen.getByLabelText('新密码'), 'new-secret');
    await userEvent.type(screen.getByLabelText('确认新密码'), 'different-secret');
    await userEvent.click(screen.getByRole('button', { name: '修改密码' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('两次输入的新密码不一致');
    expect(calls.some((call) => call.url.endsWith('/auth/profile/password'))).toBe(false);
  });

  it('notifies the app when password change succeeds', async () => {
    const onPasswordChanged = vi.fn();
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/profile/password') && init?.method === 'POST') {
        return apiResponse(null);
      }
      return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
    }));

    renderWithProviders(
      <ProfilePage
        currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' }}
        onProfileUpdated={vi.fn()}
        onPasswordChanged={onPasswordChanged}
      />
    );

    await userEvent.type(screen.getByLabelText('旧密码'), 'admin');
    await userEvent.type(screen.getByLabelText('新密码'), 'new-secret');
    await userEvent.type(screen.getByLabelText('确认新密码'), 'new-secret');
    await userEvent.click(screen.getByRole('button', { name: '修改密码' }));

    await waitFor(() => expect(onPasswordChanged).toHaveBeenCalledOnce());
  });

  it('lists authorized apps and revokes on demand', async () => {
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    let revoked = false;
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.includes('/me/oauth/authorizations') && init?.method === 'DELETE') {
        revoked = true;
        return apiResponse(null);
      }
      if (url.includes('/me/oauth/authorizations')) {
        return apiResponse(revoked ? [] : [
          {
            clientId: 'whoc_demo1',
            clientName: '演示客户端',
            scopes: ['profile', 'mcp'],
            authorizedAt: '2026-10-01T10:00:00'
          }
        ]);
      }
      return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
    }));

    // 已授权应用卡片挂在「接入令牌」Tab 下,直接渲染卡片验证
    renderWithProviders(<ProfileAuthorizedAppsCard />);

    expect(await screen.findByText('演示客户端')).toBeVisible();
    expect(screen.getByText('mcp')).toBeVisible();

    await userEvent.click(screen.getByRole('button', { name: '撤销授权' }));
    await waitFor(() => {
      expect(calls.some((call) => call.url.includes('/me/oauth/authorizations/whoc_demo1')
        && call.init?.method === 'DELETE')).toBe(true);
    });
    await waitFor(() => expect(screen.getByText('暂无已授权的第三方应用。')).toBeVisible());
  });

  it('displays user identity summary and role badge in the profile hero', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => apiResponse({
      id: 'u1',
      username: 'admin',
      displayName: '平台管理员',
      email: 'admin@local',
      systemRole: 'SYSTEM_ADMIN'
    })));

    renderWithProviders(
      <ProfilePage
        currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local', systemRole: 'SYSTEM_ADMIN' }}
        onProfileUpdated={vi.fn()}
        onPasswordChanged={vi.fn()}
      />
    );

    expect(await screen.findByRole('heading', { name: '平台管理员' })).toBeVisible();
    expect(screen.getByText('@admin')).toBeVisible();
    expect(screen.getByText('SYSTEM_ADMIN')).toBeVisible();
    expect(screen.getByText('admin@local')).toBeVisible();
  });
});
