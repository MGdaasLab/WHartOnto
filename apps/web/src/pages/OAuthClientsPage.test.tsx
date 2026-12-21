import { describe, expect, test, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, cleanup, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { OAuthClientsPage } from './OAuthClientsPage';

const clients = [
  {
    id: 'c-1',
    clientId: 'whoc_demo1',
    clientName: '演示客户端一',
    confidential: false,
    redirectUris: ['http://localhost:8765/callback'],
    scopes: ['profile', 'mcp'],
    grantTypes: ['authorization_code', 'refresh_token'],
    requireProofKey: true,
    requireConsent: true,
    accessTokenTtlSeconds: 3600,
    refreshTokenTtlSeconds: 2592000,
    status: 'ENABLED' as const
  },
  {
    id: 'c-2',
    clientId: 'whoc_demo2',
    clientName: '服务集成客户端',
    confidential: true,
    redirectUris: ['http://localhost:9000/cb'],
    scopes: ['object:read'],
    grantTypes: ['client_credentials'],
    requireProofKey: false,
    requireConsent: false,
    accessTokenTtlSeconds: 1800,
    refreshTokenTtlSeconds: 86400,
    status: 'DISABLED' as const
  }
];

const { createMock, rotateMock, statusMock, listMock } = vi.hoisted(() => ({
  createMock: vi.fn().mockResolvedValue({
    id: 'c-3',
    clientId: 'whoc_new1',
    clientName: '新建应用',
    clientSecret: 'whocs_secret123'
  }),
  rotateMock: vi.fn().mockResolvedValue({ clientId: 'whoc_demo2', clientSecret: 'whocs_rotated' }),
  statusMock: vi.fn().mockResolvedValue({ status: 'ENABLED' }),
  listMock: vi.fn()
}));

vi.mock('../api/client', () => ({
  api: {
    systemOauthClients: () => listMock(),
    createOauthClient: (...args: unknown[]) => createMock(...args),
    updateOauthClient: vi.fn(),
    rotateOauthClientSecret: (...args: unknown[]) => rotateMock(...args),
    updateOauthClientStatus: (...args: unknown[]) => statusMock(...args)
  }
}));

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <OAuthClientsPage />
    </QueryClientProvider>
  );
}

describe('OAuthClientsPage', () => {
  beforeEach(() => {
    createMock.mockClear();
    rotateMock.mockClear();
    statusMock.mockClear();
    listMock.mockClear();
    listMock.mockResolvedValue(clients);
  });

  afterEach(() => cleanup());

  test('渲染客户端列表与关键属性', async () => {
    renderPage();
    expect(await screen.findByText('演示客户端一')).toBeVisible();
    expect(screen.getByText('服务集成客户端')).toBeVisible();
    expect(screen.getByText('whoc_demo1')).toBeVisible();
    expect(screen.getByText('已禁用')).toBeVisible();
  });

  test('新建客户端弹窗提交并一次性展示 secret', async () => {
    renderPage();
    await screen.findByText('演示客户端一');
    await userEvent.click(screen.getByRole('button', { name: '新建应用' }));

    await userEvent.type(screen.getByLabelText('应用名称'), '新建应用');
    await userEvent.type(screen.getByLabelText('回调 URI'), 'http://localhost:8766/cb');
    await userEvent.click(screen.getByRole('button', { name: '创建' }));

    await waitFor(() => expect(createMock).toHaveBeenCalled());
    const body = createMock.mock.calls[0][0] as Record<string, unknown>;
    expect(body.clientName).toBe('新建应用');
    expect(body.redirectUris).toEqual(['http://localhost:8766/cb']);

    expect(await screen.findByText(/whocs_secret123/)).toBeVisible();
  });

  test('新建客户端按勾选项收集 scopes、授权类型与开关项', async () => {
    renderPage();
    await screen.findByText('演示客户端一');
    await userEvent.click(screen.getByRole('button', { name: '新建应用' }));

    await userEvent.type(screen.getByLabelText('应用名称'), '范围应用');
    await userEvent.type(screen.getByLabelText('回调 URI'), 'http://localhost:8766/cb');
    // 默认仅勾选 profile 与 authorization_code,再追加两项 scope 与 refresh_token
    await userEvent.click(screen.getByRole('checkbox', { name: 'ontology:read' }));
    await userEvent.click(screen.getByRole('checkbox', { name: 'mcp' }));
    await userEvent.click(screen.getByRole('checkbox', { name: 'refresh_token' }));
    await userEvent.click(screen.getByRole('checkbox', { name: '机密客户端(签发 client_secret)' }));
    await userEvent.click(screen.getByRole('button', { name: '创建' }));

    await waitFor(() => expect(createMock).toHaveBeenCalled());
    const body = createMock.mock.calls[0][0] as Record<string, unknown>;
    expect([...body.scopes as string[]].sort()).toEqual(['mcp', 'ontology:read', 'profile']);
    expect(body.grantTypes).toEqual(['authorization_code', 'refresh_token']);
    expect(body.confidential).toBe(true);
    expect(body.requireProofKey).toBe(true);
    expect(body.requireConsent).toBe(true);
  });

  test('机密客户端可轮换 secret 并展示新值', async () => {
    renderPage();
    const row = (await screen.findByText('服务集成客户端')).closest('tr')!;
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: '轮换密钥' }));
    expect(await screen.findByText(/whocs_rotated/)).toBeVisible();
    expect(rotateMock.mock.calls[0][0]).toBe('c-2');
  });

  test('禁用客户端行可重新启用', async () => {
    renderPage();
    const row = (await screen.findByText('服务集成客户端')).closest('tr')!;
    await userEvent.click(within(row as HTMLElement).getByRole('button', { name: '启用' }));
    await waitFor(() => expect(statusMock).toHaveBeenCalled());
    expect(statusMock.mock.calls[0][0]).toBe('c-2');
    expect(statusMock.mock.calls[0][1]).toBe('ENABLED');
  });

  test('支持按关键词与状态/类型筛选应用列表', async () => {
    renderPage();
    expect(await screen.findByText('演示客户端一')).toBeVisible();
    expect(screen.getByText('服务集成客户端')).toBeVisible();

    await userEvent.click(screen.getByRole('button', { name: '停用 1' }));
    expect(screen.queryByText('演示客户端一')).not.toBeInTheDocument();
    expect(screen.getByText('服务集成客户端')).toBeVisible();

    await userEvent.click(screen.getByRole('button', { name: '全部 2' }));
    await userEvent.type(screen.getByLabelText('搜索 OAuth 应用'), 'whoc_demo1');
    expect(screen.getByText('演示客户端一')).toBeVisible();
    expect(screen.queryByText('服务集成客户端')).not.toBeInTheDocument();
  });
});
