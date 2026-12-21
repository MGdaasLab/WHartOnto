import { expect, test } from '@playwright/test';

test('data integration navigation surfaces m2 pages', async ({ page }) => {
  const adminPermissions = [
    'PROJECT_READ',
    'MEMBER_READ',
    'MEMBER_MANAGE',
    'AUDIT_READ',
    'ONTOLOGY_READ',
    'ONTOLOGY_EDIT',
    'ONTOLOGY_BRANCH_WRITE',
    'ONTOLOGY_PROPOSAL_SUBMIT',
    'ONTOLOGY_PROPOSAL_REVIEW',
    'ONTOLOGY_PUBLISH',
    'OBJECT_EXPLORE',
    'ANALYTICS_READ',
    'INTEGRATION_READ',
    'INTEGRATION_MANAGE',
    'MAPPING_EDIT',
    'HYDRATION_RUN'
  ];
  const project = {
    id: 'p1',
    code: 'drp',
    name: 'DRP 穿透监管项目',
    status: 'ACTIVE',
    role: 'PROJECT_ADMIN',
    permissions: adminPermissions
  };
  const user = { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' };

  let authenticated = false;

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();

    async function ok(data: unknown) {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, timestamp: '2026-07-06T00:00:00' })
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
          timestamp: '2026-07-06T00:00:00'
        })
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
        await unauthorized();
        return;
      }
      await ok({ user, systemRole: 'SYSTEM_ADMIN', systemPermissions: [], projects: [project] });
      return;
    }
    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'data-sources', label: '数据源', path: '/data-sources', iconKey: 'database', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 10 },
        { itemKey: 'mapping', label: '数据映射', path: '/mapping', iconKey: 'mapping', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 20 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-sources') {
      await ok([{ id: 'source-1', projectId: 'p1', name: 'DRP ERP', code: 'drp_erp', type: 'POSTGRES', status: 'ACTIVE', createdAt: '2026-07-06T00:00:00', updatedAt: '2026-07-06T00:00:00' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-sources/source-1') {
      await ok({
        id: 'source-1',
        projectId: 'p1',
        name: 'DRP ERP',
        code: 'drp_erp',
        type: 'POSTGRES',
        status: 'ACTIVE',
        configVersion: 1,
        config: { host: 'db.internal', port: 5432, database: 'drp', schema: 'public', username: 'app', sslMode: 'prefer' },
        createdAt: '2026-07-06T00:00:00',
        updatedAt: '2026-07-06T00:00:00'
      });
      return;
    }
    if (method === 'GET' && path === '/projects/p1/datasets') {
      await ok([{ id: 'dataset-1', projectId: 'p1', dataSourceId: 'source-1', schemaSnapshotId: 'snapshot-1', code: 'contract', name: '合同表', datasetType: 'TABLE', externalName: 'drp.contract', syncMode: 'FULL_REFRESH' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/datasets/dataset-1/fields') {
      await ok([{ id: 'field-1', projectId: 'p1', datasetId: 'dataset-1', code: 'amount', name: '合同金额', dataType: 'DECIMAL', nullable: true, ordinal: 1, rawType: 'numeric' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok([{ id: 'object-1', projectId: 'p1', code: 'contract', name: '合同', status: 'ACTIVE' }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types/object-1/properties') {
      await ok([{ id: 'property-1', projectId: 'p1', objectTypeId: 'object-1', code: 'amount', name: '合同金额', dataType: 'number', required: false, sortOrder: 1 }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology-mappings') {
      await ok([{ id: 'mapping-1', projectId: 'p1', datasetId: 'dataset-1', objectTypeId: 'object-1', name: '合同映射', status: 'ACTIVE', schemaSnapshotId: 'snapshot-1', operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY', draftExists: false, fieldCount: 1, fields: [] }]);
      return;
    }

    await ok([]);
  });

  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();

  await page.getByRole('link', { name: '数据源' }).click();
  await expect(page.getByRole('heading', { name: '数据源', level: 1 })).toBeVisible();
  await expect(page.getByRole('button', { name: /DRP ERP/ })).toBeVisible();
  // 连接配置块已从详情页移除；用详情头部的编码断言详情已加载（副标题与元信息各出现一次，取首个）
  await expect(page.locator('.ds-inspector-card').getByText('drp_erp').first()).toBeVisible();
  // 合同表是数据集瓦片（button + aria-pressed）
  await expect(page.getByRole('button', { name: /^合同表/ })).toBeVisible();

  await page.getByRole('link', { name: '数据映射' }).click();
  await expect(page.getByRole('heading', { name: '数据映射', level: 1 })).toBeVisible();
  await expect(page.getByRole('link', { name: '管道构建' })).toHaveCount(0);
  await expect(page.getByRole('link', { name: '数据血缘' })).toHaveCount(0);
});
