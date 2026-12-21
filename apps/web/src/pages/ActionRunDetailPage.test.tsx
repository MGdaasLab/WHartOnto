import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router-dom';
import type { ActionRunSummary, ProjectPermission } from '../api/types';
import { apiResponse, adminPermissions, readOnlyPermissions, renderWithProviders } from '../test/testUtils';
import { ActionRunDetailPage } from './ActionRunDetailPage';

const run: ActionRunSummary = {
  id: 'run-1a2b3c4d',
  actionTypeId: 'action-1',
  actionTypeName: '线索分办',
  requestId: 'jjjc-x050-dispatch-20261104-01',
  status: 'PARTIAL',
  targetSource: 'OBJECT_SELECTION',
  targetCount: 2,
  succeeded: 1,
  failed: 1,
  requestedBy: 'user-1234-5678',
  startedAt: '2026-11-04T11:03:31',
  finishedAt: '2026-11-04T11:03:32',
  reverted: false,
  objectResults: [
    {
      objectId: '38b24b0b-1111-4222-8333-944455556666',
      primaryKey: 'X2026-050',
      status: 'SUCCEEDED',
      appliedEditCount: 4
    },
    {
      objectId: 'aa11bb22-3333-4444-8555-666677778888',
      primaryKey: 'X2026-051',
      status: 'FAILED',
      errorCode: 'PRECONDITION_FAILED',
      errorMessage: '当前状态不允许分办',
      appliedEditCount: 0
    }
  ],
  sideEffects: [
    {
      id: 'effect-1',
      deliveryType: 'WEBHOOK',
      method: 'POST',
      status: 'DEAD',
      attempts: 3,
      maxAttempts: 3,
      lastError: '连接超时',
      payloadPreview: '{"caseId":"X2026-050"}'
    },
    {
      id: 'effect-2',
      deliveryType: 'WEBHOOK',
      method: 'POST',
      status: 'DISPATCHED',
      attempts: 1,
      maxAttempts: 3,
      dispatchedAt: '2026-11-04T11:03:32'
    }
  ]
};

const executePermissions: ProjectPermission[] = [...adminPermissions, 'ACTION_EXECUTE'];

function installFetchMock(data: ActionRunSummary = run) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/projects/p1/action-runs/run-1a2b3c4d')) {
        return apiResponse(data);
      }
      return apiResponse([]);
    })
  );
}

function renderDetail(permissions: ProjectPermission[] = executePermissions) {
  return renderWithProviders(
    <Routes>
      <Route
        path="/action-runs/:runId"
        element={<ActionRunDetailPage projectId="p1" permissions={permissions} />}
      />
    </Routes>,
    { initialEntries: ['/action-runs/run-1a2b3c4d'] }
  );
}

describe('ActionRunDetailPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('renders the run as a unified page with KPI overview and sectioned cards', async () => {
    installFetchMock();
    renderDetail();

    // 顶部状态与运行短号
    expect(await screen.findByText('PARTIAL')).toBeInTheDocument();
    expect(screen.getByText('#run-1a2b')).toBeInTheDocument();
    expect(screen.getByText(/线索分办 · 目标 2 个对象/)).toBeInTheDocument();

    // KPI：目标/成功/失败/应用编辑
    const kpis = document.querySelector('.action-run-kpis');
    expect(kpis).not.toBeNull();
    expect(within(kpis as HTMLElement).getByText('目标对象')).toBeInTheDocument();
    expect(within(kpis as HTMLElement).getByText('应用编辑')).toBeInTheDocument();
    expect(within(kpis as HTMLElement).getByText('4')).toBeInTheDocument();

    // 逐对象结果收在内容卡片里
    const resultTable = screen.getByRole('table', { name: '逐对象结果' });
    expect(resultTable.closest('.content-card')).not.toBeNull();
    expect(screen.getByText('PRECONDITION_FAILED')).toBeInTheDocument();
    expect(screen.getByText('当前状态不允许分办')).toBeInTheDocument();

    // 副作用卡片：状态、尝试次数、错误、payload 折叠
    const effects = document.querySelector('.action-run-effects');
    expect(effects).not.toBeNull();
    expect(within(effects as HTMLElement).getByText('DEAD')).toBeInTheDocument();
    expect(within(effects as HTMLElement).getByText('DISPATCHED')).toBeInTheDocument();
    expect(within(effects as HTMLElement).getByText('连接超时')).toBeInTheDocument();
    expect(within(effects as HTMLElement).getByText('查看投递内容')).toBeInTheDocument();

    // 页脚审计说明
    expect(screen.getByText(/审计 ACTION_EXECUTED 已记录/)).toBeInTheDocument();
  });

  it('hides the revert action without execute permission', async () => {
    installFetchMock({ ...run, status: 'SUCCEEDED', failed: 0 });
    renderDetail(readOnlyPermissions);

    expect((await screen.findAllByText('SUCCEEDED')).length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: '撤销此运行' })).not.toBeInTheDocument();
  });

  it('runs the revert mutation from the page header', async () => {
    installFetchMock({ ...run, status: 'SUCCEEDED', failed: 0 });
    renderDetail();

    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: '撤销此运行' }));

    await waitFor(() => {
      const urls = vi.mocked(fetch).mock.calls.map(([input]) => String(input));
      expect(urls.some((url) => url.endsWith('/action-runs/run-1a2b3c4d/revert'))).toBe(true);
    });
  });
});
