import { cleanup, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { apiResponse, renderWithProviders } from '../test/testUtils';
import { ProfilePage } from './ProfilePage';

function stubTokenApi(
  tokens: Array<{ id: string; name: string; scopes?: string[]; createdAt: string; lastUsedAt?: string; revokedAt?: string }> = []
) {
  const calls: Array<{ url: string; init?: RequestInit }> = [];
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    calls.push({ url, init });
    if (url.endsWith('/me/tokens') && (init?.method ?? 'GET').toUpperCase() === 'POST') {
      const body = JSON.parse(String(init?.body)) as { name: string; scopes?: string[] };
      return apiResponse({ id: 'tok-2', name: body.name, token: 'whonto_newsecret', scopes: body.scopes ?? [], createdAt: '2026-07-02T10:00:00' });
    }
    if (url.endsWith('/me/tokens') && (init?.method ?? 'GET').toUpperCase() === 'DELETE') {
      return apiResponse(null);
    }
    if (url.endsWith('/me/tokens')) {
      return apiResponse(tokens);
    }
    return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
  }));
  return calls;
}

describe('ProfilePage tokens tab', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('keeps profile form as the default tab and reaches tokens via the tab bar', async () => {
    stubTokenApi([]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile'] });

    expect(screen.getByLabelText('显示名称')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '创建令牌' })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('tab', { name: '接入令牌' }));
    expect(await screen.findByRole('button', { name: '创建令牌' })).toBeInTheDocument();
    expect(screen.queryByLabelText('显示名称')).not.toBeInTheDocument();
  });

  it('lists tokens with status, scopes and last-used info from the API', async () => {
    stubTokenApi([
      { id: 'tok-1', name: 'mcp-claude', scopes: ['mcp', 'profile', 'ontology:read'], createdAt: '2026-07-01T09:00:00', lastUsedAt: '2026-07-02T08:00:00' },
      { id: 'tok-0', name: 'old-one', scopes: [], createdAt: '2026-06-01T09:00:00', revokedAt: '2026-06-30T12:00:00' }
    ]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    expect(await screen.findByText('mcp-claude')).toBeInTheDocument();
    expect(screen.getByText('old-one')).toBeInTheDocument();
    expect(screen.getByText('已吊销')).toBeInTheDocument();
    expect(screen.getByText(/最近使用/)).toBeInTheDocument();
    // 权限范围列:中文标签渲染
    expect(screen.getByText('MCP 工具访问、基础资料、本体模型读取')).toBeInTheDocument();
  });

  it('marks legacy tokens without scopes as expired', async () => {
    stubTokenApi([
      { id: 'tok-legacy', name: 'legacy-token', scopes: [], createdAt: '2026-06-01T09:00:00' }
    ]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    expect(await screen.findByText('legacy-token')).toBeInTheDocument();
    expect(screen.getByText('未授权（已失效）')).toBeInTheDocument();
    expect(screen.getByText('已失效')).toBeInTheDocument();
  });

  it('creates a token with selected scopes and shows the plaintext exactly once', async () => {
    const calls = stubTokenApi([]);
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.assign(navigator, { clipboard: { writeText } });
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    await userEvent.click(await screen.findByRole('button', { name: '创建令牌' }));
    await userEvent.type(screen.getByLabelText('令牌名称'), 'my-mcp-token');
    // mcp 总开关锁定勾选且不可取消;再勾选两个业务 scope
    const master = screen.getByRole('checkbox', { name: /mcp（必选）/ });
    expect(master).toBeChecked();
    expect(master).toBeDisabled();
    await userEvent.click(screen.getByRole('checkbox', { name: '基础资料' }));
    await userEvent.click(screen.getByRole('checkbox', { name: '本体模型读取' }));
    await userEvent.click(screen.getByRole('button', { name: '生成令牌' }));

    expect(await screen.findByText('whonto_newsecret')).toBeInTheDocument();
    expect(screen.getByText(/仅此一次/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: '复制令牌' }));
    expect(writeText).toHaveBeenCalledWith('whonto_newsecret');

    const createCall = calls.find((call) => call.url.endsWith('/me/tokens') && call.init?.method === 'POST');
    expect(JSON.parse(String(createCall?.init?.body))).toEqual({
      name: 'my-mcp-token',
      scopes: ['mcp', 'profile', 'ontology:read']
    });

    await userEvent.click(screen.getByRole('button', { name: '我已保存，关闭' }));
    expect(screen.queryByText('whonto_newsecret')).not.toBeInTheDocument();
  });

  it('blocks token creation without any business scope selected', async () => {
    const calls = stubTokenApi([]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    await userEvent.click(await screen.findByRole('button', { name: '创建令牌' }));
    await userEvent.type(screen.getByLabelText('令牌名称'), 'no-scope-token');
    await userEvent.click(screen.getByRole('button', { name: '生成令牌' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('请至少勾选一个权限范围');
    expect(calls.some((call) => call.url.endsWith('/me/tokens') && call.init?.method === 'POST')).toBe(false);
  });

  it('blocks empty token names locally without an API call', async () => {
    const calls = stubTokenApi([]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    await userEvent.click(await screen.findByRole('button', { name: '创建令牌' }));
    await userEvent.click(screen.getByRole('button', { name: '生成令牌' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('请输入令牌名称');
    expect(calls.some((call) => call.url.endsWith('/me/tokens') && call.init?.method === 'POST')).toBe(false);
  });

  it('revokes a token after confirmation and refreshes the list', async () => {
    let tokens = [
      { id: 'tok-1', name: 'mcp-claude', scopes: ['mcp', 'profile'], createdAt: '2026-07-01T09:00:00' }
    ];
    const calls: Array<{ url: string; init?: RequestInit }> = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      calls.push({ url, init });
      if (url.endsWith('/me/tokens/tok-1') && (init?.method ?? 'GET').toUpperCase() === 'DELETE') {
        tokens = tokens.map((token) => ({ ...token, revokedAt: '2026-07-02T09:30:00' }));
        return apiResponse(null);
      }
      if (url.endsWith('/me/tokens') && (init?.method ?? 'GET').toUpperCase() === 'POST') {
        return apiResponse({ id: 'tok-2', name: 'x', token: 'whonto_x', scopes: ['mcp'], createdAt: '2026-07-02T10:00:00' });
      }
      if (url.endsWith('/me/tokens')) {
        return apiResponse(tokens);
      }
      return apiResponse({ id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' });
    }));

    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    await screen.findByText('mcp-claude');
    await userEvent.click(screen.getByRole('button', { name: '吊销' }));
    await userEvent.click(screen.getByRole('button', { name: '确认吊销' }));

    await waitFor(() => expect(screen.getByText('已吊销')).toBeInTheDocument());
    expect(calls.some((call) => call.url.endsWith('/me/tokens/tok-1') && call.init?.method === 'DELETE')).toBe(true);
  });

  it('shows the MCP endpoint guidance beside the token list', async () => {
    stubTokenApi([]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    expect(await screen.findByText(/\/mcp/)).toBeInTheDocument();
    expect(screen.getByText(/Authorization: Bearer/)).toBeInTheDocument();
  });

  it('shows active token count badge in the tokens panel header', async () => {
    stubTokenApi([
      { id: 'tok-1', name: 'mcp-claude', scopes: ['mcp', 'profile'], createdAt: '2026-07-01T09:00:00' },
      { id: 'tok-0', name: 'revoked-one', scopes: ['mcp'], createdAt: '2026-06-01T09:00:00', revokedAt: '2026-06-30T12:00:00' }
    ]);
    renderWithProviders(<ProfilePage currentUser={{ id: 'u1', username: 'admin', displayName: '平台管理员' }} onProfileUpdated={vi.fn()} onPasswordChanged={vi.fn()} />, { initialEntries: ['/profile/tokens'] });

    expect(await screen.findByText('生效 1 / 2')).toBeInTheDocument();
  });
});
