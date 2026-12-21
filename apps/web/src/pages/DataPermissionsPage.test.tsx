import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DataPermissionsPage } from './DataPermissionsPage';
import { adminPermissions, apiResponse, renderWithProviders } from '../test/testUtils';

const objectTypesResponse = [
  { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
];

const propertiesResponse = [
  { id: 'prop-level', projectId: 'p1', objectTypeId: 'customer-type', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 1 },
  { id: 'prop-name', projectId: 'p1', objectTypeId: 'customer-type', code: 'name', name: '名称', dataType: 'string', required: false, sortOrder: 2 }
];

const actionTypesPage = (items: unknown[]) => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: 1 });

const markingsResponse = [
  { id: 'marking-secret', code: 'SECRET', name: '秘密', description: null, color: '#e11d48', createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00' }
];

const rulesResponse = [
  { id: 'rule-1', name: '高价值客户打标', objectTypeId: 'customer-type', markingId: 'marking-secret', condition: null, enabled: true, createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00' }
];

const membersResponse = [
  { userId: 'user-1', username: 'analyst', displayName: '分析员', role: 'ANALYST', grantCount: 2, clearanceCount: 1 }
];

const memberDetailResponse = {
  userId: 'user-1',
  grants: [
    { grantType: 'OBJECT_TYPE_DENY', objectTypeId: 'customer-type', propertyId: null, actionTypeId: null },
    { grantType: 'PROPERTY_VIEW_DENY', objectTypeId: 'customer-type', propertyId: 'prop-level', actionTypeId: null }
  ],
  clearanceMarkingIds: ['marking-secret']
};

/** 一个覆盖数据权限页全部 GET 的默认 fetch stub；测试可覆盖写操作断言。 */
function defaultFetchStub(overrides: Record<string, unknown> = {}) {
  return vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const method = (init?.method ?? 'GET').toUpperCase();
    const overrideKey = `${method} ${url}`;
    if (overrides[overrideKey] !== undefined) {
      return overrides[overrideKey] as Response;
    }
    if (url.includes('/data-permissions/marking-rules/rule-1/backfill')) {
      return apiResponse({ ruleId: 'rule-1', evaluated: 12, matched: 12, applied: 5 });
    }
    if (url.includes('/object-types/customer-type/objects')) {
      return apiResponse({ items: [], page: 0, size: 1, totalElements: 901, totalPages: 901 });
    }
    if (url.includes('/data-permissions/members/user-1')) {
      return apiResponse(memberDetailResponse);
    }
    if (url.includes('/data-permissions/members')) {
      return apiResponse(membersResponse);
    }
    if (url.includes('/data-permissions/marking-rules')) {
      return apiResponse(rulesResponse);
    }
    if (url.includes('/data-permissions/markings')) {
      return apiResponse(markingsResponse);
    }
    if (url.includes('/ontology/object-types/customer-type/properties')) {
      return apiResponse(propertiesResponse);
    }
    if (url.includes('/ontology/object-types')) {
      return apiResponse(objectTypesResponse);
    }
    if (url.includes('/action-types')) {
      return apiResponse(actionTypesPage([
        { id: 'act-freeze', code: 'freeze', name: '冻结', targetObjectTypeId: 'customer-type', status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1 }
      ]));
    }
    return apiResponse([]);
  });
}

describe('DataPermissionsPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('renders three tabs and switches between them', async () => {
    vi.stubGlobal('fetch', defaultFetchStub());
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    // P1 页面模板：页内不再重复菜单同名 h2，页面说明由 Hero 承载。
    expect(screen.getByText('用安全标记、打标规则和成员通行权限控制对象数据的可见范围。')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: '数据权限', level: 2 })).not.toBeInTheDocument();

    // 4 KPI 态势卡
    const statsGrid = screen.getByLabelText('数据权限态势指标');
    expect(within(statsGrid).getByText('MARKINGS · 安全标记目录')).toBeInTheDocument();
    expect(within(statsGrid).getByText('RULES · 自动打标规则')).toBeInTheDocument();
    expect(within(statsGrid).getByText('CLEARANCE · 通行权限覆盖')).toBeInTheDocument();
    expect(within(statsGrid).getByText('DENY POLICIES · 显式限制')).toBeInTheDocument();

    // 标记目录（默认 Tab）
    expect(await screen.findByText('秘密')).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: '标记目录' })).toHaveAttribute('aria-selected', 'true');

    // 打标规则（左侧规则清单 + 右侧流水线检视）
    await user.click(screen.getByRole('tab', { name: '打标规则' }));
    const rulesList = await screen.findByLabelText('打标规则清单');
    expect(await within(rulesList).findByText('高价值客户打标')).toBeInTheDocument();
    const ruleInspector = screen.getByLabelText('规则评估流水线详情');
    expect(within(ruleInspector).getByText('高价值客户打标')).toBeInTheDocument();
    expect(within(ruleInspector).getByText('恒真（匹配全部行）')).toBeInTheDocument();

    // 成员授权（左侧列表 + 右侧权限详情检视）
    await user.click(screen.getByRole('tab', { name: '成员授权' }));
    const membersTable = await screen.findByRole('table', { name: '成员授权列表' });
    expect(await within(membersTable).findByText('分析员')).toBeInTheDocument();
    expect(within(membersTable).getByText('2 条 deny')).toBeInTheDocument();
    expect(within(membersTable).getByText('1 个标记')).toBeInTheDocument();
    const memberInspector = screen.getByLabelText('成员权限详情检视');
    expect(await within(memberInspector).findByText('秘密')).toBeInTheDocument();
    expect(within(memberInspector).getByText('整类型不可见')).toBeInTheDocument();
  });

  it('toggles markings card/table view and filters by keyword', async () => {
    vi.stubGlobal('fetch', defaultFetchStub());
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    expect(await screen.findByLabelText('标记目录卡片视图')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '列表视图' }));
    expect(screen.getByRole('table', { name: '标记目录' })).toBeInTheDocument();

    await user.type(screen.getByLabelText('搜索安全标记'), '不存在的标记');
    expect(screen.getByText('没有匹配的安全标记')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '清空搜索' }));
    expect(screen.getByRole('table', { name: '标记目录' })).toBeInTheDocument();
  });

  it('switches selected rule in the master-detail pipeline and toggles rule enabled state', async () => {
    const toggledBodies: unknown[] = [];
    const multiRules = [
      { id: 'rule-1', name: '高价值客户打标', objectTypeId: 'customer-type', markingId: 'marking-secret', condition: null, enabled: true, createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00' },
      { id: 'rule-2', name: '金牌等级打标', objectTypeId: 'customer-type', markingId: 'marking-secret', condition: { kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'GOLD' }, enabled: false, createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00' }
    ];
    const baseFetch = defaultFetchStub({
      'PATCH /api/v1/projects/p1/data-permissions/marking-rules/rule-1': apiResponse({ ...multiRules[0], enabled: false })
    });
    const original = baseFetch.getMockImplementation();
    baseFetch.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = (init?.method ?? 'GET').toUpperCase();
      if (url.includes('/data-permissions/marking-rules') && method === 'GET') {
        return apiResponse(multiRules);
      }
      if (url.includes('/data-permissions/marking-rules/rule-1') && method === 'PATCH') {
        toggledBodies.push(JSON.parse(String(init?.body)));
      }
      return original!(input, init);
    });
    vi.stubGlobal('fetch', baseFetch);

    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '打标规则' }));
    const rulesList = await screen.findByLabelText('打标规则清单');
    await user.click(within(rulesList).getByRole('button', { name: /金牌等级打标/ }));

    const inspector = screen.getByLabelText('规则评估流水线详情');
    expect(within(inspector).getByText('金牌等级打标')).toBeInTheDocument();
    expect(within(inspector).getByText('等级 = GOLD')).toBeInTheDocument();

    await user.click(within(rulesList).getByRole('switch', { name: '停用 高价值客户打标' }));
    await waitFor(() => expect(toggledBodies).toHaveLength(1));
    expect((toggledBodies[0] as { enabled: boolean }).enabled).toBe(false);
  });

  it('submits the create-marking form to the mutation', async () => {
    const createdBodies: unknown[] = [];
    const fetchStub = defaultFetchStub({
      'POST /api/v1/projects/p1/data-permissions/markings': new Response(
        JSON.stringify({ success: true, data: markingsResponse[0], timestamp: '2026-10-01T00:00:00' }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      )
    });
    const original = fetchStub.getMockImplementation();
    fetchStub.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input).includes('/data-permissions/markings') && (init?.method ?? 'GET').toUpperCase() === 'POST') {
        createdBodies.push(JSON.parse(String(init?.body)));
      }
      return original!(input, init);
    });
    vi.stubGlobal('fetch', fetchStub);

    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(await screen.findByRole('button', { name: '+ 新建标记' }));
    const dialog = screen.getByRole('dialog');
    const preview = within(dialog).getByLabelText('标记效果实时预览');
    await user.type(within(dialog).getByLabelText('标记编码 code'), 'RESTRICTED');
    await user.type(within(dialog).getByLabelText('标记名称 *'), '受限');
    await user.click(within(dialog).getByRole('button', { name: '深海蓝' }));
    expect(within(preview).getByText('受限')).toBeInTheDocument();
    expect(within(preview).getByText('RESTRICTED')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: '保存' }));

    await waitFor(() => expect(createdBodies).toHaveLength(1));
    expect(createdBodies[0]).toEqual({ code: 'RESTRICTED', name: '受限', description: undefined, color: '#0187e2' });
  });

  it('saves member grants from the drawer with a payload matching the model', async () => {
    const savedBodies: unknown[] = [];
    const fetchStub = defaultFetchStub({
      'PUT /api/v1/projects/p1/data-permissions/members/user-1': apiResponse(memberDetailResponse)
    });
    const original = fetchStub.getMockImplementation();
    fetchStub.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input).includes('/data-permissions/members/user-1') && (init?.method ?? 'GET').toUpperCase() === 'PUT') {
        savedBodies.push(JSON.parse(String(init?.body)));
      }
      return original!(input, init);
    });
    vi.stubGlobal('fetch', fetchStub);

    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '成员授权' }));
    await user.click(await screen.findByRole('button', { name: '✎' }));

    const drawer = await screen.findByRole('dialog');
    // 明细已回填：客户类型 deny 打开、level 属性不可见
    await waitFor(() => {
      expect(within(drawer).getByRole('switch', { name: '整类型不可见 客户' })).toHaveAttribute('aria-checked', 'true');
    });
    // 关闭整类型 deny 与属性 deny（payload 不应包含客户类型任何条目），保留通行标记
    await user.click(within(drawer).getByRole('switch', { name: '整类型不可见 客户' }));
    await user.click(within(drawer).getByRole('switch', { name: '客户 等级 不可见' }));

    await user.click(within(drawer).getByRole('button', { name: '保存授权' }));

    await waitFor(() => expect(savedBodies).toHaveLength(1));
    expect(savedBodies[0]).toEqual({
      grants: [],
      clearanceMarkingIds: ['marking-secret']
    });
  });

  it('renders option labels in the rule editor dropdowns', async () => {
    vi.stubGlobal('fetch', defaultFetchStub());
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '打标规则' }));
    await user.click(await screen.findByRole('button', { name: '+ 新建规则' }));
    const dialog = await screen.findByRole('dialog', { name: '新建规则' });

    // 对象类型下拉：选项必须带文案（回归：原生 select 弹层在部分环境渲染空白）
    const objectTypeTrigger = within(dialog).getByRole('combobox', { name: '对象类型 *' });
    await user.click(objectTypeTrigger);
    // 弹层通过 portal 挂到 body，故用 screen 查询
    const typeListbox = screen.getByRole('listbox', { name: '对象类型 *' });
    expect(within(typeListbox).getByRole('option', { name: '客户' })).toBeInTheDocument();
    await user.click(within(typeListbox).getByRole('option', { name: '客户' }));

    // 标记下拉：同样必须带文案
    const markingTrigger = within(dialog).getByRole('combobox', { name: '标记 *' });
    await user.click(markingTrigger);
    const markingListbox = screen.getByRole('listbox', { name: '标记 *' });
    expect(within(markingListbox).getByRole('option', { name: '秘密' })).toBeInTheDocument();
  });

  it('renders the deny matrix with member header and per-resource switches', async () => {
    vi.stubGlobal('fetch', defaultFetchStub());
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '成员授权' }));
    await user.click(await screen.findByRole('button', { name: '✎' }));
    const drawer = await screen.findByRole('dialog');

    // 明细 + 属性拉取完成后矩阵才渲染
    const matrix = await within(drawer).findByRole('table', { name: '成员数据限制矩阵' });

    // 成员信息头 + 通行标记区
    expect(within(drawer).getByText('分析员')).toBeInTheDocument();
    expect(within(drawer).getByText('通行标记（clearance）')).toBeInTheDocument();

    // 矩阵行：类型行（整类型不可见）+ 属性行（不可见/不可编辑）+ 动作行（不可执行）
    expect(within(matrix).getByRole('switch', { name: '整类型不可见 客户' })).toHaveAttribute('aria-checked', 'true');
    expect(within(matrix).getByRole('switch', { name: '客户 等级 不可见' })).toHaveAttribute('aria-checked', 'true');
    expect(within(matrix).getByRole('switch', { name: '客户 等级 不可编辑' })).toHaveAttribute('aria-checked', 'false');
    expect(within(matrix).getByRole('switch', { name: '动作 deny 客户 冻结' })).toBeInTheDocument();

    // 筛选无匹配时给出空态
    await user.type(within(drawer).getByLabelText('筛选对象类型 / 属性 / 动作'), '不存在的类型');
    expect(within(drawer).getByText('没有匹配的对象类型或属性。')).toBeInTheDocument();
  });

  it('shows the backfill confirmation dialog and its result summary', async () => {
    vi.stubGlobal('fetch', defaultFetchStub());
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '打标规则' }));
    await user.click((await screen.findAllByRole('button', { name: '↻' }))[0]);

    const dialog = await screen.findByRole('dialog', { name: '回填规则' });
    expect(within(dialog).getByText(/对「客户」的全部存量对象重新评估/)).toBeInTheDocument();

    // 恒真规则（condition=null）：危险确认 + 行数警示，未确认前不可提交
    expect(await within(dialog).findByText(/全部\s*901\s*行数据打标/)).toBeInTheDocument();
    const confirmSwitch = within(dialog).getByRole('switch', { name: '确认对全部行打标' });
    expect(within(dialog).getByRole('button', { name: '确认回填' })).toBeDisabled();
    await user.click(confirmSwitch);
    expect(within(dialog).getByRole('button', { name: '确认回填' })).toBeEnabled();

    await user.click(within(dialog).getByRole('button', { name: '确认回填' }));

    expect(await within(dialog).findByText(/评估 12 · 命中 12 · 新增打标 5/)).toBeInTheDocument();
  });

  it('does not require the always-true confirmation for conditioned rules', async () => {
    const conditioned = defaultFetchStub();
    // 覆盖规则列表：带条件的规则不弹恒真警告，可直接回填
    const fetchStub = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.includes('/data-permissions/marking-rules') && !(init?.method ?? 'GET').toUpperCase().match(/POST|PUT|DELETE/)) {
        return apiResponse([
          {
            id: 'rule-2', name: '条件规则', objectTypeId: 'customer-type', markingId: 'marking-secret',
            condition: { kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'GOLD' },
            enabled: true, createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00'
          }
        ]);
      }
      const original = conditioned.getMockImplementation();
      return original!(input, init);
    });
    vi.stubGlobal('fetch', fetchStub);
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '打标规则' }));
    await user.click((await screen.findAllByRole('button', { name: '↻' }))[0]);

    const dialog = await screen.findByRole('dialog', { name: '回填规则' });
    expect(within(dialog).queryByRole('switch', { name: '确认对全部行打标' })).not.toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: '确认回填' })).toBeEnabled();
    // 不撤标提示始终可见
    expect(within(dialog).getByText(/回填只会新增打标，不会撤销既有标记/)).toBeInTheDocument();
  });

  it('renders a conditioned rule as a readable expression with the raw JSON tooltip', async () => {
    const fetchStub = defaultFetchStub();
    const conditioned = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.includes('/data-permissions/marking-rules') && !(init?.method ?? 'GET').toUpperCase().match(/POST|PUT|DELETE/)) {
        return apiResponse([
          {
            id: 'rule-2', name: '条件规则', objectTypeId: 'customer-type', markingId: 'marking-secret',
            condition: { kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'GOLD' },
            enabled: true, createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00'
          }
        ]);
      }
      const original = fetchStub.getMockImplementation();
      return original!(input, init);
    });
    vi.stubGlobal('fetch', conditioned);
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: '打标规则' }));

    // 条件列渲染可读表达式（属性显示名 + 中文/符号操作符），不再展示原始 JSON
    const readable = await screen.findByText('等级 = GOLD');
    expect(readable).toBeInTheDocument();
    // 悬停 tooltip 保留原始 JSON 便于开发排查
    expect(readable).toHaveAttribute(
      'title',
      '{"kind":"PREDICATE","operator":"EQ","property":"level","value":"GOLD"}'
    );

    await user.click((await screen.findAllByRole('button', { name: '↻' }))[0]);

    const dialog = await screen.findByRole('dialog', { name: '回填规则' });
    // 回填确认弹窗同步使用可读条件摘要
    expect(within(dialog).getByText('等级 = GOLD')).toBeInTheDocument();
  });

  it('renders grouped conditions as a readable boolean expression', async () => {
    const fetchStub = defaultFetchStub();
    const grouped = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.includes('/data-permissions/marking-rules') && !(init?.method ?? 'GET').toUpperCase().match(/POST|PUT|DELETE/)) {
        return apiResponse([
          {
            id: 'rule-3', name: '组合条件规则', objectTypeId: 'customer-type', markingId: 'marking-secret',
            condition: {
              kind: 'GROUP',
              operator: 'AND',
              children: [
                { kind: 'PREDICATE', operator: 'EQ', property: 'level', value: 'GOLD' },
                {
                  kind: 'GROUP',
                  operator: 'OR',
                  children: [
                    { kind: 'PREDICATE', operator: 'CONTAINS', property: 'name', value: '集团' },
                    { kind: 'PREDICATE', operator: 'IN', property: 'level', value: ['GOLD', 'VIP'] }
                  ]
                }
              ]
            },
            enabled: true, createdAt: '2026-10-01T00:00:00', updatedAt: '2026-10-01T00:00:00'
          }
        ]);
      }
      const original = fetchStub.getMockImplementation();
      return original!(input, init);
    });
    vi.stubGlobal('fetch', grouped);
    renderWithProviders(<DataPermissionsPage projectId="p1" permissions={adminPermissions} />);

    await userEvent.setup();
    await (await screen.findByRole('tab', { name: '打标规则' })).click();

    expect(
      await screen.findByText('等级 = GOLD 且 (名称 包含 集团 或 等级 属于 (GOLD, VIP))')
    ).toBeInTheDocument();
  });
});
