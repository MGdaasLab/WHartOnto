import { expect, test } from '@playwright/test';

test('M3 Funnel hydrates direct mappings and exposes idempotent object queries', async ({ page }) => {
  const permissions = [
    'PROJECT_READ',
    'ONTOLOGY_READ',
    'OBJECT_EXPLORE',
    'ANALYTICS_READ',
    'INTEGRATION_READ',
    'INTEGRATION_MANAGE',
    'MAPPING_EDIT',
    'HYDRATION_RUN'
  ];
  const project = {
    id: 'p1', code: 'general', name: '通用经营项目', status: 'ACTIVE',
    role: 'PROJECT_ADMIN', permissions
  };
  const user = { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' };
  const dataset = {
    id: 'dataset-1', projectId: 'p1', dataSourceId: 'source-1', schemaSnapshotId: 'snapshot-1',
    code: 'customers', name: '客户统一表', datasetType: 'TABLE', externalName: 'staging.customers',
    syncMode: 'FULL_REFRESH'
  };
  const mapping = {
    id: 'mapping-1', projectId: 'p1', datasetId: 'dataset-1', objectTypeId: 'customer-type',
    name: '客户映射', status: 'ACTIVE', schemaSnapshotId: 'snapshot-1',
    operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
    draftExists: false, fieldCount: 2, fields: [],
    linkMappings: [{ id: 'link-mapping-1', linkTypeId: 'link-customer-parent', sourceFieldId: 'field-parent', direction: 'OUTGOING', referencedObjectTypeId: 'customer-type', referencedIdentityPropertyId: 'property-customer-id', orphanPolicy: 'DEFER' }]
  };
  const objects = [
    {
      id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
      properties: { customer_id: 'C-001', customer_name: 'Alpha' }, objectVersion: 1,
      ontologyVersionId: 'ontology-v1', sourceVersion: 'version-1',
      createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
    },
    {
      id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'C-002', objectKey: 'Qy0wMDI',
      properties: { customer_id: 'C-002', customer_name: 'Beta' }, objectVersion: 1,
      ontologyVersionId: 'ontology-v1', sourceVersion: 'version-1',
      createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
    }
  ];

  let authenticated = false;
  let directRunNumber = 0;
  let directRuns: Array<Record<string, any>> = [];
  let savedSets: Array<Record<string, any>> = [];
  const apiCalls: Array<{ method: string; path: string }> = [];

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
        body: JSON.stringify({ success: true, data, timestamp: '2026-07-27T00:00:00' })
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
        { itemKey: 'mapping', label: '数据映射', path: '/mapping', iconKey: 'mapping', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 20 },
        { itemKey: 'object-sets', label: '对象集合', path: '/object-sets', iconKey: 'layers', groupKey: 'modeling', groupLabel: '建模', groupSortOrder: 30, enabled: true, fixed: false, sortOrder: 10 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-sources') {
      await ok([{ id: 'source-1', projectId: 'p1', name: 'Staging PostgreSQL', code: 'staging', type: 'POSTGRES', status: 'ACTIVE' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/datasets') {
      await ok([dataset]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/datasets/dataset-1/fields') {
      await ok([
        { id: 'field-customer-id', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-1', code: 'customer_id', name: '客户编号', dataType: 'STRING', nullable: false, ordinal: 1 },
        { id: 'field-customer-name', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-1', code: 'customer_name', name: '客户名称', dataType: 'STRING', nullable: true, ordinal: 2 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/datasets/dataset-1/versions') {
      await ok(directRuns.map((run) => run.datasetVersion));
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology-mappings') {
      await ok([mapping]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology-mappings/mapping-1/hydration-runs') {
      const latest = directRuns[0];
      if (latest?.latestFunnelRun?.status === 'PENDING') {
        const firstHydration = latest.datasetVersion.versionNo === 1;
        latest.datasetVersion = {
          ...latest.datasetVersion,
          status: 'CONSUMED',
          consumedAt: '2026-07-27T00:02:00'
        };
        latest.latestFunnelRun = {
          ...latest.latestFunnelRun,
          status: 'SUCCEEDED',
          readCount: 2,
          validCount: 2,
          createdCount: firstHydration ? 2 : 0,
          unchangedCount: firstHydration ? 0 : 2,
          finishedAt: '2026-07-27T00:02:00'
        };
      }
      await ok(directRuns);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/ontology-mappings/mapping-1/hydration-runs') {
      directRunNumber += 1;
      const directRun = {
        id: `direct-version-${directRunNumber}`,
        mappingId: 'mapping-1',
        objectTypeId: 'customer-type',
        datasetVersion: {
          id: `direct-version-${directRunNumber}`, projectId: 'p1', datasetId: 'dataset-1', versionNo: directRunNumber,
          schemaSnapshotId: 'snapshot-1', status: 'HYDRATING', batchMode: 'FULL_SNAPSHOT',
          createdAt: '2026-07-27T00:00:00', updatedAt: '2026-07-27T00:00:00'
        },
        latestFunnelRun: {
          id: `direct-funnel-${directRunNumber}`, projectId: 'p1', datasetVersionId: `direct-version-${directRunNumber}`, mappingId: 'mapping-1',
          objectTypeId: 'customer-type', ontologyVersionId: 'ontology-v1', status: 'PENDING', attemptNo: 1,
          readCount: 0, validCount: 0, rejectedCount: 0, createdCount: 0, updatedCount: 0, deletedCount: 0,
          unchangedCount: 0, linkCandidateCount: 0, linkCreatedCount: 0, linkDeletedCount: 0, linkPendingCount: 0,
          createdAt: '2026-07-27T00:00:00'
        },
        createdBy: 'u1', createdByDisplayName: '平台管理员'
      };
      directRuns = [directRun, ...directRuns];
      await ok(directRun);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok([{ id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'PUBLISHED' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/link-types') {
      await ok([{ id: 'link-customer-parent', projectId: 'p1', code: 'customer_parent', name: '客户上级', sourceObjectTypeId: 'customer-type', targetObjectTypeId: 'customer-type', cardinality: 'MANY_TO_ONE' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types/customer-type/properties') {
      await ok([
        { id: 'property-customer-id', projectId: 'p1', objectTypeId: 'customer-type', code: 'customer_id', name: '客户编号', dataType: 'string', required: true, sortOrder: 1 },
        { id: 'property-customer-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'customer_name', name: '客户名称', dataType: 'string', required: false, sortOrder: 2 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-sets') {
      await ok(savedSets);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/object-sets') {
      const body = request.postDataJSON() as Record<string, any>;
      const saved = {
        id: 'object-set-1', projectId: 'p1', objectTypeId: 'customer-type', name: body.name,
        mode: body.mode, visibility: body.visibility, ownerId: 'u1', query: body.query,
        memberCount: 0, createdAt: '', updatedAt: ''
      };
      savedSets = [saved];
      await ok(saved);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/object-sets/object-set-1/resolve') {
      await ok({ items: [objects[0]], page: 0, size: 50, totalElements: 1, totalPages: 1 });
      return;
    }
    if (method === 'POST' && path === '/projects/p1/object-query/search') {
      await ok({ items: [objects[0]], page: 0, size: 50, totalElements: 1, totalPages: 1 });
      return;
    }
    if (method === 'POST' && path === '/projects/p1/object-query/traverse') {
      await ok({
        nodes: [{ depth: 0, object: objects[0] }, { depth: 1, object: objects[1] }],
        edges: [{ linkId: 'object-link-1', linkTypeId: 'link-customer-parent', sourceObjectId: 'object-1', targetObjectId: 'object-2' }],
        reachedDepth: 1,
        truncated: false
      });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects') {
      await ok({ items: objects, page: 0, size: 50, totalElements: 2, totalPages: 1 });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDE/links') {
      await ok({
        items: [{
          id: 'object-link-1', linkTypeId: 'link-customer-parent', direction: 'OUTGOING',
          neighbor: objects[1]
        }],
        page: 0, size: 50, totalElements: 1, totalPages: 1
      });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDE/lineage') {
      await ok([{
        propertyCode: 'customer_name', value: 'Alpha', mappingId: 'mapping-crm',
        sourceVersion: 'version-1', sourceRunId: 'funnel-run-1', sourcePriority: 25,
        conflictPolicy: 'SOURCE_PRIORITY', winner: true
      }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDE') {
      await ok(objects[0]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDI') {
      await ok(objects[1]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDI/links') {
      await ok({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects/Qy0wMDI/lineage') {
      await ok([]);
      return;
    }

    await ok([]);
  });

  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();

  await page.getByRole('link', { name: '数据映射' }).click();
  await expect(page.getByRole('heading', { name: '数据映射', level: 1 })).toBeVisible();
  await page.getByRole('button', { name: '客户' }).click();
  await page.getByRole('button', { name: '立即注水' }).click();
  await page.getByRole('dialog', { name: '确认直接注水' }).getByRole('button', { name: '确认注水' }).click();
  const directHydration = page.getByRole('region', { name: '直接注水' });
  await expect(directHydration).toContainText('读取 2');
  await expect(directHydration).toContainText('新增 2');
  await expect(directHydration).toContainText('更新 0');
  await expect(directHydration).toContainText('删除 0');
  await expect(directHydration).toContainText('未变 0');

  await page.getByRole('link', { name: '对象集合' }).click();
  await page.setViewportSize({ width: 1440, height: 900 });
  const navigation = page.getByRole('region', { name: '对象集导航' });
  const results = page.getByRole('region', { name: '对象探索结果' });
  await expect(results).toBeVisible();
  await expect(navigation).toBeHidden();
  await page.getByRole('button', { name: /客户.*customer/ }).click();
  await expect(navigation).toBeVisible();
  await expect(page.getByRole('row', { name: /C-002/ })).toBeVisible();
  await page.getByLabel('搜索对象').fill('Alpha');
  await page.getByRole('button', { name: '运行查询' }).click();
  const objectTable = page.getByRole('table', { name: '对象列表' });
  await expect(objectTable.getByRole('row', { name: /C-001/ })).toBeVisible();
  await expect(objectTable.getByRole('row', { name: /C-002/ })).toHaveCount(0);
  await page.getByRole('button', { name: '保存动态集' }).click();
  await page.getByLabel('对象集名称').fill('Alpha 客户');
  await page.getByRole('button', { name: '保存', exact: true }).click();
  await expect(page.getByRole('button', { name: '我的对象集' })).toContainText('Alpha 客户');
  await page.getByRole('row', { name: /C-001/ }).click();
  const context = page.getByRole('complementary', { name: '探索上下文' });
  const detailDialog = page.getByRole('dialog', { name: '对象 360°' });
  await expect(detailDialog).toBeVisible();
  await expect(detailDialog).toHaveClass(/modal-lg/);
  // 右栏只剩当前查询摘要,不再承载详情
  await expect(context.getByRole('region', { name: '当前查询' })).toBeVisible();
  await expect(context.getByRole('table', { name: '属性与来源' })).toHaveCount(0);

  // 属性与来源合并表(弹窗内)
  const mergedTable = detailDialog.getByRole('table', { name: '属性与来源' });
  await expect(mergedTable.getByRole('row', { name: /customer_name Alpha mapping-crm 25 胜出/ })).toBeVisible();

  // 图谱模式:遍历自动触发,聚合扇区布局 + 束化贝塞尔边 + 关系图例
  await expect(detailDialog.locator('.object-graph-wrap')).toBeVisible();
  await expect(detailDialog.locator('.object-graph-node').first()).toBeVisible();
  const graphEdge = detailDialog.locator('.react-flow__edge-path').first();
  // 单邻居时束化路径会退化成直线(零包围盒),按 d 属性断言而不是包围盒可见性
  await expect(graphEdge).toHaveCount(1);
  await expect.poll(async () => graphEdge.getAttribute('d')).toMatch(/^M -?[\d.]+ -?[\d.]+ C /);
  await expect(detailDialog.getByRole('group', { name: '关系图例' })).toContainText('客户上级');
  await expect(detailDialog.getByRole('group', { name: '图谱视图控制' }).getByRole('button', { name: '适应画布' })).toBeVisible();

  // 切到列表视图:一跳关系 + 周边对象
  await detailDialog.getByRole('button', { name: '切换到列表视图' }).click();
  await expect(detailDialog.getByText('客户上级')).toBeVisible();
  await expect(detailDialog.getByText('出向')).toBeVisible();
  await expect(detailDialog.getByRole('table', { name: '对象关系列表' }).locator('code', { hasText: 'C-002' }).first()).toBeVisible();
  // 属性摘要:键值标签展示,不再是截断的原始 JSON
  const relationsTable = detailDialog.getByRole('table', { name: '对象关系列表' });
  await expect(relationsTable.locator('.property-summary-chip').first()).toBeVisible();
  await expect(detailDialog.getByRole('table', { name: '周边对象列表' }).locator('code', { hasText: 'C-002' }).first()).toBeVisible();

  // 面包屑导航:列表中查看邻居 C-002,再返回 C-001
  await detailDialog.getByRole('button', { name: '查看 C-002' }).click();
  await expect(detailDialog.getByRole('navigation', { name: '对象导航历史' }).getByText('客户 C-001')).toBeVisible();
  await detailDialog.getByRole('button', { name: '返回 客户 C-001' }).click();
  await expect(detailDialog.getByRole('navigation', { name: '对象导航历史' }).getByText('客户 C-001', { exact: true })).toBeVisible();

  // 关闭弹窗后顶部导航条 + 主工作区 + 右侧上下文两栏布局仍然完整
  await detailDialog.getByRole('button', { name: '关闭' }).click();
  await expect(detailDialog).toBeHidden();

  const navBox = await navigation.boundingBox();
  const mainBox = await results.boundingBox();
  const rightBox = await context.boundingBox();
  expect(navBox && mainBox && rightBox).toBeTruthy();
  expect(navBox!.width).toBeGreaterThan(0);
  expect(navBox!.height).toBeGreaterThan(0);
  expect(mainBox!.width).toBeGreaterThan(0);
  expect(mainBox!.height).toBeGreaterThan(0);
  expect(rightBox!.width).toBeGreaterThan(0);
  expect(rightBox!.height).toBeGreaterThan(0);
  expect(mainBox!.x + mainBox!.width).toBeLessThanOrEqual(rightBox!.x + 1);

  await page.setViewportSize({ width: 1280, height: 820 });
  await expect.poll(async () => {
    const compactMain = await results.boundingBox();
    const compactRight = await context.boundingBox();
    if (!compactMain || !compactRight) return false;
    return compactMain.x + compactMain.width <= compactRight.x + 1
      && compactRight.x + compactRight.width <= 1280;
  }).toBe(true);

  await page.setViewportSize({ width: 1100, height: 800 });
  await expect(context).toBeHidden();
  await expect(navigation).toBeVisible();
  await expect(results).toBeVisible();

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.getByRole('link', { name: '数据映射' }).click();
  await page.getByRole('button', { name: '客户' }).click();
  await page.getByRole('button', { name: '立即注水' }).click();
  await page.getByRole('dialog', { name: '确认直接注水' }).getByRole('button', { name: '确认注水' }).click();
  await expect(directHydration).toContainText('未变 2');
  await expect(directHydration.locator('summary')).toContainText('最近 2 次');

  expect(apiCalls).toContainEqual({ method: 'GET', path: '/projects/p1/ontology-mappings' });
  expect(apiCalls).toContainEqual({ method: 'GET', path: '/projects/p1/datasets/dataset-1/fields' });
  expect(apiCalls.filter((call) => call.method === 'POST' && call.path === '/projects/p1/ontology-mappings/mapping-1/hydration-runs')).toHaveLength(2);
  expect(apiCalls.some((call) => call.path.includes('/dataset-versions/'))).toBe(false);
  expect(apiCalls.some((call) => call.path === '/projects/p1/funnel-runs')).toBe(false);
});
