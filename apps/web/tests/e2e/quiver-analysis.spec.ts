import { expect, test } from '@playwright/test';

test('Quiver analysis dashboard consumes explorer handoff, runs cards, drills and executes actions', async ({ page }) => {
  const permissions = [
    'PROJECT_READ', 'ONTOLOGY_READ', 'OBJECT_EXPLORE', 'ANALYTICS_READ', 'ACTION_EXECUTE'
  ];
  const project = {
    id: 'p1', code: 'general', name: '通用经营项目', status: 'ACTIVE',
    role: 'ANALYST', permissions
  };
  const user = { id: 'u1', username: 'analyst', displayName: '业务分析师', email: 'analyst@local' };
  const objectTypes = [
    { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
  ];
  const properties = [
    { id: 'prop-status', projectId: 'p1', objectTypeId: 'customer-type', code: 'status', name: '状态', dataType: 'string', required: false, sortOrder: 1 },
    { id: 'prop-amount', projectId: 'p1', objectTypeId: 'customer-type', code: 'amount', name: '金额', dataType: 'number', required: false, sortOrder: 2 }
  ];
  const aggregateKpi = { buckets: [{ key: '', values: { COUNT: 3, SUM_amount: 350 } }], objectCount: 3, truncated: false, skippedValues: {} };
  const aggregateTrend = {
    buckets: [
      { key: '2026-09-13', values: { COUNT: 1 } },
      { key: '2026-09-14', values: { COUNT: 2 } }
    ],
    objectCount: 3, truncated: false, skippedValues: {}
  };
  const aggregateBreakdown = {
    buckets: [
      { key: 'ACTIVE', values: { COUNT: 2 } },
      { key: 'CLOSED', values: { COUNT: 1 } }
    ],
    objectCount: 3, truncated: false, skippedValues: {}
  };
  const drillPage = {
    items: [
      {
        id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
        properties: { status: 'ACTIVE', amount: 100 }, objectVersion: 1,
        ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '2026-09-14T00:00:00', updatedAt: '2026-09-14T00:00:00'
      }
    ],
    page: 0, size: 50, totalElements: 1, totalPages: 1
  };
  const actionTypes = [{
    id: 'action-type-1', code: 'mark_risk', name: '标记风险', targetObjectTypeId: 'customer-type',
    status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
  }];
  const actionRun = {
    id: 'run-1', actionTypeId: 'action-type-1', actionTypeName: '标记风险', requestId: 'req-1',
    status: 'SUCCEEDED', targetSource: 'EXPLICIT', targetCount: 1, succeeded: 1, failed: 0,
    reverted: false, objectResults: [{ objectId: 'object-1', primaryKey: 'C-001', status: 'SUCCEEDED', appliedEditCount: 1 }]
  };
  // 探索器交接过来的过滤条件:真实交接里的 where 是 AND 组(ObjectExplorerPage.currentQuery),
  // 对象类型声明的 status 属性被用来过滤,断言聚合/钻取请求必须原样带上它
  const handoffWhere = {
    kind: 'GROUP',
    operator: 'AND',
    children: [{ kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' }]
  };
  // 交接上下文:POST 响应与 GET 回读共用同一份常量,两个分支的形状不会漂移
  const analysisContext = {
    id: 'ctx-1', projectId: 'p1', sourceType: 'QUERY',
    query: {
      objectTypeId: 'customer-type',
      where: handoffWhere,
      sort: [{ field: 'primaryKey', direction: 'ASC' }],
      page: 0,
      size: 50
    },
    objectTypeId: 'customer-type', summary: { hitCount: 3, description: '查询上下文' },
    createdAt: '2026-09-15T00:00:00'
  };

  let authenticated = false;
  let executedAction = false;
  const apiCalls: Array<{ method: string; path: string }> = [];
  const aggregateBodies: Array<Record<string, any>> = [];
  const drillBodies: Array<Record<string, any>> = [];
  let handoffBody: Record<string, any> | undefined;
  let actionExecuteBody: Record<string, any> | undefined;

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();
    apiCalls.push({ method, path });

    async function ok(data: unknown) {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, timestamp: '2026-09-15T00:00:00' })
      });
    }

    if (method === 'GET' && path === '/auth/config') {
      await ok({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      return;
    }
    if (method === 'POST' && path === '/auth/session') {
      authenticated = true;
      await ok({ user, systemRole: 'USER', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/auth/me') {
      if (!authenticated) {
        await route.fulfill({ status: 401, contentType: 'application/json', body: '{}' });
        return;
      }
      await ok({ user, systemRole: 'USER', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'object-sets', label: '对象探索器', path: '/object-sets', iconKey: 'layers', groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, enabled: true, fixed: false, sortOrder: 10 },
        { itemKey: 'quiver', label: '高级分析看板', path: '/quiver', iconKey: 'chart', groupKey: 'intelligence', groupLabel: '智能', groupSortOrder: 40, enabled: true, fixed: false, sortOrder: 20 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok(objectTypes);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types/customer-type/properties') {
      await ok(properties);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-sets') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects') {
      await ok(drillPage);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/analysis-contexts') {
      handoffBody = request.postDataJSON();
      await ok(analysisContext);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/analysis-contexts/ctx-1') {
      await ok(analysisContext);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/quiver-dashboards') {
      await ok([]);
      return;
    }
    if (method === 'GET' && (path === '/projects/p1/ontology-mappings' || path === '/projects/p1/datasets')) {
      await ok([]);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/object-query/aggregate') {
      const body = route.request().postDataJSON();
      aggregateBodies.push(body);
      if (body?.groupBy?.type === 'PROPERTY') {
        await ok(aggregateBreakdown);
      } else if (body?.groupBy?.type === 'DATE_BUCKET') {
        await ok(aggregateTrend);
      } else {
        await ok(aggregateKpi);
      }
      return;
    }
    if (method === 'POST' && path === '/projects/p1/object-query/search') {
      drillBodies.push(route.request().postDataJSON());
      await ok(drillPage);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/action-types') {
      await ok({ items: actionTypes, page: 0, size: 20, totalElements: actionTypes.length, totalPages: 1 });
      return;
    }
    if (method === 'POST' && path === '/projects/p1/action-types/action-type-1/execute') {
      executedAction = true;
      actionExecuteBody = request.postDataJSON();
      await ok(actionRun);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDE/links') {
      await ok({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDE/lineage') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDE') {
      await ok(drillPage.items[0]);
      return;
    }
    await ok([]);
  });

  // login lands on home
  await page.goto('/');
  await page.getByLabel('用户名').fill('analyst');
  await page.getByLabel('密码').fill('analyst123');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('heading', { name: '工作台' })).toBeVisible();

  // explorer: select type, send to quiver
  await page.getByRole('link', { name: '对象探索器' }).click();
  await page.getByLabel('对象类型').selectOption('customer-type');
  await expect(page.getByRole('table', { name: '对象列表' })).toBeVisible();
  await page.getByRole('button', { name: '发送到高级分析' }).click();

  // quiver: 横幅展示交接来源与摘要(命中数 + 描述),左栏「当前上下文」卡展示来源与对象数
  await expect(page.getByRole('heading', { name: '高级分析看板' })).toBeVisible();
  const handoffBanner = page.locator('.quiver-handoff-banner');
  await expect(handoffBanner.getByText('已载入分析上下文')).toBeVisible();
  await expect(handoffBanner.locator('span')).toHaveText('3 个对象 · 查询上下文');
  const contextCard = page.getByRole('complementary', { name: '分析上下文导航' }).locator('.quiver-handoff-card');
  await expect(contextCard.locator('strong')).toHaveText('来自对象探索器');
  await expect(contextCard.locator('p')).toHaveText('3 个对象已进入分析上下文。查询上下文');

  // run analysis
  await page.getByRole('button', { name: /运行分析/ }).click();
  // 卡片库的说明文案里也有「对象数量」,断言必须限定在 KPI 卡片容器内
  const kpiGrid = page.locator('.quiver-kpi-grid');
  await expect(kpiGrid.getByText('对象数量', { exact: true })).toBeVisible();
  // 第一个数值格就是 COUNT 指标本身(整格文本),不做子串匹配
  await expect(kpiGrid.locator('.quiver-kpi-value').first()).toHaveText('3');
  await expect(page.getByRole('img', { name: '时间序列趋势' })).toBeVisible();

  // 第四张卡:多数据源矩阵(mock 的 ontology-mappings / datasets 为空,断卡标题与空态)
  const sourceMatrixCard = page.locator('.quiver-analysis-card').filter({ hasText: '多数据源联合分析' });
  await expect(sourceMatrixCard).toHaveCount(1);
  await expect(sourceMatrixCard.locator('.quiver-analysis-card-title')).toHaveText('多数据源联合分析');
  await expect(sourceMatrixCard.getByText('当前对象类型还没有可追溯的数据源映射。', { exact: true })).toBeVisible();

  // drill into a breakdown bucket
  await page.getByRole('button', { name: '钻取 ACTIVE' }).click();
  await expect(page.getByRole('button', { name: 'C-001' })).toBeVisible();

  // open object 360° from the drill row
  await page.getByRole('button', { name: 'C-001' }).click();
  const detailDialog = page.getByRole('dialog', { name: '对象 360°' });
  await expect(detailDialog).toBeVisible();
  await expect(detailDialog.getByRole('table', { name: '属性与来源' })).toBeVisible();
  await expect(detailDialog.locator('code', { hasText: 'C-001' }).first()).toBeVisible();
  await detailDialog.getByRole('button', { name: '关闭' }).click();
  await expect(detailDialog).toBeHidden();

  // action panel executes on drill targets
  await page.getByRole('tab', { name: '动作' }).click();
  await page.getByRole('button', { name: /对当前页 \d+ 个对象执行动作/ }).click();
  const executeDialog = page.getByRole('dialog');
  await expect(executeDialog.getByRole('heading', { name: '执行动作' })).toBeVisible();
  await executeDialog.getByLabel('动作类型').selectOption('action-type-1');
  await executeDialog.getByRole('button', { name: '执行动作', exact: true }).click();
  await expect.poll(() => executedAction).toBe(true);
  await expect(executeDialog.getByRole('table')).toContainText('已应用 1 条属性编辑');

  // aggregate + search + action endpoints were exercised
  expect(apiCalls.some((call) => call.path === '/projects/p1/object-query/aggregate')).toBe(true);
  expect(apiCalls.some((call) => call.path === '/projects/p1/object-query/search')).toBe(true);
  expect(apiCalls.some((call) => call.path === '/projects/p1/action-types/action-type-1/execute')).toBe(true);

  // the handoff carried the explorer query and its filter, and every card ran with the applied time window
  expect(handoffBody).toMatchObject({
    sourceType: 'QUERY',
    query: { objectTypeId: 'customer-type', sort: [{ field: 'primaryKey', direction: 'ASC' }] }
  });
  const kpiBody = aggregateBodies.find((body) => !body.groupBy);
  expect(kpiBody?.objectTypeId).toBe('customer-type');
  expect(kpiBody?.timeWindow).toEqual({ property: 'updatedAt', interval: 'DAY', range: '30d' });
  // 交接过来的过滤条件必须真正进入聚合请求的 where,而不是只对齐了对象类型
  expect(kpiBody?.where?.where?.children).toEqual([handoffWhere]);

  // the drill lands in the same universe: handoff predicate + time window + bucket predicate are all present
  // (断言各项的存在性,不依赖 children 里易变的下标顺序)
  const drillBody = drillBodies[drillBodies.length - 1];
  expect(drillBody?.objectTypeId).toBe('customer-type');
  expect(drillBody?.where?.operator).toBe('AND');
  const drillChildren: Array<Record<string, any>> = drillBody?.where?.children ?? [];
  expect(drillChildren).toContainEqual(handoffWhere);
  expect(drillChildren).toContainEqual({ kind: 'PREDICATE', operator: 'EQ', property: 'status', value: 'ACTIVE' });
  expect(drillChildren.some((child) => child.operator === 'GTE' && child.property === 'updatedAt')).toBe(true);

  // the action ran on the drill result objects, not on an unbounded query
  expect(actionExecuteBody?.objectIds).toEqual(['object-1']);
});
