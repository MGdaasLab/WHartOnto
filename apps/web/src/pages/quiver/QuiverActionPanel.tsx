import { useQuery } from '@tanstack/react-query';
import { Zap } from 'lucide-react';
import { api } from '../../api/client';
import type { ActionTypeSummary } from '../../api/types';
import { Button } from '../../components/ui';

export function QuiverActionPanel({
  projectId,
  targetCount,
  totalCount,
  objectTypeId,
  disabled,
  onExecute
}: {
  projectId?: string;
  /** 真正传给 ExecuteActionModal 的对象数(当前页)。 */
  targetCount: number;
  /** 整个钻取结果的对象数,仅用于说明动作范围小于结果集。 */
  totalCount?: number;
  objectTypeId: string;
  disabled: boolean;
  onExecute: () => void;
}) {
  const actionsQuery = useQuery({
    queryKey: ['quiver-action-types', projectId, objectTypeId],
    queryFn: () => api.actionTypes(projectId!, { targetObjectTypeId: objectTypeId, enabledOnly: true, size: 10 }),
    enabled: Boolean(projectId && objectTypeId)
  });

  const rawActions = actionsQuery.data as { items?: ActionTypeSummary[] } | ActionTypeSummary[] | undefined;
  const availableActions: ActionTypeSummary[] = Array.isArray(rawActions)
    ? rawActions
    : (rawActions?.items ?? []);
  const paged = (totalCount ?? 0) > targetCount;

  return (
    <div>
      <h4 className="quiver-panel-heading">动作</h4>
      <p className="quiver-panel-copy">把当前钻取结果绑定到 Ontology Actions 执行（与图表同参数、同时间窗口）。</p>
      <Button variant="primary" disabled={disabled || !objectTypeId} onClick={onExecute} style={{ width: '100%' }}>
        <Zap size={14} aria-hidden="true" />对当前页 {targetCount} 个对象执行动作
      </Button>
      {paged && (
        <p className="muted small" style={{ marginTop: 8 }}>
          钻取结果共 {totalCount} 个对象,动作仅作用于当前页 {targetCount} 个。
        </p>
      )}
      {!objectTypeId && <p className="muted small" style={{ marginTop: 8 }}>请先选择对象类型。</p>}

      {objectTypeId && availableActions.length > 0 && (
        <div className="quiver-action-preview-list" aria-label="可用本体动作">
          {availableActions.slice(0, 5).map((action) => (
            <div key={action.id} className="quiver-action-preview-item">
              <div>
                <strong>{action.name}</strong>
                <div className="muted small mono">{action.code}</div>
              </div>
              <span className="pill pill-success mono">ENABLED</span>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
