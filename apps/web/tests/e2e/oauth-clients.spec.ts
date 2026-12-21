import { expect, test, type Page } from '@playwright/test';

const user = {
  id: 'u1',
  username: 'admin',
  displayName: '平台管理员',
  email: 'admin@local'
};

const project = {
  id: 'p1',
  code: 'general-ops',
  name: '通用运营项目',
  scenario: 'GENERAL',
  status: 'ACTIVE',
  role: 'PROJECT_ADMIN',
  permissions: ['PROJECT_READ', 'ONTOLOGY_READ']
};

const mePayload = {
  user,
  systemRole: 'SYSTEM_ADMIN',
  systemPermissions: ['SYSTEM_USER_READ', 'SYSTEM_USER_MANAGE', 'SYSTEM_OAUTH_CLIENT_READ', 'SYSTEM_OAUTH_CLIENT_MANAGE'],
  projects: [project]
};

const oauthClients = [
  {
    id: 'c-1',
    clientId: 'whoc_demo1',
    clientName: '演示客户端',
    confidential: false,
    redirectUris: ['http://localhost:8765/callback'],
    scopes: ['profile', 'mcp'],
    grantTypes: ['authorization_code', 'refresh_token'],
    requireProofKey: true,
    requireConsent: true,
    accessTokenTtlSeconds: 3600,
    refreshTokenTtlSeconds: 2592000,
    status: 'ENABLED'
  },
  {
    id: 'c-2',
    clientId: 'whoc_svc',
    clientName: '服务集成',
    confidential: true,
    redirectUris: ['http://localhost:9000/cb'],
    scopes: ['object:read'],
    grantTypes: ['client_credentials'],
    requireProofKey: false,
    requireConsent: false,
    accessTokenTtlSeconds: 1800,
    refreshTokenTtlSeconds: 86400,
    status: 'DISABLED'
  }
];

function envelope(data: unknown) {
  return {
    success: true,
    data,
    timestamp: '2026-10-01T00:00:00'
  };
}

/** 登录态 + OAuth 客户端管理接口 mock;返回可断言的调用计数。 */
async function stubOauthConsole(page: Page) {
  const state = {
    authenticated: false,
    createCalls: 0,
    rotateCalls: [] as string[],
    statusCalls: [] as Array<{ id: string; status: string }>,
    consentDecides: [] as Array<{ clientId: string; approve: boolean }>,
    revokeCalls: [] as string[]
  };

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();

    const ok = async (data: unknown) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(envelope(data))
      });
    };
    const unauthorized = async () => {
      await route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({
          success: false,
          data: null,
          errorCode: 'AUTH_SESSION_INVALID',
          message: 'Authentication session is invalid',
          timestamp: '2026-10-01T00:00:00'
        })
      });
    };

    if (method === 'GET' && path === '/auth/config') {
      await ok({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      return;
    }
    if (method === 'POST' && path === '/auth/session') {
      state.authenticated = true;
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        headers: { 'Set-Cookie': 'WHARTONTO_SESSION=s1; Path=/; HttpOnly; SameSite=Lax' },
        body: JSON.stringify(envelope(mePayload))
      });
      return;
    }
    if (method === 'GET' && (path === '/auth/me' || path === '/auth/profile')) {
      if (!state.authenticated) {
        await unauthorized();
        return;
      }
      await ok(path === '/auth/me' ? mePayload : user);
      return;
    }
    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/system/oauth-clients') {
      await ok(oauthClients);
      return;
    }
    if (method === 'POST' && path === '/system/oauth-clients') {
      state.createCalls += 1;
      await ok({ id: 'c-3', clientId: 'whoc_new1', clientName: '新建应用', clientSecret: 'whocs_once' });
      return;
    }
    if (method === 'POST' && /\/system\/oauth-clients\/.+\/secret$/.test(path)) {
      state.rotateCalls.push(path.split('/')[3]);
      await ok({ clientId: 'whoc_svc', clientSecret: 'whocs_rotated' });
      return;
    }
    if (method === 'POST' && /\/system\/oauth-clients\/.+\/status$/.test(path)) {
      const id = path.split('/')[3];
      const status = (request.postDataJSON() as { status: string }).status;
      state.statusCalls.push({ id, status });
      await ok({ ...oauthClients[1], status });
      return;
    }
    if (method === 'GET' && path === '/oauth/consent') {
      await ok({
        clientId: 'whoc_demo1',
        clientName: '演示客户端',
        redirectHost: 'localhost',
        scopes: [
          { name: 'profile', label: '基础资料', requested: true },
          { name: 'mcp', label: 'MCP 工具访问', requested: true },
          { name: 'ontology:read', label: '本体模型读取', requested: false }
        ],
        alreadyConsented: false,
        continueUri: '/oauth2/authorize?response_type=code'
      });
      return;
    }
    if (method === 'POST' && path === '/oauth/consent/decide') {
      const body = request.postDataJSON() as { clientId: string; approve: boolean; scopes?: string[] };
      state.consentDecides.push(body);
      await ok({ continueUri: 'http://localhost:8765/callback?code=mock-code&state=s1' });
      return;
    }
    if (method === 'GET' && path === '/me/oauth/authorizations') {
      await ok(state.revokeCalls.length > 0 ? [] : [
        { clientId: 'whoc_demo1', clientName: '演示客户端', scopes: ['profile', 'mcp'], authorizedAt: '2026-10-01T10:00:00' }
      ]);
      return;
    }
    if (method === 'DELETE' && /\/me\/oauth\/authorizations\/.+/.test(path)) {
      state.revokeCalls.push(decodeURIComponent(path.split('/').pop() ?? ''));
      await ok(null);
      return;
    }
    await ok(null);
  });

  return state;
}

async function login(page: Page) {
  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('heading', { name: '工作台' })).toBeVisible();
}

test('管理员可创建 OAuth 应用并一次性查看 secret', async ({ page }) => {
  const state = await stubOauthConsole(page);
  await login(page);

  await page.getByRole('link', { name: 'OAuth 应用' }).click();
  await expect(page.getByRole('heading', { name: 'OAuth 应用', level: 1 })).toBeVisible();
  await expect(page.getByText(/共 \d+ 个应用/)).toBeVisible();
  await expect(page.getByText('whoc_demo1')).toBeVisible();
  await expect(page.getByText('已禁用')).toBeVisible();

  await page.getByRole('button', { name: '新建应用' }).click();
  await page.getByLabel('应用名称').fill('新建应用');
  await page.getByLabel('回调 URI').fill('http://localhost:8766/cb');
  await page.getByRole('button', { name: '创建' }).click();

  await expect(page.getByText(/whocs_once/)).toBeVisible();
  expect(state.createCalls).toBe(1);
});

test('管理员可轮换机密应用密钥并启用禁用应用', async ({ page }) => {
  const state = await stubOauthConsole(page);
  await login(page);

  await page.goto('/system/oauth-clients');
  await expect(page.getByText('服务集成')).toBeVisible();

  const row = page.getByRole('row').filter({ hasText: '服务集成' });
  await row.getByRole('button', { name: '轮换密钥' }).click();
  await expect(page.getByText(/whocs_rotated/)).toBeVisible();
  expect(state.rotateCalls).toContain('c-2');
  await page.getByRole('button', { name: '我已保存' }).click();

  await row.getByRole('button', { name: '启用' }).click();
  await expect.poll(() => state.statusCalls).toContainEqual({ id: 'c-2', status: 'ENABLED' });
});

test('consent 页展示授权信息,同意后跳转回调', async ({ page }) => {
  const state = await stubOauthConsole(page);
  // 模拟第三方应用回调页(外部地址,避免真实连接)
  await page.route('**/callback**', async (route) => {
    await route.fulfill({ status: 200, contentType: 'text/html', body: '<html><body>client callback</body></html>' });
  });

  // 未登录直开 consent:先登录
  await page.goto('/oauth/consent?client_id=whoc_demo1&scope=profile%20mcp&state=s1');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();

  await expect(page.getByRole('heading', { name: '授权访问' })).toBeVisible();
  await expect(page.getByText('演示客户端')).toBeVisible();
  // 全量 scope 展示:请求的预勾选,未请求的不勾
  await expect(page.getByText('本体模型读取')).toBeVisible();
  await expect(page.getByRole('checkbox', { name: '基础资料' })).toBeChecked();
  await expect(page.getByRole('checkbox', { name: '本体模型读取' })).not.toBeChecked();

  // 取消勾选 mcp,只授予 profile
  await page.getByRole('checkbox', { name: 'MCP 工具访问' }).uncheck();
  await page.getByRole('button', { name: /同意授权/ }).click();
  await expect.poll(() => state.consentDecides).toContainEqual(
    expect.objectContaining({ clientId: 'whoc_demo1', approve: true, scopes: ['profile'] })
  );
  await page.waitForURL(/8765\/callback\?code=mock-code/);
  await expect(page.getByText('client callback')).toBeVisible();
});

test('个人资料页可撤销已授权应用', async ({ page }) => {
  const state = await stubOauthConsole(page);
  await login(page);

  await page.getByRole('button', { name: /用户菜单/ }).click();
  await page.getByRole('menuitem', { name: '个人资料' }).click();
  await expect(page.getByRole('heading', { name: '个人设置', level: 1 })).toBeVisible();
  await expect(page.getByRole('tab', { name: '基本资料' })).toBeVisible();

  // 已授权应用卡片位于「接入令牌」Tab 下
  await page.getByRole('tab', { name: '接入令牌' }).click();
  await expect(page.getByText('演示客户端').first()).toBeVisible();
  await page.getByRole('button', { name: '撤销授权' }).click();
  await expect.poll(() => state.revokeCalls).toContain('whoc_demo1');
  await expect(page.getByText('暂无已授权的第三方应用。')).toBeVisible();
});
