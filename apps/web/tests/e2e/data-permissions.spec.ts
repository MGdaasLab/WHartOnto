import { expect, test } from '@playwright/test';

// WHONTO-38 数据权限 E2E(全 mock,无后端):
// 场景:admin 登录 → 菜单出现「数据权限」→ 页面三个 Tab →
//       标记目录新建 CONFIDENTIAL(断言 POST body)→
//       成员授权给 analyst 张三开 bank_account View-DENY、不给 clearance(断言 PUT body)→
//       切到受限的 analyst 视角(mock me + 对象列表已掩码/行缺失)→
//       对象浏览器断言:掩码单元格 *** + 受限徽标;被打标行从列表消失;被拒动作从执行弹窗消失。
test('data permissions admin configures grants and the restricted analyst view enforces them', async ({ page }) => {
  const adminPermissions = [
    'PROJECT_READ', 'MEMBER_READ', 'MEMBER_MANAGE', 'ONTOLOGY_READ',
    'OBJECT_EXPLORE', 'ANALYTICS_READ', 'ACTION_EXECUTE'
  ];
  // ANALYST 角色权限(ProjectPermissionPolicy.ANALYST_PERMISSIONS)
  const analystPermissions = [
    'PROJECT_READ', 'MEMBER_READ', 'ONTOLOGY_READ',
    'OBJECT_EXPLORE', 'ANALYTICS_READ', 'INTEGRATION_READ',
    'AI_CONFIG_READ', 'ACTION_EXECUTE'
  ];
  const adminUser = { id: 'u-admin', username: 'admin', displayName: '平台管理员', email: 'admin@local' };
  const analystUser = { id: 'user-analyst', username: 'analyst', displayName: '张三', email: 'analyst@local' };
  const adminProject = { id: 'p1', code: 'general', name: '通用经营项目', status: 'ACTIVE', role: 'PROJECT_ADMIN', permissions: adminPermissions };
  const analystProject = { id: 'p1', code: 'general', name: '通用经营项目', status: 'ACTIVE', role: 'ANALYST', permissions: analystPermissions };

  const objectTypes = [
    { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
  ];
  const properties = [
    { id: 'prop-customer-id', projectId: 'p1', objectTypeId: 'customer-type', code: 'customer_id', name: '客户编号', dataType: 'string', required: true, sortOrder: 1 },
    { id: 'prop-customer-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'customer_name', name: '客户名称', dataType: 'string', required: false, sortOrder: 2 },
    { id: 'prop-bank-account', projectId: 'p1', objectTypeId: 'customer-type', code: 'bank_account', name: '银行账户', dataType: 'string', required: false, sortOrder: 3 }
  ];
  const actionTypes = [
    { id: 'action-1', code: 'freeze_customer', name: '冻结客户', targetObjectTypeId: 'customer-type', status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1 },
    { id: 'action-2', code: 'revive_customer', name: '激活客户', targetObjectTypeId: 'customer-type', status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1 }
  ];

  // 标记目录是可变存储:新建 CONFIDENTIAL 后进列表,成员授权抽屉的通行标记复选框要用到
  const markingsStore: Array<Record<string, unknown>> = [
    { id: 'marking-secret', code: 'SECRET', name: '秘密', description: null, color: '#e11d48', createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00' }
  ];
  const memberSummary = { userId: 'user-analyst', username: 'analyst', displayName: '张三', role: 'ANALYST', grantCount: 0, clearanceCount: 0 };
  const memberDetail = { userId: 'user-analyst', grants: [], clearanceMarkingIds: [] };

  // admin 未受限;analyst 受限(bank_account View-DENY + 冻结动作 Apply-DENY,且无任何 clearance)
  const adminMe = {
    unrestricted: true, objectTypeDenyIds: [], propertyViewDenyCodes: [],
    propertyEditDenyIds: [], actionApplyDenyIds: [], clearanceMarkingIds: [],
    allMarkingIds: ['marking-secret']
  };
  const analystMe = {
    unrestricted: false, objectTypeDenyIds: [], propertyViewDenyCodes: ['bank_account'],
    propertyEditDenyIds: [], actionApplyDenyIds: ['action-1'], clearanceMarkingIds: [],
    allMarkingIds: ['marking-secret', 'marking-confidential']
  };

  // 后端对受限用户已经掩码(bank_account='***')并过滤掉无 clearance 的 CONFIDENTIAL 行(C-002)
  const adminObjects = [
    {
      id: 'object-1', objectTypeId: 'customer-type', primaryKey: 'C-001', objectKey: 'Qy0wMDE',
      properties: { customer_id: 'C-001', customer_name: '张三', bank_account: '6222020200011111' },
      objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1',
      createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00'
    },
    {
      id: 'object-2', objectTypeId: 'customer-type', primaryKey: 'C-002', objectKey: 'Qy0wMDI',
      properties: { customer_id: 'C-002', customer_name: '李四', bank_account: '6222020200022222' },
      objectVersion: 1, ontologyVersionId: 'v1', sourceVersion: 's1',
      createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00'
    }
  ];
  const analystObjects = [
    {
      ...adminObjects[0],
      properties: { customer_id: 'C-001', customer_name: '张三', bank_account: '***' }
    }
  ];

  let authenticated = false;
  let currentUser: 'admin' | 'analyst' = 'admin';
  const createdMarkingBodies: Array<Record<string, unknown>> = [];
  const memberPutBodies: Array<Record<string, unknown>> = [];

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();

    async function ok(data: unknown) {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ success: true, data, timestamp: '2026-10-20T00:00:00' })
      });
    }

    if (method === 'GET' && path === '/auth/config') {
      await ok({ strategy: 'LOCAL', loginPath: '/api/v1/auth/session', logoutPath: '/api/v1/auth/session' });
      return;
    }
    if (method === 'POST' && path === '/auth/session') {
      const body = request.postDataJSON();
      authenticated = true;
      currentUser = body.username === 'analyst' ? 'analyst' : 'admin';
      await ok({
        user: currentUser === 'analyst' ? analystUser : adminUser,
        systemRole: currentUser === 'analyst' ? 'USER' : 'SYSTEM_ADMIN',
        systemPermissions: [],
        projects: [currentUser === 'analyst' ? analystProject : adminProject]
      });
      return;
    }
    if (method === 'DELETE' && path === '/auth/session') {
      authenticated = false;
      await ok(null);
      return;
    }
    if (method === 'GET' && path === '/auth/me') {
      if (!authenticated) {
        await route.fulfill({ status: 401, contentType: 'application/json', body: '{}' });
        return;
      }
      await ok({
        user: currentUser === 'analyst' ? analystUser : adminUser,
        systemRole: currentUser === 'analyst' ? 'USER' : 'SYSTEM_ADMIN',
        systemPermissions: [],
        projects: [currentUser === 'analyst' ? analystProject : adminProject]
      });
      return;
    }
    if (method === 'GET' && path === '/system/menu-items') {
      await ok([
        { itemKey: 'home', label: '工作台', path: '/home', iconKey: 'home', groupKey: 'overview', groupLabel: '概览', groupSortOrder: 10, enabled: true, fixed: true, sortOrder: 10 },
        { itemKey: 'object-sets', label: '对象探索器', path: '/object-sets', iconKey: 'layers', groupKey: 'objects', groupLabel: '对象', groupSortOrder: 30, enabled: true, fixed: false, sortOrder: 10 },
        // V63 种子菜单项:数据权限(admin 组,sortOrder 55)
        { itemKey: 'data-permissions', label: '数据权限', path: '/data-permissions', iconKey: 'shield', groupKey: 'admin', groupLabel: '管理', groupSortOrder: 50, enabled: true, fixed: false, sortOrder: 55 }
      ]);
      return;
    }

    // 首页与探索器的基础数据
    if (method === 'GET' && (path === '/projects/p1/members' || path === '/projects/p1/proposals')) {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok(objectTypes);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/link-types') {
      await ok([]);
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
    if (method === 'GET' && path === '/projects/p1/action-types') {
      await ok({ items: actionTypes, page: 0, size: 200, totalElements: actionTypes.length, totalPages: 1 });
      return;
    }

    // WHONTO-38 数据权限端点(me 必须先于兜底 404 注册,否则入口门控拿到 404)
    if (method === 'GET' && path === '/projects/p1/data-permissions/me') {
      await ok(currentUser === 'analyst' ? analystMe : adminMe);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-permissions/markings') {
      await ok(markingsStore);
      return;
    }
    if (method === 'POST' && path === '/projects/p1/data-permissions/markings') {
      const body = request.postDataJSON();
      createdMarkingBodies.push(body);
      const created = {
        id: 'marking-confidential', code: body.code, name: body.name,
        description: body.description ?? null, color: body.color ?? null,
        createdAt: '2026-10-20T00:00:00', updatedAt: '2026-10-20T00:00:00'
      };
      markingsStore.push(created);
      await ok(created);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-permissions/marking-rules') {
      await ok([]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-permissions/members') {
      await ok([memberSummary]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-permissions/members/user-analyst') {
      await ok(memberDetail);
      return;
    }
    if (method === 'PUT' && path === '/projects/p1/data-permissions/members/user-analyst') {
      const body = request.postDataJSON();
      memberPutBodies.push(body);
      await ok({ ...memberDetail, grants: body.grants, clearanceMarkingIds: body.clearanceMarkingIds });
      return;
    }

    // 对象列表:admin 看全量明文;analyst 看到的已被后端掩码 + 缺失打标行
    if (method === 'GET' && path === '/projects/p1/object-types/customer-type/objects') {
      await ok({
        items: currentUser === 'analyst' ? analystObjects : adminObjects,
        page: 0, size: 50, totalElements: currentUser === 'analyst' ? 1 : 2, totalPages: 1
      });
      return;
    }

    await route.fulfill({ status: 404, contentType: 'application/json', body: '{"success":false}' });
  });

  // ---- 1. admin 登录,菜单出现「数据权限」 ----
  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('heading', { name: '早上好' })).toBeVisible();
  const dataPermissionsLink = page.getByRole('link', { name: '数据权限' });
  await expect(dataPermissionsLink).toBeVisible();

  // ---- 2. 数据权限页三个 Tab ----
  await dataPermissionsLink.click();
  await expect(page.getByRole('heading', { name: '数据权限', level: 1 })).toBeVisible();
  await expect(page.getByRole('tab', { name: '标记目录' })).toBeVisible();
  await expect(page.getByRole('tab', { name: '打标规则' })).toBeVisible();
  await expect(page.getByRole('tab', { name: '成员授权' })).toBeVisible();
  await expect(page.getByText('秘密')).toBeVisible();

  // ---- 3. 标记目录新建 CONFIDENTIAL(断言 POST body) ----
  await page.getByRole('button', { name: '+ 新建标记' }).click();
  const markingDialog = page.getByRole('dialog', { name: '新建标记' });
  await expect(markingDialog).toBeVisible();
  await markingDialog.getByLabel('标记编码 code').fill('CONFIDENTIAL');
  await markingDialog.getByLabel('标记名称 *').fill('机密');
  await markingDialog.getByRole('button', { name: '保存' }).click();
  await expect(markingDialog).toBeHidden();
  expect(createdMarkingBodies).toHaveLength(1);
  expect(createdMarkingBodies[0]).toEqual({ code: 'CONFIDENTIAL', name: '机密', description: undefined, color: undefined });
  // 列表失效重取后出现新标记
  await expect(page.getByText('机密')).toBeVisible();

  // ---- 4. 成员授权:analyst 张三 bank_account View-DENY、无 clearance(断言 PUT body) ----
  await page.getByRole('tab', { name: '成员授权' }).click();
  await expect(page.getByRole('table', { name: '成员授权列表' }).getByText('张三')).toBeVisible();
  await page.getByRole('button', { name: '✎' }).click();
  const drawer = page.getByRole('dialog', { name: '编辑授权 — 张三' });
  await expect(drawer).toBeVisible();
  // 明细 + 属性到位后矩阵渲染
  const bankViewDeny = drawer.getByRole('switch', { name: '客户 银行账户 不可见' });
  await expect(bankViewDeny).toBeVisible();
  // 通行标记区出现新建的「机密」,且默认不勾选(不给 clearance)
  const confidentialClearance = drawer.getByRole('checkbox', { name: '通行标记 机密' });
  await expect(confidentialClearance).toBeVisible();
  await expect(confidentialClearance).not.toBeChecked();
  await bankViewDeny.click();
  await expect(bankViewDeny).toHaveAttribute('aria-checked', 'true');
  await drawer.getByRole('button', { name: '保存授权' }).click();
  await expect(drawer).toBeHidden();
  expect(memberPutBodies).toHaveLength(1);
  expect(memberPutBodies[0]).toEqual({
    grants: [
      { grantType: 'PROPERTY_VIEW_DENY', objectTypeId: 'customer-type', propertyId: 'prop-bank-account', actionTypeId: null }
    ],
    clearanceMarkingIds: []
  });

  // ---- 5. 切换到受限的 analyst 视角 ----
  await page.getByRole('button', { name: '用户菜单：平台管理员' }).click();
  await page.getByRole('menuitem', { name: '注销' }).click();
  await expect(page.getByRole('button', { name: '登录' })).toBeVisible();
  await page.getByLabel('用户名').fill('analyst');
  await page.getByRole('textbox', { name: '密码' }).fill('analyst');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('button', { name: '用户菜单：张三' })).toBeVisible();

  // ---- 6. 对象浏览器:掩码单元格 + 打标行缺失 ----
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.getByRole('link', { name: '对象探索器' }).click();
  await page.getByLabel('对象类型').selectOption('customer-type');
  const objectTable = page.getByRole('table', { name: '对象列表' });
  const maskedRow = objectTable.getByRole('row', { name: /C-001/ });
  await expect(maskedRow).toBeVisible();
  // View-DENY 掩码哨兵:单元格显示 *** 并带「受限」徽标,明文卡号不得出现
  await expect(maskedRow).toContainText('***');
  await expect(maskedRow.getByText('受限')).toBeVisible();
  await expect(objectTable.getByText('6222020200011111')).toHaveCount(0);
  // 无 clearance 的 CONFIDENTIAL 行(C-002)后端已从列表剔除
  await expect(objectTable.getByRole('row', { name: /C-002/ })).toHaveCount(0);

  // ---- 7. Apply-DENY 动作从执行弹窗消失 ----
  await page.getByRole('button', { name: '执行动作' }).click();
  const executeDialog = page.getByRole('dialog');
  await expect(executeDialog.getByRole('heading', { name: '执行动作' })).toBeVisible();
  const optionValues = await executeDialog.getByLabel('动作类型').locator('option').evaluateAll(
    (options) => options.map((option) => option.value)
  );
  expect(optionValues).not.toContain('action-1');
  expect(optionValues).toContain('action-2');
});
