import { Plus } from 'lucide-react';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import type { ProjectPermission } from '../api/types';
import { listRecentRuns, type AgentRunListItem, type AgentRunStatus } from '../api/agentRuns';
import { Button, EmptyState, PageHeader } from '../components/ui';
import { AiRunPanel } from '../components/ai/AiRunPanel';
import { AiDraftConversation } from '../components/ai/AiDraftConversation';

const RUNNING_STATUSES: AgentRunStatus[] = ['RUNNING', 'WAITING_INPUT'];
const APPROVAL_STATUS: AgentRunStatus = 'WAITING_APPROVAL';
const TERMINAL_STATUSES: AgentRunStatus[] = ['COMPLETED', 'FAILED', 'CANCELLED', 'TIMED_OUT'];

function statusTone(status: AgentRunStatus): 'running' | 'approval' | 'terminal' {
  if (status === APPROVAL_STATUS) return 'approval';
  if (RUNNING_STATUSES.includes(status)) return 'running';
  if (TERMINAL_STATUSES.includes(status)) return 'terminal';
  return 'running';
}

/**
 * 智能工作台独立页面(DSH 对话页形态)。
 * 「新对话」只建本地草稿(零后端调用);草稿发送时才创建 run。
 * 左栏 = 草稿 + 最近 run;右栏 = 对应面板。
 */
export function AiWorkbenchPage({
  projectId,
  permissions
}: {
  projectId?: string;
  permissions?: ProjectPermission[];
}) {
  const [selectedRunId, setSelectedRunId] = useState<string>();
  const [draftOpen, setDraftOpen] = useState(false);

  const runsQuery = useQuery({
    queryKey: ['agent-runs', projectId],
    queryFn: () => listRecentRuns(projectId!),
    enabled: Boolean(projectId)
  });

  const runs = runsQuery.data ?? [];

  // 草稿优先展示;否则展示选中 run(刚创建的 run 可能尚未出现在列表缓存里,直接采用,
  // 列表刷新后自然对齐);否则最近一个 run
  const activeRunId = !draftOpen && selectedRunId
    ? selectedRunId
    : (!draftOpen ? runs[0]?.id : undefined);

  function startDraft() {
    setSelectedRunId(undefined);
    setDraftOpen(true);
  }

  return (
    <section className="ai-workbench" aria-label="智能工作台">
      <PageHeader
        description={`与建模助手对话推进本体设计，本项目可见运行数 ${runs.length}。`}
        actions={
          <Button variant="primary" disabled={!projectId} onClick={startDraft}>
            <Plus aria-hidden="true" size={16} />
            新对话
          </Button>
        }
      />

      <div className="ai-workbench-body">
        <aside className="ai-workbench-runs" aria-label="运行列表">
          <div className="ai-workbench-runs-scroll" role="list">
            {draftOpen && (
              <button type="button" role="listitem" className="ai-run-list-item active" aria-current="true">
                <span className="ai-run-dot tone-running" aria-hidden="true" />
                <span className="ai-run-list-title"><strong>新对话(草稿)</strong></span>
              </button>
            )}
            {runsQuery.isLoading && <p className="muted">加载中...</p>}
            {!runsQuery.isLoading && !runs.length && !draftOpen && <p className="muted">暂无运行</p>}
            {runs.map((run: AgentRunListItem) => (
              <button
                key={run.id}
                type="button"
                role="listitem"
                className={`ai-run-list-item${run.id === activeRunId ? ' active' : ''}`}
                aria-current={run.id === activeRunId || undefined}
                onClick={() => { setDraftOpen(false); setSelectedRunId(run.id); }}
              >
                <span className={`ai-run-dot tone-${statusTone(run.status)}`} aria-hidden="true" />
                <span className="ai-run-list-title">
                  <strong>{run.title || run.id.slice(0, 8)}</strong>
                  {run.createdAt && <time dateTime={run.createdAt}>{new Date(run.createdAt).toLocaleString()}</time>}
                </span>
              </button>
            ))}
          </div>
        </aside>

        <div className="ai-workbench-content">
          {draftOpen && projectId ? (
            <AiDraftConversation
              key="draft"
              projectId={projectId}
              onRunCreated={(runId) => { setDraftOpen(false); setSelectedRunId(runId); }}
            />
          ) : activeRunId && projectId ? (
            <AiRunPanel
              key={activeRunId}
              projectId={projectId}
              runId={activeRunId}
              onRunCreated={(runId) => { setDraftOpen(false); setSelectedRunId(runId); }}
            />
          ) : (
            <EmptyState title="暂无运行" description="点击「新对话」开始,或等待既有运行出现。" />
          )}
        </div>
      </div>

      {runsQuery.isError && (
        <div className="ai-workbench-error" role="alert">
          运行列表加载失败:{runsQuery.error instanceof Error ? runsQuery.error.message : '请稍后重试'}
        </div>
      )}
    </section>
  );
}
