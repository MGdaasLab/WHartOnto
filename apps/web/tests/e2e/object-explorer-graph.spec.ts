import { expect, test } from '@playwright/test';

test('crowded neighbours are aggregated without overlapping', async ({ page }) => {
  let authenticated = false;
  const user = { id: 'u1', username: 'admin', displayName: '管理员', email: 'a@b.c' };
  const permissions = ['PROJECT_READ', 'ONTOLOGY_READ', 'OBJECT_EXPLORE'];
  const project = { id: 'p1', code: 'general', name: '通用经营项目', status: 'ACTIVE', role: 'PROJECT_ADMIN', permissions };

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();
    async function ok(data: unknown) {
      await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data, timestamp: '' }) });
    }
    if (method === 'GET' && path === '/auth/config') { await ok({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' }); return; }
    if (method === 'POST' && path === '/auth/session') { authenticated = true; await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] }); return; }
    if (method === 'GET' && path === '/auth/me') {
      if (!authenticated) { await route.fulfill({ status: 401, contentType: 'application/json', body: '{}' }); return; }
      await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] }); return;
    }
    if (method === 'GET' && path === '/system/menu-items') { await ok([{ itemKey: 'object-sets', label: '对象集合', path: '/object-sets', iconKey: 'objects', groupKey: 'objects', groupLabel: '对象', groupSortOrder: 30, enabled: true, fixed: false, sortOrder: 10 }]); return; }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') { await ok([{ id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }]); return; }
    if (method === 'GET' && path === '/projects/p1/ontology/link-types') { await ok([{ id: 'lt-1', projectId: 'p1', code: 'parent', name: '客户上级', sourceObjectTypeId: 'customer-type', targetObjectTypeId: 'customer-type', cardinality: 'MANY_TO_ONE' }]); return; }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types/customer-type/properties') { await ok([]); return; }
    if (method === 'GET' && path === '/projects/p1/object-sets') { await ok([]); return; }
    const obj = (id: string, key: string) => ({ id, objectTypeId: 'customer-type', primaryKey: key, objectKey: `key-${id}`, properties: {}, objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1', createdAt: '', updatedAt: '' });
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects') { await ok({ items: [obj('a', 'C-001')], page: 0, size: 50, totalElements: 1, totalPages: 1 }); return; }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/key-a') { await ok(obj('a', 'C-001')); return; }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/key-a/links') { await ok({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }); return; }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/key-a/lineage') { await ok([]); return; }
    if (method === 'POST' && path === '/projects/p1/object-query/traverse') {
      await ok({
        nodes: [
          { depth: 0, object: obj('a', 'C-001') },
          ...Array.from({ length: 24 }, (_, i) => ({ depth: 1, object: obj(`n${i}`, `N-${i}`) }))
        ],
        edges: Array.from({ length: 24 }, (_, i) => ({ linkId: `l${i}`, linkTypeId: 'lt-1', sourceObjectId: 'a', targetObjectId: `n${i}` })),
        groups: [{ linkTypeId: 'lt-1', neighborObjectTypeId: 'customer-type', direction: 'OUTGOING', count: 24 }],
        reachedDepth: 1, truncated: false
      });
      return;
    }
    await ok([]);
  });

  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();
  await page.getByRole('link', { name: '对象集合' }).click();
  await page.getByLabel('对象类型').selectOption('customer-type');
  await page.getByRole('row', { name: /C-001/ }).click();
  await expect(page.getByRole('dialog', { name: '对象 360°' })).toBeVisible();

  await expect(page.locator('.object-graph-node').first()).toBeVisible({ timeout: 5000 });
  await page.waitForTimeout(600);

  // 打开即自动 fitView:所有节点都落在图容器内,不会停在左上角原点
  const fitsInsideContainer = await page.evaluate(() => {
    const wrap = document.querySelector('.object-graph-wrap')?.getBoundingClientRect();
    if (!wrap) return false;
    const nodes = Array.from(document.querySelectorAll<HTMLElement>('.react-flow__node'));
    if (!nodes.length) return false;
    return nodes.every((element) => {
      const rect = element.getBoundingClientRect();
      return rect.left >= wrap.left - 1 && rect.top >= wrap.top - 1
        && rect.right <= wrap.right + 1 && rect.bottom <= wrap.bottom + 1;
    });
  });
  expect(fitsInsideContainer).toBe(true);

  const overlaps = await page.evaluate(() => {
    const els = Array.from(document.querySelectorAll<HTMLElement>('.react-flow__node'));
    const rects = els.map((el) => {
      const r = el.getBoundingClientRect();
      return { id: el.getAttribute('data-id') ?? '', x: r.x, y: r.y, w: r.width, h: r.height };
    });
    const inner = rects.map((r) => ({ id: r.id, x: r.x + 6, y: r.y + 6, w: r.w - 12, h: r.h - 12 }));
    const bad: Array<[string, string]> = [];
    for (let i = 0; i < inner.length; i += 1) {
      for (let j = i + 1; j < inner.length; j += 1) {
        const a = inner[i];
        const b = inner[j];
        const overlap = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h;
        if (overlap) bad.push([a.id, b.id]);
      }
    }
    return { nodeCount: rects.length, overlapPairs: bad };
  });
  console.log('NODES:', overlaps.nodeCount, 'OVERLAP PAIRS:', JSON.stringify(overlaps.overlapPairs));
  // 24 个同关系邻居按画布容量折叠为若干可见节点 + 1 个聚合节点,互不重叠
  expect(overlaps.nodeCount).toBeGreaterThanOrEqual(4);
  expect(overlaps.nodeCount).toBeLessThanOrEqual(9);
  expect(overlaps.overlapPairs).toEqual([]);

  // 关系图例与聚合计数
  await expect(page.locator('.object-graph-legend')).toContainText('客户上级');
  const aggregateText = (await page.locator('.object-graph-node.is-aggregate').first().textContent()) ?? '';
  // 聚合节点里还有展开按钮的 "+"/"−",只取数字
  const aggregateCount = Number(aggregateText.replace(/[^\d]/g, ''));
  const visibleNeighbors = await page.locator('.object-graph-node:not(.is-center):not(.is-aggregate)').count();
  // 可见邻居 + 聚合数 = 总邻居数,折叠不丢数据
  expect(visibleNeighbors + aggregateCount).toBe(24);

  // 悬停节点弹出信息卡:不能盖住节点本体(否则会挡住右下角的展开按钮)
  const hoverTarget = page.locator('.react-flow__node').nth(1);
  const nodeBox = await hoverTarget.boundingBox();
  await hoverTarget.hover();
  const tooltip = page.getByRole('tooltip');
  await expect(tooltip).toBeVisible();
  const tooltipBox = await tooltip.boundingBox();
  expect(nodeBox).not.toBeNull();
  expect(tooltipBox).not.toBeNull();
  const overlapsNode = tooltipBox!.x < nodeBox!.x + nodeBox!.width
    && nodeBox!.x < tooltipBox!.x + tooltipBox!.width
    && tooltipBox!.y < nodeBox!.y + nodeBox!.height
    && nodeBox!.y < tooltipBox!.y + tooltipBox!.height;
  expect(overlapsNode).toBe(false);
  // 展开按钮仍然可见可点
  await expect(hoverTarget.locator('.object-graph-expand')).toBeVisible();

  // 适应画布与中心节点
  await page.getByRole('button', { name: '适应画布' }).click();
  await expect(page.locator('.object-graph-node.is-center')).toBeVisible();
});
