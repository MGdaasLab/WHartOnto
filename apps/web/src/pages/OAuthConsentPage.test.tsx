import { describe, expect, test, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, cleanup, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { OAuthConsentPage } from './OAuthConsentPage';

const consentInfo = {
  clientId: 'whartonto-mcp-demo',
  clientName: 'WhartOnto MCP 演示客户端',
  redirectHost: 'localhost',
  scopes: [
    { name: 'profile', label: '基础资料', requested: true },
    { name: 'mcp', label: 'MCP 工具访问', requested: true },
    { name: 'ontology:read', label: '本体模型读取', requested: false },
    { name: 'object:read', label: '对象数据读取', requested: false }
  ],
  alreadyConsented: false,
  continueUri: '/oauth2/authorize?response_type=code&client_id=whartonto-mcp-demo&state=s1'
};

const decideMock = vi.fn().mockResolvedValue({ continueUri: 'https://app.example/cb?code=x' });
const infoMock = vi.fn().mockResolvedValue(consentInfo);

vi.mock('../api/client', () => ({
  api: {
    oauthConsentInfo: (...args: unknown[]) => infoMock(...args),
    oauthConsentDecide: (...args: unknown[]) => decideMock(...args)
  }
}));

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <OAuthConsentPage />
    </QueryClientProvider>
  );
}

describe('OAuthConsentPage', () => {
  beforeEach(() => {
    decideMock.mockClear();
    infoMock.mockClear();
    window.history.replaceState(
      {},
      '',
      '/oauth/consent?client_id=whartonto-mcp-demo&scope=profile%20mcp&state=s1'
    );
  });

  afterEach(() => {
    cleanup();
    window.history.replaceState({}, '', '/');
  });

  test('列出客户端开通的全部 scope,请求的预勾选', async () => {
    renderPage();
    expect(await screen.findByRole('heading', { name: '授权访问' })).toBeVisible();
    expect(screen.getByText('WhartOnto MCP 演示客户端')).toBeVisible();
    expect(screen.getByText(/localhost/)).toBeVisible();
    // 全量 4 个 scope 都展示
    expect(screen.getByText('基础资料')).toBeVisible();
    expect(screen.getByText('MCP 工具访问')).toBeVisible();
    expect(screen.getByText('本体模型读取')).toBeVisible();
    expect(screen.getByText('对象数据读取')).toBeVisible();
    // 请求的 2 个预勾选,未请求的不勾
    expect(screen.getByRole('checkbox', { name: '基础资料' })).toBeChecked();
    expect(screen.getByRole('checkbox', { name: 'MCP 工具访问' })).toBeChecked();
    expect(screen.getByRole('checkbox', { name: '本体模型读取' })).not.toBeChecked();
  });

  test('同意时只提交勾选的 scope 子集', async () => {
    renderPage();
    await screen.findByRole('button', { name: '同意授权(2 项)' });

    // 取消勾选一个,再额外勾上一个
    await userEvent.click(screen.getByRole('checkbox', { name: 'MCP 工具访问' }));
    await userEvent.click(screen.getByRole('checkbox', { name: '本体模型读取' }));
    await screen.findByRole('button', { name: '同意授权(2 项)' });

    await userEvent.click(screen.getByRole('button', { name: /同意授权/ }));

    await waitFor(() => expect(decideMock).toHaveBeenCalled());
    const firstCall = decideMock.mock.calls[0][0] as Record<string, unknown>;
    expect(firstCall.clientId).toBe('whartonto-mcp-demo');
    expect(firstCall.approve).toBe(true);
    expect([...(firstCall.scopes as string[])].sort()).toEqual(['ontology:read', 'profile']);
  });

  test('全部取消勾选时不提交授权请求', async () => {
    renderPage();
    await screen.findByRole('checkbox', { name: '基础资料' });
    await userEvent.click(screen.getByRole('checkbox', { name: '基础资料' }));
    await userEvent.click(screen.getByRole('checkbox', { name: 'MCP 工具访问' }));

    await userEvent.click(screen.getByRole('button', { name: /同意授权/ }));
    // 页面本地校验拦截:不发起 decide 请求(错误提示走全局 toast,不在此断言)
    await new Promise((resolve) => setTimeout(resolve, 100));
    expect(decideMock).not.toHaveBeenCalled();
  });

  test('点击拒绝提交 decide(approve=false)', async () => {
    renderPage();
    const deny = await screen.findByRole('button', { name: '拒绝' });
    await userEvent.click(deny);
    await waitFor(() => expect(decideMock).toHaveBeenCalled());
    const firstCall = decideMock.mock.calls[0][0] as Record<string, unknown>;
    expect(firstCall.approve).toBe(false);
  });
});
