import type { AgentRunStatus } from '../../api/agentRuns';

const LABEL_BY_STATUS: Record<AgentRunStatus, string> = {
  CREATED: '已创建',
  RUNNING: '运行中',
  WAITING_APPROVAL: '等待确认',
  WAITING_INPUT: '等待输入',
  COMPLETED: '已完成',
  FAILED: '失败',
  CANCELLED: '已取消',
  TIMED_OUT: '已超时'
};

const MODE_LABELS: Record<string, string> = {
  READ_ONLY: '只读',
  CONFIRMATION: '人工确认',
  AUTO_IN_SCOPE: '自动执行'
};

/** 状态八态中文徽标;WAITING_APPROVAL 用强调样式提示需要人工介入,模式文本单独成段。 */
export function AiRunStatusBadge({ status, mode }: { status: AgentRunStatus; mode?: string }) {
  const label = LABEL_BY_STATUS[status] ?? status;
  const modeLabel = mode ? MODE_LABELS[mode] ?? mode : undefined;
  return (
    <span className={`ai-run-badge ai-run-badge--${status}`}>
      <span>{label}</span>
      {modeLabel && <span className="ai-run-badge-mode">{modeLabel}</span>}
    </span>
  );
}
