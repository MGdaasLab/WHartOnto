import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { hasPermission } from '../api/permissions';
import { useActionRun, useRetryActionSideEffect, useRevertActionRun } from '../api/hooks';
import type { ActionRunSummary, ActionSideEffectSummary, ProjectPermission } from '../api/types';
import { Button, ContentCard, EmptyState, PageHeader, Pill, Table } from '../components/ui';

type PillTone = 'success' | 'warn' | 'danger' | 'info' | 'neutral';

const RUN_STATUS_TONE: Record<ActionRunSummary['status'], PillTone> = {
  PENDING: 'neutral',
  RUNNING: 'info',
  SUCCEEDED: 'success',
  PARTIAL: 'warn',
  FAILED: 'danger'
};

const EFFECT_STATUS_TONE: Record<ActionSideEffectSummary['status'], PillTone> = {
  PENDING: 'neutral',
  DISPATCHED: 'success',
  FAILED: 'warn',
  REJECTED: 'danger',
  DEAD: 'danger'
};

const OBJECT_STATUS_TONE: Record<'SUCCEEDED' | 'FAILED' | 'SKIPPED', PillTone> = {
  SUCCEEDED: 'success',
  FAILED: 'danger',
  SKIPPED: 'neutral'
};

export function ActionRunDetailPage({ projectId, permissions }: { projectId?: string; permissions?: ProjectPermission[] }) {
  const { runId } = useParams();
  const navigate = useNavigate();
  const run = useActionRun(projectId, runId);
  const revert = useRevertActionRun(projectId);
  const retryEffect = useRetryActionSideEffect(projectId);
  const [revertError, setRevertError] = useState<string>();
  const canExecute = hasPermission(permissions, 'ACTION_EXECUTE');

  if (run.isLoading) {
    return (
      <section className="page-stack">
        <p className="muted">正在加载运行详情…</p>
      </section>
    );
  }
  if (!run.data) {
    return (
      <section className="page-stack">
        <EmptyState title="运行不存在" description="该动作运行可能已被删除。" />
      </section>
    );
  }

  const data = run.data;
  const revertable = !data.reverted
    && (data.status === 'SUCCEEDED' || data.status === 'PARTIAL')
    && data.objectResults.some((result) => result.appliedEditCount > 0);
  const appliedEdits = data.objectResults.reduce((sum, result) => sum + result.appliedEditCount, 0);
  const failedObjects = data.objectResults.filter((result) => result.status === 'FAILED');
  const retryableEffects = data.sideEffects.filter((effect) => effect.status === 'DEAD' || effect.status === 'REJECTED');

  return (
    <section className="page-stack" aria-label="动作运行详情">
      <PageHeader
        meta={
          <>
            <Pill tone={RUN_STATUS_TONE[data.status]}>
              {data.status}
              {data.reverted ? ' · 已撤销' : ''}
            </Pill>
            <span className="mono small muted">#{data.id.slice(0, 8)}</span>
          </>
        }
        description={`${data.actionTypeName ?? data.actionTypeId} · 目标 ${data.targetCount} 个对象 · ${data.startedAt ?? '开始时间未知'}`}
        actions={
          <>
            <Button variant="secondary" onClick={() => navigate('/action-types')}>
              返回列表
            </Button>
            {canExecute && revertable && (
              <Button
                variant="primary"
                disabled={revert.isPending}
                onClick={() => {
                  setRevertError(undefined);
                  revert.mutate(data.id, { onError: (error) => setRevertError((error as Error).message) });
                }}
              >
                {revert.isPending ? '撤销中…' : '撤销此运行'}
              </Button>
            )}
          </>
        }
      />

      {revertError && <p className="form-error">{revertError}</p>}

      <ContentCard>
        <div className="action-run-overview">
          <div className="action-run-kpis">
            <div className="action-run-kpi">
              <span className="muted small">目标对象</span>
              <strong>{data.targetCount}</strong>
            </div>
            <div className="action-run-kpi is-ok">
              <span className="muted small">成功</span>
              <strong>{data.succeeded}</strong>
            </div>
            <div className={`action-run-kpi${data.failed > 0 ? ' is-fail' : ''}`}>
              <span className="muted small">失败</span>
              <strong>{data.failed}</strong>
            </div>
            <div className="action-run-kpi">
              <span className="muted small">应用编辑</span>
              <strong>{appliedEdits}</strong>
            </div>
          </div>

          <dl className="action-run-meta">
            <div>
              <dt>requestId</dt>
              <dd className="mono small">{data.requestId}</dd>
            </div>
            <div>
              <dt>执行人</dt>
              <dd className="mono small">{data.requestedBy?.slice(0, 8) ?? '—'}</dd>
            </div>
            <div>
              <dt>开始时间</dt>
              <dd>{data.startedAt ?? '—'}</dd>
            </div>
            <div>
              <dt>结束时间</dt>
              <dd>{data.finishedAt ?? '—'}</dd>
            </div>
          </dl>

          {data.errorCode ? (
            <p className="action-run-error">
              <strong>{data.errorCode}</strong>
              {data.errorMessage ? <span>{data.errorMessage}</span> : null}
            </p>
          ) : null}
        </div>
      </ContentCard>

      <ContentCard>
        <div className="content-card-toolbar">
          <div className="action-run-section-title">
            <h3>逐对象结果</h3>
            <span className="muted small">共 {data.objectResults.length} 个对象</span>
          </div>
          {failedObjects.length > 0 ? <Pill tone="danger">{failedObjects.length} 个失败</Pill> : null}
        </div>
        {data.objectResults.length === 0 ? (
          <EmptyState title="无对象结果" description="本次运行没有产生对象级结果。" />
        ) : (
          <Table aria-label="逐对象结果">
            <thead>
              <tr>
                <th>对象</th>
                <th>主键</th>
                <th>结果</th>
                <th>错误</th>
                <th>应用编辑数</th>
              </tr>
            </thead>
            <tbody>
              {data.objectResults.map((result) => (
                <tr key={result.objectId}>
                  <td><span className="mono small">{result.objectId.slice(0, 8)}</span></td>
                  <td>{result.primaryKey ?? '—'}</td>
                  <td><Pill tone={OBJECT_STATUS_TONE[result.status]}>{result.status}</Pill></td>
                  <td>
                    {result.errorCode || result.errorMessage ? (
                      <div className="action-run-object-error">
                        {result.errorCode ? <span className="mono small danger">{result.errorCode}</span> : null}
                        {result.errorMessage ? <span className="muted small">{result.errorMessage}</span> : null}
                      </div>
                    ) : (
                      <span className="muted">—</span>
                    )}
                  </td>
                  <td>{result.appliedEditCount}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </ContentCard>

      <ContentCard>
        <div className="content-card-toolbar">
          <div className="action-run-section-title">
            <h3>副作用投递</h3>
            <span className="muted small">共 {data.sideEffects.length} 条</span>
          </div>
          {retryableEffects.length > 0 ? <Pill tone="danger">{retryableEffects.length} 条待重试</Pill> : null}
        </div>
        {data.sideEffects.length === 0 ? (
          <p className="action-run-empty-hint">该动作类型未定义副作用，本次运行没有外部投递。</p>
        ) : (
          <ul className="action-run-effects">
            {data.sideEffects.map((effect) => (
              <li key={effect.id} className="action-run-effect">
                <div className="action-run-effect-head">
                  <Pill tone={EFFECT_STATUS_TONE[effect.status]}>{effect.status}</Pill>
                  <span className="muted small">
                    {effect.deliveryType}
                    {effect.method ? ` · ${effect.method}` : ''} · 尝试 {effect.attempts}/{effect.maxAttempts} 次
                  </span>
                  {canExecute && (effect.status === 'DEAD' || effect.status === 'REJECTED') && (
                    <Button
                      variant="secondary"
                      size="sm"
                      disabled={retryEffect.isPending}
                      onClick={() => retryEffect.mutate({ runId: data.id, effectId: effect.id })}
                    >
                      手动重试
                    </Button>
                  )}
                </div>
                {effect.lastError && <p className="action-run-effect-error">{effect.lastError}</p>}
                {effect.status === 'FAILED' && effect.nextAttemptAt && (
                  <p className="muted small">下次重试：{effect.nextAttemptAt}（指数退避）</p>
                )}
                {effect.dispatchedAt && <p className="muted small">已投递：{effect.dispatchedAt}</p>}
                {effect.payloadPreview && (
                  <details className="action-run-payload">
                    <summary>查看投递内容</summary>
                    <pre className="payload-preview">{effect.payloadPreview}</pre>
                  </details>
                )}
              </li>
            ))}
          </ul>
        )}
      </ContentCard>

      <p className="muted small action-run-audit-note">
        审计 ACTION_EXECUTED 已记录 ·
        撤销将把该运行全部 ACTIVE 编辑置为 REVERTED 并重算 effective（编辑历史保留）。
      </p>
    </section>
  );
}
