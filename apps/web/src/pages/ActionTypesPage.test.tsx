import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ActionTypesPage } from './ActionTypesPage';
import { adminPermissions, apiResponse, renderWithProviders } from '../test/testUtils';

const definePermissions = [...adminPermissions, 'ACTION_DEFINE' as const];

function actionTypesPage(items: unknown[], totalElements = items.length, page = 0) {
  return { items, page, size: 20, totalElements, totalPages: totalElements === 0 ? 0 : Math.ceil(totalElements / 20) };
}

const emptyRunsPage = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

function objectTypesResponse() {
  return [
    { id: 'customer-type', projectId: 'p1', code: 'customer', name: '客户', primaryKeyProperty: 'customer_id', status: 'ACTIVE' }
  ];
}

describe('ActionTypesPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('keeps typed commas in the enum options field and sends parsed enumValues on save', async () => {
    const savedBodies: unknown[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = (init?.method ?? 'GET').toUpperCase();
      if (url.includes('/projects/p1/action-types')) {
        if (method === 'POST') {
          savedBodies.push(JSON.parse(String(init?.body)));
          return apiResponse({
            id: 'action-new', projectId: 'p1', code: 'adjust_level', name: '调整等级',
            description: undefined, targetObjectTypeId: 'customer-type', status: 'ENABLED', version: 1,
            parameters: [], propertyRules: [], preconditions: [], webhooks: []
          });
        }
        return apiResponse(actionTypesPage([]));
      }
      if (url.includes('/projects/p1/action-runs')) return apiResponse(emptyRunsPage);
      if (url.includes('/ontology/object-types/customer-type/properties')) {
        return apiResponse([
          { id: 'prop-level', projectId: 'p1', objectTypeId: 'customer-type', code: 'level', name: '等级', dataType: 'string', required: false, sortOrder: 1 }
        ]);
      }
      if (url.includes('/ontology/object-types')) {
        return apiResponse(objectTypesResponse());
      }
      return apiResponse([]);
    }));

    renderWithProviders(<ActionTypesPage projectId="p1" permissions={definePermissions} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('button', { name: '+ 新建动作' }));
    const dialog = screen.getByRole('dialog');
    expect(dialog).toHaveClass('modal-md');
    expect(within(dialog).getByLabelText('动作执行流水线')).toBeInTheDocument();

    await user.type(within(dialog).getByLabelText('动作名称 *'), '调整等级');
    await user.type(within(dialog).getByLabelText('动作标识 code'), 'adjust_level');
    await user.selectOptions(within(dialog).getByLabelText('目标对象类型 *'), 'customer-type');

    await user.click(within(dialog).getByRole('tab', { name: '参数' }));
    await user.click(within(dialog).getByRole('button', { name: '+ 添加参数' }));
    await user.type(within(dialog).getByLabelText('参数名（英文标识）'), 'newLevel');
    await user.selectOptions(within(dialog).getByLabelText('类型'), 'enum');

    // typing character-by-character is the regression: the comma used to be swallowed
    const enumInput = within(dialog).getByLabelText('枚举选项（逗号分隔）');
    await user.type(enumInput, 'GOLD,DIAMOND');
    expect(enumInput).toHaveValue('GOLD,DIAMOND');

    await user.click(within(dialog).getByRole('tab', { name: '规则 *' }));
    await user.click(within(dialog).getByRole('button', { name: '+ 修改对象' }));
    await user.selectOptions(within(dialog).getByLabelText('属性'), 'level');
    await user.selectOptions(within(dialog).getByLabelText('参数'), 'newLevel');

    await user.click(within(dialog).getByRole('button', { name: '保存' }));

    await waitFor(() => expect(savedBodies).toHaveLength(1));
    const body = savedBodies[0] as { parameters: unknown[] };
    expect(body.parameters).toEqual([
      { name: 'newLevel', label: '', type: 'enum', required: true, enumValues: ['GOLD', 'DIAMOND'] }
    ]);
  });

  it('pages action types with prev/next and page indicator', async () => {
    const many = Array.from({ length: 25 }, (_, i) => ({
      id: `a${i}`, code: `code_${i}`, name: `动作 ${i}`, targetObjectTypeId: 'customer-type',
      status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1
    }));
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.includes('/projects/p1/action-types')) {
        const page = Number(new URL(url, 'http://localhost').searchParams.get('page') ?? '0');
        return apiResponse(actionTypesPage(many.slice(page * 20, page * 20 + 20), 25, page));
      }
      if (url.includes('/projects/p1/action-runs')) {
        return apiResponse(emptyRunsPage);
      }
      if (url.includes('/ontology/object-types')) {
        return apiResponse(objectTypesResponse());
      }
      return apiResponse([]);
    }));

    renderWithProviders(<ActionTypesPage projectId="p1" permissions={definePermissions} />);
    const user = userEvent.setup();
    // 总数展示在「动作类型」页签的计数徽标上（数据到达后更新）
    await waitFor(() => {
      expect(screen.getByRole('tab', { name: /动作类型/ })).toHaveTextContent('25');
    });
    expect(screen.getByText('第 1 / 2 页')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '上一页' })).toBeDisabled();

    await user.click(screen.getByRole('button', { name: '下一页' }));
    await screen.findByText('动作 20');
    expect(screen.getByText('第 2 / 2 页')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '下一页' })).toBeDisabled();

    await user.click(screen.getByRole('button', { name: '上一页' }));
    await screen.findByText('动作 0');
    expect(screen.getByText('第 1 / 2 页')).toBeInTheDocument();
  });

  it('filters action types by target object type and enabled status', async () => {
    const urls: string[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      urls.push(url);
      if (url.includes('/projects/p1/action-types')) return apiResponse(actionTypesPage([], 0));
      if (url.includes('/projects/p1/action-runs')) return apiResponse(emptyRunsPage);
      if (url.includes('/ontology/object-types')) return apiResponse(objectTypesResponse());
      return apiResponse([]);
    }));

    renderWithProviders(<ActionTypesPage projectId="p1" permissions={definePermissions} />);
    const user = userEvent.setup();
    await screen.findByRole('tab', { name: /动作类型/ });
    // 对象类型下拉要等本体数据到达后才可选项
    await screen.findByRole('option', { name: '客户' });

    await user.selectOptions(screen.getByLabelText('目标对象类型'), 'customer-type');
    await waitFor(() => {
      expect(urls.some((url) => url.includes('targetObjectTypeId=customer-type'))).toBe(true);
    });

    await user.selectOptions(screen.getByLabelText('状态'), 'ENABLED');
    await waitFor(() => {
      expect(urls.some((url) => url.includes('enabledOnly=true'))).toBe(true);
    });

    // 有筛选条件时才出现「重置」，重置后清空条件并隐藏
    await user.click(screen.getByRole('button', { name: '重置' }));
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: '重置' })).not.toBeInTheDocument();
    });
    expect(screen.getByLabelText('目标对象类型')).toHaveValue('');
    expect(screen.getByLabelText('状态')).toHaveValue('ALL');
  });

  it('searches and pages run history with envelope data', async () => {
    const run = (id: string, requestId: string) => ({
      id, actionTypeId: 'a1', actionTypeName: '调整等级', requestId, status: 'SUCCEEDED',
      targetSource: 'OBJECT_SELECTION', targetCount: 1, succeeded: 1, failed: 0, requestedBy: 'u1',
      startedAt: '2026-09-01T10:00:00', finishedAt: '2026-09-01T10:00:01', reverted: false,
      objectResults: [], sideEffects: []
    });
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.includes('/projects/p1/action-runs')) {
        return apiResponse({ items: [run('run-1', 'req-1'), run('run-2', 'req-2')],
          page: 0, size: 20, totalElements: 30, totalPages: 2 });
      }
      if (url.includes('/projects/p1/action-types')) {
        return apiResponse(actionTypesPage([]));
      }
      if (url.includes('/ontology/object-types')) {
        return apiResponse(objectTypesResponse());
      }
      return apiResponse([]);
    }));

    renderWithProviders(<ActionTypesPage projectId="p1" permissions={definePermissions} />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('tab', { name: /运行历史/ }));
    expect(await screen.findByText('req-1')).toBeInTheDocument();
    expect(screen.getByText('30')).toBeInTheDocument(); // count chip uses totalElements

    await user.click(screen.getByRole('button', { name: '下一页' }));
    await waitFor(() => {
      const runRequests = vi.mocked(fetch).mock.calls
        .map(([input]) => String(input))
        .filter((u) => u.includes('/action-runs'));
      expect(runRequests.some((u) => new URL(u, 'http://localhost').searchParams.get('page') === '1')).toBe(true);
    });
  });

  it('renders master-detail pipeline workbench and switches selected action or status', async () => {
    const statusCalls: { url: string; body: unknown }[] = [];
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = (init?.method ?? 'GET').toUpperCase();
      if (url.includes('/projects/p1/action-types/') && url.endsWith('/status') && method === 'POST') {
        const body = JSON.parse(String(init?.body));
        statusCalls.push({ url, body });
        return apiResponse({
          id: 'a1', code: 'adjust_level', name: '调整等级', targetObjectTypeId: 'customer-type',
          status: body.status, version: 1, parameters: [], propertyRules: [], preconditions: [], webhooks: []
        });
      }
      if (url.includes('/projects/p1/action-types')) {
        return apiResponse(actionTypesPage([
          {
            id: 'a1', code: 'adjust_level', name: '调整等级', description: '调整客户会员等级',
            targetObjectTypeId: 'customer-type', status: 'ENABLED', version: 2,
            parameters: [{ name: 'newLevel', label: '新等级', type: 'enum', required: true, enumValues: ['GOLD', 'DIAMOND'] }],
            preconditions: [{ propertyId: 'p1', propertyCode: 'status', operator: 'EQ', value: 'ACTIVE' }],
            propertyRules: [{ propertyId: 'p2', propertyCode: 'level', valueSource: 'PARAM', paramName: 'newLevel' }],
            webhooks: []
          },
          {
            id: 'a2', code: 'freeze_customer', name: '冻结客户', description: '风险触发时冻结账号',
            targetObjectTypeId: 'customer-type', status: 'DISABLED', version: 1,
            parameters: [],
            preconditions: [],
            propertyRules: [{ propertyId: 'p3', propertyCode: 'frozen', valueSource: 'STATIC', staticValue: 'true' }],
            webhooks: [{ method: 'POST', url: 'https://crm.local/hooks/freeze', event: 'cust.frozen' }]
          }
        ]));
      }
      if (url.includes('/projects/p1/action-runs')) return apiResponse(emptyRunsPage);
      if (url.includes('/ontology/object-types')) return apiResponse(objectTypesResponse());
      return apiResponse([]);
    }));

    renderWithProviders(<ActionTypesPage projectId="p1" permissions={definePermissions} />);
    const user = userEvent.setup();

    const detailPanel = await screen.findByLabelText('动作执行流水线详情');
    expect(await within(detailPanel).findByRole('heading', { name: /调整等级/ })).toBeInTheDocument();
    expect(within(detailPanel).getByText('参数 newLevel')).toBeInTheDocument();
    expect(within(detailPanel).getByText('修改 1 属性')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /冻结客户/ }));
    expect(within(detailPanel).getByRole('heading', { name: /冻结客户/ })).toBeInTheDocument();
    expect(within(detailPanel).getByText('https://crm.local/hooks/freeze')).toBeInTheDocument();
    expect(within(detailPanel).getByText('Webhook')).toBeInTheDocument();

    await user.click(screen.getByRole('switch', { name: '停用 调整等级' }));
    await waitFor(() => {
      expect(statusCalls).toEqual([{ url: expect.stringContaining('/projects/p1/action-types/a1/status'), body: { status: 'DISABLED' } }]);
    });
  });

  it('renders run history master-detail workbench, filters status, and retries or reverts inline', async () => {
    const revertCalls: string[] = [];
    const retryCalls: string[] = [];
    const run1 = {
      id: 'run-ok-1', actionTypeId: 'a1', actionTypeName: '交易冲正', requestId: 'req-ok-1', status: 'SUCCEEDED',
      targetSource: 'OBJECT_SELECTION', targetCount: 2, succeeded: 2, failed: 0, requestedBy: 'admin001',
      startedAt: '2026-11-26T09:10:00', finishedAt: '2026-11-26T09:10:01', reverted: false,
      objectResults: [{ objectId: 'o1', primaryKey: 'TXN-001', status: 'SUCCEEDED', appliedEditCount: 1 }],
      sideEffects: [{ id: 'eff-1', deliveryType: 'WEBHOOK', method: 'POST', status: 'DISPATCHED', attempts: 1, maxAttempts: 3, dispatchedAt: '2026-11-26T09:10:01' }]
    };
    const run2 = {
      id: 'run-fail-2', actionTypeId: 'a2', actionTypeName: '高风险冻结', requestId: 'req-fail-2', status: 'PARTIAL',
      targetSource: 'OBJECT_SET', targetCount: 2, succeeded: 1, failed: 1, requestedBy: 'admin001',
      errorCode: 'PARTIAL_FAILURE', errorMessage: '1 个对象前置条件不满足',
      startedAt: '2026-11-26T09:20:00', finishedAt: '2026-11-26T09:20:02', reverted: false,
      objectResults: [{ objectId: 'o2', primaryKey: 'C-009', status: 'FAILED', errorMessage: '状态已是冻结', appliedEditCount: 0 }],
      sideEffects: [{ id: 'eff-dead', deliveryType: 'WEBHOOK', method: 'POST', status: 'DEAD', attempts: 3, maxAttempts: 3, lastError: '502 Bad Gateway' }]
    };
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = (init?.method ?? 'GET').toUpperCase();
      if (url.includes('/action-runs/run-ok-1/revert') && method === 'POST') {
        revertCalls.push('run-ok-1');
        return apiResponse({ runId: 'run-ok-1', status: 'SUCCEEDED', revertedEditCount: 1, affectedObjectIds: ['o1'] });
      }
      if (url.includes('/action-runs/run-fail-2/side-effects/eff-dead/retry') && method === 'POST') {
        retryCalls.push('eff-dead');
        return apiResponse({ id: 'eff-dead', deliveryType: 'WEBHOOK', method: 'POST', status: 'PENDING', attempts: 3, maxAttempts: 3 });
      }
      if (url.includes('/action-runs/run-ok-1')) return apiResponse(run1);
      if (url.includes('/action-runs/run-fail-2')) return apiResponse(run2);
      if (url.includes('/projects/p1/action-runs')) {
        return apiResponse({ items: [run1, run2], page: 0, size: 20, totalElements: 2, totalPages: 1 });
      }
      if (url.includes('/projects/p1/action-types')) return apiResponse(actionTypesPage([]));
      if (url.includes('/ontology/object-types')) return apiResponse(objectTypesResponse());
      return apiResponse([]);
    }));

    renderWithProviders(<ActionTypesPage projectId="p1" permissions={[...definePermissions, 'ACTION_EXECUTE']} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole('tab', { name: /运行历史/ }));
    const detail = await screen.findByLabelText('运行执行审计详情');
    expect(await within(detail).findByRole('heading', { name: /交易冲正 · 运行审计/ })).toBeInTheDocument();
    expect(within(detail).getByText('TXN-001')).toBeInTheDocument();

    await user.click(within(detail).getByRole('button', { name: '撤销此运行' }));
    await waitFor(() => expect(revertCalls).toEqual(['run-ok-1']));

    await user.click(screen.getByRole('button', { name: '部分 / 失败' }));
    expect(await within(detail).findByRole('heading', { name: /高风险冻结 · 运行审计/ })).toBeInTheDocument();
    expect(within(detail).getByText('C-009')).toBeInTheDocument();
    expect(within(detail).getByText('502 Bad Gateway')).toBeInTheDocument();

    await user.click(within(detail).getByRole('button', { name: '重试投递' }));
    await waitFor(() => expect(retryCalls).toEqual(['eff-dead']));
  });

  describe('debounce', () => {
    beforeEach(() => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    it('debounces search input before issuing q= request', async () => {
      vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url.includes('/projects/p1/action-types')) {
          return apiResponse(actionTypesPage([
            { id: 'a1', code: 'adjust_level', name: '调整等级', targetObjectTypeId: 'customer-type',
              status: 'ENABLED', parameters: [], propertyRules: [], preconditions: [], webhooks: [], version: 1 }
          ]));
        }
        if (url.includes('/projects/p1/action-runs')) {
          return apiResponse(emptyRunsPage);
        }
        if (url.includes('/ontology/object-types')) {
          return apiResponse(objectTypesResponse());
        }
        return apiResponse([]);
      }));

      renderWithProviders(<ActionTypesPage projectId="p1" permissions={definePermissions} />);

      fireEvent.change(screen.getByLabelText('搜索动作类型'), { target: { value: '调整' } });
      // within the debounce window no q= request has fired
      expect(vi.mocked(fetch).mock.calls.some(([input]) => String(input).includes('q='))).toBe(false);

      await act(async () => { await vi.advanceTimersByTimeAsync(300); });
      await waitFor(() => {
        const typeRequests = vi.mocked(fetch).mock.calls
          .map(([input]) => String(input))
          .filter((u) => u.includes('/action-types'));
        expect(typeRequests.some((u) => u.includes('q='))).toBe(true);
      });
    });
  });
});
