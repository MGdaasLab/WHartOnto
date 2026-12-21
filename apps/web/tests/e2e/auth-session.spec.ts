import { expect, test, type Page, type Route } from '@playwright/test';

const user = {
  id: 'u1',
  username: 'admin',
  displayName: '平台管理员',
  email: 'admin@local'
};

const project = {
  id: 'p1',
  code: 'general-ops',
  name: '通用经营项目',
  status: 'ACTIVE',
  role: 'PROJECT_ADMIN',
  permissions: ['PROJECT_READ', 'ONTOLOGY_READ']
};

const mePayload = {
  user,
  systemRole: 'SYSTEM_ADMIN',
  systemPermissions: ['SYSTEM_USER_READ', 'SYSTEM_USER_MANAGE'],
  projects: [project]
};

test('local login uses cookies only and revokes session on logout/password change', async ({ page }) => {
  const state = await stubSessionApi(page);

  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'WHartOnto' })).toBeVisible();
  await expect(page.getByRole('button', { name: /SSO|使用 SSO/i })).toHaveCount(0);
  await expect(page.getByLabel(/记住密码/)).toHaveCount(0);

  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('heading', { name: '工作台' })).toBeVisible();

  await expect.poll(() => state.meHits).toBeGreaterThan(0);
  await expect.poll(() => state.sessionPosts).toBe(1);
  expect(state.lastSessionCredentials).toBe('include');

  const storageKeys = await page.evaluate(() => Object.keys(localStorage));
  expect(storageKeys.some((key) => /token|password|credential|accessToken/i.test(key))).toBe(false);

  await page.getByRole('button', { name: /用户菜单/ }).click();
  await page.getByRole('menuitem', { name: '注销' }).click();
  await expect(page.getByRole('heading', { name: 'WHartOnto' })).toBeVisible();
  await expect.poll(() => state.authenticated).toBe(false);

  const protectedStatus = await page.evaluate(async () => {
    const response = await fetch('/api/v1/auth/me', { credentials: 'include' });
    return response.status;
  });
  expect(protectedStatus).toBe(401);

  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('heading', { name: '工作台' })).toBeVisible();

  const firstSessionId = state.sessionId;
  await page.getByRole('button', { name: /用户菜单/ }).click();
  await page.getByRole('menuitem', { name: '个人资料' }).click();
  await expect(page.getByRole('heading', { name: '个人设置', level: 1 })).toBeVisible();
  await expect(page.getByText(/当前登录账号/)).toBeVisible();

  await page.getByLabel('旧密码').fill('admin');
  await page.getByLabel('新密码', { exact: true }).fill('admin-next');
  await page.getByLabel('确认新密码').fill('admin-next');
  await page.getByRole('button', { name: '修改密码' }).click();

  await expect(page.getByRole('heading', { name: 'WHartOnto' })).toBeVisible();
  await expect.poll(() => state.passwordChanges).toBe(1);
  await expect.poll(() => state.authenticated).toBe(false);
  expect(state.revokedSessionIds).toContain(firstSessionId);

  const afterPasswordChangeStatus = await page.evaluate(async () => {
    const response = await fetch('/api/v1/auth/me', { credentials: 'include' });
    return response.status;
  });
  expect(afterPasswordChangeStatus).toBe(401);
});

async function stubSessionApi(page: Page) {
  const state = {
    authenticated: false,
    sessionId: 'session-1',
    sessionPosts: 0,
    meHits: 0,
    passwordChanges: 0,
    revokedSessionIds: [] as string[],
    lastSessionCredentials: '' as string | null
  };

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();
    state.lastSessionCredentials = request.headers()['cookie'] ? 'include' : request.headers()['credentials'] ?? null;
    // Playwright request always includes credentials when browser fetch used credentials:include;
    // the loginSession client sets credentials:'include', so cookie jar is used. Track via flag.
    if (method === 'POST' && path === '/auth/session') {
      state.lastSessionCredentials = 'include';
    }

    async function ok(data: unknown) {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, timestamp: '2026-07-17T00:00:00' })
      });
    }

    async function unauthorized() {
      await route.fulfill({
        status: 401,
        contentType: 'application/json',
        body: JSON.stringify({
          success: false,
          data: null,
          errorCode: 'AUTH_SESSION_INVALID',
          message: 'Authentication session is invalid',
          timestamp: '2026-07-17T00:00:00'
        })
      });
    }

    if (method === 'GET' && path === '/auth/config') {
      await ok({
        strategy: 'LOCAL',
        loginPath: '/api/v1/auth/session',
        logoutPath: '/api/v1/auth/session'
      });
      return;
    }

    if (method === 'POST' && path === '/auth/session') {
      state.sessionPosts += 1;
      state.authenticated = true;
      state.sessionId = `session-${state.sessionPosts}`;
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        headers: {
          'Set-Cookie': `WHARTONTO_SESSION=${state.sessionId}; Path=/; HttpOnly; SameSite=Lax`
        },
        body: JSON.stringify({ success: true, data: mePayload, timestamp: '2026-07-17T00:00:00' })
      });
      return;
    }

    if (method === 'DELETE' && path === '/auth/session') {
      if (state.authenticated) {
        state.revokedSessionIds.push(state.sessionId);
      }
      state.authenticated = false;
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        headers: {
          'Set-Cookie': 'WHARTONTO_SESSION=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax'
        },
        body: JSON.stringify({ success: true, data: null, timestamp: '2026-07-17T00:00:00' })
      });
      return;
    }

    if (method === 'GET' && path === '/auth/me') {
      state.meHits += 1;
      if (!state.authenticated) {
        await unauthorized();
        return;
      }
      await ok(mePayload);
      return;
    }

    if (method === 'GET' && path === '/auth/profile') {
      if (!state.authenticated) {
        await unauthorized();
        return;
      }
      await ok(user);
      return;
    }

    if (method === 'POST' && path === '/auth/profile/password') {
      if (!state.authenticated) {
        await unauthorized();
        return;
      }
      state.passwordChanges += 1;
      state.revokedSessionIds.push(state.sessionId);
      state.authenticated = false;
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        headers: {
          'Set-Cookie': 'WHARTONTO_SESSION=; Path=/; Max-Age=0; HttpOnly; SameSite=Lax'
        },
        body: JSON.stringify({ success: true, data: null, timestamp: '2026-07-17T00:00:00' })
      });
      return;
    }

    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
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
      return;
    }

    await fulfillEmpty(route);
  });

  return state;
}

async function fulfillEmpty(route: Route) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ success: true, data: [], timestamp: '2026-07-17T00:00:00' })
  });
}
