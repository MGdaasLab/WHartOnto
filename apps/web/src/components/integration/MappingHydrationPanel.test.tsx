import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { PropsWithChildren } from 'react';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import type {
  DataSourceSummary,
  DatasetSummary,
  DatasetVersionStatus,
  FunnelRunStatus,
  MappingHydrationRunSummary,
  MappingSummary
} from '../../api/types';
import { createAppQueryClient } from '../../api/queryClient';
import { ToastProvider } from '../ui';
import { apiResponse, renderWithProviders } from '../../test/testUtils';
import { MappingHydrationPanel } from './MappingHydrationPanel';

type MockRequest = { url: string; method: string };

const activeMapping: MappingSummary = {
  id: 'mapping-1',
  projectId: 'p1',
  datasetId: 'dataset-1',
  objectTypeId: 'object-1',
  name: '客户对象映射',
  status: 'ACTIVE',
  schemaSnapshotId: 'snapshot-1',
  operationFieldId: null,
  missingRowPolicy: 'RETAIN',
  sourcePriority: 0,
  conflictPolicy: 'PRIORITY',
  fieldCount: 2,
  draftExists: false,
  fields: []
};

const dataset: DatasetSummary = {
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

const dataSource: DataSourceSummary = {
  id: 'source-1',
  projectId: 'p1',
  name: 'Staging PG',
  code: 'staging_pg',
  type: 'POSTGRES',
  status: 'ACTIVE',
  createdAt: '2026-08-10T08:00:00',
  updatedAt: '2026-08-10T08:00:00'
};

function hydrationSummary(
  funnelStatus: FunnelRunStatus = 'SUCCEEDED',
  versionStatus: DatasetVersionStatus = funnelStatus === 'SUCCEEDED' ? 'CONSUMED' : 'COMMITTED',
  overrides: Partial<MappingHydrationRunSummary> = {}
): MappingHydrationRunSummary {
  return {
    id: 'version-3',
    mappingId: 'mapping-1',
    objectTypeId: 'object-1',
    datasetVersion: {
      id: 'version-3',
      projectId: 'p1',
      datasetId: 'dataset-1',
      versionNo: 3,
      schemaSnapshotId: 'snapshot-1',
      status: versionStatus,
      batchMode: 'FULL_SNAPSHOT',
      reportedRowCount: 12,
      createdAt: '2026-08-10T08:00:00',
      committedAt: '2026-08-10T08:00:01',
      consumedAt: funnelStatus === 'SUCCEEDED' ? '2026-08-10T08:00:03' : undefined,
      updatedAt: '2026-08-10T08:00:03'
    },
    latestFunnelRun: {
      id: 'funnel-3',
      projectId: 'p1',
      datasetVersionId: 'version-3',
      mappingId: 'mapping-1',
      objectTypeId: 'object-1',
      ontologyVersionId: 'ontology-1',
      status: funnelStatus,
      attemptNo: 1,
      readCount: 12,
      validCount: 11,
      rejectedCount: 1,
      createdCount: 4,
      updatedCount: 3,
      deletedCount: 2,
      unchangedCount: 1,
      linkCandidateCount: 8,
      linkCreatedCount: 6,
      linkDeletedCount: 0,
      linkPendingCount: 2,
      errorSummary: funnelStatus === 'FAILED' ? '1 条记录转换失败' : undefined,
      createdAt: '2026-08-10T08:00:01',
      startedAt: '2026-08-10T08:00:02',
      finishedAt: funnelStatus === 'PENDING' || funnelStatus === 'RUNNING' ? undefined : '2026-08-10T08:00:03'
    },
    createdBy: 'user-1',
    createdByDisplayName: '张三',
    ...overrides
  };
}

function installHydrationFetchMock(
  requests: MockRequest[],
  options: {
    runs?: MappingHydrationRunSummary[];
    runsSequence?: MappingHydrationRunSummary[][];
    versions?: MappingHydrationRunSummary['datasetVersion'][];
    versionsSequence?: MappingHydrationRunSummary['datasetVersion'][][];
    runsDeferred?: Promise<Response>;
    versionsDeferred?: Promise<Response>;
    runsError?: string;
    versionsError?: string;
    versionsErrorAfterFirst?: string;
    mutationResult?: MappingHydrationRunSummary;
    retryResult?: MappingHydrationRunSummary;
    restartResult?: MappingHydrationRunSummary;
  } = {}
) {
  const runs = options.runs ?? [];
  const versions = options.versions ?? [];
  const mutationResult = options.mutationResult ?? hydrationSummary();
  let runsRequestCount = 0;
  let versionsRequestCount = 0;

  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const method = init?.method ?? 'GET';
    requests.push({ url, method });

    if (url.includes('/ontology-mappings/mapping-1/hydration-runs')) {
      if (method === 'GET') {
        if (options.runsDeferred) return options.runsDeferred;
        if (options.runsError) {
          return new Response(JSON.stringify({ success: false, message: options.runsError }), {
            status: 500,
            headers: { 'Content-Type': 'application/json' }
          });
        }
        const sequenced = options.runsSequence?.[Math.min(runsRequestCount, options.runsSequence.length - 1)];
        runsRequestCount += 1;
        return apiResponse(sequenced ?? runs);
      }
      if (url.endsWith('/version-3/retry')) return apiResponse(options.retryResult ?? mutationResult);
      if (url.endsWith('/version-3/restart')) return apiResponse(options.restartResult ?? mutationResult);
      return apiResponse(mutationResult);
    }
    if (url.endsWith('/datasets/dataset-1/versions')) {
      if (options.versionsDeferred) return options.versionsDeferred;
      const versionsError = options.versionsError
        ?? (versionsRequestCount > 0 ? options.versionsErrorAfterFirst : undefined);
      if (versionsError) {
        versionsRequestCount += 1;
        return new Response(JSON.stringify({ success: false, message: versionsError }), {
          status: 500,
          headers: { 'Content-Type': 'application/json' }
        });
      }
      const sequenced = options.versionsSequence?.[
        Math.min(versionsRequestCount, options.versionsSequence.length - 1)
      ];
      versionsRequestCount += 1;
      return apiResponse(sequenced ?? versions);
    }
    return apiResponse([]);
  }));
}

function panelElement(overrides: Partial<Parameters<typeof MappingHydrationPanel>[0]> = {}) {
  return (
    <MappingHydrationPanel
      projectId="p1"
      mapping={activeMapping}
      dataset={dataset}
      dataSource={dataSource}
      canRead
      canRun
      {...overrides}
    />
  );
}

function renderPanel(overrides: Partial<Parameters<typeof MappingHydrationPanel>[0]> = {}) {
  return renderWithProviders(panelElement(overrides));
}

function renderPanelWithClient(overrides: Partial<Parameters<typeof MappingHydrationPanel>[0]> = {}) {
  const queryClient = createAppQueryClient({
    queries: { retry: false },
    mutations: { retry: false }
  });
  const wrapper = ({ children }: PropsWithChildren) => (
    <ToastProvider>
      <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
    </ToastProvider>
  );
  const view = render(panelElement(overrides), { wrapper });
  return {
    ...view,
    queryClient,
    rerenderPanel: (next: Partial<Parameters<typeof MappingHydrationPanel>[0]>) => {
      view.rerender(panelElement({ ...overrides, ...next }));
    }
  };
}

describe('MappingHydrationPanel', () => {
  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('enables immediate hydration for an active compatible mapping with permission', async () => {
    installHydrationFetchMock([]);
    renderPanel();

    await waitFor(
      () => expect(screen.getByRole('button', { name: '立即注水' })).toBeEnabled(),
      { timeout: 5000 }
    );
  });

  it('keeps create disabled until both prerequisite queries resolve', async () => {
    let resolveRuns!: (response: Response) => void;
    let resolveVersions!: (response: Response) => void;
    const runsDeferred = new Promise<Response>((resolve) => { resolveRuns = resolve; });
    const versionsDeferred = new Promise<Response>((resolve) => { resolveVersions = resolve; });
    installHydrationFetchMock([], { runsDeferred, versionsDeferred });
    renderPanel();

    expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled();
    resolveRuns(apiResponse([]));
    await act(async () => { await Promise.resolve(); });
    expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled();
    resolveVersions(apiResponse([]));
    await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeEnabled());
  });

  it.each([
    ['hydration history', { runsError: '注水历史不可用' }],
    ['dataset versions', { versionsError: '数据版本不可用' }]
  ])('keeps create disabled after a %s query error', async (_label, options) => {
    installHydrationFetchMock([], options);
    renderPanel();

    await screen.findByRole('alert');
    expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled();
  });

  it.each([
    ['draft mapping', { mapping: { ...activeMapping, status: 'DRAFT' as const } }],
    ['schema mismatch', { mapping: { ...activeMapping, schemaSnapshotId: 'snapshot-old' } }],
    ['missing permission', { canRun: false }]
  ])('disables immediate hydration for %s', async (_label, props) => {
    installHydrationFetchMock([]);
    renderPanel(props);

    expect(await screen.findByRole('button', { name: '立即注水' })).toBeDisabled();
  });

  it.each(['PENDING', 'RUNNING'] as const)('disables immediate hydration while the latest attempt is %s', async (status) => {
    const run = hydrationSummary(status, 'CONSUMED');
    installHydrationFetchMock([], { runs: [run] });
    renderPanel();

    await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled());
  });

  it.each(['WRITING', 'COMMITTED', 'HYDRATING'] as const)(
    'disables create when an active dataset version is %s',
    async (status) => {
      const occupied = hydrationSummary('RUNNING', status).datasetVersion;
      installHydrationFetchMock([], { versions: [occupied] });
      renderPanel();

      await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled());
    }
  );

  it('confirms and creates one full snapshot hydration', async () => {
    const requests: MockRequest[] = [];
    installHydrationFetchMock(requests);
    const user = userEvent.setup();
    renderPanel();

    await user.click(await screen.findByRole('button', { name: '立即注水' }));
    const dialog = screen.getByRole('dialog', { name: '确认直接注水' });
    expect(within(dialog).getByText('客户对象映射')).toBeInTheDocument();
    expect(within(dialog).getByText('object-1')).toBeInTheDocument();
    expect(within(dialog).getByText('Staging PG')).toBeInTheDocument();
    expect(within(dialog).getByText('staging.customer_unified')).toBeInTheDocument();
    expect(within(dialog).getByText('全量快照')).toBeInTheDocument();
    expect(within(dialog).getByText(/执行期间.*保持稳定/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: '确认注水' }));

    await waitFor(() => expect(requests.filter((request) =>
      request.method === 'POST'
      && request.url.endsWith('/ontology-mappings/mapping-1/hydration-runs')
    )).toHaveLength(1));
  });

  it('blocks an open create confirmation after the dataset becomes occupied', async () => {
    const requests: MockRequest[] = [];
    const occupied = hydrationSummary('RUNNING', 'HYDRATING').datasetVersion;
    installHydrationFetchMock(requests, { versionsSequence: [[], [occupied]] });
    const user = userEvent.setup();
    const { queryClient } = renderPanelWithClient();

    await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: '立即注水' }));
    await act(async () => {
      await queryClient.refetchQueries({ queryKey: ['dataset-versions', 'p1', 'dataset-1'] });
    });

    const dialog = screen.getByRole('dialog', { name: '确认直接注水' });
    const confirmButton = within(dialog).getByRole('button', { name: '确认注水' });
    await waitFor(() => expect(confirmButton).toBeDisabled());
    confirmButton.removeAttribute('disabled');
    fireEvent.click(confirmButton);
    expect(requests.filter((request) => request.method === 'POST')).toHaveLength(0);
    const cancelButton = within(dialog).getByRole('button', { name: '取消' });
    expect(cancelButton).toBeEnabled();
    await user.click(cancelButton);
    expect(screen.queryByRole('dialog', { name: '确认直接注水' })).not.toBeInTheDocument();
  });

  it('blocks an open create confirmation after a prerequisite refetch error', async () => {
    const requests: MockRequest[] = [];
    installHydrationFetchMock(requests, {
      versions: [],
      versionsErrorAfterFirst: '数据版本刷新失败'
    });
    const user = userEvent.setup();
    const { queryClient } = renderPanelWithClient();

    await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: '立即注水' }));
    await act(async () => {
      await queryClient.refetchQueries({ queryKey: ['dataset-versions', 'p1', 'dataset-1'] });
    });

    expect(await screen.findByRole('alert')).toHaveTextContent('数据版本刷新失败');
    const confirmButton = screen.getByRole('button', { name: '确认注水' });
    expect(confirmButton).toBeDisabled();
    confirmButton.removeAttribute('disabled');
    fireEvent.click(confirmButton);
    expect(requests.filter((request) => request.method === 'POST')).toHaveLength(0);
  });

  it('renders success counters and invalidates object queries', async () => {
    const invalidateQueries = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    installHydrationFetchMock([]);
    const user = userEvent.setup();
    renderPanel();

    await user.click(await screen.findByRole('button', { name: '立即注水' }));
    await user.click(screen.getByRole('button', { name: '确认注水' }));

    expect((await screen.findAllByText('读取 12')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('新增 4').length).toBeGreaterThan(0);
    expect(screen.getAllByText('更新 3').length).toBeGreaterThan(0);
    expect(screen.getAllByText('删除 2').length).toBeGreaterThan(0);
    expect(screen.getAllByText('未变 1').length).toBeGreaterThan(0);
    expect(screen.getAllByText('待处理链接 2').length).toBeGreaterThan(0);
    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['objects', 'p1', 'object-1'] });
  });

  it('keeps failed direct recovery available while the committed version occupies the dataset', async () => {
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    installHydrationFetchMock([], { runs: [failed], versions: [failed.datasetVersion] });
    renderPanel();

    expect(await screen.findByRole('button', { name: '重试' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '立即注水' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '放弃并重新注水' })).toBeEnabled();
    expect(screen.getAllByText('1 条记录转换失败').length).toBeGreaterThan(0);
  });

  it.each([
    ['draft mapping', { ...activeMapping, status: 'DRAFT' as const }],
    ['dataset mismatch', { ...activeMapping, datasetId: 'dataset-other' }],
    ['schema mismatch', { ...activeMapping, schemaSnapshotId: 'snapshot-old' }]
  ])('keeps recovery visible but disabled for %s', async (_label, mapping) => {
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    installHydrationFetchMock([], { runs: [failed], versions: [failed.datasetVersion] });
    renderPanel({ mapping });

    expect(await screen.findByRole('button', { name: '重试' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '放弃并重新注水' })).toBeDisabled();
  });

  it('uses distinct confirmations for retry and restart', async () => {
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    installHydrationFetchMock([], { runs: [failed], versions: [failed.datasetVersion] });
    const user = userEvent.setup();
    renderPanel();

    await user.click(await screen.findByRole('button', { name: '重试' }));
    let dialog = screen.getByRole('dialog', { name: '确认重试注水' });
    expect(within(dialog).getByText(/继续使用版本 v3/)).toBeInTheDocument();
    expect(within(dialog).getByText(/目标表仍代表失败批次/)).toBeInTheDocument();
    expect(within(dialog).getByText(/执行期间.*保持稳定/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: '取消' }));

    await user.click(screen.getByRole('button', { name: '放弃并重新注水' }));
    dialog = screen.getByRole('dialog', { name: '确认放弃并重新注水' });
    expect(within(dialog).getByText(/失败版本 v3 将保留在历史中/)).toBeInTheDocument();
    expect(within(dialog).getByText(/不再可重试/)).toBeInTheDocument();
    expect(within(dialog).getAllByText(/读取目标表当前内容/).length).toBeGreaterThan(0);
  });

  it('blocks an open retry confirmation after recovery eligibility is lost', async () => {
    const requests: MockRequest[] = [];
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    installHydrationFetchMock(requests, { runs: [failed], versions: [failed.datasetVersion] });
    const user = userEvent.setup();
    const { queryClient } = renderPanelWithClient();

    await user.click(await screen.findByRole('button', { name: '重试' }));
    act(() => {
      queryClient.setQueryData(
        ['mapping-hydration-runs', 'p1', 'mapping-1'],
        [hydrationSummary('PENDING', 'HYDRATING')]
      );
    });

    const confirmButton = screen.getByRole('button', { name: '确认重试' });
    await waitFor(() => expect(confirmButton).toBeDisabled());
    confirmButton.removeAttribute('disabled');
    fireEvent.click(confirmButton);
    expect(requests.filter((request) => request.method === 'POST')).toHaveLength(0);
  });

  it('blocks an open restart confirmation after mapping compatibility is lost', async () => {
    const requests: MockRequest[] = [];
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    installHydrationFetchMock(requests, { runs: [failed], versions: [failed.datasetVersion] });
    const user = userEvent.setup();
    const { rerenderPanel } = renderPanelWithClient();

    await user.click(await screen.findByRole('button', { name: '放弃并重新注水' }));
    rerenderPanel({ mapping: { ...activeMapping, schemaSnapshotId: 'snapshot-old' } });

    const confirmButton = screen.getByRole('button', { name: '确认放弃并重新注水' });
    expect(confirmButton).toBeDisabled();
    confirmButton.removeAttribute('disabled');
    fireEvent.click(confirmButton);
    expect(requests.filter((request) => request.method === 'POST')).toHaveLength(0);
  });

  it('retries the failed version and replaces its cached history row', async () => {
    const requests: MockRequest[] = [];
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    const retried = hydrationSummary('PENDING', 'HYDRATING', {
      latestFunnelRun: {
        ...failed.latestFunnelRun!,
        id: 'funnel-4',
        status: 'PENDING',
        attemptNo: 2,
        errorSummary: undefined,
        finishedAt: undefined
      }
    });
    const invalidateQueries = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    installHydrationFetchMock(requests, {
      runs: [failed],
      versions: [failed.datasetVersion],
      retryResult: retried
    });
    const user = userEvent.setup();
    renderPanel();

    await user.click(await screen.findByRole('button', { name: '重试' }));
    await user.click(screen.getByRole('button', { name: '确认重试' }));

    await waitFor(() => expect(screen.getAllByText('PENDING').length).toBeGreaterThan(0));
    expect(requests.filter((request) =>
      request.method === 'POST' && request.url.endsWith('/hydration-runs/version-3/retry')
    )).toHaveLength(1);
    const rows = within(screen.getByLabelText('直接注水历史')).getAllByRole('listitem');
    expect(rows).toHaveLength(1);
    expect(within(rows[0]).getByText(/v3/)).toBeInTheDocument();
    expect(within(rows[0]).getByText('第 2 次')).toBeInTheDocument();
    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['dataset-versions', 'p1', 'dataset-1'] });
  });

  it('restarts after the failed version and prepends the replacement history row', async () => {
    const requests: MockRequest[] = [];
    const failed = hydrationSummary('FAILED', 'COMMITTED');
    const baseReplacement = hydrationSummary('PENDING', 'HYDRATING');
    const replacement: MappingHydrationRunSummary = {
      ...baseReplacement,
      id: 'version-4',
      datasetVersion: {
        ...baseReplacement.datasetVersion,
        id: 'version-4',
        versionNo: 4
      },
      latestFunnelRun: {
        ...baseReplacement.latestFunnelRun!,
        id: 'funnel-4',
        datasetVersionId: 'version-4'
      }
    };
    const invalidateQueries = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    installHydrationFetchMock(requests, {
      runs: [failed],
      versions: [failed.datasetVersion],
      restartResult: replacement
    });
    const user = userEvent.setup();
    renderPanel();

    await user.click(await screen.findByRole('button', { name: '放弃并重新注水' }));
    await user.click(screen.getByRole('button', { name: '确认放弃并重新注水' }));

    await waitFor(() => expect(screen.getAllByText('PENDING').length).toBeGreaterThan(0));
    expect(requests.filter((request) =>
      request.method === 'POST' && request.url.endsWith('/hydration-runs/version-3/restart')
    )).toHaveLength(1);
    const rows = within(screen.getByLabelText('直接注水历史')).getAllByRole('listitem');
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText(/v4/)).toBeInTheDocument();
    expect(within(rows[1]).getByText(/v3/)).toBeInTheDocument();
    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['dataset-versions', 'p1', 'dataset-1'] });
  });

  it('invalidates object queries when polling observes terminal success', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const pending = hydrationSummary('PENDING', 'HYDRATING');
    const succeeded = hydrationSummary('SUCCEEDED', 'CONSUMED');
    const invalidateQueries = vi.spyOn(QueryClient.prototype, 'invalidateQueries');
    installHydrationFetchMock([], {
      runsSequence: [[pending], [succeeded]],
      versions: [pending.datasetVersion]
    });
    renderPanel();

    expect((await screen.findAllByText('PENDING')).length).toBeGreaterThan(0);
    expect(invalidateQueries).not.toHaveBeenCalledWith({ queryKey: ['objects', 'p1', 'object-1'] });
    await act(async () => { await vi.advanceTimersByTimeAsync(3000); });

    await waitFor(() => expect(screen.getAllByText('SUCCEEDED').length).toBeGreaterThan(0));
    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['objects', 'p1', 'object-1'] });
  });

  it('shows incremental mode when the persisted mapping has an operation field', async () => {
    installHydrationFetchMock([]);
    const user = userEvent.setup();
    renderPanel({ mapping: { ...activeMapping, operationFieldId: 'field-operation' } });

    await waitFor(() => expect(screen.getByRole('button', { name: '立即注水' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: '立即注水' }));
    expect(within(screen.getByRole('dialog', { name: '确认直接注水' })).getByText('增量')).toBeInTheDocument();
  });

  it('requests and renders at most 20 direct hydration history rows', async () => {
    const requests: MockRequest[] = [];
    const runs = Array.from({ length: 21 }, (_, index) => {
      const versionNo = 21 - index;
      const base = hydrationSummary();
      return {
        ...base,
        id: `version-${versionNo}`,
        datasetVersion: { ...base.datasetVersion, id: `version-${versionNo}`, versionNo },
        latestFunnelRun: {
          ...base.latestFunnelRun!,
          id: `funnel-${versionNo}`,
          datasetVersionId: `version-${versionNo}`
        }
      };
    });
    installHydrationFetchMock(requests, { runs });
    renderPanel();

    expect(await screen.findByLabelText('直接注水历史')).toBeInTheDocument();
    await waitFor(() => expect(
      within(screen.getByLabelText('直接注水历史')).getAllByRole('listitem')
    ).toHaveLength(20));
    expect(requests.some((request) => request.url.endsWith('/hydration-runs?limit=20'))).toBe(true);
  });

  it('does not define local API error toast handling', () => {
    const source = readFileSync(join(process.cwd(), 'src/components/integration/MappingHydrationPanel.tsx'), 'utf8');

    expect(source).not.toContain('onError');
    expect(source).not.toContain('showErrorToast');
  });
});
