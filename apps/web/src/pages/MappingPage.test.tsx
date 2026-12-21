import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MappingPage } from './MappingPage';
import { adminPermissions, apiResponse, readOnlyPermissions, renderWithProviders } from '../test/testUtils';

type MockRequest = { url: string; method: string; body?: unknown };

const dataSource = {
  id: 'source-1',
  projectId: 'p1',
  name: 'Staging PG',
  code: 'staging_pg',
  type: 'POSTGRES',
  engine: 'JDBC',
  status: 'ACTIVE',
  createdAt: '2026-07-01T00:00:00',
  updatedAt: '2026-07-01T00:00:00'
};

const dataset = {
  id: 'dataset-1',
  projectId: 'p1',
  dataSourceId: 'source-1',
  schemaSnapshotId: 'snapshot-1',
  code: 'customer_unified',
  name: '客户统一视图',
  datasetType: 'TABLE',
  externalName: 'staging.customer_unified',
  syncMode: 'FULL_REFRESH'
};

const activeMapping = {
  id: 'mapping-1',
  projectId: 'p1',
  datasetId: 'dataset-1',
  objectTypeId: 'object-1',
  name: '合同映射',
  status: 'ACTIVE',
  schemaSnapshotId: 'snapshot-1',
  operationFieldId: null,
  missingRowPolicy: 'RETAIN',
  sourcePriority: 0,
  conflictPolicy: 'PRIORITY',
  fieldCount: 1,
  fields: [],
  linkMappings: [],
  draftExists: false
};

const hydrationRun = {
  id: 'version-3',
  mappingId: 'mapping-1',
  objectTypeId: 'object-1',
  datasetVersion: {
    id: 'version-3', projectId: 'p1', datasetId: 'dataset-1', versionNo: 3,
    schemaSnapshotId: 'snapshot-1', status: 'CONSUMED', batchMode: 'FULL_SNAPSHOT',
    createdAt: '2026-08-10T08:00:00', updatedAt: '2026-08-10T08:00:03'
  },
  latestFunnelRun: {
    id: 'funnel-3', projectId: 'p1', datasetVersionId: 'version-3', mappingId: 'mapping-1',
    objectTypeId: 'object-1', ontologyVersionId: 'ontology-1', status: 'SUCCEEDED', attemptNo: 1,
    readCount: 12, validCount: 12, rejectedCount: 0, createdCount: 4, updatedCount: 3,
    deletedCount: 2, unchangedCount: 3, linkCandidateCount: 0, linkCreatedCount: 0,
    linkDeletedCount: 0, linkPendingCount: 0, createdAt: '2026-08-10T08:00:01'
  },
  createdBy: 'user-1',
  createdByDisplayName: '分析员'
};

const objectTypeContract = {
  id: 'object-1',
  projectId: 'p1',
  code: 'contract',
  name: '合同',
  primaryKeyProperty: 'contract_id',
  status: 'ACTIVE'
};

const objectTypeCustomer = {
  id: 'object-2',
  projectId: 'p1',
  code: 'customer',
  name: '客户',
  primaryKeyProperty: 'customer_id',
  status: 'ACTIVE'
};

const contractProperties = [
  {
    id: 'property-pk',
    projectId: 'p1',
    objectTypeId: 'object-1',
    code: 'contract_id',
    name: '合同编号',
    dataType: 'string',
    required: true,
    sortOrder: 1
  },
  {
    id: 'property-amount',
    projectId: 'p1',
    objectTypeId: 'object-1',
    code: 'amount',
    name: '合同金额',
    dataType: 'number',
    required: false,
    sortOrder: 2
  }
];

const datasetFields = [
  {
    id: 'field-id',
    projectId: 'p1',
    datasetId: 'dataset-1',
    schemaSnapshotId: 'snapshot-1',
    code: 'contract_id',
    name: '合同编号',
    dataType: 'STRING',
    nullable: false,
    ordinal: 1
  },
  {
    id: 'field-amount',
    projectId: 'p1',
    datasetId: 'dataset-1',
    schemaSnapshotId: 'snapshot-1',
    code: 'amount',
    name: '合同金额',
    dataType: 'NUMBER',
    nullable: true,
    ordinal: 2
  },
  {
    id: 'field-customer-id',
    projectId: 'p1',
    datasetId: 'dataset-1',
    schemaSnapshotId: 'snapshot-1',
    code: 'customer_id',
    name: '客户编号',
    dataType: 'STRING',
    nullable: true,
    ordinal: 3
  }
];

const linkTypeContractCustomer = {
  id: 'link-contract-customer',
  projectId: 'p1',
  code: 'contract_customer',
  name: '合同客户',
  sourceObjectTypeId: 'object-1',
  targetObjectTypeId: 'object-2',
  cardinality: 'MANY_TO_ONE'
};

const linkTypeContractParent = {
  id: 'link-contract-parent',
  projectId: 'p1',
  code: 'contract_parent',
  name: '父子合同',
  sourceObjectTypeId: 'object-1',
  targetObjectTypeId: 'object-1',
  cardinality: 'MANY_TO_ONE'
};

function isLegacyPipelineUrl(url: string) {
  return url.includes('/pipelines') || url.includes('/pipeline-output-schemas');
}

function installFetchMock(options: {
  requests: MockRequest[];
  objectTypes?: unknown[];
  propertiesByObjectType?: Record<string, unknown[]>;
  mappings?: unknown[];
  linkTypes?: unknown[];
  datasets?: unknown[];
  hydrationRuns?: unknown[];
  datasetVersions?: unknown[];
  datasetsDeferred?: Promise<Response>;
  objectTypesDeferred?: Promise<Response>;
  propertiesDeferred?: Promise<Response>;
  fieldsDeferred?: Promise<Response>;
  fields?: unknown[];
  fieldsBySnapshot?: Record<string, unknown[]>;
  mappingDraft?: Record<string, unknown>;
  failDraftSave?: boolean;
  validation?: { valid: boolean; errors: string[] };
}) {
  const objectTypes = options.objectTypes ?? [objectTypeContract, objectTypeCustomer];
  const propertiesByObjectType = options.propertiesByObjectType ?? {
    'object-1': contractProperties,
    'object-2': []
  };
  const mappings = options.mappings ?? [];
  const linkTypes = options.linkTypes ?? [linkTypeContractCustomer];

  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? 'GET';
      const body = init?.body ? JSON.parse(String(init.body)) : undefined;
      options.requests.push({ url, method, body });

      if (isLegacyPipelineUrl(url)) {
        throw new Error(`Unexpected legacy mapping request: ${url}`);
      }
      if (url.endsWith('/projects/p1/data-sources')) {
        return apiResponse([dataSource]);
      }
      if (url.endsWith('/projects/p1/datasets')) {
        return options.datasetsDeferred ?? apiResponse(options.datasets ?? [dataset]);
      }
      if (url.includes('/projects/p1/datasets/dataset-1/fields')) {
        if (options.fieldsDeferred) return options.fieldsDeferred;
        const requestedSnapshot = /[?&]schemaSnapshotId=([^&]+)/.exec(url)?.[1];
        const snapshotFields = requestedSnapshot ? options.fieldsBySnapshot?.[requestedSnapshot] : undefined;
        return apiResponse(snapshotFields ?? options.fields ?? datasetFields);
      }
      if (url.endsWith('/projects/p1/ontology/object-types')) {
        return options.objectTypesDeferred ?? apiResponse(objectTypes);
      }
      if (url.endsWith('/projects/p1/ontology/link-types')) {
        return apiResponse(linkTypes);
      }
      const propertiesMatch = url.match(/\/projects\/p1\/ontology\/object-types\/([^/]+)\/properties$/);
      if (propertiesMatch) {
        const objectTypeId = propertiesMatch[1];
        return options.propertiesDeferred ?? apiResponse(propertiesByObjectType[objectTypeId] ?? []);
      }
      if (url.includes('/projects/p1/ontology-mappings/mapping-1/hydration-runs')) {
        return apiResponse(options.hydrationRuns ?? []);
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1/draft')) {
        const draft = options.mappingDraft ?? {};
        if (method === 'PUT' && options.failDraftSave) {
          return new Response(JSON.stringify({
            success: false,
            errorCode: 'DATA_FIELD_NOT_FOUND',
            message: '字段不存在',
            timestamp: '2026-08-28T00:00:00'
          }), { status: 404, headers: { 'Content-Type': 'application/json' } });
        }
        if (method === 'POST') {
          return apiResponse({
            mappingId: 'mapping-1',
            draft,
            created: true,
            rebased: false,
            sourceSchemaSnapshotId: 'snapshot-1',
            targetSchemaSnapshotId: String(draft.schemaSnapshotId ?? 'snapshot-1'),
            matchedFieldCount: Array.isArray(draft.fields) ? draft.fields.length : 0,
            matchedLinkCount: Array.isArray(draft.linkMappings) ? draft.linkMappings.length : 0,
            warnings: draft.warnings ?? []
          });
        }
        if (method === 'PUT') {
          const updatedFields = (body?.fields ?? []).map((field: Record<string, unknown>, index: number) => ({
            id: `draft-field-${index + 1}`,
            ...field
          }));
          const updatedLinks = (body?.linkMappings ?? []).map((link: Record<string, unknown>, index: number) => ({
            id: `draft-link-${index + 1}`,
            referencedObjectTypeId: 'object-2',
            referencedIdentityPropertyId: 'property-customer-pk',
            ...link
          }));
          Object.assign(draft, body, { fields: updatedFields, linkMappings: updatedLinks, warnings: [] });
          return apiResponse(draft);
        }
        return apiResponse(draft);
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1/draft/validate')) {
        return apiResponse({ valid: true, errors: [] });
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1/validate')) {
        return apiResponse(options.validation ?? { valid: true, errors: [] });
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1/draft/apply')) {
        return apiResponse({ ...activeMapping, ...(options.mappingDraft ?? {}), draftExists: false, status: 'ACTIVE' });
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1') && method === 'PUT') {
        return apiResponse({
          ...activeMapping,
          status: 'DRAFT',
          name: body?.name ?? activeMapping.name,
          fields: body?.fields ?? [],
          linkMappings: body?.linkMappings ?? []
        });
      }
      if (url.endsWith('/projects/p1/datasets/dataset-1/versions')) {
        return apiResponse(options.datasetVersions ?? []);
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1/archive') && method === 'POST') {
        return apiResponse({ ...activeMapping, status: 'ARCHIVED' });
      }
      if (url.endsWith('/projects/p1/ontology-mappings/mapping-1/activate') && method === 'POST') {
        const targetIndex = mappings.findIndex((item) => (item as Record<string, unknown>).id === 'mapping-1');
        const current = (targetIndex >= 0 ? mappings[targetIndex] : activeMapping) as Record<string, unknown>;
        const activated = { ...current, status: 'ACTIVE' as const };
        if (targetIndex >= 0) {
          mappings[targetIndex] = activated;
        }
        return apiResponse(activated);
      }
      if (url.endsWith('/projects/p1/ontology-mappings') && method === 'POST') {
        return apiResponse({
          id: 'mapping-2',
          projectId: 'p1',
          datasetId: 'dataset-1',
          objectTypeId: 'object-1',
          name: body?.name ?? '合同映射',
          status: 'DRAFT',
          schemaSnapshotId: 'snapshot-1',
          draftExists: false,
          fieldCount: Array.isArray(body?.fields) ? body.fields.length : 0,
          linkMappings: (body?.linkMappings ?? []).map((link: {
            linkTypeId: string;
            sourceFieldId: string;
            direction: string;
            orphanPolicy: string;
          }, index: number) => ({
            id: `lm-${index + 1}`,
            ...link,
            referencedObjectTypeId: link.direction === 'OUTGOING' ? 'object-2' : 'object-1',
            referencedIdentityPropertyId: 'property-customer-pk'
          })),
          fields: (body?.fields ?? []).map((field: { sourceFieldId: string; targetPropertyId: string; fieldRole: string }, index: number) => ({
            id: `mf-${index + 1}`,
            sourceFieldId: field.sourceFieldId,
            targetPropertyId: field.targetPropertyId,
            fieldRole: field.fieldRole
          }))
        });
      }
      if (url.endsWith('/projects/p1/ontology-mappings')) {
        return apiResponse(mappings);
      }
      return apiResponse([]);
    })
  );
}

describe('MappingPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('offers a new-mapping entry even when the object type already has an active mapping', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests, mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '新建映射' }));

    expect(await screen.findByRole('button', { name: '创建映射' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '修改映射' })).not.toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('数据集')).toBeEnabled());
  });

  it('hides mapping actions without MAPPING_EDIT permission', async () => {
    installFetchMock({ requests: [], mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={readOnlyPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    expect(await screen.findByRole('region', { name: '字段映射' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '新建映射' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '作废映射' })).not.toBeInTheDocument();
  });

  it('renders the 3-column mapping studio with source fields, pipeline connectors, and target properties', async () => {
    installFetchMock({ requests: [], mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={readOnlyPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    expect(await screen.findByRole('region', { name: '物理源表字段' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: '字段映射' })).toBeInTheDocument();
    expect(screen.getByRole('region', { name: '目标本体概念' })).toBeInTheDocument();
  });

  it('pins the validation result above the editor content so it is visible without scrolling', async () => {
    // 回归：校验按钮在页头，结果曾渲染在滚动区最底部，点完看不到反馈。
    installFetchMock({ requests: [], mappings: [{ ...activeMapping, status: 'DRAFT' }] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '校验' }));

    const banner = await screen.findByTestId('mapping-validation-result');
    expect(banner).toHaveTextContent('校验通过');
    const fieldSection = screen.getByRole('region', { name: '字段映射' });
    expect(banner.compareDocumentPosition(fieldSection) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

    await user.click(within(banner).getByRole('button', { name: '关闭' }));
    await waitFor(() => expect(screen.queryByTestId('mapping-validation-result')).not.toBeInTheDocument());
  });

  it('lists validation errors in the pinned result banner', async () => {
    installFetchMock({
      requests: [],
      mappings: [{ ...activeMapping, status: 'DRAFT' }],
      validation: { valid: false, errors: ['缺少身份键字段绑定'] }
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '校验' }));

    const banner = await screen.findByTestId('mapping-validation-result');
    expect(banner).toHaveAttribute('role', 'alert');
    expect(banner).toHaveTextContent('校验未通过');
    expect(banner).toHaveTextContent('缺少身份键字段绑定');
  });

  it('keeps the mapping when the archive confirmation is cancelled', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests, mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '作废映射' }));

    const dialog = await screen.findByRole('dialog', { name: '作废映射' });
    await user.click(within(dialog).getByRole('button', { name: '取消' }));

    expect(requests.some((request) => request.url.endsWith('/archive'))).toBe(false);
  });

  it('archives the selected mapping and falls back to the remaining draft', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({
      requests,
      mappings: [
        activeMapping,
        { ...activeMapping, id: 'mapping-draft', name: '合同映射草稿', status: 'DRAFT' }
      ]
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '作废映射' }));

    const dialog = await screen.findByRole('dialog', { name: '作废映射' });
    await user.click(within(dialog).getByRole('button', { name: '确认作废' }));

    await waitFor(() => expect(requests.some((request) =>
      request.method === 'POST' && request.url.endsWith('/ontology-mappings/mapping-1/archive')
    )).toBe(true));
    // DRAFT 编辑态才会出现「校验」按钮（ACTIVE_VIEW 只有「修改映射」）。
    expect(await screen.findByRole('button', { name: '校验' })).toBeInTheDocument();
  });

  it('enters create mode after archiving the only mapping', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests, mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '作废映射' }));

    const dialog = await screen.findByRole('dialog', { name: '作废映射' });
    await user.click(within(dialog).getByRole('button', { name: '确认作废' }));

    expect(await screen.findByRole('button', { name: '创建映射' })).toBeInTheDocument();
    await waitFor(() => expect(screen.getByLabelText('数据集')).toBeEnabled());
  });

  it('shows the ACTIVE warning inside the archive confirmation', async () => {
    installFetchMock({ requests: [], mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '作废映射' }));

    const dialog = await screen.findByRole('dialog', { name: '作废映射' });
    expect(within(dialog).getByText(/已注水的对象不会被删除/)).toBeInTheDocument();
    expect(within(dialog).getByText(/作废后请激活替代映射/)).toBeInTheDocument();
  });

  it('renders object-type list as the primary axis instead of a permanent field-first create form', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('把对象类型属性绑定到数据集字段；映射生效后对象数据按映射注水。')).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: /合同/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /客户/ })).toBeInTheDocument();
    // Coverage appears in the page-header meta pill and each object-type list item.
    expect(screen.getAllByText(/已映射/).length).toBeGreaterThan(0);

    // Ontology-first: dataset is a scope control, not the permanent primary create axis.
    expect(screen.queryByLabelText('目标数据集')).not.toBeInTheDocument();
    expect(screen.queryByRole('table', { name: '目标表字段映射表' })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Pipeline')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('输出 Schema')).not.toBeInTheDocument();
  });

  it('shows property rows and an identity-key badge when an object type is selected', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    const targetPanel = await screen.findByRole('region', { name: '目标本体概念' });
    expect(within(targetPanel).getByText('合同编号')).toBeInTheDocument();
    expect(within(targetPanel).getByText('合同金额')).toBeInTheDocument();
    expect(within(targetPanel).getByText('身份键')).toBeInTheDocument();
    expect(within(targetPanel).queryByText('角色')).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/字段角色/)).not.toBeInTheDocument();
  });

  it('shows 匹配 for an enum property bound to a string field, matching backend activation rules', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({
      requests,
      objectTypes: [
        {
          id: 'object-3',
          projectId: 'p1',
          code: 'sales_order',
          name: '销售订单',
          primaryKeyProperty: 'so_code',
          status: 'ACTIVE'
        }
      ],
      propertiesByObjectType: {
        'object-3': [
          {
            id: 'property-so-code',
            projectId: 'p1',
            objectTypeId: 'object-3',
            code: 'so_code',
            name: '销售订单号',
            dataType: 'string',
            required: true,
            sortOrder: 1
          },
          {
            id: 'property-status',
            projectId: 'p1',
            objectTypeId: 'object-3',
            code: 'status',
            name: '履约状态',
            dataType: 'enum',
            required: false,
            sortOrder: 2
          }
        ]
      },
      fields: [
        {
          id: 'field-so-code',
          projectId: 'p1',
          datasetId: 'dataset-1',
          schemaSnapshotId: 'snapshot-1',
          code: 'so_code',
          name: 'So Code',
          dataType: 'STRING',
          nullable: false,
          ordinal: 1
        },
        {
          id: 'field-status',
          projectId: 'p1',
          datasetId: 'dataset-1',
          schemaSnapshotId: 'snapshot-1',
          code: 'status',
          name: 'Status',
          dataType: 'STRING',
          nullable: true,
          ordinal: 2
        }
      ],
      linkTypes: []
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /销售订单/ }));
    await user.selectOptions(await screen.findByLabelText('履约状态 表字段'), 'field-status');

    const statusCard = (await screen.findByLabelText('履约状态 表字段')).closest('.mapping-pipeline-item');
    expect(statusCard).not.toBeNull();
    expect(within(statusCard as HTMLElement).getByText('匹配')).toBeInTheDocument();
    expect(within(statusCard as HTMLElement).queryByText('不匹配')).not.toBeInTheDocument();
  });

  it('binds property to source field and creates mapping with derived field roles', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    expect(await screen.findByLabelText('数据源')).toBeInTheDocument();
    expect(screen.getByLabelText('数据集')).toBeInTheDocument();
    expect(screen.getByLabelText('Schema Snapshot')).toHaveValue('snapshot-1');

    await user.selectOptions(screen.getByLabelText('合同编号 表字段'), 'field-id');
    await user.selectOptions(screen.getByLabelText('合同金额 表字段'), 'field-amount');
    await user.click(screen.getByRole('button', { name: '创建映射' }));

    const createMappingRequest = requests.find(
      (request) => request.url.endsWith('/projects/p1/ontology-mappings') && request.method === 'POST'
    );
    expect(createMappingRequest?.body).toEqual({
      name: '合同映射',
      datasetId: 'dataset-1',
      schemaSnapshotId: 'snapshot-1',
      objectTypeId: 'object-1',
      fields: [
        {
          sourceFieldId: 'field-id',
          targetPropertyId: 'property-pk',
          fieldRole: 'PRIMARY_KEY'
        },
        {
          sourceFieldId: 'field-amount',
          targetPropertyId: 'property-amount',
          fieldRole: 'PROPERTY'
        }
      ],
      linkMappings: [],
      missingRowPolicy: 'RETAIN',
      sourcePriority: 0,
      conflictPolicy: 'PRIORITY'
    });
    expect(requests.some((request) => isLegacyPipelineUrl(request.url))).toBe(false);
  });

  it('submits incremental and multi-source publication policies', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.selectOptions(await screen.findByLabelText('合同编号 表字段'), 'field-id');
    await user.selectOptions(screen.getByLabelText('操作字段'), 'field-customer-id');
    await user.selectOptions(screen.getByLabelText('缺失行策略'), 'DELETE_CONTRIBUTION');
    await user.clear(screen.getByLabelText('来源优先级'));
    await user.type(screen.getByLabelText('来源优先级'), '25');
    await user.selectOptions(screen.getByLabelText('属性冲突策略'), 'REJECT');
    await user.click(screen.getByRole('button', { name: '创建映射' }));

    const createMappingRequest = requests.find(
      (request) => request.url.endsWith('/projects/p1/ontology-mappings') && request.method === 'POST'
    );
    expect(createMappingRequest?.body).toMatchObject({
      operationFieldId: 'field-customer-id',
      missingRowPolicy: 'DELETE_CONTRIBUTION',
      sourcePriority: 25,
      conflictPolicy: 'REJECT'
    });
  });

  it('prevents the operation field from being reused by properties or relationships', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.selectOptions(await screen.findByLabelText('合同编号 表字段'), 'field-id');

    expect(within(screen.getByLabelText('操作字段')).getByRole('option', { name: /合同编号/ })).toBeDisabled();

    await user.selectOptions(screen.getByLabelText('操作字段'), 'field-customer-id');

    expect(within(screen.getByLabelText('合同金额 表字段')).getByRole('option', { name: /客户编号/ })).toBeDisabled();
    expect(within(screen.getByLabelText('合同客户 引用字段')).getByRole('option', { name: /客户编号/ })).toBeDisabled();
  });

  it('does not request pipelines or pipeline-output-schemas on the happy path', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    await screen.findByRole('button', { name: /合同/ });
    expect(requests.some((request) => isLegacyPipelineUrl(request.url))).toBe(false);
    expect(requests.some((request) => request.url.includes('/data-sources') || request.url.includes('/datasets') || request.url.includes('/object-types'))).toBe(true);
  });

  it('shows loading state until object types and properties are available', async () => {
    let resolveObjectTypes!: (response: Response) => void;
    const objectTypesResponse = new Promise<Response>((resolve) => {
      resolveObjectTypes = resolve;
    });

    const requests: MockRequest[] = [];
    installFetchMock({
      requests,
      objectTypesDeferred: objectTypesResponse
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    expect(screen.getByText(/正在加载/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /合同/ })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Pipeline')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('输出 Schema')).not.toBeInTheDocument();

    resolveObjectTypes(apiResponse([objectTypeContract]));

    expect(await screen.findByRole('button', { name: /合同/ })).toBeInTheDocument();
    expect(screen.queryByText(/正在加载对象类型/)).not.toBeInTheDocument();
  });

  it('does not render field-role selects', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await screen.findByLabelText('合同编号 表字段');

    expect(screen.queryByLabelText(/字段角色/)).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'PRIMARY_KEY' })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'PROPERTY' })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'REFERENCE_KEY' })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'EVENT_TIMESTAMP' })).not.toBeInTheDocument();
  });

  it('configures an eligible relationship with an automatically derived direction', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.selectOptions(await screen.findByLabelText('合同编号 表字段'), 'field-id');
    await user.selectOptions(screen.getByLabelText('合同客户 引用字段'), 'field-customer-id');

    expect(screen.getByText('出向')).toBeInTheDocument();
    expect(screen.queryByLabelText('合同客户 方向')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '创建映射' }));

    const createMappingRequest = requests.find(
      (request) => request.url.endsWith('/projects/p1/ontology-mappings') && request.method === 'POST'
    );
    expect(createMappingRequest?.body).toMatchObject({
      linkMappings: [{
        linkTypeId: 'link-contract-customer',
        sourceFieldId: 'field-customer-id',
        direction: 'OUTGOING',
        orphanPolicy: 'DEFER'
      }]
    });
  });

  it('allows explicit direction selection for a self relationship', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests, linkTypes: [linkTypeContractParent] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.selectOptions(await screen.findByLabelText('父子合同 方向'), 'INCOMING');

    expect(screen.getByLabelText('父子合同 方向')).toHaveValue('INCOMING');
  });

  it('hydrates existing relationship selections from the current mapping', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({
      requests,
      mappings: [{
        id: 'mapping-existing',
        projectId: 'p1',
        datasetId: 'dataset-1',
        objectTypeId: 'object-1',
        name: '合同映射',
        status: 'DRAFT',
        schemaSnapshotId: 'snapshot-1',
        fieldCount: 1,
        fields: [{
          id: 'mf-existing',
          sourceFieldId: 'field-id',
          targetPropertyId: 'property-pk',
          fieldRole: 'PRIMARY_KEY'
        }],
        linkMappings: [{
          id: 'lm-existing',
          linkTypeId: 'link-contract-customer',
          sourceFieldId: 'field-customer-id',
          direction: 'OUTGOING',
          referencedObjectTypeId: 'object-2',
          referencedIdentityPropertyId: 'property-customer-pk',
          orphanPolicy: 'DEFER'
        }]
      }]
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    expect(await screen.findByLabelText('合同客户 引用字段')).toHaveValue('field-customer-id');
  });

  it('disables relationship controls without mapping edit permission', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={readOnlyPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    expect(await screen.findByLabelText('合同客户 引用字段')).toBeDisabled();
  });

  it('keeps the persisted mapping dataset read-only for active mappings', async () => {
    const requests: MockRequest[] = [];
    const archiveDataset = {
      ...dataset,
      id: 'dataset-2',
      code: 'customer_archive',
      name: '客户归档表',
      externalName: 'staging.customer_archive'
    };
    installFetchMock({
      requests,
      datasets: [dataset, archiveDataset],
      mappings: [activeMapping]
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    expect(await screen.findByLabelText('数据集')).toBeDisabled();
    expect(screen.getByLabelText('数据集')).toHaveValue('dataset-1');
    expect(screen.getByText('staging.customer_unified')).toBeInTheDocument();
  });

  it('does not request hydration prerequisites without read or run permission', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests, mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={readOnlyPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    expect(await screen.findByLabelText('直接注水')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled();
    expect(requests.some((request) => request.url.includes('/hydration-runs'))).toBe(false);
    expect(requests.some((request) => request.url.endsWith('/datasets/dataset-1/versions'))).toBe(false);
  });

  it('lets an analyst read hydration history without enabling commands', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({
      requests,
      mappings: [activeMapping],
      hydrationRuns: [hydrationRun],
      datasetVersions: [hydrationRun.datasetVersion]
    });

    renderWithProviders(
      <MappingPage projectId="p1" permissions={[...readOnlyPermissions, 'ANALYTICS_READ']} />
    );
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    expect(await screen.findByText('v3 · 全量快照 · CONSUMED · 第 1 次')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled();
    expect(requests.some((request) => request.url.includes('/hydration-runs?limit=20'))).toBe(true);
    expect(requests.some((request) => request.url.endsWith('/datasets/dataset-1/versions'))).toBe(true);
  });

  it('shows every active source mapping for one object type', async () => {
    const requests: MockRequest[] = [];
    const secondDataset = {
      ...dataset,
      id: 'dataset-2',
      dataSourceId: 'source-1',
      name: '合同补充来源',
      code: 'contract_supplement',
      externalName: 'staging.contract_supplement'
    };
    const secondMapping = {
      ...activeMapping,
      id: 'mapping-2',
      datasetId: 'dataset-2',
      name: '合同补充映射'
    };
    installFetchMock({
      requests,
      datasets: [dataset, secondDataset],
      mappings: [activeMapping, secondMapping]
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    await userEvent.setup().click(await screen.findByRole('button', { name: /合同/ }));

    const sourceSelect = await screen.findByLabelText('映射来源');
    expect(within(sourceSelect).getByRole('option', { name: /合同映射.*客户统一视图/ })).toBeInTheDocument();
    expect(within(sourceSelect).getByRole('option', { name: /合同补充映射.*合同补充来源/ })).toBeInTheDocument();
  });

  it('shows schema drift banner and resolves fields against the mapping snapshot', async () => {
    const requests: MockRequest[] = [];
    const currentDataset = { ...dataset, schemaSnapshotId: 'snapshot-2' };
    const staleMapping = {
      ...activeMapping,
      schemaSnapshotId: 'snapshot-old',
      fieldCount: 5,
      fields: [{
        id: 'old-binding',
        sourceFieldId: 'old-field-id',
        targetPropertyId: 'property-pk',
        fieldRole: 'PRIMARY_KEY'
      }]
    };
    installFetchMock({ requests, datasets: [currentDataset], mappings: [staleMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    // WHONTO-94: 醒目横幅 + 按映射自身快照请求字段
    expect(await screen.findByRole('alert')).toHaveTextContent('快照已过期');
    expect(await screen.findByText(/保留 5 条字段映射/)).toBeInTheDocument();
    expect(requests.some((request) => request.url.includes('schemaSnapshotId=snapshot-old'))).toBe(true);
    expect(screen.getByRole('button', { name: '修改映射' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: '创建映射' })).not.toBeInTheDocument();
  });

  it('edits an active mapping through a saved shadow draft before applying it', async () => {
    const requests: MockRequest[] = [];
    const fieldsWithDepartment = [
      ...datasetFields,
      {
        id: 'field-dept-code', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-1',
        code: 'dept_code', name: '部门编码', dataType: 'STRING', nullable: true, ordinal: 4
      }
    ];
    const mappingWithFields = {
      ...activeMapping,
      fieldCount: 2,
      fields: [
        {
          id: 'active-field-1', sourceFieldId: 'field-id',
          targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
        },
        {
          id: 'active-field-2', sourceFieldId: 'field-amount',
          targetPropertyId: 'property-amount', fieldRole: 'PROPERTY'
        }
      ]
    };
    const draft = {
      id: 'draft-1', mappingId: 'mapping-1', schemaSnapshotId: 'snapshot-1', name: '合同映射',
      operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
      rebasedFromSchemaSnapshotId: 'snapshot-1', baseMappingUpdatedAt: '2026-08-28T00:00:00',
      updatedAt: '2026-08-28T00:01:00', fields: mappingWithFields.fields, linkMappings: [], warnings: []
    };
    installFetchMock({
      requests,
      fields: fieldsWithDepartment,
      mappings: [mappingWithFields],
      mappingDraft: draft
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '修改映射' }));

    expect(await screen.findByLabelText('合同编号 表字段')).toHaveValue('field-id');
    expect(screen.getByLabelText('合同金额 表字段')).toHaveValue('field-amount');
    await user.selectOptions(screen.getByLabelText('合同客户 引用字段'), 'field-dept-code');
    expect(screen.getByRole('button', { name: '应用修改' })).toBeDisabled();
    expect(screen.getByText('请先保存修改')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '保存修改' }));
    expect(await screen.findByRole('button', { name: '应用修改' })).toBeEnabled();
    await user.click(screen.getByRole('button', { name: '应用修改' }));

    const save = requests.find((request) => request.url.endsWith('/mapping-1/draft') && request.method === 'PUT');
    expect(save?.body).toMatchObject({
      schemaSnapshotId: 'snapshot-1',
      linkMappings: [{
        linkTypeId: 'link-contract-customer',
        sourceFieldId: 'field-dept-code',
        direction: 'OUTGOING',
        orphanPolicy: 'DEFER'
      }],
      baseMappingUpdatedAt: '2026-08-28T00:00:00'
    });
    expect(requests.some((request) => request.url.endsWith('/mapping-1/draft/apply') && request.method === 'POST'))
      .toBe(true);
    expect(requests.some((request) => request.url.endsWith('/ontology-mappings') && request.method === 'POST'))
      .toBe(false);
  });

  it('resolves shadow-draft fields against the rebased snapshot so a stranded mapping can be re-matched and applied', async () => {
    const requests: MockRequest[] = [];
    const staleDataset = { ...dataset, schemaSnapshotId: 'snapshot-2' };
    const oldFields = [
      {
        id: 'old-field-id', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-old',
        code: 'contract_id', name: '合同编号', dataType: 'STRING', nullable: false, ordinal: 1
      },
      {
        id: 'old-field-amount', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-old',
        code: 'amount', name: '合同金额', dataType: 'NUMBER', nullable: true, ordinal: 2
      }
    ];
    const currentFields = [
      {
        id: 'new-field-id', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-2',
        code: 'contract_id', name: '合同编号', dataType: 'STRING', nullable: false, ordinal: 1
      },
      {
        id: 'new-field-amount', projectId: 'p1', datasetId: 'dataset-1', schemaSnapshotId: 'snapshot-2',
        code: 'amount', name: '合同金额', dataType: 'NUMBER', nullable: true, ordinal: 2
      }
    ];
    const strandedMapping = {
      ...activeMapping,
      schemaSnapshotId: 'snapshot-old',
      fieldCount: 1,
      fields: [
        {
          id: 'active-field-1', sourceFieldId: 'old-field-id',
          targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
        }
      ]
    };
    // 重基后的草稿挂在当前快照上:主键按字段 name 迁移成功,金额列未能迁移(需人工重选)。
    const rebasedDraft = {
      id: 'draft-1', mappingId: 'mapping-1', schemaSnapshotId: 'snapshot-2', name: '合同映射',
      operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
      rebasedFromSchemaSnapshotId: 'snapshot-old', baseMappingUpdatedAt: '2026-08-28T00:00:00',
      updatedAt: '2026-08-28T00:01:00',
      fields: [
        {
          id: 'draft-field-1', sourceFieldId: 'new-field-id',
          targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
        }
      ],
      linkMappings: [],
      warnings: []
    };
    installFetchMock({
      requests,
      datasets: [staleDataset],
      mappings: [strandedMapping],
      mappingDraft: rebasedDraft,
      fieldsBySnapshot: { 'snapshot-old': oldFields, 'snapshot-2': currentFields }
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('快照已过期');
    await user.click(await screen.findByRole('button', { name: '修改映射' }));

    // 草稿重基到当前快照后,表字段下拉必须按当前快照解析,否则用户只能选到旧快照字段,
    // 保存时会被后端 DATA_FIELD_NOT_FOUND(404)拒绝,「应用修改」永远不可用。
    expect(await screen.findByLabelText('合同编号 表字段')).toHaveValue('new-field-id');
    expect(await screen.findByRole('alert')).toHaveTextContent('已把草稿重基到当前快照');
    expect(requests.some((request) => (
      request.url.includes('/datasets/dataset-1/fields') && request.url.includes('schemaSnapshotId=snapshot-2')
    ))).toBe(true);

    await user.selectOptions(screen.getByLabelText('合同金额 表字段'), 'new-field-amount');
    expect(screen.getByRole('button', { name: '应用修改' })).toBeDisabled();

    await user.click(screen.getByRole('button', { name: '保存修改' }));
    expect(await screen.findByRole('button', { name: '应用修改' })).toBeEnabled();

    const save = requests.find((request) => request.url.endsWith('/mapping-1/draft') && request.method === 'PUT');
    expect(save?.body).toMatchObject({ schemaSnapshotId: 'snapshot-2' });
    const savedFields = (save?.body as { fields?: Array<Record<string, unknown>> } | undefined)?.fields ?? [];
    expect(savedFields).toEqual(expect.arrayContaining([
      expect.objectContaining({ sourceFieldId: 'new-field-amount', targetPropertyId: 'property-amount' }),
      expect.objectContaining({ sourceFieldId: 'new-field-id', targetPropertyId: 'property-pk' })
    ]));
  });

  it('preserves persisted field roles and transforms during a relationship-only shadow edit', async () => {
    const requests: MockRequest[] = [];
    const mappingWithFields = {
      ...activeMapping,
      fieldCount: 2,
      fields: [
        {
          id: 'active-field-1', sourceFieldId: 'field-id',
          targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
        },
        {
          id: 'active-field-2', sourceFieldId: 'field-amount',
          targetPropertyId: 'property-amount', fieldRole: 'EVENT_TIMESTAMP',
          transformExpression: 'parse_contract_timestamp(amount)'
        }
      ]
    };
    const draft = {
      id: 'draft-1', mappingId: 'mapping-1', schemaSnapshotId: 'snapshot-1', name: '合同映射',
      operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
      baseMappingUpdatedAt: '2026-08-28T00:00:00', updatedAt: '2026-08-28T00:01:00',
      fields: mappingWithFields.fields, linkMappings: [], warnings: []
    };
    installFetchMock({ requests, mappings: [mappingWithFields], mappingDraft: draft });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '修改映射' }));
    await user.selectOptions(await screen.findByLabelText('合同客户 引用字段'), 'field-customer-id');
    await user.click(screen.getByRole('button', { name: '保存修改' }));

    const save = requests.find((request) => request.url.endsWith('/mapping-1/draft') && request.method === 'PUT');
    expect(save?.body).toMatchObject({
      fields: [
        {
          sourceFieldId: 'field-id',
          targetPropertyId: 'property-pk',
          fieldRole: 'PRIMARY_KEY'
        },
        {
          sourceFieldId: 'field-amount',
          targetPropertyId: 'property-amount',
          fieldRole: 'EVENT_TIMESTAMP',
          transformExpression: 'parse_contract_timestamp(amount)'
        }
      ]
    });
  });

  it('saves an incomplete shadow draft with no property fields', async () => {
    const requests: MockRequest[] = [];
    const draft = {
      id: 'draft-1', mappingId: 'mapping-1', schemaSnapshotId: 'snapshot-1', name: '合同映射',
      operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
      baseMappingUpdatedAt: '2026-08-28T00:00:00', updatedAt: '2026-08-28T00:01:00',
      fields: [], linkMappings: [], warnings: []
    };
    installFetchMock({ requests, mappings: [activeMapping], mappingDraft: draft });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '修改映射' }));
    await user.click(screen.getByRole('button', { name: '保存修改' }));

    const save = requests.find((request) => request.url.endsWith('/mapping-1/draft') && request.method === 'PUT');
    expect(save?.body).toMatchObject({
      schemaSnapshotId: 'snapshot-1',
      fields: [],
      linkMappings: [],
      baseMappingUpdatedAt: '2026-08-28T00:00:00'
    });
  });

  it('renders every server-bounded shadow draft warning', async () => {
    const requests: MockRequest[] = [];
    const warnings = Array.from({ length: 10 }, (_, index) => ({
      code: 'FIELD_NOT_FOUND',
      sourceFieldCode: `missing_${index + 1}`,
      targetPropertyId: `property-${index + 1}`,
      linkTypeId: null,
      message: `重基警告 ${index + 1}`
    }));
    const draft = {
      id: 'draft-1', mappingId: 'mapping-1', schemaSnapshotId: 'snapshot-1', name: '合同映射',
      operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
      baseMappingUpdatedAt: '2026-08-28T00:00:00', updatedAt: '2026-08-28T00:01:00',
      fields: [], linkMappings: [], warnings
    };
    installFetchMock({ requests, mappings: [activeMapping], mappingDraft: draft });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '修改映射' }));

    expect(await screen.findByText('重基警告 1')).toBeInTheDocument();
    expect(screen.getByText('重基警告 10')).toBeInTheDocument();
  });

  it('saves an initial draft with mapping PUT instead of creating another mapping', async () => {
    const requests: MockRequest[] = [];
    const initialDraft = {
      ...activeMapping,
      status: 'DRAFT',
      fields: [{
        id: 'draft-field-1', sourceFieldId: 'field-id',
        targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
      }]
    };
    installFetchMock({ requests, mappings: [initialDraft] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.selectOptions(await screen.findByLabelText('合同金额 表字段'), 'field-amount');
    await user.click(screen.getByRole('button', { name: '保存映射' }));

    expect(requests.some((request) => request.url.endsWith('/mapping-1') && request.method === 'PUT')).toBe(true);
    expect(requests.some((request) => request.url.endsWith('/ontology-mappings') && request.method === 'POST')).toBe(false);
  });

  it('enables direct hydration command when user has HYDRATION_RUN permission', async () => {
    installFetchMock({ requests: [], mappings: [activeMapping] });

    renderWithProviders(
      <MappingPage projectId="p1" permissions={[...readOnlyPermissions, 'HYDRATION_RUN']} />
    );
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeEnabled());
  });

  it('keeps shadow-draft property and relationship selections when draft save fails', async () => {
    const requests: MockRequest[] = [];
    const mappingWithFields = {
      ...activeMapping,
      fieldCount: 2,
      fields: [
        {
          id: 'active-field-1', sourceFieldId: 'field-id',
          targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
        },
        {
          id: 'active-field-2', sourceFieldId: 'field-amount',
          targetPropertyId: 'property-amount', fieldRole: 'PROPERTY'
        }
      ]
    };
    const draft = {
      id: 'draft-1', mappingId: 'mapping-1', schemaSnapshotId: 'snapshot-1', name: '合同映射',
      operationFieldId: null, missingRowPolicy: 'RETAIN', sourcePriority: 0, conflictPolicy: 'PRIORITY',
      baseMappingUpdatedAt: '2026-08-28T00:00:00', updatedAt: '2026-08-28T00:01:00',
      fields: mappingWithFields.fields, linkMappings: [], warnings: []
    };
    installFetchMock({ requests, mappings: [mappingWithFields], mappingDraft: draft, failDraftSave: true });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '修改映射' }));
    await user.selectOptions(await screen.findByLabelText('合同金额 表字段'), 'field-customer-id');
    await user.selectOptions(screen.getByLabelText('合同客户 引用字段'), 'field-customer-id');
    await user.click(screen.getByRole('button', { name: '保存修改' }));

    expect(await screen.findByLabelText('合同金额 表字段')).toHaveValue('field-customer-id');
    expect(screen.getByLabelText('合同客户 引用字段')).toHaveValue('field-customer-id');
  });

  it('lets users without MAPPING_EDIT inspect active schema drift without draft access', async () => {
    const requests: MockRequest[] = [];
    const staleMapping = {
      ...activeMapping,
      schemaSnapshotId: 'snapshot-old',
      fieldCount: 5,
      fields: [{
        id: 'old-binding', sourceFieldId: 'old-field-id',
        targetPropertyId: 'property-pk', fieldRole: 'PRIMARY_KEY'
      }]
    };
    installFetchMock({
      requests,
      datasets: [{ ...dataset, schemaSnapshotId: 'snapshot-2' }],
      mappings: [staleMapping]
    });

    renderWithProviders(<MappingPage projectId="p1" permissions={readOnlyPermissions} />);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    expect(await screen.findByRole('alert')).toHaveTextContent('快照已过期');
    expect(await screen.findByText(/保留 5 条字段映射/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '修改映射' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '继续编辑' })).not.toBeInTheDocument();
    expect(requests.some((request) => request.url.endsWith('/mapping-1/draft'))).toBe(false);
  });

  it('filters object types from the top bar search box and updates 3-column studio alignment indicators', async () => {
    const requests: MockRequest[] = [];
    installFetchMock({ requests });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    expect(await screen.findByText('本体数据语义映射工作台')).toBeInTheDocument();
    const searchInput = await screen.findByLabelText('搜索对象类型');
    const user = userEvent.setup();

    await user.type(searchInput, 'customer');
    expect(screen.queryByRole('button', { name: /合同/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /客户/ })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '清除搜索' }));
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    const sourcePanel = await screen.findByRole('region', { name: '物理源表字段' });
    expect(within(sourcePanel).getByText('contract_id')).toBeInTheDocument();
    await user.selectOptions(await screen.findByLabelText('合同编号 表字段'), 'field-id');
    expect(screen.getByText('1/2 已对齐')).toBeInTheDocument();
    expect(screen.getByText('属性覆盖率 50% (1/2)')).toBeInTheDocument();
  });

  it('places edit and draft lifecycle actions directly in the mapping scope bar alongside new and archive actions', async () => {
    installFetchMock({ requests: [], mappings: [activeMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));

    const scopeBar = await screen.findByRole('region', { name: '映射范围与关联配置' });
    expect(within(scopeBar).getByRole('button', { name: '修改映射' })).toBeEnabled();
    expect(within(scopeBar).getByRole('button', { name: '新建映射' })).toBeEnabled();
    expect(within(scopeBar).getByRole('button', { name: '作废映射' })).toBeEnabled();
  });

  it('switches immediately to ACTIVE_VIEW with 修改映射 after activating a draft mapping', async () => {
    const requests: MockRequest[] = [];
    const draftMapping = { ...activeMapping, status: 'DRAFT' as const };
    installFetchMock({ requests, mappings: [draftMapping] });

    renderWithProviders(<MappingPage projectId="p1" permissions={adminPermissions} />);

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /合同/ }));
    await user.click(await screen.findByRole('button', { name: '激活' }));

    const scopeBar = await screen.findByRole('region', { name: '映射范围与关联配置' });
    expect(await within(scopeBar).findByRole('button', { name: '修改映射' })).toBeEnabled();
    expect(within(scopeBar).queryByRole('button', { name: '激活' })).not.toBeInTheDocument();
    expect(await screen.findByLabelText('合同编号 表字段')).toBeDisabled();
  });
});
