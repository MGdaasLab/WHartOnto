import { expect, test } from '@playwright/test';

test('rebases an active employee mapping onto the current schema without changing downstream references', async ({ page }) => {
  const mappingId = 'mapping-1';
  const permissions = [
    'PROJECT_READ', 'ONTOLOGY_READ', 'ANALYTICS_READ',
    'INTEGRATION_READ', 'INTEGRATION_MANAGE', 'MAPPING_EDIT', 'HYDRATION_RUN'
  ];
  const project = {
    id: 'p1', code: 'hr', name: '人力资源项目', status: 'ACTIVE',
    role: 'PROJECT_ADMIN', permissions
  };
  const user = { id: 'u1', username: 'admin', displayName: '平台管理员', email: 'admin@local' };
  const dataSource = {
    id: 'source-1', projectId: 'p1', name: 'HR PostgreSQL', code: 'hr_pg', type: 'POSTGRES',
    engine: 'JDBC', status: 'ACTIVE', createdAt: '2026-08-01T00:00:00', updatedAt: '2026-08-01T00:00:00'
  };
  const dataset = {
    id: 'dataset-employee', projectId: 'p1', dataSourceId: 'source-1', schemaSnapshotId: 'snapshot-current',
    code: 'employee_current', name: '员工当前表', datasetType: 'TABLE', externalName: 'hr.employee_current', syncMode: 'FULL_REFRESH'
  };
  const employeeProperties = [
    { id: 'property-employee-no', projectId: 'p1', objectTypeId: 'object-employee', code: 'employee_no', name: '员工编号', dataType: 'string', required: true, sortOrder: 1 },
    { id: 'property-employee-name', projectId: 'p1', objectTypeId: 'object-employee', code: 'employee_name', name: '员工姓名', dataType: 'string', required: false, sortOrder: 2 },
    { id: 'property-email', projectId: 'p1', objectTypeId: 'object-employee', code: 'email', name: '邮箱', dataType: 'string', required: false, sortOrder: 3 },
    { id: 'property-title', projectId: 'p1', objectTypeId: 'object-employee', code: 'title', name: '职位', dataType: 'string', required: false, sortOrder: 4 },
    { id: 'property-phone', projectId: 'p1', objectTypeId: 'object-employee', code: 'phone', name: '电话', dataType: 'string', required: false, sortOrder: 5 }
  ];
  const currentFields = [
    { id: 'field-employee-no-current', projectId: 'p1', datasetId: dataset.id, schemaSnapshotId: 'snapshot-current', code: 'employee_no', name: '员工编号', dataType: 'STRING', nullable: false, ordinal: 1 },
    { id: 'field-employee-name-current', projectId: 'p1', datasetId: dataset.id, schemaSnapshotId: 'snapshot-current', code: 'employee_name', name: '员工姓名', dataType: 'STRING', nullable: false, ordinal: 2 },
    { id: 'field-email-current', projectId: 'p1', datasetId: dataset.id, schemaSnapshotId: 'snapshot-current', code: 'email', name: '邮箱', dataType: 'STRING', nullable: true, ordinal: 3 },
    { id: 'field-title-current', projectId: 'p1', datasetId: dataset.id, schemaSnapshotId: 'snapshot-current', code: 'title', name: '职位', dataType: 'STRING', nullable: true, ordinal: 4 },
    { id: 'field-phone-current', projectId: 'p1', datasetId: dataset.id, schemaSnapshotId: 'snapshot-current', code: 'phone', name: '电话', dataType: 'STRING', nullable: true, ordinal: 5 },
    { id: 'field-dept-code-current', projectId: 'p1', datasetId: dataset.id, schemaSnapshotId: 'snapshot-current', code: 'dept_code', name: '部门编码', dataType: 'STRING', nullable: true, ordinal: 6 }
  ];
  const rebasedFields = employeeProperties.map((property, index) => ({
    id: `draft-field-${index + 1}`,
    sourceFieldId: currentFields[index].id,
    targetPropertyId: property.id,
    fieldRole: index === 0 ? 'PRIMARY_KEY' : 'PROPERTY'
  }));
  const activeMapping = {
    id: mappingId, projectId: 'p1', datasetId: dataset.id, objectTypeId: 'object-employee', name: '员工映射',
    status: 'ACTIVE', schemaSnapshotId: 'snapshot-old',
    operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY', fieldCount: 5,
    fields: employeeProperties.map((property, index) => ({
      id: `old-field-${index + 1}`, sourceFieldId: `old-${property.code}`,
      targetPropertyId: property.id, fieldRole: index === 0 ? 'PRIMARY_KEY' : 'PROPERTY'
    })),
    linkMappings: [], draftExists: false
  };
  const hydrationRun = {
    id: 'employee-version-1', mappingId, objectTypeId: 'object-employee',
    datasetVersion: {
      id: 'employee-version-1', projectId: 'p1', datasetId: dataset.id, versionNo: 1,
      schemaSnapshotId: 'snapshot-current', status: 'CONSUMED', batchMode: 'FULL_SNAPSHOT',
      createdAt: '2026-08-01T00:00:00', updatedAt: '2026-08-01T00:00:00'
    },
    latestFunnelRun: {
      id: 'employee-funnel-1', projectId: 'p1', datasetVersionId: 'employee-version-1', mappingId,
      objectTypeId: 'object-employee', ontologyVersionId: 'ontology-1', status: 'SUCCEEDED', attemptNo: 1,
      readCount: 5, validCount: 5, rejectedCount: 0, createdCount: 5, updatedCount: 0, deletedCount: 0,
      unchangedCount: 0, linkCandidateCount: 0, linkCreatedCount: 0, linkDeletedCount: 0, linkPendingCount: 0,
      createdAt: '2026-08-01T00:00:00'
    },
    createdBy: 'u1', createdByDisplayName: '平台管理员'
  };
  const requests: Array<{ method: string; path: string }> = [];
  const mappingGetsAfterApply: string[] = [];
  const hydrationGetsAfterApply: string[] = [];
  let authenticated = false;
  let persistedMapping = activeMapping;
  let savedDraftBody: Record<string, unknown> | undefined;
  let applyCompleted = false;
  let draft = {
    id: 'mapping-draft-1', mappingId, schemaSnapshotId: 'snapshot-current', name: '员工映射',
    operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
    rebasedFromSchemaSnapshotId: 'snapshot-old', baseMappingUpdatedAt: '2026-08-31T00:00:00',
    updatedAt: '2026-08-31T00:00:00', fields: rebasedFields, linkMappings: [], warnings: []
  };

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1', '');
    const method = request.method();
    requests.push({ method, path });

    const ok = async (data: unknown) => route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ success: true, data, timestamp: '2026-08-31T00:00:00' })
    });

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
        { itemKey: 'mapping', label: '数据映射', path: '/mapping', iconKey: 'mapping', groupKey: 'data', groupLabel: '数据', groupSortOrder: 20, enabled: true, fixed: false, sortOrder: 20 }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/data-sources') {
      await ok([dataSource]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/datasets') {
      await ok([dataset]);
      return;
    }
    if (method === 'GET' && path.startsWith(`/projects/p1/datasets/${dataset.id}/fields`)) {
      // WHONTO-94: 漂移时页面按映射自身快照(?schemaSnapshotId=...)请求字段。
      // 本用例聚焦重基流程,旧/新快照返回同一批字段(重基 draft 的字段 ID 仍可解析)。
      await ok(currentFields);
      return;
    }
    if (method === 'GET' && path === `/projects/p1/datasets/${dataset.id}/versions`) {
      await ok([hydrationRun.datasetVersion]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types') {
      await ok([
        { id: 'object-employee', projectId: 'p1', code: 'employee', name: '员工', primaryKeyProperty: 'employee_no', status: 'ACTIVE' },
        { id: 'object-department', projectId: 'p1', code: 'department', name: '部门', primaryKeyProperty: 'dept_code', status: 'ACTIVE' }
      ]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/object-types/object-employee/properties') {
      await ok(employeeProperties);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology/link-types') {
      await ok([{
        id: 'link-department-employees', projectId: 'p1', code: 'department_employees', name: '包含员工',
        sourceObjectTypeId: 'object-department', targetObjectTypeId: 'object-employee', cardinality: 'ONE_TO_MANY'
      }]);
      return;
    }
    if (method === 'GET' && path === '/projects/p1/ontology-mappings') {
      if (applyCompleted) mappingGetsAfterApply.push(path);
      await ok([persistedMapping]);
      return;
    }
    const hydrationMatch = path.match(/^\/projects\/p1\/ontology-mappings\/([^/]+)\/hydration-runs$/);
    if (method === 'GET' && hydrationMatch) {
      if (applyCompleted) hydrationGetsAfterApply.push(path);
      await ok([{
        ...hydrationRun,
        mappingId: persistedMapping.id,
        latestFunnelRun: { ...hydrationRun.latestFunnelRun, mappingId: persistedMapping.id }
      }]);
      return;
    }
    if (method === 'POST' && path === `/projects/p1/ontology-mappings/${mappingId}/draft`) {
      await ok({
        mappingId,
        draft,
        created: true,
        rebased: true,
        sourceSchemaSnapshotId: 'snapshot-old',
        targetSchemaSnapshotId: 'snapshot-current',
        matchedFieldCount: 5,
        matchedLinkCount: 0,
        warnings: []
      });
      return;
    }
    if (method === 'PUT' && path === `/projects/p1/ontology-mappings/${mappingId}/draft`) {
      const body = request.postDataJSON() as Record<string, unknown>;
      savedDraftBody = body;
      draft = {
        ...draft,
        ...body,
        fields: (body.fields as Array<Record<string, unknown>>).map((field, index) => ({
          id: `saved-draft-field-${index + 1}`,
          ...field
        })),
        linkMappings: (body.linkMappings as Array<Record<string, unknown>>).map((link, index) => ({
          id: `saved-draft-link-${index + 1}`,
          referencedObjectTypeId: 'object-department',
          referencedIdentityPropertyId: 'property-department-code',
          ...link
        })),
        warnings: []
      };
      await ok(draft);
      return;
    }
    if (method === 'POST' && path === `/projects/p1/ontology-mappings/${mappingId}/draft/apply`) {
      persistedMapping = {
        ...persistedMapping,
        status: 'ACTIVE',
        schemaSnapshotId: 'snapshot-current',
        fieldCount: draft.fields.length,
        fields: draft.fields,
        linkMappings: draft.linkMappings,
        draftExists: false
      };
      applyCompleted = true;
      await ok(persistedMapping);
      return;
    }

    await route.fulfill({
      status: 500,
      contentType: 'application/json',
      body: JSON.stringify({ success: false, message: `Unhandled E2E API request: ${method} ${path}` })
    });
  });

  await page.goto('/');
  await page.getByLabel('用户名').fill('admin');
  await page.getByRole('textbox', { name: '密码' }).fill('admin');
  await page.getByRole('button', { name: '登录' }).click();

  await page.getByRole('link', { name: '数据映射' }).click();
  await expect(page.getByRole('heading', { name: '数据映射', level: 1 })).toBeVisible();
  await page.getByRole('button', { name: /员工/ }).click();
  await expect(page.getByTestId('mapping-schema-drift')).toContainText('快照已过期');
  await expect(page.getByText(/保留 5 条字段映射/)).toBeVisible();
  await page.getByRole('button', { name: '修改映射' }).click();
  await expect(page.getByLabel('员工编号 表字段')).not.toHaveValue('');
  await page.getByLabel('包含员工 引用字段').selectOption({ label: '部门编码 · dept_code · STRING' });
  await page.getByRole('button', { name: '保存修改' }).click();
  await page.getByRole('button', { name: '应用修改' }).click();

  await expect.poll(() => mappingGetsAfterApply).toEqual(['/projects/p1/ontology-mappings']);
  await expect(page.locator('.mapping-editor').getByText('ACTIVE', { exact: true })).toBeVisible();
  expect(savedDraftBody).toMatchObject({
    schemaSnapshotId: 'snapshot-current',
    linkMappings: [{ linkTypeId: 'link-department-employees', sourceFieldId: 'field-dept-code-current', direction: 'INCOMING', orphanPolicy: 'DEFER' }],
    baseMappingUpdatedAt: '2026-08-31T00:00:00'
  });
  expect(savedDraftBody?.fields).toHaveLength(5);
  expect(savedDraftBody?.fields).toEqual(expect.arrayContaining(rebasedFields.map(({ id: _id, ...field }) => field)));
  expect(requests.some((request) => request.method === 'POST' && request.path === '/projects/p1/ontology-mappings')).toBe(false);

  await page.getByRole('link', { name: '工作台' }).click();
  await page.getByRole('link', { name: '数据映射' }).click();
  await page.getByRole('button', { name: /员工/ }).click();
  await expect.poll(() => hydrationGetsAfterApply).toEqual([
    `/projects/p1/ontology-mappings/${mappingId}/hydration-runs`
  ]);
});
