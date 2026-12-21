import { useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, Droplets, RefreshCw, RotateCcw } from 'lucide-react';
import { api } from '../../api/client';
import { useDatasetVersions, useMappingHydrationRuns } from '../../api/hooks';
import type {
  DataSourceSummary,
  DatasetBatchMode,
  DatasetSummary,
  FunnelRunStatus,
  MappingHydrationRunSummary,
  MappingSummary
} from '../../api/types';
import { Button, Modal, ModalNotice, Pill } from '../ui';

type ConfirmAction = 'create' | 'retry' | 'restart';

type Props = {
  projectId: string;
  mapping: MappingSummary;
  dataset: DatasetSummary;
  dataSource?: DataSourceSummary;
  canRead: boolean;
  canRun: boolean;
};

const STABILITY_WARNING = 'WHartOnto 将读取目标表当前内容。执行期间请勿覆盖或修改目标表，确保目标表内容保持稳定。';

function modeLabel(mode?: DatasetBatchMode): string {
  return mode === 'UPSERT_DELTA' ? '增量' : '全量快照';
}

function statusTone(status?: FunnelRunStatus): 'success' | 'warn' | 'danger' | 'info' | 'neutral' {
  if (status === 'SUCCEEDED') return 'success';
  if (status === 'FAILED') return 'danger';
  if (status === 'PENDING' || status === 'RUNNING') return 'warn';
  return 'neutral';
}

function formatTimestamp(value?: string): string {
  return value ? value.replace('T', ' ') : '-';
}

function safeError(value?: string): string {
  return value?.slice(0, 240) ?? '';
}

function RunCounters({ run }: { run: NonNullable<MappingHydrationRunSummary['latestFunnelRun']> }) {
  return (
    <div className="mapping-hydration-counters">
      <span>读取 {run.readCount}</span>
      <span>新增 {run.createdCount}</span>
      <span>更新 {run.updatedCount}</span>
      <span>删除 {run.deletedCount}</span>
      <span>未变 {run.unchangedCount}</span>
      <span>待处理链接 {run.linkPendingCount}</span>
    </div>
  );
}

export function MappingHydrationPanel({ projectId, mapping, dataset, dataSource, canRead, canRun }: Props) {
  const queryClient = useQueryClient();
  const runs = useMappingHydrationRuns(projectId, mapping.id, canRead);
  const versions = useDatasetVersions(projectId, dataset.id, canRead);
  const [confirmAction, setConfirmAction] = useState<ConfirmAction | null>(null);
  const invalidatedFunnelRunRef = useRef('');
  const history = (runs.data ?? []).slice(0, 20);
  const latest = history[0];
  const latestFunnel = latest?.latestFunnelRun;
  const status = latestFunnel?.status;
  const active = status === 'PENDING' || status === 'RUNNING';
  const datasetOccupied = versions.data?.some((version) =>
    version.status === 'WRITING'
    || version.status === 'COMMITTED'
    || version.status === 'HYDRATING'
  ) ?? false;
  const compatible = mapping.status === 'ACTIVE'
    && mapping.datasetId === dataset.id
    && mapping.schemaSnapshotId === dataset.schemaSnapshotId;
  const recoveryAvailable = latest?.datasetVersion.status === 'COMMITTED' && status === 'FAILED';

  const update = (summary: MappingHydrationRunSummary) => {
    queryClient.setQueryData<MappingHydrationRunSummary[]>(
      ['mapping-hydration-runs', projectId, mapping.id],
      (current) => [summary, ...(current ?? []).filter((run) => run.id !== summary.id)]
    );
    if (summary.latestFunnelRun?.status === 'SUCCEEDED') {
      invalidatedFunnelRunRef.current = summary.latestFunnelRun.id;
      void queryClient.invalidateQueries({ queryKey: ['objects', projectId, mapping.objectTypeId] });
    }
  };

  const finish = (summary: MappingHydrationRunSummary) => {
    update(summary);
    void queryClient.invalidateQueries({ queryKey: ['dataset-versions', projectId, dataset.id] });
    setConfirmAction(null);
  };

  const createRun = useMutation({
    mutationFn: () => api.createMappingHydration(projectId, mapping.id),
    onSuccess: finish
  });
  const retryRun = useMutation({
    mutationFn: (versionId: string) => api.retryMappingHydration(projectId, mapping.id, versionId),
    onSuccess: finish
  });
  const restartRun = useMutation({
    mutationFn: (versionId: string) => api.restartMappingHydration(projectId, mapping.id, versionId),
    onSuccess: finish
  });
  const pending = createRun.isPending || retryRun.isPending || restartRun.isPending;
  const prerequisitesUnavailable = runs.isPending || runs.isError || versions.isPending || versions.isError;
  const createDisabled = !canRun
    || !compatible
    || prerequisitesUnavailable
    || datasetOccupied
    || active
    || pending;
  const recoveryDisabled = !canRun || !compatible || pending;
  const confirmationDisabled = confirmAction === 'create'
    ? createDisabled
    : confirmAction === 'retry' || confirmAction === 'restart'
      ? recoveryDisabled || !recoveryAvailable || !latest
      : true;

  useEffect(() => {
    if (latestFunnel?.status !== 'SUCCEEDED' || invalidatedFunnelRunRef.current === latestFunnel.id) return;
    invalidatedFunnelRunRef.current = latestFunnel.id;
    void queryClient.invalidateQueries({ queryKey: ['objects', projectId, mapping.objectTypeId] });
  }, [latestFunnel?.id, latestFunnel?.status, mapping.objectTypeId, projectId, queryClient]);

  function confirm() {
    if (!confirmAction || confirmationDisabled) return;
    if (confirmAction === 'create') {
      createRun.mutate();
      return;
    }
    if (!latest) return;
    if (confirmAction === 'retry') {
      retryRun.mutate(latest.datasetVersion.id);
      return;
    }
    restartRun.mutate(latest.datasetVersion.id);
  }

  const inferredMode = mapping.operationFieldId ? '增量' : '全量快照';
  const modalTitle = confirmAction === 'retry'
    ? '确认重试注水'
    : confirmAction === 'restart'
      ? '确认放弃并重新注水'
      : '确认直接注水';
  const confirmLabel = confirmAction === 'retry'
    ? '确认重试'
    : confirmAction === 'restart'
      ? '确认放弃并重新注水'
      : '确认注水';

  return (
    <section className="mapping-hydration-panel" aria-label="直接注水">
      <div className="mapping-hydration-head">
        <div>
          <h3>直接注水</h3>
          <span className="muted">{dataset.externalName}</span>
        </div>
        <div className="mapping-hydration-actions">
          <Pill tone={statusTone(status)}>{status ?? '尚未运行'}</Pill>
          <Button
            size="sm"
            variant="primary"
            disabled={createDisabled}
            onClick={() => setConfirmAction('create')}
          >
            <Droplets aria-hidden="true" size={14} />
            立即注水
          </Button>
        </div>
      </div>

      <div className="mapping-hydration-status">
        {!latest && <span className="muted">暂无直接注水记录</span>}
        {latest && (
          <span className="muted">
            v{latest.datasetVersion.versionNo} · {modeLabel(latest.datasetVersion.batchMode)} · {latest.datasetVersion.status}
            {latestFunnel ? ` · 第 ${latestFunnel.attemptNo} 次` : ''}
          </span>
        )}
        {latestFunnel?.status === 'SUCCEEDED' && <RunCounters run={latestFunnel} />}
        {latestFunnel?.status === 'FAILED' && (
          <span className="mapping-hydration-error">{safeError(latestFunnel.errorSummary) || '注水失败'}</span>
        )}
      </div>

      {recoveryAvailable && latest && (
        <div className="mapping-hydration-actions">
          <Button size="sm" disabled={recoveryDisabled} onClick={() => setConfirmAction('retry')}>
            <RotateCcw aria-hidden="true" size={14} />
            重试
          </Button>
          <Button size="sm" variant="ghost" disabled={recoveryDisabled} onClick={() => setConfirmAction('restart')}>
            <RefreshCw aria-hidden="true" size={14} />
            放弃并重新注水
          </Button>
        </div>
      )}

      <details className="mapping-hydration-history" aria-label="直接注水历史">
        <summary className="mapping-hydration-history-head">
          <strong>直接注水历史</strong>
          <span className="muted">最近 {history.length} 次</span>
        </summary>
        <div className="mapping-hydration-history-list" role="list">
          {history.length === 0 && <span className="muted">暂无历史记录</span>}
          {history.map((run) => {
            const funnel = run.latestFunnelRun;
            const error = safeError(funnel?.errorSummary ?? run.datasetVersion.errorSummary);
            return (
              <div className="mapping-hydration-history-row" key={run.id} role="listitem">
                <div className="mapping-hydration-history-main">
                  <strong>v{run.datasetVersion.versionNo} · {modeLabel(run.datasetVersion.batchMode)}</strong>
                  <span className="muted">
                    {run.createdByDisplayName ?? run.createdBy ?? '未知操作人'} · 创建 {formatTimestamp(run.datasetVersion.createdAt)}
                  </span>
                  <span className="muted">
                    更新 {formatTimestamp(run.datasetVersion.updatedAt)}
                    {run.datasetVersion.consumedAt ? ` · 完成 ${formatTimestamp(run.datasetVersion.consumedAt)}` : ''}
                  </span>
                </div>
                <div className="mapping-hydration-history-result">
                  <div className="mapping-hydration-history-state">
                    <Pill tone={statusTone(funnel?.status)}>{funnel?.status ?? run.datasetVersion.status}</Pill>
                    {funnel && <span className="muted">第 {funnel.attemptNo} 次</span>}
                  </div>
                  {funnel && <RunCounters run={funnel} />}
                  {error && <span className="mapping-hydration-error">{error}</span>}
                </div>
              </div>
            );
          })}
        </div>
      </details>

      <Modal
        open={Boolean(confirmAction)}
        size="sm"
        tone="warning"
        icon={<AlertTriangle size={17} />}
        eyebrow="DATA HYDRATION · 注水确认"
        title={modalTitle}
        subtitle="确认目标数据源与注水模式后执行数据入湖。"
        onClose={() => !pending && setConfirmAction(null)}
        footer={(
          <>
            <Button variant="secondary" disabled={pending} onClick={() => setConfirmAction(null)}>取消</Button>
            <Button variant="primary" disabled={confirmationDisabled} onClick={confirm}>{confirmLabel}</Button>
          </>
        )}
      >
        <div className="mapping-hydration-confirmation">
          <dl>
            <div><dt>对象类型</dt><dd>{mapping.objectTypeId}</dd></div>
            <div><dt>对象映射</dt><dd>{mapping.name}</dd></div>
            <div><dt>数据源</dt><dd>{dataSource?.name ?? '不可用'}</dd></div>
            <div><dt>目标表</dt><dd>{dataset.externalName}</dd></div>
            <div><dt>模式</dt><dd>{inferredMode}</dd></div>
          </dl>
          {confirmAction === 'retry' && latest && (
            <ModalNotice tone="info">
              继续使用版本 v{latest.datasetVersion.versionNo}。请仅在目标表仍代表失败批次时重试。
            </ModalNotice>
          )}
          {confirmAction === 'restart' && latest && (
            <ModalNotice tone="info">
              失败版本 v{latest.datasetVersion.versionNo} 将保留在历史中，且不再可重试；新任务将读取目标表当前内容。
            </ModalNotice>
          )}
          <ModalNotice tone="warning">{STABILITY_WARNING}</ModalNotice>
        </div>
      </Modal>
    </section>
  );
}
