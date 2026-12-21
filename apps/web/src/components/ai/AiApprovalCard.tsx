import { TriangleAlert } from 'lucide-react';
import { useEffect, useState } from 'react';
import type { ApprovalPayload } from '../../api/agentRuns';
import { Button } from '../ui';

const RISK_LABELS: Record<string, string> = {
  READ: '低风险',
  SENSITIVE_READ: '敏感读取',
  WRITE: '写入风险'
};

/** expiresAt 每秒重算剩余秒数;<=0 视为已过期(后端同样按 expiresAt 判定)。 */
function useRemainingSeconds(expiresAt?: string) {
  const [remaining, setRemaining] = useState(() => computeRemaining(expiresAt));
  useEffect(() => {
    setRemaining(computeRemaining(expiresAt));
    if (!expiresAt) return;
    const timer = window.setInterval(() => setRemaining(computeRemaining(expiresAt)), 1000);
    return () => window.clearInterval(timer);
  }, [expiresAt]);
  return remaining;
}

function computeRemaining(expiresAt?: string) {
  if (!expiresAt) return Number.POSITIVE_INFINITY;
  const expiry = new Date(expiresAt).getTime();
  if (Number.isNaN(expiry)) return Number.POSITIVE_INFINITY;
  return Math.floor((expiry - Date.now()) / 1000);
}

/** 工具确认卡:展示待确认调用的参数与风险,由调用方驱动批准/拒绝。 */
export function AiApprovalCard({
  payload,
  submitting,
  onApprove,
  onReject,
  disabled
}: {
  payload: ApprovalPayload;
  submitting: boolean;
  onApprove: () => void;
  onReject: () => void;
  disabled?: boolean;
}) {
  const remaining = useRemainingSeconds(payload.expiresAt);
  const expired = payload.expiresAt && remaining <= 0;
  const countdown = payload.expiresAt
    ? expired
      ? '已过期'
      : `${Math.max(remaining, 0)} 秒后过期`
    : undefined;
  const argsText = payload.args === undefined ? '' : JSON.stringify(payload.args, null, 2);

  return (
    <div className="ai-approval-card" role="alert">
      <div className="ai-approval-head">
        <TriangleAlert aria-hidden="true" size={16} />
        <span className="ai-approval-tool">{payload.toolName}</span>
        <span className={`ai-approval-risk risk-${payload.risk}`}>{RISK_LABELS[payload.risk] ?? payload.risk}</span>
        {countdown && <span className="ai-approval-countdown">{countdown}</span>}
      </div>
      {payload.reason && <p className="ai-approval-reason">{payload.reason}</p>}
      <details className="ai-approval-args">
        <summary>查看调用参数</summary>
        <pre>{argsText}</pre>
      </details>
      <div className="ai-approval-actions">
        <Button variant="primary" size="sm" disabled={submitting || disabled || Boolean(expired)} onClick={onApprove}>
          批准
        </Button>
        <Button variant="danger" size="sm" disabled={submitting || disabled} onClick={onReject}>
          拒绝
        </Button>
      </div>
      <small className="ai-approval-note">确认操作不等于业务审批</small>
    </div>
  );
}
