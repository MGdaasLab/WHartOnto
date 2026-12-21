import { expect, test } from '@playwright/test';

test('M4 action types manage definitions and object-set execution leaves auditable runs', async ({ page }) => {
  const permissions = [
    'PROJECT_READ', 'ONTOLOGY_READ', 'OBJECT_EXPLORE', 'ANALYTICS_READ',
    'INTEGRATION_READ', 'ACTION_DEFINE', 'ACTION_EXECUTE'
  ];
  const project = {
    id: 'p1', code: 'general', name: '通用经营项目', status: 'ACTIVE',
    role: 'PROJECT_ADMIN', permissions
  };
  const user = { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' };

  const objectType = {
    id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户',
    primaryKeyProperty: 'customer_id', status: 'ACTIVE', propertyCount: 2, linkTypeCount: 0,
    createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00'
  };
  const properties = [
    { id: 'prop-level', projectId: 'p1', objectTypeId: 'customer-type', code: 'level', name: '客户等级', dataType: 'string', required: true, sortOrder: 1 },
    { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: true, sortOrder: 2 }
  ];
  const actionType = {
    id: 'action-1', code: 'adjust_customer_level', name: '调整客户等级',
    description: '将客户等级调整为指定值', targetObjectTypeId: 'customer-type', targetObjectTypeName: '客户',
    status: 'ENABLED',
    parameters: [{ name: 'newLevel', label: '新等级', type: 'enum', required: true, enumValues: ['GOLD', 'DIAMOND'] }],
    propertyRules: [{ propertyId: 'prop-level', propertyCode: 'level', valueSource: 'PARAM', paramName: 'newLevel', staticValue: '' }],
    preconditions: [{ propertyId: 'prop-status', propertyCode: 'status', operator: 'EQ', value: 'ACTIVE' }],
    webhooks: [{ method: 'POST', url: 'https://crm.example.com/api/hooks/level-change', event: 'customer.level.changed', payloadTemplate: '{"newLevel": "{{params.newLevel}}"}' }],
    version: 1, updatedAt: '2026-09-01T10:00:00'
  };
  const objects = [
    { id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE', properties: { customer_id: 'C-001', level: 'GOLD', status: 'ACTIVE' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 'sv1', createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00' },
    { id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'C-002', objectKey: 'Qy0wMDI', properties: { customer_id: 'C-002', level: 'GOLD', status: 'FROZEN' }, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 'sv1', createdAt: '2026-09-01T00:00:00', updatedAt: '2026-09-01T00:00:00' }
  ];

  let authenticated = false;
  let actionTypeStore = { ...actionType };
  const runs: Array<Record<string, unknown>> = [];
  const executedRequests: Array<{ requestId: string; params: Record<string, unknown>; objectIds: string[] }> = [];
  let revertCalls = 0;
  let retryCalls: string[] = [];

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();

    async function ok(data: unknown) {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, timestamp: '2026-09-01T00:00:00' })
      });
    }

    if (method === 'GET' && path === '/auth/config') {
      await ok({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      return;
    }
    if (method === 'POST' && path === '/auth/session') {
      authenticated = true;
      await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/auth/me') {
      if (!authenticated) {
        await route.fulfill({ status: 401, contentType: 'application/json', body: '{}' });
        return;
      }
      await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'object-sets', label: '对象探索器', path: '/object-sets', iconKey: 'objects', groupKey: 'objects', groupLabel: '对象', groupSortOrder: 30, enabled: true, fixed: false, sortOrder: 10 },
        { itemKey: 'action-types', label: '动作管理', path: '/action-types', iconKey: 'action', groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, enabled: true, fixed: false, sortOrder: 40 }
      ]);
      return;
    }

    // ontology basics
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok([objectType]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types/customer-type/properties') {
      await ok(properties);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/link-types') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-sets') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-permissions/me') {
      // WHONTO-38:对象浏览器入口门控依赖 me 简档;该用例无 DENY
      await ok({
        unrestricted: true, objectTypeDenyIds: [], propertyViewDenyCodes: [],
        propertyEditDenyIds: [], actionApplyDenyIds: [], clearanceMarkingIds: [], allMarkingIds: []
      });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects') {
      await ok({
        items: objects, page: 0, size: 50, totalElements: 2, totalPages: 1
      });
      return;
    }

    // action types
    if (method === 'GET' && path === '/projects/p1/action-types') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const matched = [actionTypeStore].filter(
        (type) => !q
          || type.name.toLowerCase().includes(q)
          || type.code.toLowerCase().includes(q)
          || (type.description ?? '').toLowerCase().includes(q)
      );
      await ok({ items: matched, page: 0, size: 20, totalElements: matched.length, totalPages: matched.length ? 1 : 0 });
      return;
    }
    if (method === 'POST' && path === '/projects/p1/action-types') {
      const body = request.postDataJSON();
      actionTypeStore = { ...actionType, ...body, id: 'action-new', version: 1 };
      await ok(actionTypeStore);
      return;
    }
    if (method === 'PUT' && /^\/projects\/p1\/action-types\/.+/.test(path)) {
      const body = request.postDataJSON();
      actionTypeStore = { ...actionTypeStore, ...body, version: actionTypeStore.version + 1 };
      await ok(actionTypeStore);
      return;
    }
    if (method === 'POST' && /^\/projects\/p1\/action-types\/.+\/status$/.test(path)) {
      const body = request.postDataJSON();
      actionTypeStore = { ...actionTypeStore, status: body.status, version: actionTypeStore.version + 1 };
      await ok(actionTypeStore);
      return;
    }

    // execution
    if (method === 'POST' && /^\/projects\/p1\/action-types\/.+\/execute$/.test(path)) {
      const body = request.postDataJSON();
      executedRequests.push({ requestId: body.requestId, params: body.params, objectIds: body.objectIds ?? [] });
      const existing = runs.find((run) => run.requestId === body.requestId);
      if (existing) {
        await ok(existing);
        return;
      }
      const targets = body.objectIds ?? [];
      const objectResults = targets.map((objectId: string) => {
        const target = objects.find((candidate) => candidate.id === objectId);
        const active = target?.properties.status === 'ACTIVE';
        return active
          ? { objectId, primaryKey: target.primaryKey, status: 'SUCCEEDED', errorCode: '', errorMessage: '', appliedEditCount: 1 }
          : { objectId, primaryKey: target?.primaryKey ?? objectId, status: 'FAILED', errorCode: 'ACTION_PRECONDITION_FAILED', errorMessage: 'status != ACTIVE', appliedEditCount: 0 };
      });
      const succeeded = objectResults.filter((result: { status: string }) => result.status === 'SUCCEEDED').length;
      const run = {
        id: 'run-' + (runs.length + 1), actionTypeId: 'action-1', actionTypeName: actionTypeStore.name,
        requestId: body.requestId,
        status: succeeded === 0 ? 'FAILED' : succeeded === targets.length ? 'SUCCEEDED' : 'PARTIAL',
        targetSource: 'OBJECT_SELECTION', targetCount: targets.length,
        succeeded, failed: targets.length - succeeded,
        requestedBy: 'u1', startedAt: '2026-09-01T10:00:00', finishedAt: '2026-09-01T10:00:01',
        reverted: false, objectResults,
        sideEffects: [{
          id: 'se-1', deliveryType: 'WEBHOOK', method: 'POST', status: 'PENDING',
          attempts: 0, maxAttempts: 8, lastError: '', dispatchedAt: '',
          payloadPreview: `{"event": "customer.level.changed", "newLevel": "${body.params.newLevel}"}`
        }]
      };
      runs.unshift(run);
      await ok(run);
      return;
    }

    // runs
    if (method === 'GET' && path === '/projects/p1/action-runs') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const matched = runs.filter((run) => !q
        || String(run.actionTypeName ?? '').toLowerCase().includes(q)
        || String(run.requestId).toLowerCase().includes(q)
        || String(run.requestedBy ?? '').toLowerCase().includes(q));
      await ok({ items: matched, page: 0, size: 20, totalElements: matched.length, totalPages: matched.length ? 1 : 0 });
      return;
    }
    if (method === 'GET' && /^\/projects\/p1\/action-runs\/run-\d+$/.test(path)) {
      const runId = path.split('/').pop();
      await ok(runs.find((run) => run.id === runId));
      return;
    }
    if (method === 'POST' && /^\/projects\/p1\/action-runs\/run-\d+\/revert$/.test(path)) {
      revertCalls += 1;
      const runId = path.split('/')[4];
      const run = runs.find((candidate) => candidate.id === runId);
      if (run) {
        run.reverted = true;
        run.objectResults = (run.objectResults as Array<Record<string, unknown>>).map((result) => ({ ...result, appliedEditCount: 0 }));
      }
      await ok({ runId, status: run?.status, revertedEditCount: 1, affectedObjectIds: ['object-1'] });
      return;
    }
    if (method === 'POST' && /^\/projects\/p1\/action-runs\/run-\d+\/side-effects\/.+\/retry$/.test(path)) {
      retryCalls.push(path);
      const runId = path.split('/')[4];
      const run = runs.find((candidate) => candidate.id === runId);
      const effect = (run?.sideEffects as Array<Record<string, unknown>>)?.[0];
      if (effect) {
        effect.status = 'PENDING';
        effect.lastError = '';
      }
      await ok(effect);
      return;
    }

    await route.fulfill({ status: 404, contentType: 'application/json', body: '{"success":false}' });
  });

  // login
  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();

  // ---- 1. action types management page ----
  await page.getByRole('link', { name: '动作管理' }).click();
  await expect(page.getByRole('heading', { name: '动作管理', level: 1 }).first()).toBeVisible();
  await expect(page.getByText('adjust_customer_level')).toBeVisible();
  await expect(page.getByText('修改 1 属性')).toBeVisible();
  await expect(page.getByText('Webhook', { exact: true })).toBeVisible();

  // create flow opens the definition modal with 4 tabs
  await page.getByRole('button', { name: '新建动作' }).click();
  await expect(page.getByRole('dialog').getByText('基本信息')).toBeVisible();
  await expect(page.getByRole('dialog').getByText('参数')).toBeVisible();
  await expect(page.getByRole('dialog').getByText('前置条件')).toBeVisible();
  await expect(page.getByRole('dialog').getByText('规则 *')).toBeVisible();
  await page.getByRole('button', { name: '取消' }).click();

  // ---- 2. object-set execution ----
  await page.getByRole('link', { name: '对象探索器' }).click();
  await page.setViewportSize({ width: 1440, height: 900 });
  // 页面挂载后的初始化 effect 可能晚于首次选中执行并把选择重置，这里重试「选中 → 等结果」直到稳定
  const objectTypeSelect = page.getByLabel('对象类型');
  await expect(objectTypeSelect.locator('option[value="customer-type"]')).toHaveCount(1);
  await expect(async () => {
    await objectTypeSelect.selectOption('customer-type');
    await expect(page.getByRole('row', { name: /C-001/ })).toBeVisible({ timeout: 1500 });
  }).toPass({ timeout: 15000 });
  await expect(page.getByRole('button', { name: '执行动作' })).toBeVisible();

  // object list loaded with selection checkboxes
  await expect(page.getByText('C-001')).toBeVisible();
  await expect(page.getByRole('checkbox', { name: '全选当页对象' })).toBeVisible();

  // check a single object -> execution targets only that object
  await page.getByRole('checkbox', { name: '选择 C-001' }).check();
  await expect(page.getByText(/已选 1 个对象/)).toBeVisible();
  await page.getByRole('button', { name: '执行动作' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toBeVisible();
  await expect(dialog.getByText('执行范围：已选择 1 个对象（跨页累计）')).toBeVisible();
  await dialog.getByLabel('动作类型').selectOption('action-1');
  await expect(dialog.getByText('前置条件').first()).toBeVisible();

  // dynamic enum parameter
  await dialog.getByLabel('新等级 *').selectOption('DIAMOND');
  // preview shows the property and resolved new value (single-selected object supplies
  // a concrete current value for the preview)
  const previewBlock = dialog.locator('.action-preview');
  await expect(previewBlock.getByText('level', { exact: true })).toBeVisible();
  await expect(previewBlock.getByText('GOLD', { exact: true })).toBeVisible();
  await expect(previewBlock.getByText('DIAMOND', { exact: true })).toBeVisible();
  await expect(dialog.getByText(/req-[0-9a-f-]+/)).toBeVisible();

  await dialog.getByRole('button', { name: '执行动作' }).click();
  // single-object result: only C-001 is targeted and it succeeds
  await expect(dialog.getByText(/· SUCCEEDED/)).toBeVisible();
  await expect(dialog.getByText('ACTION_PRECONDITION_FAILED')).toHaveCount(0);
  await dialog.getByRole('button', { name: '关闭' }).last().click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  expect(executedRequests.length).toBe(1);
  expect(executedRequests[0].objectIds).toEqual(['object-1']);

  // ---- 2b. type list search ----
  await page.getByRole('link', { name: '动作管理' }).click();
  await page.getByLabel('搜索动作类型').fill('不存在关键字');
  await expect(page.getByText('还没有动作类型')).toBeVisible();
  await page.getByLabel('清空搜索').click();
  await expect(page.getByText('adjust_customer_level')).toBeVisible();

  // ---- 3. run history + detail ----
  await page.getByRole('tab', { name: /运行历史/ }).click();
  await expect(page.getByText('SUCCEEDED', { exact: true }).first()).toBeVisible();
  await page.getByRole('link', { name: '查看 ›' }).first().click();

  // 壳层顶栏标题所属模块（详情路由不再落到「工作台」兜底）
  await expect(page.getByRole('heading', { name: '动作管理', level: 1 }).first()).toBeVisible();
  await expect(page.getByText('逐对象结果')).toBeVisible();
  await expect(page.getByText('副作用投递')).toBeVisible();
  await page.getByText('查看投递内容').first().click();
  await expect(page.getByText('customer.level.changed')).toBeVisible();

  // revert
  await page.getByRole('button', { name: '撤销此运行' }).click();
  await expect(page.getByText('已撤销').first()).toBeVisible();
  expect(revertCalls).toBe(1);

  // single idempotent execute per requestId
  expect(executedRequests.length).toBe(1);
  expect(executedRequests[0].objectIds).toEqual(['object-1']);
});
