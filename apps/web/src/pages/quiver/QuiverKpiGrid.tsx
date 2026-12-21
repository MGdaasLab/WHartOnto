import { Activity, Layers } from 'lucide-react';
import type { AggregationResult, QuiverCard } from '../../api/types';
import { formatAmount } from './quiverModel';

export function QuiverKpiGrid({
  card,
  result,
  loading,
  selected,
  onSelect
}: {
  card: Extract<QuiverCard, { type: 'KPI' }>;
  result?: AggregationResult;
  loading: boolean;
  selected?: boolean;
  /** KPI 只有单桶:点击任一指标卡都是钻取同一份参数化全集。 */
  onSelect?: () => void;
}) {
  const values = result?.buckets[0]?.values ?? {};
  // 与拆分卡的「钻取 {bucketKey}」命名保持一致,并复用可点击卡片的既有写法
  const drillProps = (label: string) => onSelect
    ? {
        role: 'button' as const,
        tabIndex: 0,
        'aria-label': `钻取 ${label}`,
        onClick: () => onSelect(),
        onKeyDown: (event: React.KeyboardEvent) => {
          if (event.key === 'Enter' || event.key === ' ') {
            event.preventDefault();
            onSelect();
          }
        }
      }
    : {};

  return (
    <div className="quiver-kpi-grid" aria-label="KPI 指标卡">
      {card.metrics.map((metric, index) => {
        const key = metric.agg === 'COUNT' ? 'COUNT' : `${metric.agg}_${metric.property}`;
        const label = metric.agg === 'COUNT' ? '对象数量' : `${metric.agg} ${metric.property}`;
        const raw = values[key];
        const display = raw === null || raw === undefined ? '—' : metric.property ? formatAmount(Number(raw)) : String(raw);
        return (
          <div className={`quiver-kpi-card${selected ? ' is-selected' : ''}`} key={index} {...drillProps(label)}>
            <div className="quiver-kpi-head">
              <div className="quiver-kpi-label">{label}</div>
              <span className="stat-icon stat-icon-object" aria-hidden="true">
                <Activity size={15} />
              </span>
            </div>
            <div className="quiver-kpi-value">{loading ? '…' : display}</div>
            <div className="quiver-kpi-foot">点击钻取当前参数全集明细</div>
          </div>
        );
      })}
      <div className={`quiver-kpi-card${selected ? ' is-selected' : ''}`} {...drillProps('参与对象')}>
        <div className="quiver-kpi-head">
          <div className="quiver-kpi-label">参与对象</div>
          <span className="stat-icon stat-icon-event" aria-hidden="true">
            <Layers size={15} />
          </span>
        </div>
        <div className="quiver-kpi-value">{loading ? '…' : result?.objectCount ?? 0}</div>
        <div className="quiver-kpi-foot">当前时间窗与筛选命中总数</div>
      </div>
    </div>
  );
}
